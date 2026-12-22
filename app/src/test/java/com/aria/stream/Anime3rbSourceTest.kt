package com.aria.stream

import com.aria.stream.data.remote.anime3rb.Anime3rbSource
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * A3R (1.4.43): the declarative rules and the fixed engine that reads
 * them. The site itself cannot be reached from CI (Cloudflare answers
 * datacenter IPs with a challenge), so these pin the engine against
 * synthetic pages shaped like the provider's; live extraction is proven
 * on the phone.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Anime3rbSourceTest {

    private fun bundledRulesText(): String {
        val candidates = listOf(
            File("src/main/assets/source-rules/anime3rb.json"),
            File("app/src/main/assets/source-rules/anime3rb.json")
        )
        return candidates.first { it.isFile }.readText()
    }

    private fun rules(): Anime3rbSource.Rules =
        Anime3rbSource.parseRules(bundledRulesText())
            ?: error("bundled Anime3rb rules must parse")

    @Test
    fun bundledRulesParse() {
        val rules = rules()
        assertEquals(2026122301L, rules.version)
        assertEquals("https://anime3rb.com", rules.baseUrl)
        assertEquals("https://anime3rb.com", rules.searchHeaders["Origin"])
        assertEquals("https://video.vid3rb.com/", rules.player.streamHeaders["Referer"])
    }

    @Test
    fun unsafeOrForeignRulesAreRejected() {
        fun mutated(change: (JSONObject) -> Unit): String {
            val root = JSONObject(bundledRulesText())
            change(root)
            return root.toString()
        }

        assertNull(Anime3rbSource.parseRules(mutated { it.put("schema", 2) }))
        assertNull(Anime3rbSource.parseRules(mutated { it.put("source", "other") }))
        assertNull(
            Anime3rbSource.parseRules(
                mutated { it.put("baseUrl", "http://anime3rb.com") }
            )
        )
        assertNull(
            Anime3rbSource.parseRules(
                mutated { it.put("baseUrl", "https://127.0.0.1") }
            )
        )
        assertNull(
            Anime3rbSource.parseRules(
                mutated {
                    it.getJSONObject("searchHeaders").put("Cookie", "session=secret")
                }
            )
        )
        assertNull(
            Anime3rbSource.parseRules(
                mutated {
                    it.getJSONObject("search").put("resultSelector", "a[")
                }
            )
        )
        assertNull(
            Anime3rbSource.parseRules(
                mutated {
                    it.getJSONObject("player")
                        .put("urlPattern", "(?=https://)vid3rb")
                }
            )
        )
        assertNull(
            Anime3rbSource.parseRules(
                mutated {
                    it.getJSONObject("details").put("episodePath", "/episode/{slug}")
                }
            )
        )
    }

    @Test
    fun livewireSearchCardsParse() {
        val html = """
            <div>
              <a class="simple-title-card" href="/titles/one-piece">
                <img src="https://anime3rb.com/poster.jpg">
                <h4>One Piece</h4>
                <span class="badge">TV</span>
                <span>1100 حلقة</span>
              </a>
              <a class="simple-title-card" href="/titles/one-piece-film-red">
                <h4>One Piece Film Red</h4>
                <span class="badge">Movie</span>
              </a>
            </div>
        """.trimIndent()

        val hits = Anime3rbSource.parseSearchHtml(
            html, rules(), fallback = false, query = "One Piece"
        )

        assertEquals(listOf("one-piece", "one-piece-film-red"), hits.map { it.slug })
        assertEquals("TV", hits[0].type)
        assertEquals(1100, hits[0].episodes)
        assertEquals("Movie", hits[1].type)
        assertTrue(hits[0].titles.contains("one piece"))
    }

    @Test
    fun fallbackSearchDropsUnrelatedCards() {
        val html = """
            <main>
              <a href="/titles/naruto"><h4>Naruto</h4><h5>ناروتو</h5></a>
              <a href="/titles/bleach"><h4>Bleach</h4><h5>بليتش</h5></a>
              <a href="/titles/list"><h4>All titles</h4></a>
            </main>
        """.trimIndent()

        val hits = Anime3rbSource.parseSearchHtml(
            html, rules(), fallback = true, query = "Naruto"
        )

        assertEquals(listOf("naruto"), hits.map { it.slug })
    }

    @Test
    fun detailsEpisodeNumbersParse() {
        val html = """
            <h1>Naruto بترجمة عربية</h1>
            <h2>ناروتو</h2>
            <div class="video-list">
              <a href="/episode/naruto/1">الحلقة 1</a>
              <a href="/episode/naruto/2">الحلقة 2</a>
              <a href="/episode/naruto/2">الحلقة 2</a>
            </div>
        """.trimIndent()

        val details = Anime3rbSource.parseDetails(html, rules())

        assertEquals("Naruto", details.title)
        assertEquals("ناروتو", details.altTitle)
        assertEquals(setOf(1, 2), details.episodeNumbers)
    }

    @Test
    fun playerUrlExtractionUnescapes() {
        val html = """
            <script>
              var video_url = "https:\/\/video.vid3rb.com\/player\/abc123?x=1&amp;y=2";
            </script>
        """.trimIndent()

        assertEquals(
            "https://video.vid3rb.com/player/abc123?x=1&y=2",
            Anime3rbSource.extractPlayerUrl(html, rules())
        )
    }

    @Test
    fun playerSourcesKeepThreeQualitiesInPreferenceOrder() {
        val html = """
            <script>
              var video_sources = [
                {"src":"https://cdn.example.com/ep-1080.mp4","label":"1080p","res":1080,"premium":false},
                {"src":"https://cdn.example.com/ep-480.mp4","label":"480p","res":480,"premium":false},
                {"src":"https://cdn.example.com/ep-720.mp4","label":"720p","res":720,"premium":false},
                {"src":"https://cdn.example.com/ep-premium.mp4","label":"2160p","res":2160,"premium":true},
                {"src":"http://cdn.example.com/ep-http.mp4","label":"360p","res":360,"premium":false}
              ];
            </script>
        """.trimIndent()

        val files = Anime3rbSource.parsePlayerSources(
            html, rules(), slug = "naruto", season = 1, episode = 3
        )

        assertEquals(listOf(480, 720, 1080), files.map { it.resolution })
        assertTrue(files.all { it.hasArabicSubtitle && it.subtitlesAvailable })
        assertTrue(files.all { it.streamType == "mp4" })
        assertTrue(
            files.all {
                it.headers?.get("Referer") == "https://video.vid3rb.com/" &&
                    !it.headers?.get("User-Agent").isNullOrBlank()
            }
        )
        assertNotNull(files.firstOrNull())
    }

    @Test
    fun cloudflareChallengeIsRecognised() {
        assertTrue(
            Anime3rbSource.isCloudflareChallenge(
                403, "<title>Just a moment...</title><div class=\"cf-chl\">"
            )
        )
        assertFalse(
            Anime3rbSource.isCloudflareChallenge(200, "Just a moment...")
        )
        assertFalse(
            Anime3rbSource.isCloudflareChallenge(404, "Not found")
        )
    }
}
