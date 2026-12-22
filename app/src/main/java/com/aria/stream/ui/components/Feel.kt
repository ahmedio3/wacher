package com.aria.stream.ui.components

import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.max

/**
 * The one place that decides how ARIA feels under the finger (1.4.0):
 * press feedback in three sizes, light iOS-style haptics, the single
 * floating material, and touch targets that grow without the drawn
 * control growing. Screens pick a tier or an event; they never invent
 * their own scale, shadow or vibration.
 */

/** Press depth by control size: small round buttons sink most, cards least. */
enum class PressTier(val pressedScale: Float, val pressedAlpha: Float) {
    Small(0.88f, 0.65f),
    Medium(0.94f, 0.75f),
    Large(0.97f, 0.82f)
}

/**
 * Scale + fade while pressed, no ripple anywhere. Going down is a quick
 * 120ms tween; letting go springs back with a soft overshoot, the way
 * iOS buttons settle instead of stopping dead.
 */
@Composable
fun Modifier.pressFeedback(pressed: Boolean, tier: PressTier = PressTier.Large): Modifier {
    val spec = if (pressed) {
        tween<Float>(durationMillis = 120)
    } else {
        spring(dampingRatio = 0.72f, stiffness = 380f)
    }
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) tier.pressedScale else 1f,
        animationSpec = spec,
        label = "press_scale"
    )
    val pressAlpha by animateFloatAsState(
        targetValue = if (pressed) tier.pressedAlpha else 1f,
        animationSpec = spec,
        label = "press_alpha"
    )
    return this.scale(pressScale).alpha(pressAlpha)
}

/**
 * A pressable surface with the shared feel: [pressFeedback] at [tier],
 * no ripple, and a light haptic when a long press lands.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.pressable(
    tier: PressTier = PressTier.Medium,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
): Modifier {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val haptics = rememberAriaHaptics()
    return this
        .pressFeedback(pressed, tier)
        .combinedClickable(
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
}

/** The moments that earn a haptic. Everything else stays silent. */
enum class AriaHaptic {
    LongPress,
    MenuOpen,
    SheetOpen,
    TabSwitch,
    SeasonSwitch,
    LimitHit,
    Delete,
    SkipIntro,
    QualitySelect,
    Selection
}

/** Settings toggle ("الاهتزاز اللمسي"); provided once at the app root. */
val LocalHapticsEnabled = compositionLocalOf { true }

/**
 * Fires the light haptic for an [AriaHaptic] event. Goes through the
 * view's own feedback, so the system haptic setting is respected, and
 * the in-app toggle can silence it entirely. Deliberately subtle:
 * ticks and context clicks, never a buzz.
 */
@Composable
fun rememberAriaHaptics(): (AriaHaptic) -> Unit {
    val view = LocalView.current
    val enabled = LocalHapticsEnabled.current
    return remember(view, enabled) {
        { event: AriaHaptic ->
            if (enabled) {
                val constant = when (event) {
                    AriaHaptic.LongPress -> HapticFeedbackConstants.LONG_PRESS
                    AriaHaptic.MenuOpen,
                    AriaHaptic.SheetOpen -> HapticFeedbackConstants.CONTEXT_CLICK
                    AriaHaptic.TabSwitch,
                    AriaHaptic.SeasonSwitch,
                    AriaHaptic.QualitySelect,
                    AriaHaptic.Selection -> HapticFeedbackConstants.CLOCK_TICK
                    AriaHaptic.LimitHit ->
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            HapticFeedbackConstants.REJECT
                        } else {
                            HapticFeedbackConstants.CLOCK_TICK
                        }
                    AriaHaptic.Delete -> HapticFeedbackConstants.VIRTUAL_KEY
                    AriaHaptic.SkipIntro ->
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            HapticFeedbackConstants.CONFIRM
                        } else {
                            HapticFeedbackConstants.CONTEXT_CLICK
                        }
                }
                view.performHapticFeedback(constant)
            }
        }
    }
}

/** Hairline border width shared by every floating surface. */
val FloatingHairline: Dp = 0.5.dp

/** The single soft shadow under floating surfaces. Never stack two. */
val FloatingShadowElevation: Dp = 10.dp

/**
 * The one floating material: a solid fill (no blur, no glass), a
 * hairline border and one light shadow. The dock, the capsules and the
 * round back button all wear this; only their fill colour differs.
 */
fun Modifier.floatingMaterial(shape: Shape, color: Color, borderColor: Color): Modifier =
    this
        .shadow(
            elevation = FloatingShadowElevation,
            shape = shape,
            ambientColor = Color.Black.copy(alpha = 0.18f),
            spotColor = Color.Black.copy(alpha = 0.18f)
        )
        .clip(shape)
        .background(color)
        .border(FloatingHairline, borderColor, shape)

/**
 * Grows the touchable area to at least [minSize] in both directions
 * while the drawn control keeps its size and place: the child (the
 * clickable part) is measured at the larger size and centred, but this
 * modifier still reports the size it was given, so layout never moves.
 * Put it after the drawn background/border and before the clickable.
 */
fun Modifier.touchTargetAtLeast(minSize: Dp = 44.dp): Modifier = this.layout { measurable, constraints ->
    val minPx = minSize.roundToPx()
    val placeable = measurable.measure(
        constraints.copy(
            minWidth = max(constraints.minWidth, minPx),
            minHeight = max(constraints.minHeight, minPx),
            maxWidth = max(constraints.maxWidth, minPx),
            maxHeight = max(constraints.maxHeight, minPx)
        )
    )
    val width = if (constraints.hasBoundedWidth) {
        constraints.maxWidth.coerceAtMost(placeable.width)
    } else {
        placeable.width
    }
    val height = if (constraints.hasBoundedHeight) {
        constraints.maxHeight.coerceAtMost(placeable.height)
    } else {
        placeable.height
    }
    layout(width, height) {
        placeable.place(
            x = (width - placeable.width) / 2,
            y = (height - placeable.height) / 2
        )
    }
}

/**
 * A chip with the shared feel: the drawn pill stays small and centred,
 * the touchable row is at least 44dp tall, and pressing it scales and
 * fades like a card instead of rippling.
 */
@Composable
fun AriaChip(
    shape: Shape,
    color: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    borderColor: Color = Color.Transparent,
    onLongClick: (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val haptics = rememberAriaHaptics()
    Box(
        modifier = modifier
            .heightIn(min = 44.dp)
            .combinedClickableCompat(
                interactionSource = interactionSource,
                onClick = onClick,
                onLongClick = onLongClick?.let { longClick ->
                    {
                        haptics(AriaHaptic.LongPress)
                        longClick()
                    }
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .pressFeedback(pressed, PressTier.Medium)
                .clip(shape)
                .background(color)
                .border(FloatingHairline, borderColor, shape),
            contentAlignment = Alignment.Center
        ) {
            content()
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.combinedClickableCompat(
    interactionSource: MutableInteractionSource,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)?
): Modifier = this.combinedClickable(
    interactionSource = interactionSource,
    indication = null,
    onClick = onClick,
    onLongClick = onLongClick
)

/**
 * List-item motion (1.4.2): when an item is deleted or added, its
 * neighbours glide into place on a no-bounce spring and the leaving
 * item fades, instead of the list snapping. Passed to `animateItem`
 * in every lazy list that can change while visible.
 */
val AriaItemPlacementSpec =
    androidx.compose.animation.core.spring<androidx.compose.ui.unit.IntOffset>(
        dampingRatio = androidx.compose.animation.core.Spring.DampingRatioNoBouncy,
        stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow
    )

val AriaItemFadeOutSpec =
    androidx.compose.animation.core.tween<Float>(durationMillis = 180)
