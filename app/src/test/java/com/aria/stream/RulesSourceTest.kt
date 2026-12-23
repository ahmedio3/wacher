package com.aria.stream

import com.aria.stream.data.remote.rules.RuleSource
import com.aria.stream.data.remote.rules.RulesCatalog
import com.aria.stream.data.remote.rules.RulesEngine
import com.aria.stream.data.remote.rules.RulesIdentity
import com.aria.stream.ui.viewmodel.sanitizeSearchMode
import com.aria.stream.utils.userMessageFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Rule-driven sources: the catalog and rules files are data only, parsed
 * strictly, and one generic engine serves search, details and playback
 * for every source the catalog publishes.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RulesSourceTest {

    private val indexJson = """
        {
          "schema": 1,
          "version": 2026122302,
          "sources": [
            {
              "id": "anime3rb",
              "name": "Anime3rb",
              "shortName": "A3R",
              "description": "Anime3rb • ترجمة عربية",
              "language": "ar",
              "subtitleMode": "hardsub",
              "contentTypes": ["anime", "tv", "movie"],
              "rules": "rules/anime3rb.json",
              "enabled": true,
              "order": 10
            },
            {
              "id": "offsource",
              "name": "Off",
              "shortName": "OFF",
              "contentTypes": ["anime"],
              "rules": "rules/offsource.json",
              "enabled": false,
              "order": 20
            }
          ]
        }
    """.trimIndent()

    private val rulesJson = """
        {
          "schema": 2,
          "version": 2026122302,
          "source": "anime3rb",
          "baseUrl": "https://anime3rb.com",
          "userAgent": "Mozilla/5.0 (Linux; Android 10)",
          "acceptLanguage": "ar-EG,ar;q=0.9",
          "search": {
            "mode": "livewire",
            "homePath": "/",
            "csrfSelector": "script[data-csrf]",
            "csrfAttribute": "data-csrf",
            "updateUriAttribute": "data-update-uri",
            "fallbackUpdatePath": "/livewire/update",
            "formSelector": "form[wire:id]",
            "snapshotAttribute": "wire:snapshot",
            "snapshotName": "search",
            "queryField": "query",
            "resultSelector": "a.simple-title-card",
            "fallbackPath": "/titles",
            "fallbackQueryParameter": "q",
            "fallbackResultSelector": "a[href*='/titles/']",
            "item": {
              "idHrefPattern": "/titles/([^/?#]+)/?$",
              "titleSelector": "h4, h3, h2",
              "altTitleSelector": "h5, small",
              "badgeSelector": ".badge",
              "posterSelector": "img",
              "posterAttributes": ["src", "data-src"],
              "episodeCountPattern": "(\\d+)\\s*(?:حلقة|حلقات|episodes?|eps?)",
              "typeKeywords": {
                "movie": ["movie", "film", "فيلم"],
                "tv": ["tv", "series", "مسلسل"],
                "special": ["ova", "ona", "special", "خاصة"]
              }
            }
          },
          "details": {
            "path": "/titles/{id}",
            "titleSelector": "h1",
            "altTitleSelector": "h2",
            "posterSelector": "img.poster",
            "posterAttributes": ["src", "data-src"],
            "backdropSelector": "img.backdrop",
            "backdropAttributes": ["src"],
            "overviewSelector": "p",
            "overviewMinLength": 20,
            "overviewExcludeKeywords": ["Cookies"],
            "genreSelector": "a[href*='/genre/']",
            "ratingPattern": "التقييم\\s*([0-9]+(?:\\.[0-9]+)?)",
            "yearPattern": "سنة الإصدار\\s*:\\s*(\\d{4})",
            "metaPatterns": { "الحالة": "الحالة\\s*:\\s*([^\\n\\r]+)" },
            "episodeSelector": ".video-list a",
            "episode": {
              "idHrefPattern": "/episode/[^/]+/(\\d+)",
              "titleSelector": "p",
              "durationSelector": ".duration",
              "posterSelector": "img",
              "posterAttributes": ["src"]
            }
          },
          "playback": {
            "episodePath": "/episode/{id}/{episode}",
            "moviePath": "/episode/{id}/1",
            "fallbackPath": "/titles/{id}",
            "playerUrlPattern": "https?://[^\\s\"'<>]*vid3rb\\.com/player/[^\\s\"'<>]+",
            "sourcesPattern": "video_sources\\s*=\\s*(\\[.*?\\])\\s*;",
            "fallbackSourcesPattern": "(\\[\\s*\\{.*?\"src\"\\s*:.*?\\}\\s*\\])",
            "directUrlPattern": "https?://[^\\s\"'<>]*vid3rb\\.com/video/[^\\s\"'<>]+",
            "sourceUrlField": "src",
            "sourceLabelField": "label",
            "sourceResolutionField": "res",
            "sourcePremiumField": "premium",
            "qualityOrder": [480, 720, 1080],
            "pageHeaders": { "Referer": "{baseUrl}/" },
            "streamHeaders": { "Referer": "https://video.vid3rb.com/" }
          },
          "searchHeaders": { "X-Livewire": "1", "Origin": "{baseUrl}" },
          "cleanTitlePatterns": ["بترجمة.*", "الحلقة\\s+\\d+"]
        }
    """.trimIndent()

    private val source = RuleSource(
        id = "anime3rb",
        name = "Anime3rb",
        shortName = "A3R",
        description = "Anime3rb • ترجمة عربية",
        language = "ar",
        subtitleMode = "hardsub",
        contentTypes = listOf("anime", "tv", "movie"),
        rulesPath = "rules/anime3rb.json",
        order = 10
    )

    private fun rules() = RulesEngine.parseRules(rulesJson, "anime3rb")!!

    @Test
    fun catalogParsesEnabledSourcesOnly() {
        val parsed = RulesCatalog.parseIndex(indexJson)
        assertNotNull(parsed)
        assertEquals(2026122302L, parsed!!.first)
        assertEquals(listOf("anime3rb"), parsed.second.map { it.id })
        assertTrue(parsed.second.first().hardsub)
        assertTrue(parsed.second.first().servesAnime)
        assertTrue(parsed.second.first().servesOther)
    }

    @Test
    fun rulesParseAndUnsafeFilesAreRejected() {
        assertNotNull(RulesEngine.parseRules(rulesJson, "anime3rb"))
        // Foreign source id.
        assertNull(RulesEngine.parseRules(rulesJson, "other"))
        // Unknown schema.
        assertNull(
            RulesEngine.parseRules(
                rulesJson.replace("\"schema\": 2", "\"schema\": 9"), "anime3rb"
            )
        )
        // Private-network base URL.
        assertNull(
            RulesEngine.parseRules(
                rulesJson.replace("https://anime3rb.com", "https://192.168.1.5"),
                "anime3rb"
            )
        )
        // Header outside the allowlist.
        assertNull(
            RulesEngine.parseRules(
                rulesJson.replace("\"X-Livewire\": \"1\"", "\"Authorization\": \"x\""),
                "anime3rb"
            )
        )
    }

    @Test
    fun searchCardsParseWithPosterAndEpisodes() {
        val html = """
            <a class="simple-title-card" href="/titles/vinland-saga">
              <img src="https://images.anime3rb.com/vinland.jpg">
              <h4>Vinland Saga بترجمة عربية</h4>
              <h5>ملحمة فينلاند</h5>
              <span class="badge">TV</span>
              <span>24 حلقة</span>
            </a>
            <a class="simple-title-card" href="/titles/some-movie">
              <img data-src="/posters/movie.jpg">
              <h4>Some Movie</h4>
              <span class="badge">فيلم</span>
            </a>
        """.trimIndent()
        val items = RulesEngine.parseSearchHtml(
            rules(), html, "a.simple-title-card", "vinland", filter = false
        )
        assertEquals(2, items.size)
        assertEquals("vinland-saga", items[0].slug)
        assertEquals("Vinland Saga", items[0].title)
        assertEquals("https://images.anime3rb.com/vinland.jpg", items[0].posterUrl)
        assertEquals(24, items[0].episodes)
        assertEquals("Movie", items[1].type)
        assertEquals("https://anime3rb.com/posters/movie.jpg", items[1].posterUrl)
    }

    @Test
    fun detailsParseWithEpisodeStills() {
        val html = """
            <h1>Vinland Saga</h1>
            <h2>ملحمة فينلاند</h2>
            <img class="poster" src="https://images.anime3rb.com/p.jpg">
            <img class="backdrop" src="https://images.anime3rb.com/b.jpg">
            <p>قصة طويلة بما يكفي لتكون وصفًا حقيقيًا للعمل المعروض هنا.</p>
            <a href="/genre/action">أكشن</a>
            <div>التقييم 8.8</div>
            <div>سنة الإصدار: 2019</div>
            <div>الحالة: مكتمل</div>
            <div class="video-list">
              <a href="/episode/vinland-saga/2">
                <img src="https://images.anime3rb.com/e2.jpg">
                <p>الحلقة الثانية</p><span class="duration">24:00</span>
              </a>
              <a href="/episode/vinland-saga/1">
                <img src="https://images.anime3rb.com/e1.jpg">
                <p>الحلقة الأولى</p><span class="duration">23:00</span>
              </a>
            </div>
        """.trimIndent()
        val details = RulesEngine.parseDetails(rules(), html, "vinland-saga")
        assertEquals("Vinland Saga", details.title)
        assertEquals("https://images.anime3rb.com/p.jpg", details.posterUrl)
        assertEquals(listOf("أكشن"), details.genres)
        assertEquals(8.8, details.rating, 0.001)
        assertEquals("2019", details.year)
        assertEquals(listOf(1, 2), details.episodes.map { it.number })
        assertEquals("https://images.anime3rb.com/e1.jpg", details.episodes[0].posterUrl)
    }

    @Test
    fun playerSourcesKeepThreeQualitiesInPreferenceOrder() {
        val html = """
            <script>
            var video_sources = [
              {"src":"https://video.vid3rb.com/video/a1080.mp4","label":"1080p","res":1080},
              {"src":"https://video.vid3rb.com/video/a480.mp4","label":"480p","res":480},
              {"src":"https://video.vid3rb.com/video/a720.mp4","label":"720p","res":720},
              {"src":"https://video.vid3rb.com/video/premium.mp4","label":"1080p","res":1080,"premium":true}
            ];
            </script>
        """.trimIndent()
        val files = RulesEngine.parsePlayerSources(
            rules(), source, html, "vinland-saga", season = 1, episode = 3
        )
        assertEquals(listOf(480, 720, 1080), files.map { it.resolution })
        assertTrue(files.all { it.hasArabicSubtitle })
        assertEquals("https://video.vid3rb.com/", files.first().headers?.get("Referer"))
    }

    @Test
    fun identityRoundTripsInsideItsSource() {
        val parent = RulesIdentity.parentId("anime3rb", "vinland-saga")
        assertEquals("rules:anime3rb:vinland-saga", parent)
        assertEquals(
            "rules:anime3rb:vinland-saga-s1-e3",
            RulesIdentity.episodeId("anime3rb", "vinland-saga", 3)
        )
        assertEquals("anime3rb" to "vinland-saga", RulesIdentity.parseParent(parent))
        assertNull(RulesIdentity.parseParent("12345"))
        assertFalse(RulesIdentity.isRulesParent("mb_123"))
    }

    @Test
    fun rulesSearchPickerChoiceSticks() {
        // Regression (1.4.43): choosing A3R in the search picker bounced
        // straight back to TMDB because the choice was validated against
        // a catalog that had rejected its own relative rules path. A
        // well-formed rules entry is the user's choice and must stick
        // whether or not the catalog has loaded yet.
        assertEquals("rules:anime3rb", sanitizeSearchMode("rules:anime3rb"))
        assertEquals("moviebox", sanitizeSearchMode("moviebox"))
        assertEquals("tmdb", sanitizeSearchMode("tmdb"))
        assertEquals("tmdb", sanitizeSearchMode("rules:"))
        assertEquals("tmdb", sanitizeSearchMode("rules:../etc"))
        assertEquals("tmdb", sanitizeSearchMode("garbage"))
    }

    @Test
    fun bundledSourceSurvivesCatalogThatOmitsIt() {
        // Regression (1.4.45): on the owner's phone A3R stayed selected
        // but search said "source unavailable" — the catalog in memory
        // did not contain anime3rb, so the chosen source vanished even
        // though its bundled entry and rules ship in the APK. The
        // bundled floor must survive a cached/remote catalog that
        // omits it, while the newer catalog still wins per id.
        val bundled = RulesCatalog.parseIndex(indexJson)!!
        val other = bundled.second.first().copy(
            id = "othersrc", name = "Other", shortName = "OTH", order = 5
        )
        val renamed = bundled.second.first().copy(name = "Anime3rb New")
        val chosen = (bundled.first + 1) to listOf(other, renamed)
        val merged = RulesCatalog.mergeWithBundled(bundled, chosen)!!
        assertEquals(listOf("othersrc", "anime3rb"), merged.second.map { it.id })
        assertEquals("Anime3rb New", merged.second.last().name)

        val omitting = (bundled.first + 1) to listOf(other)
        val floored = RulesCatalog.mergeWithBundled(bundled, omitting)!!
        assertEquals(listOf("othersrc", "anime3rb"), floored.second.map { it.id })
    }

    @Test
    fun engineFailureMessageReachesTheUser() {
        // Distinct causes must not collapse into one generic line:
        // a rules-file failure, a Cloudflare block and a shape change
        // each carry their own message through userMessageFor.
        val failure = RulesEngine.Failure("Anime3rb: ملف قواعد المصدر غير متاح")
        assertEquals(
            "Anime3rb: ملف قواعد المصدر غير متاح",
            userMessageFor(failure, "فشل البحث في Anime3rb")
        )
    }

    @Test
    fun cloudflareChallengeIsRecognised() {
        assertTrue(
            RulesEngine.isCloudflareChallenge(403, "<title>Just a moment...</title>")
        )
        assertFalse(RulesEngine.isCloudflareChallenge(200, "Just a moment"))
        assertFalse(RulesEngine.isCloudflareChallenge(404, "not found"))
    }
}
