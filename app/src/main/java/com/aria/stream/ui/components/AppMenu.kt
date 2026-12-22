package com.aria.stream.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aria.stream.ui.components.AriaIcons
import com.aria.stream.ui.theme.FloatingMenuStyle
import com.aria.stream.ui.theme.LocalFloatingMenuStyle
import com.aria.stream.ui.theme.MenuDestructiveLight
import com.aria.stream.ui.theme.MenuSurfaceDark
import com.aria.stream.ui.theme.MenuSurfaceLight
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalDensity
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

/** One row of the menu. [destructive] paints the label and icon in the error colour. */
data class AppMenuItem(
    val label: String,
    val icon: ImageVector,
    val onClick: () -> Unit,
    val destructive: Boolean = false
)

private val MenuShape = RoundedCornerShape(24.dp)
private val RowHeight = 52.dp
private val MenuGap = 8.dp
private val MenuMargin = 12.dp
private val MenuMaxWidth = 320.dp

/**
 * The floating capsule at the top of a detail page: whatever [content] the page
 * puts in it, then the three-dots button at its far edge — the far left in
 * Arabic. The capsule itself never changes shape; the three dots drop the shared
 * menu under it, and a tap outside or a row tap closes it.
 */
@Composable
fun AppMenuCapsule(
    items: List<AppMenuItem>,
    modifier: Modifier = Modifier,
    expanded: Boolean = false,
    onExpandedChange: (Boolean) -> Unit = {},
    content: @Composable RowScope.() -> Unit = {}
) {
    val onDarkSurface = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val floatingMenuStyle = LocalFloatingMenuStyle.current
    val menuSurface = when {
        onDarkSurface -> MenuSurfaceDark
        floatingMenuStyle == FloatingMenuStyle.LikeBackButton -> MaterialTheme.colorScheme.surface
        else -> MenuSurfaceLight
    }
    val destructiveColor =
        if (onDarkSurface) MaterialTheme.colorScheme.error else MenuDestructiveLight
    val pill = RoundedCornerShape(50.dp)

    Box(modifier = modifier) {
        Row(
            modifier = Modifier
                .height(44.dp)
                .floatingMaterial(
                    shape = pill,
                    color = menuSurface,
                    borderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            content()
            AppMenuTrigger(expanded = expanded, onClick = { onExpandedChange(true) })
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { onExpandedChange(false) }
        ) {
            items.forEach { item ->
                val tint =
                    if (item.destructive) destructiveColor else MaterialTheme.colorScheme.onSurface
                DropdownMenuItem(
                    text = {
                        Text(
                            text = item.label,
                            color = tint,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = null,
                            tint = tint,
                            modifier = Modifier.size(19.dp)
                        )
                    },
                    onClick = {
                        onExpandedChange(false)
                        item.onClick()
                    }
                )
            }
        }
    }
}

@Composable
private fun AppMenuTrigger(expanded: Boolean, onClick: () -> Unit) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val haptics = rememberAriaHaptics()
    Box(
        modifier = Modifier
            .size(40.dp)
            .pressFeedback(pressed, PressTier.Small)
            .clip(CircleShape)
            .background(
                if (pressed) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f) else Color.Transparent
            )
            .touchTargetAtLeast(44.dp)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = {
                    haptics(AriaHaptic.MenuOpen)
                    onClick()
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Default.MoreVert,
            contentDescription = if (expanded) "إغلاق القائمة" else "المزيد",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp)
        )
    }
}

/**
 * The same rows as the capsule menu, in a small popup anchored where the long
 * press happened. Used by lists that have no capsule of their own.
 */
@Composable
fun AppMenuPopup(
    expanded: Boolean,
    onDismiss: () -> Unit,
    items: List<AppMenuItem>
) {
    if (!expanded) return
    val haptics = rememberAriaHaptics()
    androidx.compose.runtime.LaunchedEffect(Unit) { haptics(AriaHaptic.MenuOpen) }
    val onDarkSurface = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val menuSurface = if (onDarkSurface) MenuSurfaceDark else MenuSurfaceLight
    val destructiveColor =
        if (onDarkSurface) MaterialTheme.colorScheme.error else MenuDestructiveLight
    DropdownMenu(
        expanded = true,
        onDismissRequest = onDismiss,
        containerColor = menuSurface,
        shape = RoundedCornerShape(20.dp),
        border = null,
        shadowElevation = 0.dp,
        tonalElevation = 0.dp
    ) {
        items.forEach { item ->
            AppMenuRow(item = item, destructiveColor = destructiveColor, onDismiss = onDismiss)
        }
    }
}

@Composable
fun AppMenuRow(
    item: AppMenuItem,
    destructiveColor: Color,
    onDismiss: () -> Unit
) {
    val haptics = rememberAriaHaptics()
    val labelColor = if (item.destructive) destructiveColor else MaterialTheme.colorScheme.onSurface
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
                if (item.destructive) haptics(AriaHaptic.Delete)
                onDismiss()
                item.onClick()
            }
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = item.icon,
            contentDescription = item.label,
            tint = if (item.destructive) destructiveColor else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(24.dp)
        )
        Text(
            text = item.label,
            fontSize = 16.sp,
            fontWeight = FontWeight.Normal,
            color = labelColor,
            textAlign = TextAlign.Start,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * A transparent, full-screen layer that sits above the page while a menu is open.
 *
 * It paints nothing: no dim, no tint, no ripple. It exists only so that a tap
 * outside the open menu has something to land on that closes the menu, and so
 * that a drag is swallowed instead of scrolling the page behind it.
 */
@Composable
fun MenuDismissLayer(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val start = down.position
                    var dragged = false
                    down.consume()
                    var pressed = true
                    while (pressed) {
                        val event = awaitPointerEvent()
                        event.changes.forEach { it.consume() }
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if ((change.position - start).getDistance() > viewConfiguration.touchSlop) {
                            dragged = true
                        }
                        pressed = change.pressed
                    }
                    // A drag only blocks the page; a tap closes the menu.
                    if (!dragged) onDismiss()
                }
            }
    )
}
