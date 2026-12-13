package com.aistudio.cinemios.fxtyr.ui.components.detail

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Landscape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.aistudio.cinemios.fxtyr.ui.components.IosIcons

/**
 * One circular action inside the floating capsule at the top of detail pages.
 * Lives here so the TMDB and MovieBox detail headers share it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DetailCapsuleAction(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(20.dp)
        )
    }
}

/**
 * The shared dropdown menu used across the app. Flat list of actions so new
 * items can be appended wherever it is reused.
 */
@Composable
fun AppActionsMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    actions: List<AppMenuAction>
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
        shadowElevation = 8.dp,
        tonalElevation = 0.dp
    ) {
        actions.forEach { action ->
            DropdownMenuItem(
                text = { Text(action.text) },
                onClick = { onDismiss(); action.onClick() },
                leadingIcon = {
                    Icon(
                        action.icon,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
            )
        }
    }
}

/**
 * One action inside the expanding capsule.
 */
data class AppMenuAction(
    val text: String,
    val icon: ImageVector,
    val onClick: () -> Unit
)

/**
 * The detail header's options button.
 *
 * Collapsed it is the same small capsule as before. Tapped, the actions open as
 * a vertical panel the width of the screen minus its margins: one row per
 * action, icon then its Arabic name, instead of a row of unlabelled icons that
 * had to be guessed at.
 */
@Composable
fun ExpandingActionsCapsule(
    expanded: Boolean,
    onExpand: () -> Unit,
    onCollapse: () -> Unit,
    actions: List<AppMenuAction>,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .height(40.dp)
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.surface)
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                    shape = RoundedCornerShape(50)
                )
                .padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            DetailCapsuleAction(
                icon = if (expanded) IosIcons.ChevronRight else Icons.Default.MoreVert,
                contentDescription = if (expanded) "إغلاق القائمة" else "خيارات",
                tint = MaterialTheme.colorScheme.onBackground,
                onClick = { if (expanded) onCollapse() else onExpand() }
            )
        }

        if (expanded) {
            val density = LocalDensity.current
            val screenWidth = LocalConfiguration.current.screenWidthDp.dp
            Popup(
                alignment = Alignment.TopEnd,
                offset = IntOffset(x = 0, y = with(density) { 48.dp.roundToPx() }),
                onDismissRequest = onCollapse,
                properties = PopupProperties(focusable = true)
            ) {
                Column(
                    modifier = Modifier
                        .width((screenWidth - 32.dp).coerceAtLeast(220.dp))
                        .clip(RoundedCornerShape(28.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .shadow(elevation = 10.dp, shape = RoundedCornerShape(28.dp))
                        .animateContentSize(
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = Spring.StiffnessMediumLow
                            )
                        )
                        .padding(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    actions.forEachIndexed { index, action ->
                        AnimatedVisibility(
                            visible = true,
                            enter = fadeIn(tween(200, delayMillis = index * 25)) +
                                slideInVertically(tween(200, delayMillis = index * 25)) { height -> -height / 4 }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 52.dp)
                                    .clickable {
                                        onCollapse()
                                        action.onClick()
                                    }
                                    .padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Icon(
                                    imageVector = action.icon,
                                    contentDescription = action.text,
                                    tint = MaterialTheme.colorScheme.onBackground,
                                    modifier = Modifier.size(24.dp)
                                )
                                Text(
                                    text = action.text,
                                    fontSize = 15.sp,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Detail-header three-dots capsule: full-screen poster/backdrop viewing. */
@Composable
fun PosterActionsMenu(
    expanded: Boolean,
    onExpand: () -> Unit,
    onDismiss: () -> Unit,
    onViewPoster: () -> Unit,
    onViewBackdrop: () -> Unit,
    extraActions: List<AppMenuAction> = emptyList(),
    showImageActions: Boolean = true,
    modifier: Modifier = Modifier
) {
    val imageActions = if (showImageActions) {
        listOf(
            AppMenuAction("عرض البوستر", Icons.Outlined.Image, onViewPoster),
            AppMenuAction("عرض الغلاف", Icons.Outlined.Landscape, onViewBackdrop)
        )
    } else {
        emptyList()
    }
    ExpandingActionsCapsule(
        expanded = expanded,
        onExpand = onExpand,
        onCollapse = onDismiss,
        actions = imageActions + extraActions,
        modifier = modifier
    )
}
