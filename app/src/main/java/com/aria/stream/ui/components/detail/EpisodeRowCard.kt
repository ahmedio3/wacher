package com.aria.stream.ui.components.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.aria.stream.data.remote.TmdbEpisode
import com.aria.stream.ui.components.EpisodeRowBase
import com.aria.stream.ui.components.EpisodeThumb
import com.aria.stream.ui.components.AriaIcons
import com.aria.stream.ui.components.episode.EpisodeBadges
import com.aria.stream.ui.components.episode.EpisodeIndicators
import com.aria.stream.ui.theme.JetBrainsMonoFontFamily
import com.aria.stream.utils.isLatinText
import com.aria.stream.ui.components.AriaButton

/** Detail episode row: unified [EpisodeRowBase] + [EpisodeThumb]. */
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
    isLastWatched: Boolean = false
) {
    var showEpisodeMenu by remember { mutableStateOf(false) }
    Box {
        EpisodeRowBase(
            onClick = onPlay,
            onLongClick = { showEpisodeMenu = true },
            modifier = Modifier.padding(vertical = 6.dp, horizontal = 4.dp)
        ) {
            Box {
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
                    }
                )
                if (isLastWatched) {
                    Box(
                        modifier = Modifier
                            .width(100.dp)
                            .height(64.dp)
                            .clip(androidx.compose.foundation.shape.RoundedCornerShape(10.dp))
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
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = "أكمل من هنا",
                                tint = Color(0xFF2C241E),
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                }
            }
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
            AriaButton(
                onClick = onDownload,
                modifier = Modifier.height(48.dp).width(72.dp),
                shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(0.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onBackground
                )
            ) {
                Icon(
                    imageVector = AriaIcons.Download,
                    contentDescription = "تنزيل الحلقة للمشاهدة دون اتصال",
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        AppActionsMenu(
            expanded = showEpisodeMenu,
            onDismiss = { showEpisodeMenu = false },
            actions = listOf(
                AppMenuAction("ترجمات الحلقة", AriaIcons.ClosedCaptions, onDownloadSubtitle),
                AppMenuAction("عرض ملصق الحلقة", Icons.Outlined.Image, onViewStill)
            )
        )
    }
}
