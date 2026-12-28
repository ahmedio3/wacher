package com.aria.stream

import com.aria.stream.data.local.ContinueWatchingItem
import com.aria.stream.ui.viewmodel.NextEpisode
import com.aria.stream.ui.viewmodel.SeasonEpisodes
import com.aria.stream.ui.viewmodel.nextEpisodeEntry
import com.aria.stream.ui.viewmodel.resolveNextEpisode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Crossing a season boundary: the shelf used to invent episode
 * N+1 past every finale, and the player's next button vanished
 * there even when the next season was already loaded.
 */
class NextEpisodeResolverTest {

    private fun resolve(
        season: Int,
        episode: Int,
        catalog: List<SeasonEpisodes>,
        endKnown: Boolean = true
    ) = resolveNextEpisode(season, episode, catalog, endKnown)

    @Test
    fun midSeasonAdvancesWithinSeason() {
        val catalog = listOf(SeasonEpisodes(1, listOf(1, 2, 3)))
        assertEquals(NextEpisode.Found(1, 2), resolve(1, 1, catalog))
    }

    @Test
    fun numberingGapIsSkippedNotInvented() {
        val catalog = listOf(SeasonEpisodes(1, listOf(1, 2, 4)))
        assertEquals(NextEpisode.Found(1, 4), resolve(1, 2, catalog))
    }

    @Test
    fun finaleCrossesToNextSeasonFirstEpisode() {
        val catalog = listOf(
            SeasonEpisodes(1, listOf(1, 2)),
            SeasonEpisodes(2, listOf(1, 2))
        )
        assertEquals(NextEpisode.Found(2, 1), resolve(1, 2, catalog))
    }

    @Test
    fun nextSeasonNeedNotStartAtOneAndEmptySeasonsAreSkipped() {
        val catalog = listOf(
            SeasonEpisodes(1, listOf(12)),
            SeasonEpisodes(2, emptyList()),
            SeasonEpisodes(3, listOf(5, 6))
        )
        assertEquals(NextEpisode.Found(3, 5), resolve(1, 12, catalog))
    }

    @Test
    fun seriesFinaleIsTheEndWhenCatalogIsComplete() {
        val catalog = listOf(SeasonEpisodes(2, listOf(1, 2)))
        assertEquals(NextEpisode.EndOfSeries, resolve(2, 2, catalog))
    }

    @Test
    fun partialCatalogNeverClaimsTheEnd() {
        val catalog = listOf(SeasonEpisodes(1, listOf(1, 2)))
        assertEquals(
            NextEpisode.Unknown,
            resolve(1, 2, catalog, endKnown = false)
        )
        assertEquals(
            NextEpisode.Unknown,
            resolve(1, 2, emptyList(), endKnown = true)
        )
    }

    @Test
    fun specialsNeverCrossInEitherDirection() {
        val catalog = listOf(
            SeasonEpisodes(0, listOf(1, 2)),
            SeasonEpisodes(1, listOf(1, 2))
        )
        assertEquals(NextEpisode.Found(0, 2), resolve(0, 1, catalog))
        assertEquals(NextEpisode.EndOfSeries, resolve(0, 2, catalog))
        assertEquals(NextEpisode.EndOfSeries, resolve(1, 2, catalog))
    }

    @Test
    fun unsortedDuplicateCatalogIsNormalised() {
        val catalog = listOf(
            SeasonEpisodes(2, listOf(2, 1, 1)),
            SeasonEpisodes(1, listOf(3, 1, 2, 2))
        )
        assertEquals(NextEpisode.Found(2, 1), resolve(1, 3, catalog))
    }

    @Test
    fun shelfEntryFollowsResolverAcrossSeasons() {
        val finished = ContinueWatchingItem(
            id = "123-s1-e12",
            parentId = "123",
            title = "Show",
            mediaType = "tv",
            season = 1,
            episode = 12,
            positionMs = 1_300_000L,
            durationMs = 1_440_000L,
            updatedAt = 1L
        )
        val crossed = nextEpisodeEntry(
            finished, nowMs = 99L, next = NextEpisode.Found(2, 1)
        )!!
        assertEquals("123-s2-e1", crossed.id)
        assertEquals(2, crossed.season)
        assertEquals(1, crossed.episode)
        // A series finale leaves no entry at all.
        assertNull(
            nextEpisodeEntry(finished, nowMs = 99L, next = NextEpisode.EndOfSeries)
        )
        // An unknown catalog keeps the old forward pointer.
        val legacy = nextEpisodeEntry(
            finished, nowMs = 99L, next = NextEpisode.Unknown
        )!!
        assertEquals("123-s1-e13", legacy.id)
    }
}
