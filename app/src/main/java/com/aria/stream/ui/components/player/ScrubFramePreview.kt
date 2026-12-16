package com.aria.stream.ui.components.player

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** What the scrub preview has to show for the position under the finger. */
sealed interface ScrubFrameState {
    /** Nothing to preview (no media, or the finger is not on the bar). */
    data object Idle : ScrubFrameState

    /** A frame is being read; the card shows a small placeholder. */
    data object Loading : ScrubFrameState

    data class Ready(val bitmap: Bitmap) : ScrubFrameState

    /** This media cannot produce a frame (for example a DASH manifest). */
    data object Unavailable : ScrubFrameState
}

/**
 * Frames for the scrub preview, from a downloaded file or straight from the
 * stream URL.
 *
 * Reads run off the main thread and are debounced by the caller, so a drag does
 * not fire a read per pixel. Frames are cached per five-second bucket, so a
 * second pass over the same region is instant, and only the nearest keyframe at
 * a small size is decoded, which is the cheapest frame a phone can produce.
 */
object ScrubFrameLoader {

    private const val BUCKET_MS = 5_000L
    private const val CACHE_FRAMES = 24
    private const val TARGET_WIDTH = 320

    private val cache = object : LruCache<Long, Bitmap>(CACHE_FRAMES) {}

    private val mutex = Mutex()
    private var retrieverKey: String? = null
    private var retriever: MediaMetadataRetriever? = null

    fun isRemote(path: String): Boolean =
        path.startsWith("http://") || path.startsWith("https://")

    private fun bucketOf(positionMs: Long): Long =
        (positionMs.coerceAtLeast(0L) / BUCKET_MS) * BUCKET_MS

    private fun keyOf(path: String, positionMs: Long): Long =
        (path.hashCode().toLong() shl 32) xor bucketOf(positionMs)

    /** The frame for this position when it is already in memory. */
    fun cached(path: String, positionMs: Long): Bitmap? = cache.get(keyOf(path, positionMs))

    suspend fun frame(
        context: Context,
        path: String,
        positionMs: Long,
        headers: Map<String, String>? = null
    ): Bitmap? = withContext(Dispatchers.IO) {
        val bucket = bucketOf(positionMs)
        val key = keyOf(path, positionMs)
        cache.get(key)?.let { return@withContext it }

        mutex.withLock {
            cache.get(key)?.let { return@withLock it }
            try {
                val reader = retrieverFor(context, path, headers) ?: return@withLock null
                val frame = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                    reader.getScaledFrameAtTime(
                        bucket * 1000L,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                        TARGET_WIDTH,
                        TARGET_WIDTH * 9 / 16
                    )
                } else {
                    reader.getFrameAtTime(bucket * 1000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        ?.let { shrink(it) }
                }
                if (frame != null) cache.put(key, frame)
                frame
            } catch (_: Throwable) {
                null
            }
        }
    }

    private fun retrieverFor(
        context: Context,
        path: String,
        headers: Map<String, String>?
    ): MediaMetadataRetriever? {
        // The header set is part of the identity: the same URL can be refused
        // without them.
        val key = path + "#" + (headers?.entries?.sortedBy { it.key }?.joinToString(";") ?: "")
        retriever?.let { if (retrieverKey == key) return it }
        release()
        val fresh = MediaMetadataRetriever()
        try {
            when {
                isRemote(path) -> fresh.setDataSource(path, headers ?: emptyMap())
                path.startsWith("content://") -> fresh.setDataSource(context, Uri.parse(path))
                else -> fresh.setDataSource(path)
            }
        } catch (_: Throwable) {
            try {
                fresh.release()
            } catch (_: Throwable) {
            }
            return null
        }
        retriever = fresh
        retrieverKey = key
        return fresh
    }

    /** Drop the open reader; the cached frames stay for the next title. */
    fun release() {
        try {
            retriever?.release()
        } catch (_: Throwable) {
        }
        retriever = null
        retrieverKey = null
    }

    private fun shrink(bitmap: Bitmap): Bitmap {
        if (bitmap.width <= TARGET_WIDTH) return bitmap
        val height = (bitmap.height * (TARGET_WIDTH.toFloat() / bitmap.width)).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(bitmap, TARGET_WIDTH, height, true)
        if (scaled !== bitmap) bitmap.recycle()
        return scaled
    }
}

/**
 * The frame at [positionMs] for [path], debounced: while the finger keeps
 * moving, each new position cancels the previous read, so only where it settles
 * is decoded. An already cached frame shows immediately.
 *
 * Streaming URLs are read too, with a longer debounce, because each miss costs
 * a small network request.
 */
@Composable
fun rememberScrubFrame(
    path: String?,
    positionMs: Long,
    headers: Map<String, String>? = null
): ScrubFrameState {
    val context = LocalContext.current
    val state by produceState<ScrubFrameState>(ScrubFrameState.Idle, path, positionMs, headers) {
        if (path.isNullOrBlank() || positionMs < 0L) {
            value = ScrubFrameState.Idle
            return@produceState
        }
        ScrubFrameLoader.cached(path, positionMs)?.let {
            value = ScrubFrameState.Ready(it)
            return@produceState
        }
        // Keep the previous frame on screen instead of flashing a placeholder.
        if (value !is ScrubFrameState.Ready) value = ScrubFrameState.Loading
        delay(if (ScrubFrameLoader.isRemote(path)) 240L else 110L)
        val frame = ScrubFrameLoader.frame(context, path, positionMs, headers)
        value = if (frame != null) ScrubFrameState.Ready(frame) else ScrubFrameState.Unavailable
    }
    return state
}

/**
 * The preview frame taken from the player's own surface: the player is moved to
 * the position under the finger, then the picture it shows is copied. Works for
 * a stream, a plain file and a DASH download alike.
 */
@Composable
fun rememberPlayerScrubFrame(
    positionMs: Long,
    grab: suspend (Long) -> Bitmap?
): ScrubFrameState {
    var state by remember { mutableStateOf<ScrubFrameState>(ScrubFrameState.Idle) }
    LaunchedEffect(positionMs) {
        if (positionMs < 0L) {
            state = ScrubFrameState.Idle
            return@LaunchedEffect
        }
        state = ScrubFrameState.Loading
        delay(140)
        val bitmap = grab(positionMs)
        state = if (bitmap != null) ScrubFrameState.Ready(bitmap) else ScrubFrameState.Unavailable
    }
    return state
}

/**
 * The preview that floats above the scrubber: the frame when there is one, a
 * small placeholder while it loads, and the position's time either way.
 */
@Composable
fun ScrubPreviewCard(
    state: ScrubFrameState,
    timeText: String,
    modifier: Modifier = Modifier,
    width: Dp = 132.dp
) {
    val bitmap = (state as? ScrubFrameState.Ready)?.bitmap
    val hasFrame = bitmap != null
    val loading = state is ScrubFrameState.Loading
    Column(
        modifier = modifier
            .width(width)
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (hasFrame || loading) Color.Black.copy(alpha = 0.88f)
                else MaterialTheme.colorScheme.primary.copy(alpha = 0.9f)
            )
            .padding(if (hasFrame || loading) 4.dp else 0.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (hasFrame) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(6.dp))
            )
            Spacer(modifier = Modifier.height(3.dp))
        } else if (loading) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.White.copy(alpha = 0.10f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "…",
                    color = Color.White.copy(alpha = 0.7f),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(modifier = Modifier.height(3.dp))
        }
        Text(
            text = timeText,
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}
