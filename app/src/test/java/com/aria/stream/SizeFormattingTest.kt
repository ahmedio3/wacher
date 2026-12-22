package com.aria.stream

import com.aria.stream.utils.formatBytes
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 1.4.41: the download sheet showed a larger size than the running
 * download for the same file. Both read the same declared byte count from
 * MovieBox, but the sheet divided by 1000 (910MB) while the download
 * divided by 1024 (868.3MB) — about 5% apart, 7% at gigabyte scale. One
 * shared formatter now serves both, so these are the numbers a user sees
 * before and during a download alike. Byte counts are real values the
 * MovieBox API returned on 2026-12-22.
 */
class SizeFormattingTest {

    @Test
    fun episodeSizeMatchesWhatTheDownloadShows() {
        // Breaking Bad S1E1 1080p, declared 910,432,842 bytes.
        assertEquals("868.3MB", formatBytes(910_432_842L))
        // Same episode at 720p and 480p.
        assertEquals("393.8MB", formatBytes(412_950_080L))
        assertEquals("230.4MB", formatBytes(241_598_144L))
    }

    @Test
    fun movieSizeMatchesWhatTheDownloadShows() {
        // Dune 1080p, declared 1,162,483,180 bytes (sheet used to say 1.2GB).
        assertEquals("1.1GB", formatBytes(1_162_483_180L))
        assertEquals("665.3MB", formatBytes(697_609_308L))
    }
}
