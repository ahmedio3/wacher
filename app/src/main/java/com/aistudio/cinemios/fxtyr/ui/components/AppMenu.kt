package com.aistudio.cinemios.fxtyr.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.min

/** One row of [AppMenuButton]. [destructive] paints the label and icon in the error colour. */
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
 * The floating three-dots button and its menu. The menu opens over the screen
 * with a light scrim, grows out of the button with a spring that overshoots
 * slightly, and lists each action with its name, the way Telegram's menu does.
 */
@Composable
fun AppMenuButton(
    items: List<AppMenuItem>,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    var anchor by remember { mutableStateOf<Rect?>(null) }

    Box(
        modifier = modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .shadow(elevation = 6.dp, shape = CircleShape)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { expanded = true }
            .onGloballyPositioned { anchor = it.boundsInWindow() },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Default.MoreVert,
            contentDescription = "المزيد",
            tint = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.size(22.dp)
        )
    }

    val buttonBounds = anchor
    if (expanded && buttonBounds != null) {
        AppMenuPopup(
            items = items,
            anchor = buttonBounds,
            onDismiss = { expanded = false }
        )
    }
}

/**
 * The floating capsule at the top of a detail page: whatever [content] the page
 * puts in it, then a thin divider, then the three-dots button that opens the
 * menu. With no content it is just the three-dots button, so any page can use it.
 */
@Composable
fun AppMenuCapsule(
    items: List<AppMenuItem>,
    modifier: Modifier = Modifier,
    showDivider: Boolean = true,
    content: @Composable RowScope.() -> Unit = {}
) {
    var expanded by remember { mutableStateOf(false) }
    var anchor by remember { mutableStateOf<Rect?>(null) }

    Row(
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .shadow(elevation = 6.dp, shape = RoundedCornerShape(50))
            .padding(horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        content()
        if (showDivider) {
            Box(
                modifier = Modifier
                    .padding(horizontal = 2.dp)
                    .width(1.dp)
                    .height(20.dp)
                    .background(MaterialTheme.colorScheme.onBackground.copy(alpha = 0.12f))
            )
        }
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { expanded = true }
                .onGloballyPositioned { anchor = it.boundsInWindow() },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.MoreVert,
                contentDescription = "المزيد",
                tint = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.size(22.dp)
            )
        }
    }

    val buttonBounds = anchor
    if (expanded && buttonBounds != null) {
        AppMenuPopup(
            items = items,
            anchor = buttonBounds,
            onDismiss = { expanded = false }
        )
    }
}

/** Places the full-screen popup at the window origin so its content can position itself. */
private object OriginPositionProvider : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize
    ): IntOffset = IntOffset.Zero
}

@Composable
private fun AppMenuPopup(
    items: List<AppMenuItem>,
    anchor: Rect,
    onDismiss: () -> Unit
) {
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val scope = rememberCoroutineScope()

    val rowHeightPx = with(density) { RowHeight.roundToPx() }
    val gapPx = with(density) { MenuGap.roundToPx() }
    val marginPx = with(density) { MenuMargin.roundToPx() }
    val verticalPaddingPx = with(density) { 8.dp.roundToPx() }
    val rowSpacingPx = with(density) { 4.dp.roundToPx() }

    // The window the popup covers: everything is laid out in its coordinates.
    val configuration = LocalConfiguration.current
    val screenWidthPx = with(density) { configuration.screenWidthDp.dp.roundToPx() }
    val screenHeightPx = with(density) { configuration.screenHeightDp.dp.roundToPx() }

    val maxWidthPx = with(density) { MenuMaxWidth.roundToPx() }
    val menuWidthPx = min(maxWidthPx, screenWidthPx - with(density) { 24.dp.roundToPx() })
    val menuHeightPx = items.size * rowHeightPx +
        (items.size - 1).coerceAtLeast(0) * rowSpacingPx +
        verticalPaddingPx * 2

    val spaceBelow = screenHeightPx - anchor.bottom
    val openBelow = spaceBelow >= menuHeightPx + gapPx || spaceBelow >= anchor.top
    val menuTopPx = if (openBelow) {
        (anchor.bottom + gapPx).toInt()
    } else {
        (anchor.top - gapPx - menuHeightPx).toInt().coerceAtLeast(marginPx)
    }
    val menuLeftPx = (anchor.right - menuWidthPx).toInt()
        .coerceIn(marginPx, (screenWidthPx - menuWidthPx - marginPx).coerceAtLeast(marginPx))

    var visible by remember { mutableStateOf(false) }
    var closing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { visible = true }

    val close: () -> Unit = {
        if (!closing) {
            closing = true
            visible = false
            scope.launch {
                delay(120)
                onDismiss()
            }
        }
    }

    val scale by animateFloatAsState(
        targetValue = if (closing) 0.9f else if (visible) 1f else 0.6f,
        animationSpec = if (closing) {
            tween(120)
        } else {
            spring(dampingRatio = 0.55f, stiffness = 400f)
        },
        label = "app_menu_scale"
    )
    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(if (closing) 120 else 90),
        label = "app_menu_alpha"
    )
    val origin = TransformOrigin(
        pivotFractionX = if (layoutDirection == LayoutDirection.Rtl) 1f else 0f,
        pivotFractionY = if (openBelow) 0f else 1f
    )

    Popup(
        popupPositionProvider = OriginPositionProvider,
        onDismissRequest = close,
        properties = PopupProperties(focusable = true)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // 20% scrim: tap it to close.
            val scrimAlpha by animateFloatAsState(
                targetValue = if (visible) 0.2f else 0f,
                animationSpec = tween(if (closing) 120 else 90),
                label = "app_menu_scrim"
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = scrimAlpha))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = close
                    )
            )

            Column(
                modifier = Modifier
                    .offset { IntOffset(menuLeftPx, menuTopPx) }
                    .width(with(density) { menuWidthPx.toDp() })
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        this.alpha = alpha
                        transformOrigin = origin
                    }
                    .clip(MenuShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .shadow(elevation = 8.dp, shape = MenuShape)
                    .padding(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                items.forEachIndexed { index, item ->
                    AnimatedVisibility(
                        visible = visible,
                        enter = fadeIn(tween(180, delayMillis = index * 20)) +
                            slideInVertically(tween(180, delayMillis = index * 20)) { height -> -height / 2 }
                    ) {
                        AppMenuRow(item = item, onDismiss = close)
                    }
                }
            }
        }
    }
}

@Composable
private fun AppMenuRow(item: AppMenuItem, onDismiss: () -> Unit) {
    val contentColor = if (item.destructive) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.onBackground
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(RowHeight)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {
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
            tint = contentColor,
            modifier = Modifier.size(22.dp)
        )
        Text(
            text = item.label,
            fontSize = 15.sp,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

