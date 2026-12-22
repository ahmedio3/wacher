package com.aria.stream.ui.components.downloads

import com.aria.stream.ui.components.rememberAriaHaptics

import com.aria.stream.ui.components.AriaHaptic

import com.aria.stream.utils.PrefsKeys

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.aria.stream.data.local.DownloadEntity
import com.aria.stream.ui.components.AriaIcons
import com.aria.stream.ui.theme.PaletteMutedRed
import com.aria.stream.ui.viewmodel.MovieViewModel
import com.aria.stream.ui.viewmodel.SubtitleSources
import com.aria.stream.utils.userMessageFor
import kotlinx.coroutines.launch
import java.io.File

/**
 * The long-press menu for a downloaded row, shared by the movies tab and the
 * episode list so the two cannot drift apart. Deleting always asks first.
 * [extraItems] carries the entries only one tab needs (multi-select on episodes).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadRowMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    item: DownloadEntity,
    viewModel: MovieViewModel,
    context: Context,
    isCompleted: Boolean,
    isPaused: Boolean,
    isDownloadingSubtitle: Boolean,
    partialFilePath: String,
    onPlayClick: (String?) -> Unit,
    onSubtitleStateChange: (Boolean) -> Unit,
    onSubtitleFetched: () -> Unit = {},
    extraItems: (@Composable () -> Unit)? = null
) {
    var showDeleteConfirm by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
        shadowElevation = 8.dp,
        tonalElevation = 0.dp
    ) {
        if (!isCompleted) {
            DropdownMenuItem(
                text = { Text("مشاهدة ما تم تنزيله") },
                onClick = {
                    onDismiss()
                    if (File(partialFilePath).exists()) {
                        onPlayClick(partialFilePath)
                    } else {
                        android.widget.Toast.makeText(
                            context,
                            "الملف غير جاهز بعد",
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                    }
                },
                leadingIcon = { Icon(AriaIcons.Play, contentDescription = null, modifier = Modifier.size(18.dp)) }
            )
            DropdownMenuItem(
                text = { Text(if (isPaused) "استئناف التنزيل" else "إيقاف التنزيل") },
                onClick = {
                    onDismiss()
                    if (isPaused) viewModel.resumeDownload(item.id) else viewModel.pauseDownload(item.id, "row_menu")
                },
                leadingIcon = {
                    Icon(
                        if (isPaused) AriaIcons.Download else Icons.Default.Pause,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
            )
        }
        if (isCompleted) {
            DropdownMenuItem(
                text = { Text("حفظ الفيديو في المعرض") },
                onClick = {
                    onDismiss()
                    try {
                        if (item.localFilePath.endsWith(".mpd")) {
                            android.widget.Toast.makeText(
                                context,
                                "هذا المحتوى بتنسيق DASH مخصص للمشاهدة بدون إنترنت داخل التطبيق",
                                android.widget.Toast.LENGTH_LONG
                            ).show()
                        } else {
                            val destDir = android.os.Environment.getExternalStoragePublicDirectory(
                                android.os.Environment.DIRECTORY_MOVIES
                            )
                            if (!destDir.exists()) destDir.mkdirs()
                            val safeTitle = item.title.replace("/", "_").replace("\\", "_")
                            val destFile = File(destDir, "$safeTitle.mp4")
                            File(item.localFilePath).copyTo(destFile, overwrite = true)
                            android.widget.Toast.makeText(
                                context,
                                "تم حفظ الفيديو للمعرض (${destFile.absolutePath})",
                                android.widget.Toast.LENGTH_LONG
                            ).show()
                        }
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException &&
                            e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                        android.widget.Toast.makeText(
                            context,
                            userMessageFor(e, "تعذر حفظ الملف"),
                            android.widget.Toast.LENGTH_LONG
                        ).show()
                    }
                },
                leadingIcon = { Icon(AriaIcons.Share, contentDescription = null, modifier = Modifier.size(18.dp)) }
            )
        }
        DropdownMenuItem(
            text = { Text("تنزيل الترجمة") },
            onClick = {
                onDismiss()
                onSubtitleStateChange(true)
                onSubtitleFetched()
                com.aria.stream.utils.AriaPrefs.get(context)
                    .edit().putBoolean(PrefsKeys.HAS_FETCHED_SUBTITLE_ONCE, true).apply()
                scope.launch {
                    val tmdbId = if (item.mediaType == "tv") item.mediaId.substringBefore("-s") else item.mediaId
                    val file = SubtitleSources.fetchAndSaveMovieBoxSubtitle(
                        context,
                        tmdbId,
                        item.mediaType == "tv",
                        item.season,
                        item.episode,
                        item.title,
                        item.id
                    )
                    onSubtitleStateChange(false)
                    android.widget.Toast.makeText(
                        context,
                        if (file != null) "✓ تم تنزيل الترجمة العربية" else "لم يتم العثور على ترجمة عربية",
                        android.widget.Toast.LENGTH_SHORT
                    ).show()
                }
            },
            leadingIcon = {
                if (isDownloadingSubtitle) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Icon(AriaIcons.ClosedCaptions, contentDescription = null, modifier = Modifier.size(18.dp))
                }
            }
        )
        DropdownMenuItem(
            text = { Text("حذف الملف", color = PaletteMutedRed) },
            onClick = {
                onDismiss()
                showDeleteConfirm = true
            },
            leadingIcon = {
                Icon(
                    AriaIcons.Trash,
                    contentDescription = null,
                    tint = PaletteMutedRed,
                    modifier = Modifier.size(18.dp)
                )
            }
        )
        extraItems?.invoke()
    }

    // A file can take an hour on a slow line, so a stray tap must not lose it.
    val haptics = rememberAriaHaptics()
    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("حذف الملف؟") },
            text = { Text("سيتم حذف «${item.title}» من التخزين نهائياً.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        haptics(AriaHaptic.Delete)
                        showDeleteConfirm = false
                        viewModel.deleteDownload(item.id)
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) { Text("حذف") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("إلغاء") }
            }
        )
    }
}
