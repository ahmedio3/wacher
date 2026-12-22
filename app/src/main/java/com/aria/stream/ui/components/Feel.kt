package com.aria.stream.ui.components

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonElevation
import androidx.compose.material3.CardColors
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CardElevation
import androidx.compose.material3.CheckboxColors
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SelectableChipColors
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.FloatingActionButtonElevation
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Button as MaterialButton
import androidx.compose.material3.Card as MaterialCard
import androidx.compose.material3.Checkbox as MaterialCheckbox
import androidx.compose.material3.FilterChip as MaterialFilterChip
import androidx.compose.material3.FloatingActionButton as MaterialFloatingActionButton
import androidx.compose.material3.FilledTonalIconButton as MaterialFilledTonalIconButton
import androidx.compose.material3.IconButton as MaterialIconButton
import androidx.compose.material3.OutlinedButton as MaterialOutlinedButton
import androidx.compose.material3.Switch as MaterialSwitch
import androidx.compose.material3.TextButton as MaterialTextButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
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
    // One graphics layer for both, with the alpha clamped: the release
    // spring overshoots past 1, and an alpha above 1 (or Modifier.alpha
    // dropping its layer entirely at exactly 1f, then recreating it as the
    // spring crosses back) could make a clipped surface's background
    // vanish for a frame while its text stayed — the resume capsule lost
    // its fill that way. Scale may overshoot; alpha may not.
    return this.graphicsLayer {
        scaleX = pressScale
        scaleY = pressScale
        alpha = pressAlpha.coerceIn(0f, 1f)
    }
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
 * Fires the light haptic for an [AriaHaptic] event.
 *
 * This drives the vibrator directly instead of View.performHapticFeedback:
 * the view route is gated by the system touch-feedback setting (off by
 * default on many Android 10 / MIUI phones, and silenced by battery saver),
 * and its subtlest constants (CLOCK_TICK, CONTEXT_CLICK) map to nothing at
 * all on some devices — so the haptics simply never fired there. Compose's
 * LocalHapticFeedback takes the same gated path. A short VibrationEffect
 * one-shot (API 26+, so Android 10 included) with a low amplitude is felt
 * everywhere, stays subtle, and the in-app toggle remains the one switch
 * that silences it. Needs the VIBRATE permission in the manifest.
 */
@Composable
fun rememberAriaHaptics(): (AriaHaptic) -> Unit {
    val view = LocalView.current
    val context = LocalContext.current
    val enabled = LocalHapticsEnabled.current
    // Rapid repeats (scrubbing past a limit, fast tab taps) must not stack
    // into one long buzz.
    val lastFiredAt = remember { longArrayOf(0L) }
    return remember(view, context, enabled) {
        { event: AriaHaptic ->
            if (enabled) {
                val now = android.os.SystemClock.uptimeMillis()
                if (now - lastFiredAt[0] >= 40L) {
                    lastFiredAt[0] = now
                    val (durationMs, amplitude) = when (event) {
                        AriaHaptic.TabSwitch,
                        AriaHaptic.SeasonSwitch,
                        AriaHaptic.QualitySelect,
                        AriaHaptic.Selection -> 12L to 55
                        AriaHaptic.MenuOpen,
                        AriaHaptic.SheetOpen -> 16L to 75
                        AriaHaptic.LongPress -> 26L to 105
                        AriaHaptic.SkipIntro -> 20L to 90
                        AriaHaptic.Delete -> 32L to 125
                        AriaHaptic.LimitHit -> 38L to 140
                    }
                    val fired = vibrateLight(context, durationMs, amplitude)
                    if (!fired) {
                        // No vibrator service: the old view route is all
                        // that is left, gated or not.
                        view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                    }
                }
            }
        }
    }
}

/**
 * One light one-shot on the device vibrator; false when there is none.
 * Also the settings toggle's sample pulse: turning haptics on answers with
 * a felt tick, so he can tell at once whether the phone vibrates.
 */
fun vibrateLight(context: Context, durationMs: Long = 20L, amplitude: Int = 90): Boolean {
    val vibrator = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE)
                as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }.getOrNull()
    return runCatching {
        if (vibrator != null && vibrator.hasVibrator()) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val effect = if (vibrator.hasAmplitudeControl()) {
                    VibrationEffect.createOneShot(durationMs, amplitude)
                } else {
                    VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE)
                }
                vibrator.vibrate(effect)
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(durationMs)
            }
            true
        } else {
            false
        }
    }.getOrDefault(false)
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
 * The plain-click twin of [pressable] (1.4.22): the same shared
 * scale-and-fade with no ripple, for rows and surfaces that only need a
 * click. Every clickable in the app goes through here or [pressable], so
 * nothing tappable is left without press feedback.
 */
@Composable
fun Modifier.pressClickable(
    tier: PressTier = PressTier.Medium,
    enabled: Boolean = true,
    onClick: () -> Unit
): Modifier {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    return this
        .pressFeedback(pressed && enabled, tier)
        .clickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
            onClick = onClick
        )
}

/**
 * [pressClickable] with a long press, for cards that open a menu on long
 * press. Callers keep their own long-press haptic inside [onLongClick],
 * exactly as they did with the raw combinedClickable this replaces.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.pressCombinedClickable(
    tier: PressTier = PressTier.Large,
    enabled: Boolean = true,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
): Modifier {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    return this
        .pressFeedback(pressed && enabled, tier)
        .combinedClickable(
            interactionSource = interactionSource,
            indication = null,
            enabled = enabled,
            onClick = onClick,
            onLongClick = onLongClick
        )
}

/**
 * Material controls wearing the shared press feel (1.4.22). The theme
 * already removes the ripple everywhere, which left plain Material
 * buttons, switches and chips with no feedback at all; these wrappers
 * are the same controls with [pressFeedback] driven by their own
 * interaction source, so every button in the app sinks and fades the
 * same way. Screens use these instead of the Material originals.
 */
@Composable
fun AriaIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: IconButtonColors = IconButtonDefaults.iconButtonColors(),
    content: @Composable () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    MaterialIconButton(
        onClick = onClick,
        modifier = modifier.pressFeedback(pressed && enabled, PressTier.Small),
        enabled = enabled,
        colors = colors,
        interactionSource = interactionSource,
        content = content
    )
}

@Composable
fun AriaFilledTonalIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: IconButtonColors = IconButtonDefaults.filledTonalIconButtonColors(),
    content: @Composable () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    MaterialFilledTonalIconButton(
        onClick = onClick,
        modifier = modifier.pressFeedback(pressed && enabled, PressTier.Small),
        enabled = enabled,
        colors = colors,
        interactionSource = interactionSource,
        content = content
    )
}

@Composable
fun AriaButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = ButtonDefaults.shape,
    colors: ButtonColors = ButtonDefaults.buttonColors(),
    elevation: ButtonElevation? = ButtonDefaults.buttonElevation(),
    border: BorderStroke? = null,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    MaterialButton(
        onClick = onClick,
        modifier = modifier.pressFeedback(pressed && enabled, PressTier.Medium),
        enabled = enabled,
        shape = shape,
        colors = colors,
        elevation = elevation,
        border = border,
        contentPadding = contentPadding,
        interactionSource = interactionSource,
        content = content
    )
}

@Composable
fun AriaTextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = ButtonDefaults.textShape,
    colors: ButtonColors = ButtonDefaults.textButtonColors(),
    elevation: ButtonElevation? = null,
    border: BorderStroke? = null,
    contentPadding: PaddingValues = ButtonDefaults.TextButtonContentPadding,
    content: @Composable RowScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    MaterialTextButton(
        onClick = onClick,
        modifier = modifier.pressFeedback(pressed && enabled, PressTier.Medium),
        enabled = enabled,
        shape = shape,
        colors = colors,
        elevation = elevation,
        border = border,
        contentPadding = contentPadding,
        interactionSource = interactionSource,
        content = content
    )
}

@Composable
fun AriaOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = ButtonDefaults.outlinedShape,
    colors: ButtonColors = ButtonDefaults.outlinedButtonColors(),
    elevation: ButtonElevation? = null,
    border: BorderStroke? = ButtonDefaults.outlinedButtonBorder(enabled),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    MaterialOutlinedButton(
        onClick = onClick,
        modifier = modifier.pressFeedback(pressed && enabled, PressTier.Medium),
        enabled = enabled,
        shape = shape,
        colors = colors,
        elevation = elevation,
        border = border,
        contentPadding = contentPadding,
        interactionSource = interactionSource,
        content = content
    )
}

@Composable
fun AriaSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: SwitchColors = SwitchDefaults.colors(),
    thumbContent: (@Composable () -> Unit)? = null
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    MaterialSwitch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier.pressFeedback(pressed && enabled, PressTier.Medium),
        enabled = enabled,
        colors = colors,
        interactionSource = interactionSource,
        thumbContent = thumbContent
    )
}

@Composable
fun AriaCheckbox(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: CheckboxColors = CheckboxDefaults.colors()
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    MaterialCheckbox(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier.pressFeedback(pressed && enabled, PressTier.Small),
        enabled = enabled,
        colors = colors,
        interactionSource = interactionSource
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AriaFilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    shape: Shape = FilterChipDefaults.shape,
    colors: SelectableChipColors = FilterChipDefaults.filterChipColors(),
    elevation: androidx.compose.material3.SelectableChipElevation? = null,
    border: BorderStroke? = FilterChipDefaults.filterChipBorder(
        enabled = enabled,
        selected = selected
    )
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    MaterialFilterChip(
        selected = selected,
        onClick = onClick,
        label = label,
        modifier = modifier.pressFeedback(pressed && enabled, PressTier.Medium),
        enabled = enabled,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        shape = shape,
        colors = colors,
        elevation = elevation,
        border = border,
        interactionSource = interactionSource
    )
}

@Composable
fun AriaFloatingActionButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = FloatingActionButtonDefaults.shape,
    containerColor: Color = androidx.compose.material3.MaterialTheme.colorScheme.primaryContainer,
    contentColor: Color = androidx.compose.material3.MaterialTheme.colorScheme.onPrimaryContainer,
    elevation: FloatingActionButtonElevation = FloatingActionButtonDefaults.elevation(),
    content: @Composable () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    MaterialFloatingActionButton(
        onClick = onClick,
        modifier = modifier.pressFeedback(pressed, PressTier.Small),
        shape = shape,
        containerColor = containerColor,
        contentColor = contentColor,
        elevation = elevation,
        interactionSource = interactionSource,
        content = content
    )
}

/** A tappable card with the shared press feel, for option rows in sheets. */
@Composable
fun AriaClickableCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = CardDefaults.shape,
    colors: CardColors = CardDefaults.cardColors(),
    elevation: CardElevation = CardDefaults.cardElevation(),
    border: BorderStroke? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    MaterialCard(
        onClick = onClick,
        modifier = modifier.pressFeedback(pressed && enabled, PressTier.Large),
        enabled = enabled,
        shape = shape,
        colors = colors,
        elevation = elevation,
        border = border,
        interactionSource = interactionSource,
        content = content
    )
}
