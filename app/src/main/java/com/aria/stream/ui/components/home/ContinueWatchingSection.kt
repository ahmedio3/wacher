package com.aria.stream.ui.components.home

import com.aria.stream.utils.formatClockTime

import androidx.compose.material3.TextButton

import androidx.compose.foundation.layout.Row

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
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
import com.aria.stream.ui.components.AriaIcons
import com.aria.stream.ui.components.SharedAsyncImage
import com.aria.stream.ui.components.detail.AppActionsMenu
import com.aria.stream.ui.components.detail.AppMenuAction
import com.aria.stream.ui.components.rememberPressState
import com.aria.stream.ui.theme.JetBrainsMonoFontFamily
import java.util.Locale
import com.aria.stream.utils.itemsByKey

@Composable
fun ContinueWatchingSection(
    items: List<ContinueWatchingItem>,
    onResume: (ContinueWatchingItem) -> Unit,
    onOpenDetails: (ContinueWatchingItem) -> Unit = {},
    onViewPoster: (ContinueWatchingItem) -> Unit = {},
    onRemove: (ContinueWatchingItem) -> Unit = {},
    onSeeAll: (() -> Unit)? = null
) {
    if (items.isEmpty()) return

    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "متابعة المشاهدة",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onBackground
            )
            if (onSeeAll != null) {
                TextButton(onClick = onSeeAll, shape = RoundedCornerShape(10.dp)) {
                    Text("عرض الكل", fontSize = 12.sp)
                }
            }
        }

        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            itemsByKey(items, id = { it.id }) { item ->
                ContinueWatchingCard(
                    item = item,
                    onClick = { onResume(item) },
                    onOpenDetails = { onOpenDetails(item) },
                    onViewPoster = { onViewPoster(item) },
                    onRemove = { onRemove(item) }
                )
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ContinueWatchingCard(
    item: ContinueWatchingItem,
    onClick: () -> Unit,
    onOpenDetails: () -> Unit,
    onViewPoster: () -> Unit,
    onRemove: () -> Unit
) {
    // Same shared local image the history row reads: one file, no reload.
    val imageUrl = item.imagePath.ifBlank { item.posterPath }
    val progress = if (item.durationMs > 0L) {
        (item.positionMs.toFloat() / item.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val isTv = item.mediaType == "tv"
    val meta = if (isTv) {
        buildString {
            append("الموسم ${item.season} • الحلقة ${item.episode}")
            if (item.episodeTitle.isNotBlank()) append(" • ${item.episodeTitle}")
        }
    } else {
        "فيلم"
    }

    // Same press feedback as the rest of the app: scale down + fade, no ripple.
    val (interactionSource, pressed) = rememberPressState()
    val pressAlpha by animateFloatAsState(if (pressed) 0.75f else 1f, animationSpec = tween(150))
    val pressScale by animateFloatAsState(if (pressed) 0.97f else 1f, animationSpec = tween(150))
    var showMenu by remember { mutableStateOf(false) }

    Box {
        Column(
            modifier = Modifier
                .width(210.dp)
                .scale(pressScale)
                .alpha(pressAlpha)
                .combinedClickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onClick,
                    onLongClick = { showMenu = true }
                )
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                if (imageUrl.isNotEmpty()) {
                    SharedAsyncImage(
                        raw = imageUrl,
                        contentDescription = item.title,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                } else {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = AriaIcons.Play,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }

                // Watched amount
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(3.dp)
                        .background(Color.Black.copy(alpha = 0.35f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progress)
                            .fillMaxHeight()
                            .background(MaterialTheme.colorScheme.primary)
                    )
                }

                // Small resume affordance
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.5f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = AriaIcons.Play,
                        contentDescription = "متابعة",
                        tint = Color.White,
                        modifier = Modifier
                            .size(14.dp)
                            .offset(x = 1.dp)
                    )
                }

                // Watched/total badge, bottom-left and fully inside the poster.
                Surface(
                    shape = RoundedCornerShape(percent = 50),
                    color = Color.Black.copy(alpha = 0.8f),
                    modifier = Modifier
                        .align(AbsoluteAlignment.BottomLeft)
                        .absolutePadding(left = 8.dp, bottom = 8.dp)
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
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = Color.White,
                            maxLines = 1
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(7.dp))

            Text(
                text = item.title,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp),
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = FontWeight.Bold,
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 13.sp
                ),
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(modifier = Modifier.height(2.dp))

            Text(
                text = meta,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp),
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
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



