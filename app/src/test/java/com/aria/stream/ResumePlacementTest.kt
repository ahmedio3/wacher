package com.aria.stream

import com.aria.stream.ui.components.detail.ResumeDirection
import com.aria.stream.ui.components.detail.resumePlacement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The resume button («أكمل من حيث توقفت») shows only while its episode is off
 * screen, and its arrow always faces that episode.
 */
class ResumePlacementTest {

    private fun placement(
        resumeSeason: Int = 2,
        selectedSeason: Int = 2,
        rowTop: Float? = 200f,
        rowHeight: Float = 100f,
        beyondWindow: ResumeDirection? = null,
        wasOnScreen: Boolean = false
    ) = resumePlacement(
        resumeSeason = resumeSeason,
        selectedSeason = selectedSeason,
        rowTop = rowTop,
        rowHeight = rowHeight,
        viewportTop = 0f,
        viewportBottom = 800f,
        beyondWindow = beyondWindow,
        wasOnScreen = wasOnScreen
    )

    @Test
    fun rowFullyOnScreenHidesTheButton() {
        val result = placement(rowTop = 200f)!!
        assertTrue(result.rowOnScreen)
    }

    @Test
    fun rowBelowTheScreenPointsDown() {
        val result = placement(rowTop = 900f)!!
        assertFalse(result.rowOnScreen)
        assertEquals(ResumeDirection.Down, result.direction)
    }

    @Test
    fun rowAboveTheScreenPointsUp() {
        val result = placement(rowTop = -300f)!!
        assertFalse(result.rowOnScreen)
        assertEquals(ResumeDirection.Up, result.direction)
    }

    @Test
    fun earlierSeasonPointsRightAndLaterSeasonPointsLeft() {
        val earlier = placement(resumeSeason = 1, selectedSeason = 3, rowTop = null)!!
        assertFalse(earlier.rowOnScreen)
        assertEquals(ResumeDirection.Right, earlier.direction)

        val later = placement(resumeSeason = 4, selectedSeason = 3, rowTop = null)!!
        assertFalse(later.rowOnScreen)
        assertEquals(ResumeDirection.Left, later.direction)
    }

    @Test
    fun rowPastTheLoadedWindowPointsDown() {
        val result = placement(rowTop = null, beyondWindow = ResumeDirection.Down)!!
        assertFalse(result.rowOnScreen)
        assertEquals(ResumeDirection.Down, result.direction)
    }

    @Test
    fun unknownRowPositionKeepsTheLastAnswer() {
        assertNull(placement(rowTop = null))
    }

    @Test
    fun rowBarelyPeekingFromTheBottomStillShowsTheButton() {
        // 20 of 100px visible at the bottom edge: not really on screen yet.
        val result = placement(rowTop = 780f)!!
        assertFalse(result.rowOnScreen)
        assertEquals(ResumeDirection.Down, result.direction)
    }

    @Test
    fun rowBarelyPeekingFromTheTopPointsUp() {
        val result = placement(rowTop = -80f)!!
        assertFalse(result.rowOnScreen)
        assertEquals(ResumeDirection.Up, result.direction)
    }

    @Test
    fun edgeDeadBandKeepsThePreviousState() {
        // Half the row visible: neither clearly on nor off screen, so the
        // button keeps whatever it was doing instead of flickering.
        assertTrue(placement(rowTop = 750f, wasOnScreen = true)!!.rowOnScreen)
        assertFalse(placement(rowTop = 750f, wasOnScreen = false)!!.rowOnScreen)
    }
}
