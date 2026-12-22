package com.aria.stream.ui.components.home

import com.aria.stream.ui.components.rememberAriaHaptics

import com.aria.stream.ui.components.AriaHaptic

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aria.stream.data.local.ContinueWatchingItem
import com.aria.stream.ui.components.AriaIcons
import com.aria.stream.ui.components.SharedAsyncImage
import com.aria.stream.ui.components.AppMenuItem
import com.aria.stream.ui.components.IosContextMenu
import com.aria.stream.ui.components.rememberCardAnchor
import com.aria.stream.ui.components.pressFeedback
import com.aria.stream.ui.components.rememberPressState
import com.aria.stream.ui.theme.JetBrainsMonoFontFamily
import com.aria.stream.utils.formatClockTime

/** The two shapes the continue-watching card takes: the home shelf and the history list. */
enum class ContinueWatchingLayout { Shelf, Row }

/**
 * The one continue-watching card, in its two layouts. Home and history read
 * the exact same item and the exact same shared local poster file, and offer
 * the same long-press options, so the two sections are one list in two
 * shapes; [layout] only picks the shape, never the behaviour.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun ContinueWatchingCard(
    item: ContinueWatchingItem,
    layout: ContinueWatchingLayout,
    onClick: () -> Unit,
    onOpenDetails: () -> Unit = {},
    onViewPoster: () -> Unit = {},
    onRemove: () -> Unit = {}
) {
    val progress = if (item.durationMs > 0L) {
        (item.positionMs.toFloat() / item.durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val isTv = item.mediaType == "tv"
    // The shared local image both layouts read: one file, no reload.
    val poster = item.imagePath.ifBlank { item.posterPath }

    // Same press feedback as the rest of the app: scale down + fade, no ripple.
    val (interactionSource, pressed) = rememberPressState()
    val haptics = rememberAriaHaptics()
    var showMenu by remember { mutableStateOf(false) }
    val anchor = rememberCardAnchor()

    Box(modifier = anchor.modifier()) {
        ContinueWatchingCardContent(
            item = item,
            poster = poster,
            progress = progress,
            isTv = isTv,
            layout = layout,
            pressed = pressed,
            interactionSource = interactionSource,
            onClick = onClick,
            onLongClick = {
                haptics(AriaHaptic.LongPress)
                showMenu = true
            }
        )
    }

    // Long press lifts the card into the iOS context menu with the same
    // options it always had: open the show, view the poster, delete.
    IosContextMenu(
        expanded = showMenu,
        anchor = anchor,
        items = listOf(
            AppMenuItem("فتح صفحة العرض", Icons.Outlined.Info, onOpenDetails),
            AppMenuItem(
                if (isTv) "عرض بوستر الحلقة" else "عرض البوستر",
                Icons.Outlined.Image,
                onViewPoster
            ),
            AppMenuItem(
                "حذف من سجل المشاهدة",
                Icons.Outlined.Delete,
                onRemove,
                destructive = true
            )
        ),
        onDismiss = { showMenu = false },
        preview = {
            ContinueWatchingCardContent(
                item = item,
                poster = poster,
                progress = progress,
                isTv = isTv,
                layout = layout,
                pressed = false,
                interactionSource = null,
                onClick = null,
                onLongClick = null
            )
        }
    )
}

/** The card's face in both layouts; [onClick] null renders the preview. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ContinueWatchingCardContent(
    item: ContinueWatchingItem,
    poster: String,
    progress: Float,
    isTv: Boolean,
    layout: ContinueWatchingLayout,
    pressed: Boolean,
    interactionSource: androidx.compose.foundation.interaction.MutableInteractionSource?,
    onClick: (() -> Unit)?,
    onLongClick: (() -> Unit)?
) {
    val clickable = if (onClick != null && interactionSource != null) {
        Modifier.combinedClickable(
            interactionSource = interactionSource,
            indication = null,
            onClick = onClick,
            onLongClick = onLongClick
        )
    } else {
        Modifier
    }
    when (layout) {
        ContinueWatchingLayout.Shelf -> Column(
            modifier = Modifier
                .width(210.dp)
                .pressFeedback(pressed)
                .then(clickable)
        ) {
            ContinueWatchingPoster(item, poster, progress, layout)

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
                text = if (isTv) {
                    buildString {
                        append("الموسم ${item.season} • الحلقة ${item.episode}")
                        if (item.episodeTitle.isNotBlank()) append(" • ${item.episodeTitle}")
                    }
                } else {
                    "فيلم"
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp),
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        ContinueWatchingLayout.Row -> Row(
            modifier = Modifier
                .fillMaxWidth()
                .pressFeedback(pressed)
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surface)
                .then(clickable)
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ContinueWatchingPoster(item, poster, progress, layout)

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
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
                Text(
                    text = if (isTv && item.episode > 0) {
                        "الموسم ${item.season} • الحلقة ${item.episode}"
                    } else {
                        "فيلم"
                    },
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
    }
}

/** The poster with its watched bar and watched/total pill, sized per layout. */
@Composable
private fun ContinueWatchingPoster(
    item: ContinueWatchingItem,
    poster: String,
    progress: Float,
    layout: ContinueWatchingLayout
) {
    val shelf = layout == ContinueWatchingLayout.Shelf
    Box(
        modifier = if (shelf) {
            Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        } else {
            Modifier
                .size(width = 104.dp, height = 62.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        }
    ) {
        if (poster.isNotBlank()) {
            SharedAsyncImage(
                raw = poster,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else if (shelf) {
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

        // Watched amount, on the poster in both layouts; taller in the row
        // so it reads on the smaller poster.
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(if (shelf) 3.dp else 5.dp)
                .background(Color.Black.copy(alpha = 0.35f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress)
                    .fillMaxHeight()
                    .background(MaterialTheme.colorScheme.primary)
            )
        }

        if (shelf) {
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
        }

        // Watched/total pill, bottom-left and fully inside the poster,
        // smaller in the row to fit its smaller poster.
        Surface(
            shape = RoundedCornerShape(percent = 50),
            color = Color.Black.copy(alpha = 0.8f),
            modifier = Modifier
                .align(AbsoluteAlignment.BottomLeft)
                .absolutePadding(
                    left = if (shelf) 8.dp else 6.dp,
                    bottom = if (shelf) 8.dp else 9.dp
                )
        ) {
            // Durations read left to right even inside the RTL layout:
            // watched first, then the total, e.g. 9:08/24:29.
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(
                    text = if (item.durationMs > 0L) {
                        "${formatClockTime(item.positionMs)}/${formatClockTime(item.durationMs)}"
                    } else {
                        formatClockTime(item.positionMs)
                    },
                    modifier = Modifier.padding(
                        horizontal = if (shelf) 6.dp else 5.dp,
                        vertical = 1.dp
                    ),
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = if (shelf) 9.sp else 8.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = Color.White,
                    maxLines = 1
                )
            }
        }
    }
}
