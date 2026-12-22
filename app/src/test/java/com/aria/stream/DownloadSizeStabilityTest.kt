package com.aria.stream

import com.aria.stream.utils.DownloadProgressTracker
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.4.4 guards: a download's displayed total size locks on the first
 * credible value and does not jump while the downloaded bytes grow, the
 * way the per-second re-estimate made it jump in Ahmed's video
 * (493 -> 591 -> 582 -> 565 -> 538 MB on one episode).
 */
class DownloadSizeStabilityTest {

    private val mb = 1024L * 1024L

    @Test
    fun fluctuatingEstimatesNeverMoveTheLockedTotal() {
        val tracker = DownloadProgressTracker()
        // The video's own sequence: downloaded grows, estimate jumps.
        val samples = listOf(
            8L to 493L, 10L to 591L, 11L to 582L, 13L to 565L, 14L to 538L, 16L to 538L
        )
        val totals = samples.map { (downloaded, estimate) ->
            tracker.update(downloaded * mb, estimate * mb, 0).totalBytes
        }
        assertTrue(totals.all { it == 493L * mb })
    }

    @Test
    fun declaredSizeLocksBeforeAnyEstimate() {
        val tracker = DownloadProgressTracker(initialTotal = 540L * mb)
        val display = tracker.update(10L * mb, 591L * mb, 2)
        assertEquals(540L * mb, display.totalBytes)
        assertEquals(1, display.progress)
    }

    @Test
    fun unknownTotalStaysUnknownUntilCredible() {
        val tracker = DownloadProgressTracker()
        val early = tracker.update(3L * mb, 0L, 4)
        assertEquals(0L, early.totalBytes)
        // Progress still moves, by finished segments.
        assertEquals(4, early.progress)
        val locked = tracker.update(30L * mb, 540L * mb, 6)
        assertEquals(540L * mb, locked.totalBytes)
    }

    @Test
    fun progressAndDownloadedNeverGoBackwards() {
        val tracker = DownloadProgressTracker(initialTotal = 500L * mb)
        val first = tracker.update(100L * mb, 500L * mb, 20)
        // A retry re-reporting fewer bytes must not rewind the row.
        val second = tracker.update(90L * mb, 700L * mb, 10)
        assertEquals(first.downloadedBytes, second.downloadedBytes)
        assertTrue(second.progress >= first.progress)
    }

    @Test
    fun provenWrongTotalCorrectsOnceQuietly() {
        val tracker = DownloadProgressTracker(initialTotal = 100L * mb)
        // Downloaded bytes pass the locked total: one correction to the
        // fresh estimate.
        val corrected = tracker.update(120L * mb, 540L * mb, 90)
        assertEquals(540L * mb, corrected.totalBytes)
        // Later estimates are ignored again.
        val after = tracker.update(200L * mb, 600L * mb, 40)
        assertEquals(540L * mb, after.totalBytes)
        assertTrue(after.progress < 100)
    }

    @Test
    fun progressCapsBelowCompleteWhileDownloading() {
        val tracker = DownloadProgressTracker(initialTotal = 100L * mb)
        val display = tracker.update(100L * mb, 100L * mb, 100)
        assertEquals(99, display.progress)
    }
}
