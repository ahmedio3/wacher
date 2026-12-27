package com.aria.stream.ui.components.downloads


import androidx.lifecycle.compose.collectAsStateWithLifecycle

import com.aria.stream.ui.components.AriaIconButton
import com.aria.stream.ui.components.EpisodeRowBase
import com.aria.stream.ui.components.SharedAsyncImage
import com.aria.stream.utils.formatBytes

import com.aria.stream.utils.userMessageFor
import com.aria.stream.ui.components.AriaIcons
import java.io.File
import kotlinx.coroutines.launch
import com.aria.stream.ui.viewmodel.SubtitleHelper
import com.aria.stream.ui.viewmodel.SubtitleSources

import android.content.Context
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aria.stream.data.local.DownloadEntity
import com.aria.stream.ui.theme.JetBrainsMonoFontFamily
import com.aria.stream.ui.theme.PaletteMutedRed
import com.aria.stream.ui.viewmodel.MovieViewModel
import com.aria.stream.utils.isLatinText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun DownloadItemRow(
    item: DownloadEntity,
    viewModel: MovieViewModel,
    onPlayClick: (String?) -> Unit,
    subtitleIndex: SubtitleIndex? = null
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val isCompleted = item.status == "completed"
    // "error" is a failed download: treat it like a paused one so the row can
    // resume it instead of offering a pause that does nothing.
    val isPaused = item.status == "paused" || item.status == "error"
    val posterUrl = if (item.posterPath.startsWith("http")) item.posterPath else "https://image.tmdb.org/t/p/w185${item.posterPath}"
    val episodeStillUrl = if (item.stillPath.isNotEmpty()) "https://image.tmdb.org/t/p/w300${item.stillPath}" else null
    var showContextMenu by remember { mutableStateOf(false) }


    // File size is read off the main thread (File.length() is still I/O) and shown once available
    var fileSizeText by remember(item.id) { mutableStateOf("...") }
    // The DASH index check rides with the size read, on the same IO pass: exists()
    // is a disk hit too, and it used to run inside composition for every row.
    // The plain .mp4 path needs no disk hit, so the row has a usable path from
    // the first frame; the IO pass above replaces it when a DASH index exists.
    var partialFilePath by remember(item.id) {
        mutableStateOf(File(context.filesDir, "downloads/${item.id}.mp4").absolutePath)
    }
    LaunchedEffect(item.id) {
        withContext(Dispatchers.IO) {
            val dashIndex = File(context.filesDir, "downloads/${item.id}/index.mpd")
            partialFilePath = if (dashIndex.exists()) dashIndex.absolutePath
            else File(context.filesDir, "downloads/${item.id}.mp4").absolutePath
            fileSizeText = runCatching {
                val f = File(item.localFilePath)
                if (f.name == "index.mpd") {
                    val total = f.parentFile?.walkTopDown()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L
                    formatBytes(total)
                } else {
                    formatBytes(f.length())
                }
            }.getOrDefault("...")
        }
    }

    var isDownloadingSubtitle by remember { mutableStateOf(false) }
    // The list owner passes one index for every row; a lone row still works alone.
    val hasSubtitle = if (subtitleIndex != null) {
        remember(item, subtitleIndex) { subtitleIndex.hasSubtitle(item) }
    } else {
        val subtitleDownloads by viewModel.subtitleDownloads.collectAsStateWithLifecycle(initialValue = emptyList())
        val fallbackIndex = remember(subtitleDownloads) { subtitleIndexOf(subtitleDownloads) }
        remember(item, fallbackIndex) { fallbackIndex.hasSubtitle(item) }
    }

    Box(
        modifier = Modifier.fillMaxWidth()
    ) {
    EpisodeRowBase(
        onClick = {
            if (isCompleted) {
                onPlayClick(item.localFilePath)
            } else if (isPaused) {
                viewModel.resumeDownload(item.id)
            } else {
                viewModel.pauseDownload(item.id, "row_tap")
            }
        },
        onLongClick = { showContextMenu = true },
        modifier = Modifier.padding(8.dp)
    ) {
        // Mini Poster (use episode still if available for landscape 16:9)
        val thumbUrl = if (item.mediaType == "tv" && episodeStillUrl != null) episodeStillUrl else posterUrl
        Box(
            modifier = Modifier
                .size(if (item.mediaType == "tv" && episodeStillUrl != null) androidx.compose.ui.unit.DpSize(60.dp, 34.dp) else androidx.compose.ui.unit.DpSize(60.dp, 86.dp))
                .clip(RoundedCornerShape(6.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            SharedAsyncImage(
                raw = thumbUrl,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        }

        // Details Block
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (item.mediaType == "tv" && item.episode > 0) {
                // For TV episodes: show episode number, not series name (already in header)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "الحلقة ${item.episode}",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold, fontSize = 14.sp),
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1
                    )
                    if (item.season > 0) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.12f))
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = "الموسم ${item.season}",
                                color = MaterialTheme.colorScheme.secondary,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
                            .padding(horizontal = 4.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = item.quality,
                            color = MaterialTheme.colorScheme.primary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                    sourceTagLabel(item.source)?.let { SourceTag(it) }
                }
            } else {
                // For movies: show the movie title
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold, fontSize = 13.sp, fontFamily = if (isLatinText(item.title)) JetBrainsMonoFontFamily else null),
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "الفيلم السينمائي",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                        fontSize = 11.sp
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f))
                            .padding(horizontal = 4.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = item.quality,
                            color = MaterialTheme.colorScheme.primary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                    sourceTagLabel(item.source)?.let { SourceTag(it) }
                }
            }

            if (!isCompleted) {
                val formattedDownloaded = formatBytes(item.downloadedBytes)
                val formattedTotal = formatBytes(item.totalBytes)
                
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    // The total is locked for the whole download (1.4.4);
                    // while it is still unknown the row says so instead of
                    // showing a changing guess.
                    val progressText = when {
                        item.totalBytes <= 0L -> "$formattedDownloaded • جارٍ حساب الحجم"
                        item.totalBytes == item.downloadedBytes -> formattedDownloaded
                        else -> "$formattedDownloaded / $formattedTotal"
                    }
                    Text(
                        text = progressText,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = item.downloadSpeed,
                        // This field also carries the error message
                        // («مساحة غير كافية»); it must not read as progress.
                        color = if (item.status == "error") {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    LinearProgressIndicator(
                        progress = { item.progress / 100f },
                        modifier = Modifier
                            .weight(1f)
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    )
                    Text(
                        text = "${item.progress}%",
                        color = MaterialTheme.colorScheme.primary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            } else {
                // Last watched position, from the one playback-position
                // store the player and the shelf write.
                val positions by com.aria.stream.data.local.PlaybackPositionStore.positions
                    .collectAsStateWithLifecycle()
                val lastPos = positions[item.id]?.positionMs
                    ?: com.aria.stream.data.local.PlaybackPositionStore.position(item.id)
                val hasProgress = lastPos > 0
                
                // Duration off the main thread: opening a retriever in
                // composition blocked every recomposition of this row.
                var durationSecs by remember(item.id) { mutableLongStateOf(0L) }
                LaunchedEffect(item.id, item.localFilePath) {
                    durationSecs = withContext(Dispatchers.IO) {
                        val file = File(item.localFilePath)
                        if (!file.exists()) {
                            0L
                        } else {
                            val retriever = android.media.MediaMetadataRetriever()
                            try {
                                retriever.setDataSource(file.absolutePath)
                                retriever.extractMetadata(
                                    android.media.MediaMetadataRetriever.METADATA_KEY_DURATION
                                )?.toLongOrNull()?.let { it / 1000 } ?: 0L
                            } catch (caught: Exception) {
                                if (caught is kotlinx.coroutines.CancellationException &&
                                    caught !is kotlinx.coroutines.TimeoutCancellationException
                                ) throw caught
                                0L
                            } finally {
                                retriever.release()
                            }
                        }
                    }
                }
                
                if (hasProgress && durationSecs > 0) {
                    val posSecs = lastPos / 1000
                    val progress = (posSecs.toFloat() / durationSecs.toFloat()).coerceIn(0f, 1f)
                    val posMins = posSecs / 60
                    val posSecsRem = posSecs % 60
                    val durMins = durationSecs / 60
                    
                    Spacer(modifier = Modifier.height(4.dp))
                    // Gradient watch-progress bar (Cyan → Green)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(progress)
                                .fillMaxHeight()
                                .background(
                                    Brush.horizontalGradient(
                                        colors = listOf(Color.Cyan, Color.Green)
                                    )
                                )
                        )
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "$posMins:${String.format("%02d", posSecsRem)} / $durMins دقيقة",
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.7f),
                        fontWeight = FontWeight.Medium
                    )
                } else if (hasProgress) {
                    val posSecs = lastPos / 1000
                    val posMins = posSecs / 60
                    val posSecsRem = posSecs % 60
                    Text(
                        text = "آخر مشاهدة: $posMins:${String.format("%02d", posSecsRem)}",
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                        fontWeight = FontWeight.Medium
                    )
                }
                
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "جاهز للمشاهدة بدون اتصال ($fileSizeText)",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                    if (isDownloadingSubtitle) {
                        Spacer(modifier = Modifier.width(8.dp))
                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "يتم جلب الترجمة..",
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.tertiary,
                            fontWeight = FontWeight.Bold
                        )
                    } else if (hasSubtitle) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Icon(
                            imageVector = AriaIcons.ClosedCaptions,
                            contentDescription = "ترجمة",
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
        }

        // Same visible pause/resume the episode rows have; the row tap
        // alone was undiscoverable and unlabelled for TalkBack.
        if (!isCompleted) {
            AriaIconButton(
                onClick = {
                    if (isPaused) viewModel.resumeDownload(item.id)
                    else viewModel.pauseDownload(item.id, "row_button")
                },
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = if (isPaused) AriaIcons.Play else Icons.Default.Pause,
                    contentDescription = if (isPaused) "استئناف" else "إيقاف مؤقت",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp)
                )
            }
        }

        }

        DownloadRowMenu(
            expanded = showContextMenu,
            onDismiss = { showContextMenu = false },
            item = item,
            viewModel = viewModel,
            context = context,
            isCompleted = isCompleted,
            isPaused = isPaused,
            isDownloadingSubtitle = isDownloadingSubtitle,
            partialFilePath = partialFilePath,
            onPlayClick = onPlayClick,
            onSubtitleStateChange = { isDownloadingSubtitle = it }
        )
    }
}

/** Tag label for a download's source; MovieBox downloads carry none.
 *  The "animeify" branch only labels downloads made before that source
 *  was removed, so an old row still says where its file came from. */
internal fun sourceTagLabel(source: String): String? = when {
    source == "animeify" -> "AFY"
    else -> com.aria.stream.extensions.ExtensionHost.downloadLabelFor(source)
}

/** Small source tag beside the quality (legacy AFY rows, or the extension's name). */
@Composable
internal fun SourceTag(label: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.14f))
            .padding(horizontal = 4.dp, vertical = 2.dp)
    ) {
        Text(
            text = label,
            color = MaterialTheme.colorScheme.tertiary,
            fontSize = 10.sp,
            fontWeight = FontWeight.ExtraBold,
            fontFamily = JetBrainsMonoFontFamily
        )
    }
}
