package com.aria.stream

import com.aria.stream.ui.components.moviebox.downloadSheetEligibleIds
import com.aria.stream.ui.screens.keepScreenOn
import com.aria.stream.ui.viewmodel.pausedForNetworkAfterCheck
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.4.42 guards: the five high-impact fixes that ship before any file
 * splitting. The three with a pure decision in them are pinned here; the
 * stream-origin reset and the inverted offline message are wiring inside
 * composables and are covered by device testing.
 */
class HighImpactFixes142Test {

    @Test
    fun selectAllInSingleEpisodeModeTicksOnlyTheShownEpisode() {
        // Sheet opened for episode 25, chunk 21..30 loaded, all eligible.
        val chunk = (21..30).toList()
        assertEquals(
            listOf(25),
            downloadSheetEligibleIds(chunk, episodeInfo = 25, qualityEligibleIds = chunk)
        )
    }

    @Test
    fun selectAllInSeasonModeTicksEveryEligibleEpisode() {
        val chunk = (1..10).toList()
        assertEquals(
            chunk,
            downloadSheetEligibleIds(chunk, episodeInfo = null, qualityEligibleIds = chunk)
        )
        assertEquals(
            chunk,
            downloadSheetEligibleIds(chunk, episodeInfo = 0, qualityEligibleIds = chunk)
        )
    }

    @Test
    fun selectAllRespectsQualityAndDownloadedFiltering() {
        // Only episodes 3 and 25 have the chosen quality and are not
        // downloaded yet; single-episode mode still narrows to the shown one.
        val chunk = (21..30).toList()
        assertEquals(
            listOf(25),
            downloadSheetEligibleIds(chunk, episodeInfo = 25, qualityEligibleIds = listOf(3, 25))
        )
        assertEquals(
            emptyList<Int>(),
            downloadSheetEligibleIds(chunk, episodeInfo = 26, qualityEligibleIds = listOf(25))
        )
    }

    @Test
    fun queueHoldReleasesWhenNetworkIsBack() {
        // The stuck-queue case: the hold was set during a short outage and
        // the network returned before any collector emission could clear it.
        // A queue check (manual resume included) must release it.
        assertFalse(pausedForNetworkAfterCheck(isOnline = true))
        assertTrue(pausedForNetworkAfterCheck(isOnline = false))
    }

    @Test
    fun screenStaysAwakeOnlyWhilePlayingOrBuffering() {
        assertTrue(keepScreenOn(isPlaying = true, isBuffering = false))
        assertTrue(keepScreenOn(isPlaying = false, isBuffering = true))
        assertTrue(keepScreenOn(isPlaying = true, isBuffering = true))
        // Paused and forgotten: the screen may sleep.
        assertFalse(keepScreenOn(isPlaying = false, isBuffering = false))
    }
}
