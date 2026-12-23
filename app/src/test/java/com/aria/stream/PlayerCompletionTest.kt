package com.aria.stream

import com.aria.stream.extensions.ExtensionEpisodeItem
import com.aria.stream.extensions.ExtensionHost
import com.aria.stream.extensions.ExtensionProviderInfo
import com.aria.stream.mal.MalMatching
import com.aria.stream.utils.PlaybackSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Guards for the player/settings completion pass: extension streams
 * read the one fixed extensions default quality instead of a
 * per-label key that always fell back to 480p, and the automatic
 * quality pick copes with the unlabelled links extensions return.
 */
class PlayerCompletionTest {

    @Test
    fun extensionOriginsMapToTheFixedExtensionsQualityKey() {
        assertEquals(
            "extensions",
            PlaybackSettings.qualitySourceKey("ext:Anime3rb")
        )
        assertEquals(
            "extensions",
            PlaybackSettings.qualitySourceKey("ext:Witanime")
        )
        assertEquals(
            "moviebox",
            PlaybackSettings.qualitySourceKey("moviebox")
        )
        assertTrue("extensions" in PlaybackSettings.qualitySources)
        assertTrue("moviebox" in PlaybackSettings.qualitySources)
        assertEquals("الإضافات", PlaybackSettings.sourceName("extensions"))
    }

    private fun provider(name: String, types: List<String>) =
        ExtensionProviderInfo(
            extensionInternalName = name,
            providerName = name,
            mainUrl = "https://example.com",
            lang = "ar",
            types = types,
            hasMainPage = false,
            hasQuickSearch = false,
            mainPage = emptyList(),
        )

    @Test
    fun malSourceSlotOffersAnimeExtensionsOnly() {
        val providers = listOf(
            provider("Akwam", listOf("TvSeries", "Movie")),
            provider("Anime3rb", listOf("Anime")),
            provider("FilmsOnly", listOf("Movie")),
            provider("LiveOnly", listOf("Live")),
            provider("AnimeWitcher", listOf("AnimeMovie", "OVA")),
        )
        val offered = MalMatching.animeProviders(providers)
            .map { it.providerName }
        // Declared-anime first, series-capable kept, film/live-only
        // never offered; MovieBox is not an extension at all.
        assertEquals(
            listOf("Anime3rb", "AnimeWitcher", "Akwam"),
            offered
        )
    }

    @Test
    fun extensionQualityPickUsesNearestLabelledHeight() {
        // Extension links: heights parsed from link names, one link
        // with no usable label (0) riding along.
        val resolutions = listOf(1080, 720, 480, 0)
        assertEquals(720, PlaybackSettings.chooseResolution(resolutions, 720))
        assertEquals(480, PlaybackSettings.chooseResolution(resolutions, 360))
        assertEquals(1080, PlaybackSettings.chooseResolution(resolutions, 1080))
        // No label at all: the first link, never a pretend 0p choice
        // among labelled ones.
        assertEquals(0, PlaybackSettings.chooseResolution(listOf(0, 0), 720))
        assertEquals(
            480,
            PlaybackSettings.chooseResolution(listOf(0, 480), 720)
        )
    }

    private fun episode(number: Int?, data: String) = ExtensionEpisodeItem(
        data = data,
        name = null,
        season = 1,
        episode = number,
        posterUrl = null,
        description = null,
        date = null,
        runTime = null,
        score = null,
    )

    @Test
    fun unnumberedEpisodesTakeTheirOrderedPosition() {
        val episodes = listOf(
            episode(null, "a"),
            episode(null, "b"),
            episode(null, "c"),
        )
        assertEquals(
            listOf(1, 2, 3),
            ExtensionHost.displayNumbers(episodes)
        )
        // A numbered neighbour keeps its number and is skipped.
        val mixed = listOf(
            episode(2, "a"),
            episode(null, "b"),
            episode(null, "c"),
        )
        assertEquals(
            listOf(2, 3, 4),
            ExtensionHost.displayNumbers(mixed)
        )
    }

    @Test
    fun malPickFallsBackToPositionOnlyForUnnumbered() {
        val unnumbered = listOf(
            episode(null, "a"),
            episode(null, "b"),
            episode(null, "c"),
        )
        assertEquals(
            "b",
            MalMatching.pickEpisode(unnumbered, 2)?.data
        )
        assertNull(MalMatching.pickEpisode(unnumbered, 9))
        // A numbered entry at that position is another episode.
        val numbered = listOf(
            episode(1, "a"),
            episode(2, "b"),
            episode(4, "d"),
        )
        assertNull(MalMatching.pickEpisode(numbered, 3))
        assertEquals("d", MalMatching.pickEpisode(numbered, 4)?.data)
    }
}
