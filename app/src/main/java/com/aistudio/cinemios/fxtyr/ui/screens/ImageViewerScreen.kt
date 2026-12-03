package com.aistudio.cinemios.fxtyr.ui.screens

import android.widget.Toast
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.aistudio.cinemios.fxtyr.data.local.MovieDatabase
import com.aistudio.cinemios.fxtyr.data.local.SavedImageEntity
import com.aistudio.cinemios.fxtyr.ui.components.IosIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * Full-screen viewer for posters and backdrops.
 * Pinch to zoom, double-tap to toggle zoom, drag to pan.
 * The save action stores the image inside the app (Room row + app-private
 * storage) so it appears in the "saved images" page, never in the device gallery.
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

    val imageModel = remember(imageUrl, localPath) {
        if (localPath.isNotBlank()) File(localPath) else imageUrl
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        AsyncImage(
            model = imageModel,
            contentDescription = title,
            contentScale = ContentScale.Fit,
            modifier = Modifier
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
        )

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
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.15f))
            ) {
                Icon(
                    imageVector = IosIcons.Close,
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
                                val ok = saveImageToLibrary(context, imageUrl, title, kind)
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
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.15f))
                ) {
                    if (saving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = Color.White,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            imageVector = IosIcons.Download,
                            contentDescription = "حفظ الصورة",
                            tint = Color.White
                        )
                    }
                }
            }
        }
    }
}

private suspend fun saveImageToLibrary(
    context: android.content.Context,
    imageUrl: String,
    title: String,
    kind: String
): Boolean = withContext(Dispatchers.IO) {
    try {
        val client = okhttp3.OkHttpClient()
        val request = okhttp3.Request.Builder().url(imageUrl).get().build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return@withContext false
            val bytes = response.body?.bytes() ?: return@withContext false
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
        }
    } catch (_: Exception) {
        false
    }
}
