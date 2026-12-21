package com.aria.stream.ui.components.downloads

import com.aria.stream.ui.components.SharedAsyncImage

import com.aria.stream.utils.userMessageFor
import com.aria.stream.ui.theme.AppIcons
import com.aria.stream.ui.components.IosIcons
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
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aria.stream.data.local.DownloadEntity
import com.aria.stream.ui.theme.JetBrainsMonoFontFamily
import com.aria.stream.ui.theme.PaletteMutedRed
import com.aria.stream.ui.viewmodel.MovieViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import java.io.File
import com.aria.stream.ui.components.CircularSelectionIndicator
import com.aria.stream.ui.viewmodel.SubtitleHelper
import com.aria.stream.ui.viewmodel.SubtitleSources
import com.aria.stream.ui.components.episode.FillerChip

// Compact row for bottom sheet episode list (no card background, larger thumb, gradient progress bar)
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun CompactEpisodeRow(
    item: DownloadEntity,
    viewModel: MovieViewModel,
    onPlayClick: (String?) -> Unit,
    isSelected: Boolean = false,
    isSelectionMode: Boolean = false,
    dimAlpha: Float = 1f,
    isContextMenuTarget: Boolean = false,
    menuOpen: Boolean = false,
    lastTargetId: String? = null,
    onLongClick: () -> Unit = {},
    onCheckedChange: (Boolean) -> Unit = {},
    onDismissContextMenu: () -> Unit = {},
    onEnterMultiSelect: () -> Unit = {},
    onSubtitleFetched: () -> Unit = {},
    durationCache: MutableMap<String, Long> = mutableMapOf(),
    sizeCache: MutableMap<String, String> = mutableMapOf(),
    subtitleIndex: SubtitleIndex? = null,
    /** "filler", "mixed" or null. Null draws nothing. */
    fillerKind: String? = null,
    /** The episode this series was last left on. */
    isLastWatched: Boolean = false
) {
    val context = LocalContext.current
    val isCompleted = item.status == "completed"
    val isPaused = item.status == "paused" || item.status == "error"
    val isDownloading = !isCompleted && !isPaused && item.status != "queued"

    // Duration + size are loaded OFF the main thread (MediaMetadataRetriever / file stat are blocking I/O)
    // and cached per-session so switching seasons back and forth doesn't re-read the file from disk.
    var durationSecs by remember(item.id) { mutableStateOf(durationCache[item.id] ?: -1L) }
    var fileSizeText by remember(item.id) { mutableStateOf(sizeCache[item.id] ?: "...") }
    LaunchedEffect(item.id, isCompleted) {
        if (isCompleted && (durationSecs < 0 || fileSizeText == "...")) {
            val (secs, sizeStr) = withContext(Dispatchers.IO) {
                val file = File(item.localFilePath)
                val len = if (file.exists()) {
                    if (file.name == "index.mpd") {
                        file.parentFile?.walkTopDown()?.filter { it.isFile }?.sumOf { it.length() } ?: 0L
                    } else {
                        file.length()
                    }
                } else 0L
                val dur = try {
                    val retriever = android.media.MediaMetadataRetriever()
                    retriever.setDataSource(file.absolutePath)
                    val durStr = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)
                    retriever.release()
                    durStr?.toLongOrNull()?.let { it / 1000 } ?: 0L
                } catch (_: Exception) { 0L }
                dur to formatBytes(len)
            }
            if (durationSecs < 0) { durationCache[item.id] = secs; durationSecs = secs }
            if (fileSizeText == "...") { sizeCache[item.id] = sizeStr; fileSizeText = sizeStr }
        }
    }
    var isDownloadingSubtitle by remember { mutableStateOf(false) }
    // The list owner passes one index for every row; a lone row still works alone.
    val hasSubtitle = if (subtitleIndex != null) {
        remember(item, subtitleIndex) { subtitleIndex.hasSubtitle(item) }
    } else {
        val subtitleDownloads by viewModel.subtitleDownloads.collectAsState(initial = emptyList())
        val fallbackIndex = remember(subtitleDownloads) { subtitleIndexOf(subtitleDownloads) }
        remember(item, fallbackIndex) { fallbackIndex.hasSubtitle(item) }
    }

    // The pulse runs only while this row is actually downloading. Every row used
    // to hold an infinite transition of its own, animating forever in the list.
    val pulseAlpha = if (isDownloading) {
        val infiniteTransition = rememberInfiniteTransition(label = "downloadPulse")
        val animated by infiniteTransition.animateFloat(
            initialValue = 0.3f,
            targetValue = 0.7f,
            animationSpec = infiniteRepeatable(
                animation = tween(800, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "pulseAlpha"
        )
        animated
    } else {
        1f
    }
    // Use stillPath for episode thumbnail, fall back to posterPath
    val thumbUrl = if (item.stillPath.isNotEmpty()) {
        if (item.stillPath.startsWith("http")) item.stillPath else "https://image.tmdb.org/t/p/w300${item.stillPath}"
    } else {
        if (item.posterPath.startsWith("http")) item.posterPath else "https://image.tmdb.org/t/p/w300${item.posterPath}"
    }

    // Custom press effect (replaces default ripple) — subtle scale + alpha on touch-down
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val pressAlpha by animateFloatAsState(if (pressed) 0.92f else 1f, animationSpec = tween(150))
    val pressScale by animateFloatAsState(if (isContextMenuTarget) 1f else if (pressed) 0.98f else 1f, animationSpec = tween(150))

    // Watch progress (durationSecs / fileSizeText are loaded async + cached above)
    val prefs = context.getSharedPreferences("player_prefs", android.content.Context.MODE_PRIVATE)
    val lastPos = prefs.getLong("pos_${item.id}", 0L)
    // A DASH download is an .mpd plus chunks, so the file itself carries no length
    // the retriever can read. The player now records the duration it knows, and
    // that is what brings the bar back.
    val savedDurationSecs = prefs.getLong("dur_${item.id}", 0L) / 1000L
    val playableDuration = if (durationSecs > 0) durationSecs else savedDurationSecs
    val progress = if (isCompleted && playableDuration > 0 && lastPos > 0) {
        (lastPos.toFloat() / 1000f / playableDuration.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .scale(pressScale)
            .alpha(
                pressAlpha * (
                    if (isContextMenuTarget) 1f
                    else if (!menuOpen && lastTargetId == item.id) 1f
                    else dimAlpha
                )
            )
    ) {
        // Main content
        Column(
            modifier = Modifier
                .fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .combinedClickable(
                        interactionSource = interactionSource,
                        indication = null,
                        onClick = {
                            if (isSelectionMode) {
                                onCheckedChange(!isSelected)
                            } else {
                                if (isCompleted) onPlayClick(item.localFilePath)
                                else if (isPaused) viewModel.resumeDownload(item.id)
                                // A tap on a running row used to pause it. A finger
                                // landing on the row a moment after the download
                                // started therefore looked exactly like the download
                                // failing at once. Only the button at the end of the
                                // row pauses now.
                            }
                        },
                        onLongClick = {
                            if (isSelectionMode) {
                                onCheckedChange(!isSelected)
                            } else {
                                onLongClick()
                            }
                        }
                    )
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Circular selection indicator (replaces Checkbox) — animates in/out with selection mode
                AnimatedVisibility(
                    visible = isSelectionMode,
                    enter = scaleIn(spring()) + fadeIn(),
                    exit = scaleOut() + fadeOut()
                ) {
                    CircularSelectionIndicator(
                        isSelected = isSelected,
                        onClick = { onCheckedChange(!isSelected) }
                    )
                }

                // Thumbnail with gradient progress bar at bottom
                Box(
                    modifier = Modifier
                        .size(width = 80.dp, height = 50.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .then(if (!isCompleted) Modifier.alpha(0.55f) else Modifier)
                ) {
                    SharedAsyncImage(
                        raw = thumbUrl,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                    // Pulse overlay during active download
                    if (isDownloading) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .alpha(pulseAlpha)
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.3f))
                        )
                    }
                    // Where to continue: the episode he last watched carries a
                    // play badge on its own poster, so the row he should tap
                    // reads at a glance without hunting for a tag.
                    if (isLastWatched) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.30f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(24.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.94f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = IosIcons.Play,
                                    contentDescription = "كمّل من هنا",
                                    tint = Color(0xFF2C241E),
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                        }
                    }
                    // Gradient progress bar at bottom of thumbnail
                    if (isCompleted && progress > 0f) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(5.dp)
                        ) {
                            // Track background
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(Color.Black.copy(alpha = 0.5f))
                            )
                            // Active progress with gradient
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
                    }
                }

                // Details
                Column(
                    modifier = Modifier.weight(1f)
                        .then(if (!isCompleted) Modifier.alpha(0.55f) else Modifier),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    // Episode number + quality
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "الحلقة ${item.episode}",
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            ),
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1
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
                                fontWeight = FontWeight.ExtraBold,
                                fontFamily = JetBrainsMonoFontFamily
                            )
                        }
                        if (item.source == "animeify") {
                            // AFY tag next to quality; MovieBox rows carry none.
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(MaterialTheme.colorScheme.tertiary.copy(alpha = 0.14f))
                                    .padding(horizontal = 4.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "AFY",
                                    color = MaterialTheme.colorScheme.tertiary,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontFamily = JetBrainsMonoFontFamily
                                )
                            }
                        }
                        if (fillerKind == "filler" || fillerKind == "mixed") {
                            FillerChip(partial = fillerKind == "mixed")
                        }
                        if (isDownloadingSubtitle) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.tertiary)
                        } else if (hasSubtitle) {
                            Icon(
                                imageVector = Icons.Default.ClosedCaption,
                                contentDescription = "ترجمة",
                                tint = MaterialTheme.colorScheme.tertiary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }

                    if (isCompleted) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (durationSecs > 0 && lastPos > 0) {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    val posSecs = lastPos / 1000
                                    val durMins = durationSecs / 60
                                    val durSecs = durationSecs % 60
                                    // Watched time (green) / total time (faded)
                                    Text(
                                        text = buildAnnotatedString {
                                            withStyle(SpanStyle(color = Color(0xFF4CAF50), fontWeight = FontWeight.Bold, fontFamily = JetBrainsMonoFontFamily)) {
                                                append("${posSecs / 60}:${String.format("%02d", posSecs % 60)}")
                                            }
                                            withStyle(SpanStyle(color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f), fontWeight = FontWeight.Medium, fontFamily = JetBrainsMonoFontFamily)) {
                                                append("/$durMins:${String.format("%02d", durSecs)}")
                                            }
                                        },
                                        fontSize = 10.sp
                                    )
                                    Text(
                                        text = "—",
                                        fontSize = 10.sp,
                                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                                    )
                                }
                            }
                            if (fileSizeText != "...") {
                                Text(
                                    text = fileSizeText,
                                    fontSize = 10.sp,
                                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                                    fontWeight = FontWeight.Medium,
                                    fontFamily = JetBrainsMonoFontFamily
                                )
                            }
                        }
                    } else {
                        // Download progress — NO transparency
                        val formattedDownloaded = formatBytes(item.downloadedBytes)
                        val formattedTotal = formatBytes(item.totalBytes)
                        Text(
                            text = if (item.totalBytes == item.downloadedBytes) formattedDownloaded else "$formattedDownloaded / $formattedTotal",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                            fontFamily = JetBrainsMonoFontFamily
                        )
                        // How far into the episode he got, in the same shape the
                        // continue-watching card uses.
                        if (progress > 0f) {
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = "${clockText(lastPos)} / ${clockText(playableDuration * 1000L)}",
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                                fontFamily = JetBrainsMonoFontFamily
                            )
                        }
                        LinearProgressIndicator(
                            progress = { item.progress / 100f },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp)),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant,
                        )
                    }
                }

                // Play/Pause button — hidden when completed (whole card is clickable)
                if (!isCompleted) {
                    IconButton(
                        onClick = {
                            if (isPaused) viewModel.resumeDownload(item.id)
                            else viewModel.pauseDownload(item.id, "row_button")
                        },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = if (isPaused) IosIcons.Play else Icons.Default.Pause,
                            contentDescription = if (isPaused) "استئناف" else "إيقاف مؤقت",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }

                // The last child of the row is the far-left edge in Arabic, which
                // is where he wants the tag: a solid pill, fully rounded, instead
                // of the old faint chip sitting next to the episode number.
                if (isLastWatched) {
                    Text(
                        text = "آخر مشاهدة",
                        modifier = Modifier
                            .clip(RoundedCornerShape(percent = 50))
                            .background(MaterialTheme.colorScheme.primary)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimary,
                        maxLines = 1
                    )
                }

            }
            HorizontalDivider(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
                thickness = 0.5.dp
            )
        }

        DownloadRowMenu(
            expanded = isContextMenuTarget,
            onDismiss = onDismissContextMenu,
            item = item,
            viewModel = viewModel,
            context = context,
            isCompleted = isCompleted,
            isPaused = isPaused,
            isDownloadingSubtitle = isDownloadingSubtitle,
            partialFilePath = File(context.filesDir, "downloads/${item.id}.mp4").absolutePath,
            onPlayClick = onPlayClick,
            onSubtitleStateChange = { isDownloadingSubtitle = it },
            onSubtitleFetched = onSubtitleFetched,
            extraItems = {
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text("تحديد متعدد", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary) },
                    onClick = { onEnterMultiSelect() },
                    leadingIcon = {
                        Icon(
                            IosIcons.CheckmarkCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                )
            }
        )
    }

}

/** m:ss for the watched-time line. */
private fun clockText(ms: Long): String {
    val total = (ms / 1000L).coerceAtLeast(0L)
    return "%d:%02d".format(total / 60, total % 60)
}
