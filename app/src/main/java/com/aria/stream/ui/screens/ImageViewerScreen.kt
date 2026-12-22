package com.aria.stream.ui.screens

import com.aria.stream.ui.components.touchTargetAtLeast

import com.aria.stream.ui.components.floatingMaterial

import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.aria.stream.data.local.MovieDatabase
import com.aria.stream.data.local.SavedImageEntity
import com.aria.stream.data.remote.HttpClients
import com.aria.stream.ui.components.AriaIcons
import com.aria.stream.ui.theme.JetBrainsMonoFontFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.UUID

/**
 * Full-screen viewer for posters and backdrops.
 * Pinch to zoom, double-tap to toggle zoom, drag to pan.
 * The save action stores the image inside the app (Room row + app-private
 * storage) so it appears in the "saved images" page, never in the device gallery.
 *
 * A remote poster is heavy and the screen used to sit black until it arrived,
 * so it is fetched here with a real progress readout (percent and megabytes)
 * instead of being handed to the image loader blind.
 */
@Composable
fun ImageViewerScreen(
    imageUrl: String,
    title: String,
    kind: String,
    localPath: String = "",
    onBackClick: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var saving by remember { mutableStateOf(false) }

    var attempt by remember { mutableIntStateOf(0) }
    var bitmap by remember(imageUrl, localPath) { mutableStateOf<ImageBitmap?>(null) }
    var downloadedBytes by remember(imageUrl, localPath) { mutableStateOf<ByteArray?>(null) }
    var loadedBytes by remember(imageUrl, localPath) { mutableLongStateOf(0L) }
    var totalBytes by remember(imageUrl, localPath) { mutableLongStateOf(-1L) }
    var loadFailed by remember(imageUrl, localPath) { mutableStateOf(false) }

    LaunchedEffect(imageUrl, localPath, attempt) {
        if (localPath.isNotBlank() || imageUrl.isBlank()) return@LaunchedEffect
        loadFailed = false
        loadedBytes = 0L
        totalBytes = -1L
        val bytes = fetchWithProgress(imageUrl) { loaded, total ->
            loadedBytes = loaded
            totalBytes = total
        }
        if (bytes == null) {
            loadFailed = true
        } else {
            downloadedBytes = bytes
            bitmap = withContext(Dispatchers.Default) { decodeDownsampled(bytes) }
            if (bitmap == null) loadFailed = true
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        val zoomModifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.5f
                        }
                    }
                )
            }
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val next = (scale * zoom).coerceIn(1f, 6f)
                    scale = next
                    offset = if (next > 1f) offset + pan else Offset.Zero
                }
            }
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                translationX = offset.x
                translationY = offset.y
            }

        when {
            localPath.isNotBlank() -> AsyncImage(
                model = File(localPath),
                contentDescription = title,
                contentScale = ContentScale.Fit,
                modifier = zoomModifier
            )
            bitmap != null -> Image(
                bitmap = bitmap!!,
                contentDescription = title,
                contentScale = ContentScale.Fit,
                modifier = zoomModifier
            )
            loadFailed -> Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "تعذر تحميل الصورة",
                    color = Color.White,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
                TextButton(onClick = { attempt++ }) {
                    Text("حاول تاني", color = Color.White)
                }
            }
            else -> {
                val fraction = if (totalBytes > 0L) {
                    (loadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                } else {
                    null
                }
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 48.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    if (fraction != null) {
                        CircularProgressIndicator(
                            progress = { fraction },
                            modifier = Modifier.size(64.dp),
                            color = Color.White,
                            trackColor = Color.White.copy(alpha = 0.2f),
                            strokeWidth = 5.dp
                        )
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Text(
                                text = "${(fraction * 100).toInt()}%",
                                color = Color.White,
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        LinearProgressIndicator(
                            progress = { fraction },
                            modifier = Modifier.fillMaxWidth(),
                            color = Color.White,
                            trackColor = Color.White.copy(alpha = 0.2f)
                        )
                    } else {
                        CircularProgressIndicator(
                            modifier = Modifier.size(64.dp),
                            color = Color.White,
                            trackColor = Color.White.copy(alpha = 0.2f),
                            strokeWidth = 5.dp
                        )
                    }
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            text = if (totalBytes > 0L) {
                                "${formatMb(loadedBytes)} / ${formatMb(totalBytes)} MB"
                            } else if (loadedBytes > 0L) {
                                "${formatMb(loadedBytes)} MB"
                            } else {
                                ""
                            },
                            color = Color.White.copy(alpha = 0.75f),
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 13.sp
                        )
                    }
                    Text(
                        text = "جاري تحميل البوستر…",
                        color = Color.White.copy(alpha = 0.75f),
                        fontSize = 13.sp
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBackClick,
                modifier = Modifier
                    .size(40.dp)
                    .floatingMaterial(
                        shape = CircleShape,
                        color = Color.White.copy(alpha = 0.15f),
                        borderColor = Color.White.copy(alpha = 0.25f)
                    )
                    .touchTargetAtLeast(44.dp)
            ) {
                Icon(
                    imageVector = AriaIcons.Close,
                    contentDescription = "إغلاق",
                    tint = Color.White
                )
            }

            if (localPath.isBlank()) {
                IconButton(
                    onClick = {
                        if (!saving) {
                            saving = true
                            scope.launch {
                                val ok = saveImageToLibrary(
                                    context, imageUrl, title, kind, downloadedBytes
                                )
                                saving = false
                                Toast.makeText(
                                    context,
                                    if (ok) "تم الحفظ في الصور المحفوظة" else "فشل حفظ الصورة",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    },
                    modifier = Modifier
                        .size(40.dp)
                        .floatingMaterial(
                            shape = CircleShape,
                            color = Color.White.copy(alpha = 0.15f),
                            borderColor = Color.White.copy(alpha = 0.25f)
                        )
                        .touchTargetAtLeast(44.dp)
                ) {
                    if (saving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = Color.White,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            imageVector = AriaIcons.Download,
                            contentDescription = "حفظ الصورة",
                            tint = Color.White
                        )
                    }
                }
            }
        }
    }
}

private fun formatMb(bytes: Long): String =
    String.format(Locale.US, "%.1f", bytes / 1_048_576.0)

/** Streams the poster through the app's one HTTP client, reporting progress. */
private suspend fun fetchWithProgress(
    url: String,
    onProgress: (loaded: Long, total: Long) -> Unit
): ByteArray? = withContext(Dispatchers.IO) {
    try {
        val request = okhttp3.Request.Builder().url(url).get().build()
        HttpClients.base.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withContext null
            val body = response.body ?: return@withContext null
            val total = body.contentLength()
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(32 * 1024)
            var loaded = 0L
            var lastReportedPercent = -1
            body.byteStream().use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    out.write(buffer, 0, read)
                    loaded += read
                    val percent = if (total > 0L) (loaded * 100 / total).toInt() else -1
                    if (percent != lastReportedPercent) {
                        lastReportedPercent = percent
                        withContext(Dispatchers.Main) { onProgress(loaded, total) }
                    }
                }
            }
            withContext(Dispatchers.Main) { onProgress(loaded, total) }
            out.toByteArray()
        }
    } catch (caught: Exception) {
        if (caught is kotlinx.coroutines.CancellationException &&
            caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
        null
    }
}

/** Decodes at most ~2048px on the long side so a full-size poster stays light. */
private fun decodeDownsampled(bytes: ByteArray): ImageBitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 1024) {
        sample *= 2
    }
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)?.asImageBitmap()
}

private suspend fun saveImageToLibrary(
    context: android.content.Context,
    imageUrl: String,
    title: String,
    kind: String,
    alreadyDownloaded: ByteArray? = null
): Boolean = withContext(Dispatchers.IO) {
    try {
        val bytes = alreadyDownloaded ?: run {
            val request = okhttp3.Request.Builder().url(imageUrl).get().build()
            HttpClients.base.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@withContext false
                response.body?.bytes() ?: return@withContext false
            }
        }
        val dir = File(context.filesDir, "saved_images").apply { mkdirs() }
        val id = UUID.randomUUID().toString()
        val file = File(dir, "$id.jpg")
        file.writeBytes(bytes)
        MovieDatabase.getDatabase(context).movieDao.insertSavedImage(
            SavedImageEntity(
                id = id,
                title = title,
                kind = kind,
                sourceUrl = imageUrl,
                localFilePath = file.absolutePath
            )
        )
        true
    } catch (caught: Exception) {
        if (caught is kotlinx.coroutines.CancellationException &&
            caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
        false
    }
}
