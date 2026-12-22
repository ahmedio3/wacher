package com.aria.stream.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aria.stream.utils.formatRating

/**
 * The one set of show/episode elements for the whole app (1.3.89).
 *
 * Before this, every section had its own poster card, show row and episode
 * row written from scratch, so the press feel, the long-press options and
 * even the poster file differed from place to place. Everything now goes
 * through [PosterCard], [ShowRow] or [EpisodeRowBase], which all share the
 * home card's press effect (scale + fade, no ripple), the same long-press
 * menu and the shared local poster ([SharedAsyncImage]).
 */

// Press feedback lives in Feel.kt (three tiers, spring on release).

/** The gold rating pill drawn on posters everywhere. */
@Composable
fun BoxScope.RatingBadge(rating: Double, alignment: Alignment = Alignment.TopEnd) {
    if (rating <= 0.0) return
    Box(
        modifier = Modifier
            .padding(6.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(Color.Black.copy(alpha = 0.7f))
            .padding(horizontal = 6.dp, vertical = 2.dp)
            .align(alignment)
    ) {
        Text(
            text = "★ ${formatRating(rating)}",
            color = Color(0xFFFFD700),
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

/** The small dark label pill (فيلم / مسلسل / quality...) drawn on posters. */
@Composable
fun BoxScope.PosterLabelBadge(text: String, alignment: Alignment = Alignment.TopStart) {
    Box(
        modifier = Modifier
            .padding(6.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(Color.Black.copy(alpha = 0.65f))
            .padding(horizontal = 6.dp, vertical = 2.dp)
            .align(alignment)
    ) {
        Text(text = text, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
    }
}

/**
 * The unified poster card. Variants are parameters, not new code:
 * fixed [cardWidth]/[posterHeight] for horizontal rails, [aspectRatio] for
 * grids, [badges] for section-specific pills, and the shared long-press
 * menu when [onToggleMyList]/[onShare] are given (or a custom [onLongClick]).
 * The long press lifts the card into the iOS context menu (1.4.2) with
 * the same options it always had.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PosterCard(
    title: String,
    posterRaw: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    rating: Double = 0.0,
    subtitle: String = "",
    cardWidth: Dp? = null,
    posterHeight: Dp? = null,
    aspectRatio: Float = 0.71f,
    cornerRadius: Dp = 16.dp,
    titleMaxLines: Int = 1,
    titleAlign: TextAlign = TextAlign.Start,
    titleColor: Color = Color.Unspecified,
    subtitleColor: Color = Color.Unspecified,
    isInMyList: Boolean = false,
    onToggleMyList: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    badges: @Composable BoxScope.() -> Unit = {}
) {
    val (interactionSource, pressed) = rememberPressState()
    val haptics = rememberAriaHaptics()
    var menuExpanded by remember { mutableStateOf(false) }
    val anchor = rememberCardAnchor()
    val hasMenu = onToggleMyList != null || onShare != null

    Column(
        modifier = modifier
            .then(if (cardWidth != null) Modifier.width(cardWidth) else Modifier.fillMaxWidth())
            .then(anchor.modifier())
            .pressFeedback(pressed)
            .combinedClickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
                onLongClick = when {
                    onLongClick != null -> ({
                        haptics(AriaHaptic.LongPress)
                        onLongClick()
                    })
                    hasMenu -> ({
                        haptics(AriaHaptic.LongPress)
                        menuExpanded = true
                    })
                    else -> null
                }
            )
    ) {
        PosterCardContent(
            title = title,
            posterRaw = posterRaw,
            rating = rating,
            subtitle = subtitle,
            posterHeight = posterHeight,
            aspectRatio = aspectRatio,
            cornerRadius = cornerRadius,
            titleMaxLines = titleMaxLines,
            titleAlign = titleAlign,
            titleColor = titleColor,
            subtitleColor = subtitleColor,
            badges = badges
        )
    }

    if (hasMenu) {
        val items = buildList {
            if (onToggleMyList != null) add(
                AppMenuItem(
                    label = if (isInMyList) "إزالة من قائمتي" else "إضافة إلى قائمتي",
                    icon = if (isInMyList) AriaIcons.BookmarkFilled else AriaIcons.Bookmark,
                    onClick = onToggleMyList
                )
            )
            if (onShare != null) add(
                AppMenuItem(
                    label = "مشاركة العرض",
                    icon = AriaIcons.Share,
                    onClick = onShare
                )
            )
        }
        IosContextMenu(
            expanded = menuExpanded,
            anchor = anchor,
            items = items,
            onDismiss = { menuExpanded = false },
            preview = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    PosterCardContent(
                        title = title,
                        posterRaw = posterRaw,
                        rating = rating,
                        subtitle = subtitle,
                        posterHeight = posterHeight,
                        aspectRatio = aspectRatio,
                        cornerRadius = cornerRadius,
                        titleMaxLines = titleMaxLines,
                        titleAlign = titleAlign,
                        titleColor = titleColor,
                        subtitleColor = subtitleColor,
                        badges = badges
                    )
                }
            }
        )
    }
}

/** The card's face, shared by the card itself and its context-menu preview. */
@Composable
private fun PosterCardContent(
    title: String,
    posterRaw: String,
    rating: Double,
    subtitle: String,
    posterHeight: Dp?,
    aspectRatio: Float,
    cornerRadius: Dp,
    titleMaxLines: Int,
    titleAlign: TextAlign,
    titleColor: Color,
    subtitleColor: Color,
    badges: @Composable BoxScope.() -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (posterHeight != null) Modifier.height(posterHeight)
                else Modifier.aspectRatio(aspectRatio)
            )
            .clip(RoundedCornerShape(cornerRadius))
            .background(MaterialTheme.colorScheme.surface)
    ) {
        if (posterRaw.isNotBlank()) {
            SharedAsyncImage(
                raw = posterRaw,
                contentDescription = title,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = title.take(4),
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center
                )
            }
        }

        RatingBadge(rating)
        badges()
    }

    Spacer(modifier = Modifier.height(6.dp))

    Text(
        text = title,
        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Bold),
        maxLines = titleMaxLines,
        overflow = TextOverflow.Ellipsis,
        color = if (titleColor == Color.Unspecified) MaterialTheme.colorScheme.onBackground else titleColor,
        modifier = Modifier.fillMaxWidth(),
        textAlign = titleAlign
    )

    if (subtitle.isNotEmpty()) {
        Text(
            text = subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = if (subtitleColor == Color.Unspecified) {
                MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
            } else {
                subtitleColor.copy(alpha = 0.65f)
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
            textAlign = titleAlign
        )
    }
}

/**
 * The unified show row (liked, most-liked, stats, history...): poster thumb,
 * title, one subtitle line, optional trailing content, same press feel and
 * long-press options as the poster card.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ShowRow(
    title: String,
    posterRaw: String,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    posterWidth: Dp = 44.dp,
    posterHeight: Dp = 62.dp,
    cornerRadius: Dp = 18.dp,
    titleMaxLines: Int = 1,
    onLongClick: (() -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit = {}
) {
    val (interactionSource, pressed) = rememberPressState()
    val haptics = rememberAriaHaptics()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .pressFeedback(pressed)
            .clip(RoundedCornerShape(cornerRadius))
            .background(MaterialTheme.colorScheme.surface)
            .then(
                if (onClick != null) {
                    Modifier.combinedClickable(
                        interactionSource = interactionSource,
                        indication = null,
                        onClick = onClick,
                        onLongClick = onLongClick?.let { longClick ->
                            {
                                haptics(AriaHaptic.LongPress)
                                longClick()
                            }
                        }
                    )
                } else {
                    Modifier
                }
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(posterWidth, posterHeight)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            if (posterRaw.isNotBlank()) {
                SharedAsyncImage(
                    raw = posterRaw,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = titleMaxLines,
                overflow = TextOverflow.Ellipsis
            )
            if (subtitle.isNotEmpty()) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        trailing()
    }
}

/** Episode thumbnail shared by every episode row variant. */
@Composable
fun EpisodeThumb(
    raw: String,
    modifier: Modifier = Modifier,
    width: Dp = 100.dp,
    height: Dp = 64.dp,
    cornerRadius: Dp = 10.dp,
    placeholder: @Composable BoxScope.() -> Unit = {}
) {
    Box(
        modifier = modifier
            .width(width)
            .height(height)
            .clip(RoundedCornerShape(cornerRadius))
            .background(MaterialTheme.colorScheme.surfaceVariant)
    ) {
        if (raw.isNotBlank()) {
            SharedAsyncImage(
                raw = raw,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            placeholder()
        }
    }
}

/**
 * The unified episode-row shell: same press feel, click and long-click for
 * detail, MovieBox, downloads and subtitle rows. Each section only supplies
 * its thumbnail, texts and trailing actions.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EpisodeRowBase(
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    extraAlpha: Float = 1f,
    pressEnabled: Boolean = true,
    content: @Composable RowScope.() -> Unit
) {
    val (interactionSource, pressed) = rememberPressState()
    val haptics = rememberAriaHaptics()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (pressEnabled) Modifier.pressFeedback(pressed) else Modifier)
            .alpha(extraAlpha)
            .then(
                if (onClick != null) {
                    Modifier.combinedClickable(
                        interactionSource = interactionSource,
                        indication = null,
                        onClick = onClick,
                        onLongClick = onLongClick?.let { longClick ->
                            {
                                haptics(AriaHaptic.LongPress)
                                longClick()
                            }
                        }
                    )
                } else {
                    Modifier
                }
            ),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content
    )
}
