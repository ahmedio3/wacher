package com.aria.stream.ui.components.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aria.stream.data.remote.TmdbEpisode
import com.aria.stream.ui.components.AriaIcons
import com.aria.stream.ui.components.EpisodeRowBase
import com.aria.stream.ui.components.EpisodeThumb
import com.aria.stream.ui.components.WatchedProgressOverlay
import com.aria.stream.ui.components.episode.EpisodeBadges
import com.aria.stream.ui.components.episode.EpisodeIndicators
import com.aria.stream.ui.theme.JetBrainsMonoFontFamily
import com.aria.stream.utils.isLatinText

/**
 * Detail episode row: unified [EpisodeRowBase] + [EpisodeThumb].
 * Shaped like the MAL row: still, texts, play icon at the far side;
 * downloading lives in the long-press menu, and the episode he
 * stopped on carries the history card's progress overlay on its
 * still, the same component MAL uses.
 */
@Composable
fun EpisodeRowCard(
    episode: TmdbEpisode,
    onPlay: () -> Unit,
    onDownload: () -> Unit,
    onDownloadSubtitle: () -> Unit = {},
    onViewStill: () -> Unit = {},
    fillerKind: String? = null,
    isDownloaded: Boolean = false,
    hasSubtitle: Boolean = false,
    isLastWatched: Boolean = false,
    resumePositionMs: Long = 0L,
    resumeDurationMs: Long = 0L
) {
    var showEpisodeMenu by remember { mutableStateOf(false) }
    Box {
        EpisodeRowBase(
            onClick = onPlay,
            onLongClick = { showEpisodeMenu = true },
            modifier = Modifier.padding(vertical = 6.dp, horizontal = 4.dp)
        ) {
            EpisodeThumb(
                raw = episode.stillPath ?: "",
                placeholder = {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = AriaIcons.Play,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                },
                overlay = {
                    if (isLastWatched) {
                        WatchedProgressOverlay(
                            positionMs = resumePositionMs,
                            durationMs = resumeDurationMs,
                            barHeight = 5.dp,
                            pillFontSize = 8.sp,
                            pillInset = 6.dp,
                            pillBottom = 9.dp,
                            pillHorizontalPadding = 5.dp
                        )
                    }
                }
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "الحلقة ${episode.episodeNumber}",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    EpisodeBadges(
                        indicators = EpisodeIndicators(
                            downloaded = isDownloaded,
                            subtitle = hasSubtitle,
                            fillerKind = fillerKind
                        )
                    )
                }
                Text(
                    text = episode.name ?: "بدون عنوان",
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = if (isLatinText(episode.name ?: "")) JetBrainsMonoFontFamily else null,
                        textDirection = if (isLatinText(episode.name ?: "")) TextDirection.Ltr else TextDirection.Unspecified
                    ),
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = AriaIcons.PlayCircle,
                contentDescription = "تشغيل الحلقة",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(24.dp)
            )
        }
        AppActionsMenu(
            expanded = showEpisodeMenu,
            onDismiss = { showEpisodeMenu = false },
            actions = listOf(
                AppMenuAction("تنزيل الحلقة", AriaIcons.Download, onDownload),
                AppMenuAction("ترجمات الحلقة", AriaIcons.ClosedCaptions, onDownloadSubtitle),
                AppMenuAction("عرض ملصق الحلقة", Icons.Outlined.Image, onViewStill)
            )
        )
    }
}
