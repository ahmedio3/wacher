package com.aria.stream

import com.aria.stream.data.local.ContinueWatchingItem
import com.aria.stream.ui.viewmodel.nextEpisodeEntry
import com.aria.stream.ui.viewmodel.shapeContinueWatching
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The shelf rules behind Ahmed's vanishing-work report: finishing
 * episode 5 then opening 6 must keep the work on the shelf.
 */
class ContinueWatchingShelfTest {

    private fun episode(
        number: Int,
        positionMs: Long,
        durationMs: Long,
        updatedAt: Long = number.toLong()
    ) = ContinueWatchingItem(
        id = "ext_mal16498-s1-e$number",
        parentId = "ext_mal16498",
        title = "Shingeki no Kyojin",
        mediaType = "tv",
        season = 1,
        episode = number,
        positionMs = positionMs,
        durationMs = durationMs,
        updatedAt = updatedAt
    )

    @Test
    fun finishedEpisodeLeavesNextEpisodeUnstarted() {
        val finished = episode(5, positionMs = 1_300_000L, durationMs = 1_440_000L)
            .copy(
                imagePath = "still-episode-5.jpg",
                localFilePath = "/downloads/episode-5.mp4",
                posterPath = "series-poster.jpg"
            )
        val next = nextEpisodeEntry(finished, nowMs = 99L)!!
        // The next episode inherits neither the finished episode's
        // still nor its file; the series poster stays.
        assertEquals("", next.imagePath)
        assertEquals("", next.localFilePath)
        assertEquals("series-poster.jpg", next.posterPath)
        assertEquals(6, next.episode)
        assertEquals("ext_mal16498-s1-e6", next.id)
        assertEquals(0L, next.positionMs)
        assertEquals(0L, next.durationMs)
        // And the shelf keeps it instead of filtering it away.
        assertEquals(listOf(next), shapeContinueWatching(listOf(next)))
    }

    @Test
    fun justOpenedEpisodeIsKeptBeforeFiveSeconds() {
        val opened = episode(6, positionMs = 3_000L, durationMs = 0L)
        assertEquals(listOf(opened), shapeContinueWatching(listOf(opened)))
    }

    @Test
    fun unknownDurationWithLongPositionIsKept() {
        val playing = episode(6, positionMs = 600_000L, durationMs = 0L)
        assertEquals(listOf(playing), shapeContinueWatching(listOf(playing)))
    }

    @Test
    fun finishedEntryItselfStillLeavesTheShelf() {
        val finished = episode(5, positionMs = 1_300_000L, durationMs = 1_440_000L)
        assertTrue(shapeContinueWatching(listOf(finished)).isEmpty())
    }

    @Test
    fun oneEntryPerSeriesNewestFirst() {
        val older = episode(5, 100_000L, 1_440_000L, updatedAt = 1L)
        val newer = episode(6, 0L, 0L, updatedAt = 2L)
        assertEquals(
            listOf(newer),
            shapeContinueWatching(listOf(older, newer))
        )
    }
}
