package com.aria.stream.extensions

import com.lagradost.cloudstream3.AnimeLoadResponse
import com.lagradost.cloudstream3.DubStatus
import com.lagradost.cloudstream3.Episode
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.addEpisodes
import com.lagradost.cloudstream3.amap
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.base64Decode
import com.lagradost.cloudstream3.newSubtitleFile
import com.lagradost.cloudstream3.utils.JsUnpacker
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.getQualityFromName
import com.lagradost.nicehttp.NiceResponse
import com.lagradost.nicehttp.Requests
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Guard tests for the exact host surface the arb extensions link
 * against. A missing synthetic $default here is what made every
 * extension search fail on device while unit tests stayed green.
 */
class CompatSurfaceTest {

    @Test
    fun niceHttpVerbSignaturesMatchExtensions() {
        val methods = Requests::class.java.declaredMethods
        fun has(name: String, params: Int) =
            methods.any { it.name == name && it.parameterCount == params }
        // get/head/options: url..interceptor, verify, responseParser, cont
        assertTrue(has("get\$default", 16))
        assertTrue(has("head\$default", 16))
        assertTrue(has("options\$default", 16))
        // post/put/delete/patch add data, files, json, requestBody
        assertTrue(has("post\$default", 20))
        assertTrue(has("put\$default", 20))
        assertTrue(has("delete\$default", 20))
        assertTrue(has("patch\$default", 20))
    }

    @Test
    fun niceResponseHeadersAreOkHttpHeaders() {
        val headers = NiceResponse::class.java.getMethod("getHeaders")
        assertEquals(okhttp3.Headers::class.java, headers.returnType)
        val body = NiceResponse::class.java.getMethod("getBody")
        assertEquals(okhttp3.ResponseBody::class.java, body.returnType)
    }

    @Test
    fun addEpisodesMergesByDubStatus() {
        val detail = AnimeLoadResponse(
            name = "Show", url = "https://example.com/show",
            apiName = "Fake", type = TvType.Anime,
        )
        detail.addEpisodes(DubStatus.Subbed, listOf(Episode(data = "1")))
        detail.addEpisodes(
            DubStatus.Subbed,
            listOf(Episode(data = "2"), Episode(data = "3")),
        )
        detail.addEpisodes(DubStatus.Dubbed, listOf(Episode(data = "d1")))
        assertEquals(3, detail.episodes[DubStatus.Subbed]!!.size)
        assertEquals(1, detail.episodes[DubStatus.Dubbed]!!.size)
    }

    @Test
    fun newSubtitleFileAndAmapWork() = runBlocking {
        val subtitle = newSubtitleFile("Arabic", "https://example.com/a.srt") {
            headers = mapOf("referer" to "https://example.com/")
        }
        assertEquals("Arabic", subtitle.lang)
        assertEquals("https://example.com/", subtitle.headers!!["referer"])
        assertEquals(listOf(2, 4, 6), listOf(1, 2, 3).amap { it * 2 })
    }

    @Test
    fun jsUnpackerDecodesPackedScript() {
        val packed = "eval(function(p,a,c,k,e,d){while(c--)if(k[c])" +
            "p=p.replace(new RegExp('\\\\b'+c.toString(a)+'\\\\b','g'),k[c]);" +
            "return p}('0 1 2',3,3,'var|hello|world'.split('|'),0,{}))"
        assertEquals("var hello world", JsUnpacker(packed).unpack())
        assertEquals(null, JsUnpacker("not packed").unpack())
    }

    @Test
    fun providerFailureMessagesNameTheCause() {
        fun message(cause: Throwable) = ExtensionHost.errorMessage(
            ExtensionException(ExtensionErrorKind.ProviderFailed, "x", cause)
        )
        assertTrue(
            message(NoSuchMethodError("get\$default"))
                .contains("طبقة التوافق")
        )
        assertTrue(
            message(java.net.UnknownHostException("anime3rb.com"))
                .contains("تعذر الوصول")
        )
        assertTrue(
            message(NotImplementedError()).contains("لا تدعم")
        )
    }

    @Test
    fun qualityNamesMapLikeCloudStream() {
        assertEquals(2160, getQualityFromName("4K"))
        assertEquals(2160, getQualityFromName("UHD"))
        assertEquals(1440, getQualityFromName("QHD"))
        assertEquals(1440, getQualityFromName("2k"))
        assertEquals(1080, getQualityFromName("FHD"))
        assertEquals(1080, getQualityFromName("Full HD"))
        assertEquals(720, getQualityFromName("HD"))
        assertEquals(480, getQualityFromName("SD"))
        assertEquals(1080, getQualityFromName("1080p"))
        assertEquals(720, getQualityFromName("720i"))
        assertEquals(360, getQualityFromName("360"))
        assertEquals(Qualities.Unknown.value, getQualityFromName(null))
        assertEquals(Qualities.Unknown.value, getQualityFromName("cam"))
    }

    @Test
    fun subtitleLangTagNormalizesArabicLabels() {
        for (label in listOf("Arabic", "ar", "ara", "ar-EG", "Arabic (Egypt)", "عربي")) {
            assertEquals(label, "ar", SubtitleFile(label, "https://e.com/a.srt").langTag)
        }
        assertEquals("en", SubtitleFile("eng", "https://e.com/a.srt").langTag)
        assertEquals("fr", SubtitleFile("fr", "https://e.com/a.srt").langTag)
    }

    @Test
    fun base64DecodeIsUtf8AndTolerant() {
        // "ترجمة" in UTF-8 base64, plus urlsafe/no-padding variants.
        assertEquals("ترجمة", base64Decode("2KrYsdis2YXYqQ=="))
        assertEquals("ترجمة", base64Decode("2KrYsdis2YXYqQ"))
        assertEquals("hello?", base64Decode("aGVsbG8_"))
    }

    @Test
    fun loadExtractorNeedsHostBoundaryAndDelivery() = runBlocking {
        val delivered = mutableListOf<String>()
        val extractor = object : com.lagradost.cloudstream3.utils.ExtractorApi() {
            override val name = "FakeHost"
            override val mainUrl = "https://fakehost.example"
            override val requiresReferer = false
            override suspend fun getUrl(
                url: String,
                referer: String?,
                subtitleCallback: (SubtitleFile) -> Unit,
                callback: (com.lagradost.cloudstream3.utils.ExtractorLink) -> Unit,
            ) {
                if (url.contains("empty")) return
                callback(
                    com.lagradost.cloudstream3.utils.ExtractorLink(
                        source = name, name = name,
                        url = "https://cdn.example/v.mp4", referer = "",
                        quality = 720,
                        type = com.lagradost.cloudstream3.utils.ExtractorLinkType.VIDEO,
                    )
                )
            }
        }
        com.lagradost.cloudstream3.utils.extractorApis.add(extractor)
        try {
            assertTrue(
                com.lagradost.cloudstream3.utils.loadExtractor(
                    "https://fakehost.example/watch/1", null, {},
                    { delivered.add(it.url) },
                )
            )
            assertEquals(listOf("https://cdn.example/v.mp4"), delivered)
            // Look-alike host must not be claimed.
            assertFalse(
                com.lagradost.cloudstream3.utils.loadExtractor(
                    "https://fakehost.example.evil.com/watch/1", null, {}, {},
                )
            )
            // Matched but delivered nothing: fallback may run.
            assertFalse(
                com.lagradost.cloudstream3.utils.loadExtractor(
                    "https://fakehost.example/empty", null, {}, {},
                )
            )
        } finally {
            com.lagradost.cloudstream3.utils.extractorApis.remove(extractor)
        }
    }
}
