package com.aria.stream

import com.aria.stream.data.remote.AniSkipInterval
import com.aria.stream.data.remote.AniSkipResponse
import com.aria.stream.data.remote.AniSkipResult
import com.aria.stream.data.remote.SkipSegments
import com.aria.stream.data.remote.toIntroDbResponse
import com.aria.stream.extensions.toDetailItem
import com.lagradost.cloudstream3.AnimeLoadResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.LoadResponse.Companion.addImdbId
import com.lagradost.cloudstream3.LoadResponse.Companion.addMalId
import com.lagradost.cloudstream3.LoadResponse.Companion.getImdbId
import com.lagradost.cloudstream3.LoadResponse.Companion.getMalId
import com.lagradost.cloudstream3.TvType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AniSkipTest {

    private fun result(type: String, start: Double, end: Double) =
        AniSkipResult(
            interval = AniSkipInterval(startTime = start, endTime = end),
            skipType = type
        )

    @Test
    fun `op and ed become intro and credits in milliseconds`() {
        // Measured live: Attack on Titan (MAL 16498) episode 1.
        val mapped = AniSkipResponse(
            found = true,
            results = listOf(
                result("op", 128.406, 218.406),
                result("ed", 1342.795, 1430.616)
            )
        ).toIntroDbResponse(episode = 1)

        assertEquals(128_406L, mapped?.intro?.single()?.startMs)
        assertEquals(218_406L, mapped?.intro?.single()?.endMs)
        assertEquals(1_342_795L, mapped?.credits?.single()?.startMs)
        assertEquals(1_430_616L, mapped?.credits?.single()?.endMs)
        assertNull(mapped?.recap)
        assertEquals(1, mapped?.episode)
    }

    @Test
    fun `mixed variants fill in only when the plain segment is absent`() {
        val mixedOnly = AniSkipResponse(
            found = true,
            results = listOf(
                result("mixed-op", 10.0, 100.0),
                result("mixed-ed", 1300.0, 1390.0)
            )
        ).toIntroDbResponse(episode = 2)
        assertEquals(10_000L, mixedOnly?.intro?.single()?.startMs)
        assertEquals(1_300_000L, mixedOnly?.credits?.single()?.startMs)

        val both = AniSkipResponse(
            found = true,
            results = listOf(
                result("mixed-op", 10.0, 100.0),
                result("op", 120.0, 210.0),
                result("mixed-ed", 1300.0, 1390.0),
                result("ed", 1320.0, 1410.0)
            )
        ).toIntroDbResponse(episode = 2)
        assertEquals(120_000L, both?.intro?.single()?.startMs)
        assertEquals(1_320_000L, both?.credits?.single()?.startMs)
    }

    @Test
    fun `recap maps to recap`() {
        val mapped = AniSkipResponse(
            found = true,
            results = listOf(result("recap", 0.0, 75.5))
        ).toIntroDbResponse(episode = 3)

        assertEquals(0L, mapped?.recap?.single()?.startMs)
        assertEquals(75_500L, mapped?.recap?.single()?.endMs)
        assertNull(mapped?.intro)
        assertNull(mapped?.credits)
    }

    @Test
    fun `nothing found or nothing usable is null`() {
        // Measured live: Mashle (MAL 44511) episode 1 answers 404, which
        // reaches the mapping as a failed call; a found=false body and a
        // backwards interval must not invent a segment either.
        assertNull(
            AniSkipResponse(found = false, results = emptyList())
                .toIntroDbResponse(episode = 1)
        )
        assertNull(
            AniSkipResponse(
                found = true,
                results = listOf(result("op", 200.0, 100.0))
            ).toIntroDbResponse(episode = 1)
        )
        assertNull(
            AniSkipResponse(found = true, results = null)
                .toIntroDbResponse(episode = 1)
        )
    }

    @Test
    fun `stored timings expire after ninety days`() {
        val now = 1_000_000_000_000L
        val day = 24L * 60 * 60 * 1000
        assertTrue(SkipSegments.isFresh(now - 89 * day, now))
        assertTrue(!SkipSegments.isFresh(now - 91 * day, now))
        assertTrue(!SkipSegments.isFresh(0L, now))
    }

    @Test
    fun `syncData prefixes are distinct and ids do not overwrite each other`() {
        val prefixes = listOf(
            LoadResponse.malIdPrefix,
            LoadResponse.kitsuIdPrefix,
            LoadResponse.aniListIdPrefix,
            LoadResponse.simklIdPrefix,
            LoadResponse.imdbIdPrefix
        )
        assertTrue(prefixes.all { it.isNotBlank() })
        assertEquals(prefixes.size, prefixes.toSet().size)

        val detail = AnimeLoadResponse(
            name = "Attack on Titan",
            url = "https://example.com/aot",
            apiName = "test",
            type = TvType.Anime
        )
        detail.addMalId(16498)
        detail.addImdbId("tt2560140")
        assertEquals("16498", detail.getMalId())
        assertEquals("tt2560140", detail.getImdbId())
        // And the host model the player reads carries the MAL id across.
        assertEquals(16498, detail.toDetailItem().malId)
    }
}
