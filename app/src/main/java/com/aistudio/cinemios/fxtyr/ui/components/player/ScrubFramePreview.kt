package com.aistudio.cinemios.fxtyr.ui.components.player

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.runtime.produceState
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

/**
 * Frames for the scrub preview.
 *
 * Frames are read only from files already on the device: opening a frame over
 * the network would spend the user's data on every drag. Reads happen off the
 * main thread, ask for the nearest keyframe at a small size (cheap even on a
 * weak phone), and are cached per five-second bucket so dragging back and forth
 * costs nothing after the first pass.
 */
object ScrubFrameLoader {

    private const val BUCKET_MS = 5_000L
    private const val CACHE_FRAMES = 24
    private const val TARGET_WIDTH = 320

    private val cache = object : LruCache<Long, Bitmap>(CACHE_FRAMES) {}

    private val mutex = Mutex()
    private var retrieverPath: String? = null
    private var retriever: MediaMetadataRetriever? = null

    /** True when the path points at something readable on this device. */
    fun isLocal(path: String?): Boolean = path != null && path.isNotBlank() &&
        (path.startsWith("content://") || File(path).exists())

    suspend fun frame(context: Context, path: String, positionMs: Long): Bitmap? =
        withContext(Dispatchers.IO) {
            val bucket = (positionMs.coerceAtLeast(0L) / BUCKET_MS) * BUCKET_MS
            val key = (path.hashCode().toLong() shl 32) xor bucket
            cache.get(key)?.let { return@withContext it }

            mutex.withLock {
                cache.get(key)?.let { return@withLock it }
                try {
                    val reader = retrieverFor(context, path) ?: return@withLock null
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

    private fun retrieverFor(context: Context, path: String): MediaMetadataRetriever? {
        retriever?.let { if (retrieverPath == path) return it }
        release()
        val fresh = MediaMetadataRetriever()
        try {
            if (path.startsWith("content://")) {
                fresh.setDataSource(context, Uri.parse(path))
            } else {
                fresh.setDataSource(path)
            }
        } catch (_: Throwable) {
            try {
                fresh.release()
            } catch (_: Throwable) {
            }
            return null
        }
        retriever = fresh
        retrieverPath = path
        return fresh
    }

    /** Drop the open reader; the cached frames stay for the next title. */
    fun release() {
        try {
            retriever?.release()
        } catch (_: Throwable) {
        }
        retriever = null
        retrieverPath = null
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
 * The frame at [positionMs] for [path], or null when nothing local is available.
 *
 * The read is debounced: while the finger keeps moving, each new position
 * cancels the previous read, so only the place the finger settles on is
 * decoded. The last frame stays on screen until the new one is ready.
 */
@Composable
fun rememberScrubFrame(path: String?, positionMs: Long): Bitmap? {
    val context = LocalContext.current
    val local = ScrubFrameLoader.isLocal(path)
    val frame by produceState<Bitmap?>(null, path, positionMs, local) {
        if (!local || path == null || positionMs < 0L) {
            value = null
            return@produceState
        }
        delay(120)
        value = ScrubFrameLoader.frame(context, path, positionMs)
    }
    return frame
}

/**
 * The preview that floats above the scrubber: the frame when there is one, and
 * the position's time either way. With no frame it falls back to the plain time
 * chip the player already used.
 */
@Composable
fun ScrubPreviewCard(
    frame: Bitmap?,
    timeText: String,
    modifier: Modifier = Modifier,
    width: Dp = 132.dp
) {
    val hasFrame = frame != null
    Column(
        modifier = modifier
            .width(width)
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (hasFrame) Color.Black.copy(alpha = 0.88f)
                else MaterialTheme.colorScheme.primary.copy(alpha = 0.9f)
            )
            .padding(if (hasFrame) 4.dp else 0.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (hasFrame) {
            Image(
                bitmap = frame.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(6.dp))
            )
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
