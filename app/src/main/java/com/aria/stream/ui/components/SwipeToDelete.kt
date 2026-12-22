package com.aria.stream.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * iOS swipe-to-delete for list rows and grid cards (1.4.2).
 *
 * Dragging toward the leading edge reveals the red delete action on the
 * trailing side (the left in Arabic). A short swipe snaps the action
 * open for a tap; a long swipe past half the width deletes on release,
 * with a haptic tick as the threshold is crossed — unless [fullSwipe]
 * is off, for bulk deletes that should always take the explicit tap.
 *
 * The content sits on the page background so the red only shows in the
 * strip the content vacated, never through a transparent card.
 */
@Composable
fun SwipeToDelete(
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 16.dp,
    enabled: Boolean = true,
    fullSwipe: Boolean = true,
    content: @Composable () -> Unit
) {
    val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // Physical direction the content travels to reveal the action:
    // rightward in Arabic, leftward in LTR.
    val sign = if (isRtl) 1f else -1f
    val density = LocalDensity.current
    val revealPx = with(density) { 84.dp.toPx() }
    val haptics = rememberAriaHaptics()
    val scope = rememberCoroutineScope()

    var widthPx by remember { mutableFloatStateOf(0f) }
    // Displayed travel toward the reveal, always >= 0; the sign is
    // applied only when the content is offset.
    val travel = remember { Animatable(0f) }
    var rawTravel by remember { mutableFloatStateOf(0f) }
    var crossedFullSwipe by remember { mutableStateOf(false) }
    val velocityTracker = remember { VelocityTracker() }

    fun displayed(raw: Float): Float = when {
        raw <= 0f -> raw * 0.25f // rubber band the wrong way
        raw <= revealPx -> raw
        // Past the reveal the action stretches with resistance, so a
        // full swipe still has somewhere to go.
        else -> revealPx + (raw - revealPx) * 0.55f
    }

    fun delete() {
        haptics(AriaHaptic.Delete)
        scope.launch {
            travel.animateTo(widthPx.coerceAtLeast(revealPx), tween(220))
            onDelete()
            // If the item somehow survives (a failed delete), it comes
            // back closed instead of stuck off-screen.
            rawTravel = 0f
            travel.snapTo(0f)
        }
    }

    val shape = RoundedCornerShape(cornerRadius)
    Box(
        modifier = modifier
            .clip(shape)
            .onSizeChanged { widthPx = it.width.toFloat() }
    ) {
        val shown = travel.value
        if (shown > 1f) {
            val actionWidthDp = with(density) { shown.coerceAtLeast(0f).toDp() }
            val open = shown >= revealPx * 0.9f
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(MaterialTheme.colorScheme.error)
            ) {
                Row(
                    modifier = Modifier
                        .align(
                            if (isRtl) AbsoluteAlignment.CenterLeft
                            else AbsoluteAlignment.CenterRight
                        )
                        .width(actionWidthDp)
                        .fillMaxHeight()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            enabled = open,
                            onClick = { delete() }
                        ),
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val iconScale = 0.7f + 0.3f * (shown / revealPx).coerceIn(0f, 1f)
                    Icon(
                        imageVector = Icons.Outlined.Delete,
                        contentDescription = "حذف",
                        tint = Color.White,
                        modifier = Modifier
                            .size(22.dp)
                            .graphicsLayer {
                                scaleX = iconScale
                                scaleY = iconScale
                            }
                    )
                    if (shown > revealPx * 1.15f) {
                        Text(
                            text = "حذف",
                            color = Color.White,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(start = 6.dp)
                        )
                    }
                }
            }
        }

        Box(
            modifier = Modifier
                .offset { IntOffset((sign * shown).roundToInt(), 0) }
                .background(MaterialTheme.colorScheme.background)
                .then(
                    if (enabled) {
                        Modifier.pointerInput(sign, fullSwipe, widthPx) {
                            detectHorizontalDragGestures(
                                onDragStart = {
                                    velocityTracker.resetTracking()
                                    crossedFullSwipe = false
                                    rawTravel = travel.value
                                },
                                onHorizontalDrag = { change, dragAmount ->
                                    change.consume()
                                    velocityTracker.addPosition(
                                        change.uptimeMillis,
                                        change.position
                                    )
                                    rawTravel += sign * dragAmount
                                    val target = displayed(rawTravel)
                                        .coerceAtMost(widthPx.coerceAtLeast(revealPx))
                                    scope.launch { travel.snapTo(target) }
                                    val pastFull = fullSwipe &&
                                        widthPx > 0f &&
                                        rawTravel > widthPx * 0.55f
                                    if (pastFull && !crossedFullSwipe) {
                                        crossedFullSwipe = true
                                        haptics(AriaHaptic.Selection)
                                    } else if (!pastFull) {
                                        crossedFullSwipe = false
                                    }
                                },
                                onDragEnd = {
                                    val velocity = sign *
                                        velocityTracker.calculateVelocity().x
                                    when {
                                        fullSwipe && widthPx > 0f &&
                                            (rawTravel > widthPx * 0.55f ||
                                                (velocity > 1400f &&
                                                    rawTravel > revealPx)) ->
                                            delete()
                                        rawTravel > revealPx * 0.55f ||
                                            velocity > 700f -> {
                                            rawTravel = revealPx
                                            scope.launch {
                                                travel.animateTo(
                                                    revealPx,
                                                    spring(
                                                        dampingRatio = 0.86f,
                                                        stiffness = 380f
                                                    )
                                                )
                                            }
                                        }
                                        else -> {
                                            rawTravel = 0f
                                            scope.launch {
                                                travel.animateTo(
                                                    0f,
                                                    spring(
                                                        dampingRatio = 0.86f,
                                                        stiffness = 380f
                                                    )
                                                )
                                            }
                                        }
                                    }
                                },
                                onDragCancel = {
                                    rawTravel = 0f
                                    scope.launch { travel.animateTo(0f, tween(200)) }
                                }
                            )
                        }
                    } else {
                        Modifier
                    }
                )
        ) {
            content()
        }
    }
}
