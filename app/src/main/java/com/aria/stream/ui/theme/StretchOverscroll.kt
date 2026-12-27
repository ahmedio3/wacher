package com.aria.stream.ui.theme

import androidx.compose.animation.core.Animatable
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
import kotlin.math.exp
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
 * The pull is tracked per axis in raw pixels, and the elongation
 * follows the platform's own curve (AOSP EdgeEffect since Android
 * 12): at most 3.2% of the container, easing in exponentially, so
 * the feel matches a newer phone instead of inventing a stronger
 * one.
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
    /** Largest elongation on either axis, as a fraction of its length. */
    const val MAX_STRETCH = 0.032f

    /**
     * Consumes the part of [delta] that relaxes an existing [pull]
     * when the user drags back against it. Returns the new pull and
     * the delta consumed by relaxing; any delta left over belongs to
     * the scroll itself. The pull is raw drag distance, so relaxing
     * hands over to real scrolling the moment the pull is gone and
     * the content never jumps.
     */
    fun relax(pull: Float, delta: Float): Pair<Float, Float> {
        if (pull == 0f || delta == 0f || sign(delta) == sign(pull)) return pull to 0f
        return if (abs(delta) <= abs(pull)) {
            (pull + delta) to delta
        } else {
            0f to -pull
        }
    }

    /**
     * Adds an unconsumed drag [leftover] to [pull] at face value, as
     * the platform does; the resistance lives in [scale], not here.
     * The pull is clamped to the container's own length so a long
     * drag past the edge does not have to be dragged all the way
     * back before scrolling resumes.
     */
    fun pullBy(pull: Float, leftover: Float, maxPullPx: Float): Float {
        if (leftover == 0f) return pull
        val cap = if (maxPullPx > 0f) maxPullPx else Float.MAX_VALUE
        return (pull + leftover).coerceIn(-cap, cap)
    }

    /**
     * Scale factor for [pull] on an axis of length [sizePx]: the
     * platform curve, half linear and half exponential in the pulled
     * fraction, reaching [MAX_STRETCH] only when the pull equals the
     * whole container.
     */
    fun scale(pull: Float, sizePx: Int): Float {
        if (pull == 0f || sizePx <= 0) return 1f
        val fraction = min(abs(pull) / sizePx, 1f)
        val stretch = 0.016f * fraction + 0.016f * (1f - exp(-8.242f * fraction))
        return 1f + stretch
    }
}

private class StretchOverscrollEffect : OverscrollEffect {
    private var pullX by mutableFloatStateOf(0f)
    private var pullY by mutableFloatStateOf(0f)
    private var flingJobX: Job? = null
    private var flingJobY: Job? = null
    private var containerWidthPx = 0
    private var containerHeightPx = 0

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

        // Only the finger stretches the content here. Fling
        // leftovers settle through the spring in applyToFling, and
        // programmatic
        // scrolls must never leave the content stretched. The
        // leftover is deliberately not reported as consumed, the
        // same contract as the platform effect, so a parent
        // scroller (a sheet being dragged, an outer page) still
        // receives what this container could not use.
        if (source == NestedScrollSource.UserInput) {
            pullX = StretchOverscrollMath.pullBy(pullX, leftover.x, containerWidthPx.toFloat())
            pullY = StretchOverscrollMath.pullBy(pullY, leftover.y, containerHeightPx.toFloat())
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
            // A negligible pull released slowly just ends, with no
            // animation, as on the platform.
            if (abs(remainingVelocity) <= 200f && abs(start) < 8f) {
                setPull(0f)
                return
            }
            // One spring for both endings: released from a drag it
            // carries the finger's speed, and a fling that hits the
            // edge stretches from rest under its leftover velocity
            // before settling back. Stiffness and damping are the
            // platform's (omega 24.657, zeta 0.98).
            Animatable(start).animateTo(
                targetValue = 0f,
                initialVelocity = (remainingVelocity * 4f)
                    .coerceIn(-16_000f, 16_000f),
                animationSpec = spring(dampingRatio = 0.98f, stiffness = 608f)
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
            containerWidthPx = placeable.width
            containerHeightPx = placeable.height
            return layout(placeable.width, placeable.height) {
                placeable.placeWithLayer(0, 0) {
                    val currentPullX = pullX
                    val currentPullY = pullY
                    scaleX = StretchOverscrollMath.scale(currentPullX, widthPx)
                    scaleY = StretchOverscrollMath.scale(currentPullY, heightPx)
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
