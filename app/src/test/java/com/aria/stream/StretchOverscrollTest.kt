package com.aria.stream

import com.aria.stream.ui.theme.StretchOverscrollMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The stretch overscroll backport for Android below 12: pulling at
 * an edge elongates the content with rubber-band resistance, and
 * dragging back relaxes it at the same rate before real scrolling
 * resumes, so the content never jumps.
 */
class StretchOverscrollTest {

    @Test
    fun pullIsDampedAndResistsMoreAsItGrows() {
        val first = StretchOverscrollMath.pullBy(0f, 100f)
        assertEquals(38f, first, 0.01f)
        val second = StretchOverscrollMath.pullBy(first, 100f)
        assertTrue(second > first)
        assertTrue(second - first < first)
    }

    @Test
    fun pullNeverPassesTheCap() {
        var pull = 0f
        repeat(200) { pull = StretchOverscrollMath.pullBy(pull, 500f) }
        assertTrue(pull <= StretchOverscrollMath.MAX_PULL_PX)
        var negative = 0f
        repeat(200) { negative = StretchOverscrollMath.pullBy(negative, -500f) }
        assertTrue(negative >= -StretchOverscrollMath.MAX_PULL_PX)
    }

    @Test
    fun relaxingConsumesDeltaUntilPullIsGoneThenHandsOver() {
        // Pull of 38px needs 100px of opposite drag to relax fully.
        val (partialPull, partialConsumed) = StretchOverscrollMath.relax(38f, -40f)
        assertEquals(38f - 40f * StretchOverscrollMath.DAMPING, partialPull, 0.01f)
        assertEquals(-40f, partialConsumed, 0.01f)

        val (zeroPull, consumed) = StretchOverscrollMath.relax(38f, -160f)
        assertEquals(0f, zeroPull, 0.01f)
        // Only 100px went into relaxing; the other 60px scroll.
        assertEquals(-100f, consumed, 0.01f)
    }

    @Test
    fun sameDirectionDragDoesNotRelax() {
        val (pull, consumed) = StretchOverscrollMath.relax(38f, 50f)
        assertEquals(38f, pull, 0.01f)
        assertEquals(0f, consumed, 0.01f)
    }

    @Test
    fun scaleGrowsWithPullAndIsCapped() {
        assertEquals(1f, StretchOverscrollMath.scale(0f, 2000, 0.085f), 0.0001f)
        val small = StretchOverscrollMath.scale(50f, 2000, 0.085f)
        val large = StretchOverscrollMath.scale(150f, 2000, 0.085f)
        assertTrue(small > 1f)
        assertTrue(large > small)
        assertEquals(
            1f + 0.085f,
            StretchOverscrollMath.scale(10_000f, 2000, 0.085f),
            0.0001f
        )
        // A short container stretches by the same fraction cap, not
        // by an unbounded amount.
        assertEquals(
            1f + 0.07f,
            StretchOverscrollMath.scale(10_000f, 300, 0.07f),
            0.0001f
        )
    }

    @Test
    fun flingPeakFollowsDirectionAndIsCapped() {
        assertEquals(0f, StretchOverscrollMath.flingPeak(0f), 0.01f)
        assertTrue(StretchOverscrollMath.flingPeak(3000f) > 0f)
        assertTrue(StretchOverscrollMath.flingPeak(-3000f) < 0f)
        assertEquals(150f, StretchOverscrollMath.flingPeak(100_000f), 0.01f)
        assertEquals(-150f, StretchOverscrollMath.flingPeak(-100_000f), 0.01f)
    }
}
