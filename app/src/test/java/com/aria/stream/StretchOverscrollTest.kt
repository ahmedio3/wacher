package com.aria.stream

import com.aria.stream.ui.theme.StretchOverscrollMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The stretch overscroll backport for Android below 12: pulling at
 * an edge elongates the content on the platform's own curve (at
 * most 3.2% of the container), and dragging back relaxes it at
 * face value before real scrolling resumes, so the content never
 * jumps.
 */
class StretchOverscrollTest {

    @Test
    fun pullAccumulatesAtFaceValue() {
        assertEquals(100f, StretchOverscrollMath.pullBy(0f, 100f, 2000f), 0.01f)
        assertEquals(250f, StretchOverscrollMath.pullBy(100f, 150f, 2000f), 0.01f)
        assertEquals(-100f, StretchOverscrollMath.pullBy(0f, -100f, 2000f), 0.01f)
    }

    @Test
    fun pullNeverPassesTheContainerLength() {
        var pull = 0f
        repeat(200) { pull = StretchOverscrollMath.pullBy(pull, 500f, 2000f) }
        assertEquals(2000f, pull, 0.01f)
        var negative = 0f
        repeat(200) { negative = StretchOverscrollMath.pullBy(negative, -500f, 300f) }
        assertEquals(-300f, negative, 0.01f)
    }

    @Test
    fun relaxingConsumesDeltaUntilPullIsGoneThenHandsOver() {
        val (partialPull, partialConsumed) = StretchOverscrollMath.relax(100f, -40f)
        assertEquals(60f, partialPull, 0.01f)
        assertEquals(-40f, partialConsumed, 0.01f)

        val (zeroPull, consumed) = StretchOverscrollMath.relax(100f, -160f)
        assertEquals(0f, zeroPull, 0.01f)
        // Only 100px went into relaxing; the other 60px scroll.
        assertEquals(-100f, consumed, 0.01f)
    }

    @Test
    fun sameDirectionDragDoesNotRelax() {
        val (pull, consumed) = StretchOverscrollMath.relax(100f, 50f)
        assertEquals(100f, pull, 0.01f)
        assertEquals(0f, consumed, 0.01f)
    }

    @Test
    fun scaleFollowsThePlatformCurveAndCapsAtThreePointTwoPercent() {
        assertEquals(1f, StretchOverscrollMath.scale(0f, 2000), 0.0001f)
        // A pull of 5% of the container stretches by about 0.62%,
        // not the several percent a linear gain would give.
        val small = StretchOverscrollMath.scale(100f, 2000)
        assertEquals(1.0062f, small, 0.0005f)
        val large = StretchOverscrollMath.scale(800f, 2000)
        assertTrue(large > small)
        // Pulling the whole container length reaches the cap, and
        // pulling further never passes it.
        assertEquals(
            1f + StretchOverscrollMath.MAX_STRETCH,
            StretchOverscrollMath.scale(2000f, 2000),
            0.0001f
        )
        assertEquals(
            1f + StretchOverscrollMath.MAX_STRETCH,
            StretchOverscrollMath.scale(10_000f, 2000),
            0.0001f
        )
        // A short container caps at the same fraction.
        assertEquals(
            1f + StretchOverscrollMath.MAX_STRETCH,
            StretchOverscrollMath.scale(10_000f, 300),
            0.0001f
        )
    }
}
