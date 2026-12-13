package com.aistudio.cinemios.fxtyr.ui.screens

import com.aistudio.cinemios.fxtyr.utils.userMessageFor
import android.net.Uri
import android.os.Environment
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aistudio.cinemios.fxtyr.data.local.SubtitleDownloadEntity
import com.aistudio.cinemios.fxtyr.ui.components.navigation.rememberFloatingControlsState
import com.aistudio.cinemios.fxtyr.ui.components.DownloadedSubtitleBrowser
import com.aistudio.cinemios.fxtyr.ui.components.IosIcons
import com.aistudio.cinemios.fxtyr.ui.components.SubtitleDownloadViewType
import com.aistudio.cinemios.fxtyr.ui.viewmodel.MovieViewModel
import java.io.File
import java.io.FileInputStream

@Composable
fun SubtitleDownloadsScreen(
    viewModel: MovieViewModel,
    onBackClick: () -> Unit
) {
    val subtitleBatchGroups by viewModel.subtitleBatchGroups.collectAsState(initial = emptyList())
    val context = LocalContext.current
    val totalFiles = remember(subtitleBatchGroups) {
        subtitleBatchGroups.sumOf { it.items.size }
    }

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        // Edge to edge: the browser runs under the floating controls.
        val controlsState = rememberFloatingControlsState()
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = controlsState.height)
            ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                DownloadedSubtitleBrowser(
                    batchGroups = subtitleBatchGroups,
                    viewType = SubtitleDownloadViewType.DEFAULT,
                    onExportFile = { item ->
                        exportSubtitleToDownloads(context, item)
                    },
                    onDeleteFile = { item ->
                        viewModel.deleteSubtitleDownload(item.id)
                    }
                )
            }
            }

            com.aistudio.cinemios.fxtyr.ui.components.navigation.FloatingScreenControls(
                title = "الترجمات المحملة",
                subtitle = if (totalFiles > 0) "$totalFiles ملف ترجمة محفوظ" else null,
                onBack = onBackClick,
                modifier = Modifier.align(Alignment.TopStart),
                state = controlsState
            )
        }
    }
}

/**
 * Exports a subtitle file to the public Downloads/Watcher Subtitles/ folder.
 * Works on Android 10+ via MediaStore API.
 */
private fun exportSubtitleToDownloads(context: android.content.Context, item: SubtitleDownloadEntity) {
    try {
        val sourceFile = File(item.localFilePath)
        if (!sourceFile.exists()) {
            Toast.makeText(context, "ملف الترجمة غير موجود", Toast.LENGTH_SHORT).show()
            return
        }

        val contentValues = android.content.ContentValues().apply {
            put(android.provider.MediaStore.Downloads.DISPLAY_NAME, "${item.title}_${item.language}.srt")
            put(android.provider.MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
            put(android.provider.MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Watcher Subtitles")
            put(android.provider.MediaStore.Downloads.IS_PENDING, 1)
        }

        val resolver = context.contentResolver
        val uri = resolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, contentValues)
            ?: run {
                // Fallback: try using MediaStore.Files
                val fallbackValues = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.Files.FileColumns.DISPLAY_NAME, "${item.title}_${item.language}.srt")
                    put(android.provider.MediaStore.Files.FileColumns.MIME_TYPE, "application/octet-stream")
                    put(android.provider.MediaStore.Files.FileColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Watcher Subtitles")
                    put(android.provider.MediaStore.Files.FileColumns.IS_PENDING, 1)
                }
                resolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, fallbackValues)
            }

        if (uri != null) {
            resolver.openOutputStream(uri)?.use { outputStream ->
                FileInputStream(sourceFile).use { input ->
                    input.copyTo(outputStream)
                }
            }
            contentValues.clear()
            contentValues.put(android.provider.MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, contentValues, null, null)
            Toast.makeText(context, "تم التصدير إلى Downloads/Watcher Subtitles", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(context, "فشل إنشاء الملف في المجلد العام", Toast.LENGTH_SHORT).show()
        }
    } catch (e: Exception) {
        e.printStackTrace()
        Toast.makeText(context, userMessageFor(e, "تعذر تصدير الترجمة"), Toast.LENGTH_SHORT).show()
    }
}
