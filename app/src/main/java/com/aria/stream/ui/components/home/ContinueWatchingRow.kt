package com.aria.stream.ui.components.home

import com.aria.stream.utils.formatClockTime

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aria.stream.data.local.ContinueWatchingItem
import com.aria.stream.ui.components.SharedAsyncImage
import com.aria.stream.ui.components.detail.AppActionsMenu
import com.aria.stream.ui.components.detail.AppMenuAction
import com.aria.stream.ui.components.rememberPressState
import com.aria.stream.ui.theme.JetBrainsMonoFontFamily

/**
 * The history page's continue-watching row. It reads the exact same item and
 * the exact same shared local poster file as the home shelf, and offers the
 * same long-press options, so the two sections are one list in two shapes.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun ContinueWatchingRow(
    item: ContinueWatchingItem,
    onClick: () -> Unit,
    onOpenDetails: () -> Unit = {},
    onViewPoster: () -> Unit = {},
    onRemove: () -> Unit = {}
) {
    val progress = if (item.durationMs > 0L) {
        (item.positionMs.toFloat() / item.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val isTv = item.mediaType == "tv"
    // Same shared local image the home card reads: one file, no reload.
    val poster = item.imagePath.ifBlank { item.posterPath }

    val (interactionSource, pressed) = rememberPressState()
    val pressAlpha by animateFloatAsState(if (pressed) 0.75f else 1f, animationSpec = tween(150))
    val pressScale by animateFloatAsState(if (pressed) 0.97f else 1f, animationSpec = tween(150))
    var showMenu by remember { mutableStateOf(false) }

    Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .scale(pressScale)
                .alpha(pressAlpha)
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surface)
                .combinedClickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onClick,
                    onLongClick = { showMenu = true }
                )
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(width = 104.dp, height = 62.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                if (poster.isNotBlank()) {
                    SharedAsyncImage(
                        raw = poster,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                // Watched amount, on the poster like home but taller so it reads.
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(5.dp)
                        .background(Color.Black.copy(alpha = 0.35f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress)
                            .fillMaxHeight()
                            .background(MaterialTheme.colorScheme.primary)
                    )
                }

                // Watched/total pill, bottom-left and fully inside the small
                // poster, smaller than the home one to fit it.
                Surface(
                    shape = RoundedCornerShape(percent = 50),
                    color = Color.Black.copy(alpha = 0.8f),
                    modifier = Modifier
                        .align(AbsoluteAlignment.BottomLeft)
                        .absolutePadding(left = 6.dp, bottom = 9.dp)
                ) {
                    // Durations read left to right even inside the RTL layout:
                    // watched first, then the total, e.g. 9:08/24:29.
                    androidx.compose.runtime.CompositionLocalProvider(
                        androidx.compose.ui.platform.LocalLayoutDirection provides
                            androidx.compose.ui.unit.LayoutDirection.Ltr
                    ) {
                        Text(
                            text = if (item.durationMs > 0L) {
                                "${formatClockTime(item.positionMs)}/${formatClockTime(item.durationMs)}"
                            } else {
                                formatClockTime(item.positionMs)
                            },
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 8.sp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = Color.White,
                            maxLines = 1
                        )
                    }
                }
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = FontWeight.Bold,
                        fontFamily = JetBrainsMonoFontFamily
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontSize = 14.sp
                )
                val subtitle = if (isTv && item.episode > 0) {
                    "الموسم ${item.season} • الحلقة ${item.episode}"
                } else {
                    "فيلم"
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                // The row the progress bar used to waste: the episode title.
                if (item.episodeTitle.isNotBlank()) {
                    Text(
                        text = item.episodeTitle,
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        AppActionsMenu(
            expanded = showMenu,
            onDismiss = { showMenu = false },
            actions = listOf(
                AppMenuAction("فتح صفحة العرض", Icons.Outlined.Info, onOpenDetails),
                AppMenuAction(
                    if (isTv) "عرض بوستر الحلقة" else "عرض البوستر",
                    Icons.Outlined.Image,
                    onViewPoster
                ),
                AppMenuAction("حذف من سجل المشاهدة", Icons.Outlined.Delete, onRemove)
            )
        )
    }
}
