package com.aria.stream.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import kotlin.math.roundToInt

/**
 * The iOS long-press context menu (1.4.2): the pressed card lifts out of
 * the page, grows a little over a dimmed background, and its actions sit
 * in a menu directly under it — instead of a dropdown anchored wherever
 * the press happened to land.
 *
 * The caller records the card's window bounds with [rememberCardAnchor]
 * and passes a [preview] that redraws the same card without its click
 * handling. The options themselves are the caller's existing ones; only
 * the presentation changed.
 */

/** A card's place on screen, captured for the context-menu preview. */
class CardAnchor {
    var bounds by mutableStateOf<Rect?>(null)
        private set

    /** Modifier the card wears so its bounds are always current. */
    fun modifier(): Modifier = Modifier.onGloballyPositioned { coordinates ->
        val position = coordinates.positionInWindow()
        val size: IntSize = coordinates.size
        bounds = Rect(
            left = position.x,
            top = position.y,
            right = position.x + size.width,
            bottom = position.y + size.height
        )
    }
}

@Composable
fun rememberCardAnchor(): CardAnchor = remember { CardAnchor() }

private val ContextMenuRowHeight = 48.dp
private val ContextMenuMinWidth = 250.dp
private val ContextMenuGap = 10.dp
private val ContextMenuMargin = 12.dp

@Composable
fun IosContextMenu(
    expanded: Boolean,
    anchor: CardAnchor,
    items: List<AppMenuItem>,
    onDismiss: () -> Unit,
    preview: @Composable () -> Unit
) {
    val bounds = anchor.bounds
    if (bounds == null || items.isEmpty()) return

    // One progress value drives the dim, the lift and the menu, so the
    // three can never drift out of step. The dialog stays composed while
    // the closing animation runs, then leaves the tree.
    val progress = remember { Animatable(0f) }
    var composed by remember { mutableStateOf(false) }
    val haptics = rememberAriaHaptics()
    LaunchedEffect(expanded) {
        if (expanded) {
            composed = true
            haptics(AriaHaptic.MenuOpen)
            progress.animateTo(1f, spring(dampingRatio = 0.82f, stiffness = 340f))
        } else if (composed) {
            progress.animateTo(0f, tween(180))
            composed = false
        }
    }
    if (!composed) return

    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    val layoutDirection = LocalLayoutDirection.current
    val screenWidthDp = configuration.screenWidthDp.toFloat()
    val screenHeightDp = configuration.screenHeightDp.toFloat()

    val anchorLeftDp = with(density) { bounds.left.toDp().value }
    val anchorTopDp = with(density) { bounds.top.toDp().value }
    val anchorWidthDp = with(density) { bounds.width.toDp().value }
    val anchorHeightDp = with(density) { bounds.height.toDp().value }

    val previewWidthDp = anchorWidthDp.coerceAtMost(screenWidthDp - 32f)
    val menuWidthDp = maxOf(previewWidthDp, ContextMenuMinWidth.value)
        .coerceAtMost(screenWidthDp - ContextMenuMargin.value * 2)
    val menuHeightDp = ContextMenuRowHeight.value * items.size
    val totalHeightDp = anchorHeightDp + ContextMenuGap.value + menuHeightDp

    // The menu aligns to the card's leading edge (the right in Arabic);
    // the whole stack shifts up when the card sits too low for the menu
    // to fit under it, the way iOS repositions the preview.
    val rawXDp = if (layoutDirection == LayoutDirection.Rtl) {
        anchorLeftDp + anchorWidthDp - menuWidthDp
    } else {
        anchorLeftDp
    }
    val xDp = rawXDp.coerceIn(
        ContextMenuMargin.value,
        (screenWidthDp - ContextMenuMargin.value - menuWidthDp).coerceAtLeast(ContextMenuMargin.value)
    )
    val yDp = anchorTopDp.coerceIn(
        24f,
        (screenHeightDp - 24f - totalHeightDp).coerceAtLeast(24f)
    )

    val p = progress.value
    val menuShape = RoundedCornerShape(16.dp)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        // Our own dim below does the darkening; the dialog window's
        // built-in scrim would double it.
        val view = LocalView.current
        SideEffect {
            (view.parent as? DialogWindowProvider)?.window?.setDimAmount(0f)
        }

        Box(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.34f * p))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onDismiss
                    )
            )

            Column(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            x = with(density) { xDp.dp.roundToPx() },
                            y = with(density) { yDp.dp.roundToPx() }
                        )
                    }
                    .width(menuWidthDp.dp),
                horizontalAlignment = Alignment.Start
            ) {
                // The lifted card: slightly larger, one soft shadow, and
                // a transparent cover so nothing inside the preview (a
                // badge button, say) can be tapped through it.
                Box(
                    modifier = Modifier
                        .width(previewWidthDp.dp)
                        .graphicsLayer {
                            val lift = 1f + 0.045f * p
                            scaleX = lift
                            scaleY = lift
                            shadowElevation = 28f * p
                            shape = RoundedCornerShape(18.dp)
                            clip = false
                        }
                ) {
                    preview()
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onDismiss
                            )
                    )
                }

                Box(modifier = Modifier.height(ContextMenuGap))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            alpha = p
                            val grow = 0.96f + 0.04f * p
                            scaleX = grow
                            scaleY = grow
                            transformOrigin = TransformOrigin(0.5f, 0f)
                            translationY = -(1f - p) * with(density) { 10.dp.toPx() }
                        }
                        .shadow(18.dp, menuShape)
                        .clip(menuShape)
                        .background(ariaMenuSurfaceColor())
                        .border(
                            FloatingHairline,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                            menuShape
                        )
                ) {
                    items.forEachIndexed { index, item ->
                        if (index > 0) {
                            HorizontalDivider(
                                modifier = Modifier.padding(start = 16.dp),
                                thickness = FloatingHairline,
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                            )
                        }
                        AriaMenuRow(
                            label = item.label,
                            icon = item.icon,
                            destructive = item.destructive,
                            onClick = {
                                onDismiss()
                                item.onClick()
                            }
                        )
                    }
                }
            }
        }
    }
}
