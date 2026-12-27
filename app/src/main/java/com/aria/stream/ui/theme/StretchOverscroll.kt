package com.aria.stream.ui.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.OverscrollFactory
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Velocity
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sign
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * Stretch overscroll for Android versions before 12.
 *
 * Android 12 replaced the old edge glow with a stretch: the content
 * itself elongates from the edge it was pulled against and springs
 * back. Devices below Android 12 (the Redmi 9C on Android 10 this
 * app is tuned for) still draw the glow, so this effect backports
 * the stretch in Compose and is installed for the whole hierarchy
 * through `LocalOverscrollFactory` in [MyApplicationTheme]. Every
 * scrolling container — lazy lists, grids, rows, plain scroll
 * modifiers, pagers, sheets, menus — picks it up from there, so no
 * screen opts in or can be forgotten. Android 12 and above keep
 * the platform effect, which already stretches.
 *
 * The pull is tracked per axis in pixels after rubber-band damping.
 * Rendering scales the container's content along the pulled axis,
 * anchored at the pulled edge, exactly like the platform effect:
 * pulling down at the top stretches the content downward from the
 * top edge, pushing up at the bottom stretches it upward from the
 * bottom edge, and the same holds sideways for horizontal rails.
 */
internal object StretchOverscrollFactory : OverscrollFactory {
    override fun createOverscrollEffect(): OverscrollEffect = StretchOverscrollEffect()

    // OverscrollFactory requires explicit equality; this factory is a
    // singleton, so identity is the equality.
    override fun equals(other: Any?): Boolean = other === this
    override fun hashCode(): Int = System.identityHashCode(this)
}

/** Pure pull/stretch arithmetic, kept separate so it can be unit tested. */
internal object StretchOverscrollMath {
    /** Fraction of a drag delta that becomes visible pull at rest. */
    const val DAMPING = 0.38f

    /** Pull (px) the rubber band approaches but never passes. */
    const val MAX_PULL_PX = 320f

    /** Largest vertical elongation, as a fraction of the height. */
    const val MAX_STRETCH_Y = 0.085f

    /** Largest horizontal elongation, as a fraction of the width. */
    const val MAX_STRETCH_X = 0.07f

    /**
     * Consumes the part of [delta] that relaxes an existing [pull]
     * when the user drags back against it. Returns the new pull and
     * the delta consumed by relaxing; any delta left over belongs to
     * the scroll itself. Relaxing uses the same damping as pulling,
     * so the content follows the finger at the same rate both ways
     * and hands over to real scrolling the moment the pull is gone.
     */
    fun relax(pull: Float, delta: Float): Pair<Float, Float> {
        if (pull == 0f || delta == 0f || sign(delta) == sign(pull)) return pull to 0f
        val deltaToZero = -pull / DAMPING
        return if (abs(delta) <= abs(deltaToZero)) {
            (pull + delta * DAMPING) to delta
        } else {
            0f to deltaToZero
        }
    }

    /**
     * Adds an unconsumed drag [leftover] to [pull] with rubber-band
     * resistance: the further the content is already stretched, the
     * less each extra pixel of drag moves it.
     */
    fun pullBy(pull: Float, leftover: Float): Float {
        if (leftover == 0f) return pull
        val resistance = (1f - abs(pull) / MAX_PULL_PX).coerceIn(0f, 1f)
        return (pull + leftover * DAMPING * resistance)
            .coerceIn(-MAX_PULL_PX, MAX_PULL_PX)
    }

    /** Scale factor for [pull] on an axis of length [sizePx]. */
    fun scale(pull: Float, sizePx: Int, maxStretch: Float): Float {
        if (pull == 0f || sizePx <= 0) return 1f
        val stretch = min(abs(pull) / sizePx * 0.55f, maxStretch)
        return 1f + stretch
    }

    /**
     * Peak pull for a fling that hits the edge with [velocityPxPerSec]
     * left over: a short stretch pulse proportional to the impact,
     * capped so a hard fling cannot distort the content.
     */
    fun flingPeak(velocityPxPerSec: Float): Float =
        sign(velocityPxPerSec) * min(150f, abs(velocityPxPerSec) * 0.035f)
}

private class StretchOverscrollEffect : OverscrollEffect {
    private var pullX by mutableFloatStateOf(0f)
    private var pullY by mutableFloatStateOf(0f)
    private var flingJobX: Job? = null
    private var flingJobY: Job? = null

    override val isInProgress: Boolean
        get() = pullX != 0f || pullY != 0f

    override fun applyToScroll(
        delta: Offset,
        source: NestedScrollSource,
        performScroll: (Offset) -> Offset
    ): Offset {
        // A fresh drag takes over from any spring still running.
        if (source == NestedScrollSource.UserInput) {
            flingJobX?.cancel()
            flingJobY?.cancel()
            flingJobX = null
            flingJobY = null
        }

        val (relaxedX, consumedX) = StretchOverscrollMath.relax(pullX, delta.x)
        val (relaxedY, consumedY) = StretchOverscrollMath.relax(pullY, delta.y)
        pullX = relaxedX
        pullY = relaxedY
        val consumedByRelax = Offset(consumedX, consumedY)

        val leftForScroll = delta - consumedByRelax
        val consumedByScroll = performScroll(leftForScroll)
        val leftover = leftForScroll - consumedByScroll

        // Only the finger stretches the content. Fling leftovers are
        // handled as a pulse in applyToFling, and programmatic
        // scrolls must never leave the content stretched. The
        // leftover is deliberately not reported as consumed, the
        // same contract as the platform effect, so a parent
        // scroller (a sheet being dragged, an outer page) still
        // receives what this container could not use.
        if (source == NestedScrollSource.UserInput) {
            pullX = StretchOverscrollMath.pullBy(pullX, leftover.x)
            pullY = StretchOverscrollMath.pullBy(pullY, leftover.y)
        }

        return consumedByRelax + consumedByScroll
    }

    override suspend fun applyToFling(
        velocity: Velocity,
        performFling: suspend (Velocity) -> Velocity
    ) {
        val consumed = performFling(velocity)
        val remaining = velocity - consumed
        coroutineScope {
            flingJobX = launch { settleAxis(isX = true, remainingVelocity = remaining.x) }
            flingJobY = launch { settleAxis(isX = false, remainingVelocity = remaining.y) }
            flingJobX?.join()
            flingJobY?.join()
        }
    }

    private suspend fun settleAxis(isX: Boolean, remainingVelocity: Float) {
        fun pull() = if (isX) pullX else pullY
        fun setPull(value: Float) {
            if (isX) pullX = value else pullY = value
        }
        try {
            val start = pull()
            var pulsed = false
            if (start == 0f) {
                pulsed = true
                // A fling that reached the edge with speed left
                // stretches briefly, then springs back, mirroring
                // the platform effect on Android 12+.
                val peak = StretchOverscrollMath.flingPeak(remainingVelocity)
                if (abs(peak) < 1f) return
                Animatable(0f).animateTo(
                    targetValue = peak,
                    animationSpec = spring(dampingRatio = 1f, stiffness = 900f)
                ) { setPull(value) }
            }
            Animatable(pull()).animateTo(
                targetValue = 0f,
                // After a pulse the spring starts from rest at the
                // peak; after a drag it keeps the finger's speed.
                initialVelocity = if (pulsed) 0f else
                    (remainingVelocity * StretchOverscrollMath.DAMPING)
                        .coerceIn(-2500f, 2500f),
                animationSpec = spring(
                    dampingRatio = 1f,
                    stiffness = Spring.StiffnessMediumLow
                )
            ) { setPull(value) }
            setPull(0f)
        } catch (_: CancellationException) {
            // A new drag cancelled the spring and owns the pull now
            // (or the container left the hierarchy and onDetach
            // resets it); swallowing keeps that handover from
            // surfacing as a failed fling in the container.
        }
    }

    override val node: DelegatableNode = object : Modifier.Node(), LayoutModifierNode {
        private var widthPx = 0
        private var heightPx = 0

        override fun MeasureScope.measure(
            measurable: Measurable,
            constraints: Constraints
        ): MeasureResult {
            val placeable = measurable.measure(constraints)
            widthPx = placeable.width
            heightPx = placeable.height
            return layout(placeable.width, placeable.height) {
                placeable.placeWithLayer(0, 0) {
                    val currentPullX = pullX
                    val currentPullY = pullY
                    scaleX = StretchOverscrollMath.scale(
                        currentPullX, widthPx, StretchOverscrollMath.MAX_STRETCH_X
                    )
                    scaleY = StretchOverscrollMath.scale(
                        currentPullY, heightPx, StretchOverscrollMath.MAX_STRETCH_Y
                    )
                    // Anchor the stretch at the edge being pulled:
                    // a positive pull comes from the start edge
                    // (top / left), a negative pull from the end
                    // edge (bottom / right).
                    transformOrigin = TransformOrigin(
                        pivotFractionX = when {
                            currentPullX > 0f -> 0f
                            currentPullX < 0f -> 1f
                            else -> 0.5f
                        },
                        pivotFractionY = when {
                            currentPullY > 0f -> 0f
                            currentPullY < 0f -> 1f
                            else -> 0.5f
                        }
                    )
                    clip = false
                }
            }
        }

        override fun onDetach() {
            pullX = 0f
            pullY = 0f
            super.onDetach()
        }
    }
}
