package com.aria.stream.extensions

import com.lagradost.cloudstream3.DubStatus
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.Score
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.addDubStatus
import com.lagradost.cloudstream3.fixUrl
import com.lagradost.cloudstream3.mainPageOf
import com.lagradost.cloudstream3.newAnimeSearchResponse
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.newTvSeriesLoadResponse
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.newExtractorLink
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The factories and defaults an extension links against. */
class CompatLayerTest {

    private class FakeProvider : MainAPI() {
        override var name = "Fake"
        override var mainUrl = "https://example.com"
        override var lang = "ar"
        override val supportedTypes = setOf(TvType.Anime, TvType.TvSeries)
        override val hasMainPage = true
        override val mainPage = mainPageOf(
            "https://example.com/latest" to "Latest",
            "https://example.com/popular" to "Popular",
        )
    }

    @Test
    fun animeSearchResponseFixesUrlAndTracksDubStatus() {
        val provider = FakeProvider()
        val item = provider.newAnimeSearchResponse("Show", "/show/1") {
            posterUrl = "https://example.com/p.jpg"
            year = 2024
            addDubStatus(DubStatus.Subbed, 12)
            addDubStatus(isDub = true, episodes = 10)
        }
        assertEquals("https://example.com/show/1", item.url)
        assertEquals("Fake", item.apiName)
        assertEquals(TvType.Anime, item.type)
        assertEquals(12, item.episodes[DubStatus.Subbed])
        assertEquals(10, item.episodes[DubStatus.Dubbed])
        assertTrue(item.dubStatus!!.containsAll(listOf(DubStatus.Subbed, DubStatus.Dubbed)))
    }

    @Test
    fun fixUrlLeavesAbsoluteAndProtocolRelativeUrls() {
        val provider = FakeProvider()
        assertEquals("https://cdn.example.com/a", provider.fixUrl("//cdn.example.com/a"))
        assertEquals("https://other.com/a", provider.fixUrl("https://other.com/a"))
        assertEquals("https://example.com/a", provider.fixUrl("a"))
        assertEquals("", provider.fixUrl(""))
    }

    @Test
    fun mainPageOfPairsAndHomePageResponse() {
        val provider = FakeProvider()
        assertEquals(2, provider.mainPage.size)
        assertEquals("Latest", provider.mainPage[0].name)
        assertEquals("https://example.com/latest", provider.mainPage[0].data)

        val item = provider.newAnimeSearchResponse("Show", "/show/1")
        val home = newHomePageResponse("Latest", listOf(item))
        assertTrue(home.hasNext)
        assertEquals("Latest", home.items[0].name)
        assertFalse(newHomePageResponse("Empty", emptyList()).hasNext)
    }

    @Test
    fun tvSeriesLoadResponseAndEpisodeFactory() = runBlocking {
        val provider = FakeProvider()
        val episode = provider.newEpisode("/watch/1") {
            name = "Episode 1"
            season = 1
            episode = 1
        }
        assertEquals("https://example.com/watch/1", episode.data)
        val detail = provider.newTvSeriesLoadResponse(
            "Show", "https://example.com/show/1", TvType.Anime, listOf(episode)
        ) {
            plot = "A plot"
            posterUrl = "https://example.com/p.jpg"
        }
        assertEquals("Fake", detail.apiName)
        assertFalse(detail.comingSoon)
        assertEquals(1, detail.getLatestEpisodes()[DubStatus.None])
        val empty = provider.newTvSeriesLoadResponse(
            "Show", "https://example.com/show/2", TvType.Anime, emptyList()
        )
        assertTrue(empty.comingSoon)
    }

    @Test
    fun extractorLinkInfersTypeAndQuality() = runBlocking {
        val hls = newExtractorLink("Fake", "720p", "https://cdn.example.com/v.m3u8") {
            quality = Qualities.P720.value
            referer = "https://example.com/"
        }
        assertEquals(ExtractorLinkType.M3U8, hls.type)
        assertTrue(hls.isM3u8)
        assertEquals(720, hls.quality)
        assertEquals("https://example.com/", hls.getAllHeaders()["referer"])

        val mp4 = newExtractorLink("Fake", "file", "https://cdn.example.com/v.mp4")
        assertEquals(ExtractorLinkType.VIDEO, mp4.type)
        assertEquals(Qualities.Unknown.value, mp4.quality)
    }

    @Test
    fun scoreRoundTrips() {
        val score = Score.from10("8.5")!!
        assertEquals(8.5, score.toDouble(10), 0.001)
        assertEquals("8.5", score.toString())
        assertEquals(85, score.toInt(100))
        assertEquals(null, Score.from10("not a score"))
    }
}
