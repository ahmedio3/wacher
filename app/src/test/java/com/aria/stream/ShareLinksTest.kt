package com.aria.stream

import com.aria.stream.utils.ShareLinks
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Guards for share links and the deep-link parser behind them. */
class ShareLinksTest {

    @Test
    fun malShareLinkIsExplicit() {
        assertEquals(
            "https://wacher-app.vercel.app/show/mal/52991",
            ShareLinks.malWebUrl(52991)
        )
        assertEquals(ShareLinks.malWebUrl(52991), ShareLinks.webUrl("mal", "52991"))
    }

    @Test
    fun movieBoxShareLinkUsesBareSubjectId() {
        assertEquals(
            "https://wacher-app.vercel.app/show/tv/6391474290696802080",
            ShareLinks.webUrl("tv", "mb_6391474290696802080")
        )
    }

    @Test
    fun deepLinksRouteByKind() {
        assertEquals(
            "detail/693134/movie",
            ShareLinks.parseDeepLink("aria", "show", listOf("movie", "693134"))
        )
        assertEquals(
            "detail/1399/tv",
            ShareLinks.parseDeepLink(
                "https", ShareLinks.HOST, listOf("show", "tv", "1399")
            )
        )
        assertEquals(
            "mb_details/6391474290696802080/tv",
            ShareLinks.parseDeepLink(
                "aria", "show", listOf("tv", "6391474290696802080")
            )
        )
        assertEquals(
            "mal_details/52991",
            ShareLinks.parseDeepLink("aria", "show", listOf("mal", "52991"))
        )
        assertEquals(
            "mal_details/52991",
            ShareLinks.parseDeepLink(
                "https", "www.${ShareLinks.HOST}", listOf("show", "mal", "52991")
            )
        )
    }

    @Test
    fun invalidDeepLinksOpenNothing() {
        // MAL ids must be positive ints: Kitsu-only works (negative in
        // the app) have no shareable MAL page.
        for (bad in listOf("0", "-12", "abc", "", "99999999999999999999", "12a")) {
            assertNull(
                ShareLinks.parseDeepLink("aria", "show", listOf("mal", bad))
            )
        }
        for (bad in listOf("", "abc", "-1", "12345678901234567890")) {
            assertNull(
                ShareLinks.parseDeepLink("aria", "show", listOf("movie", bad))
            )
            assertNull(
                ShareLinks.parseDeepLink("aria", "show", listOf("tv", bad))
            )
        }
        assertNull(ShareLinks.parseDeepLink("aria", "show", listOf("book", "12")))
        assertNull(
            ShareLinks.parseDeepLink(
                "https", "example.com", listOf("show", "movie", "12")
            )
        )
        assertNull(
            ShareLinks.parseDeepLink(
                "https", ShareLinks.HOST, listOf("other", "movie", "12")
            )
        )
        assertNull(ShareLinks.parseDeepLink(null, null, emptyList()))
    }

    @Test
    fun extensionDeepLinkRoundTrips() {
        val link = ShareLinks.extensionUrl(
            "Anime3rb", "https://example.com/title 1", "عمل"
        )
        val query = link.substringAfter('?').split('&').associate {
            val (key, value) = it.split('=', limit = 2)
            key to java.net.URLDecoder.decode(value, "UTF-8")
        }
        val route = ShareLinks.parseDeepLink("aria", "ext", emptyList(), query)
        assertEquals(
            "ext_details?provider=Anime3rb" +
                "&url=https%3A%2F%2Fexample.com%2Ftitle+1" +
                "&title=%D8%B9%D9%85%D9%84&posterUrl=",
            route
        )
        // No provider or a non-web url opens nothing.
        assertNull(
            ShareLinks.parseDeepLink(
                "aria", "ext", emptyList(), mapOf("url" to "https://x.co/a")
            )
        )
        assertNull(
            ShareLinks.parseDeepLink(
                "aria", "ext", emptyList(),
                mapOf("provider" to "P", "url" to "file:///etc/passwd")
            )
        )
    }
}
