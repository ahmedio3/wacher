package com.aria.stream

import com.aria.stream.ui.components.navigation.malBadgeLabel
import com.aria.stream.ui.viewmodel.isCurrentSearch
import com.aria.stream.ui.viewmodel.resolveSearchMode
import com.aria.stream.ui.viewmodel.searchDebounceMillis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Instant search guards: the typing pause per entry, the stale-answer
 * check that keeps an older query/mode from publishing, and the MAL
 * poster badge rule.
 */
class SearchInstantTest {

    @Test
    fun catalogsSearchAfterAShortPauseExtensionsWaitLonger() {
        assertEquals(300L, searchDebounceMillis("mal"))
        assertEquals(300L, searchDebounceMillis("tmdb"))
        assertEquals(300L, searchDebounceMillis("moviebox"))
        assertEquals(500L, searchDebounceMillis("ext:Anime3rb"))
    }

    private fun current(
        query: String = "naruto",
        mode: String = "mal",
        tab: String = "all",
        generation: Int = 3
    ) = isCurrentSearch(
        capturedQuery = "naruto",
        capturedMode = "mal",
        capturedTab = "all",
        currentQuery = query,
        currentMode = mode,
        currentTab = tab,
        capturedGeneration = 3,
        currentGeneration = generation
    )

    @Test
    fun answerPublishesOnlyForTheCurrentQueryAndMode() {
        assertTrue(current())
        assertFalse(current(query = "naruto shippuden"))
        assertFalse(current(mode = "tmdb"))
        assertFalse(current(mode = "ext:Anime3rb"))
        // A newer search or a clear invalidates even the same query+mode.
        assertFalse(current(generation = 4))
    }

    @Test
    fun movieBoxTabIsPartOfTheGuard() {
        assertTrue(
            isCurrentSearch(
                capturedQuery = "dune", capturedMode = "moviebox",
                capturedTab = "movie_tv", currentQuery = "dune",
                currentMode = "moviebox", currentTab = "movie_tv",
                capturedGeneration = 1, currentGeneration = 1
            )
        )
        assertFalse(
            isCurrentSearch(
                capturedQuery = "dune", capturedMode = "moviebox",
                capturedTab = "movie_tv", currentQuery = "dune",
                currentMode = "moviebox", currentTab = "all",
                capturedGeneration = 1, currentGeneration = 1
            )
        )
        // Other entries have no tabs, so the tab value cannot block them.
        assertTrue(current(tab = "movie_tv"))
    }

    @Test
    fun deletedExtensionModeFallsBackOnlyAfterLoadSettles() {
        // Gone provider, load settled: TMDB, so a recent search for a
        // deleted extension cannot loop on an impossible retry.
        assertEquals(
            "tmdb",
            resolveSearchMode("ext:Gone", loadFinished = true, listOf("Alive")),
        )
        // Still loading: the saved choice is not judged yet.
        assertEquals(
            "ext:Gone",
            resolveSearchMode("ext:Gone", loadFinished = false, emptyList()),
        )
        // Present provider and built-in entries pass through.
        assertEquals(
            "ext:Alive",
            resolveSearchMode("ext:Alive", loadFinished = true, listOf("Alive")),
        )
        assertEquals(
            "moviebox",
            resolveSearchMode("moviebox", loadFinished = true, emptyList()),
        )
        assertEquals(
            "tmdb",
            resolveSearchMode("nonsense", loadFinished = true, emptyList()),
        )
    }

    @Test
    fun malBadgeOnlyForDistinguishingTypes() {
        assertNull(malBadgeLabel("TV"))
        assertNull(malBadgeLabel(null))
        assertNull(malBadgeLabel(""))
        assertNull(malBadgeLabel("CM"))
        assertEquals("فيلم", malBadgeLabel("Movie"))
        assertEquals("OVA", malBadgeLabel("OVA"))
        assertEquals("ONA", malBadgeLabel("ONA"))
        assertEquals("خاص", malBadgeLabel("Special"))
        assertEquals("موسيقى", malBadgeLabel("Music"))
        assertEquals("فيلم", malBadgeLabel(" movie "))
    }
}
