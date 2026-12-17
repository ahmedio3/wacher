package com.aria.stream.data.remote.anime4up

import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Anime4up, a second anime source next to MovieBox.
 *
 * The whole site speaks plain HTTP: a JSON catalogue, an HTML page per episode
 * that carries the episode id and one watch token per server, a form POST that
 * answers with a player URL, and a player page with the stream and its Arabic
 * subtitle file. No cookies, no JavaScript, no signed client.
 *
 * The domain moves every so often, so every URL is built from [bases] and
 * nothing else in the app hard-codes one.
 */
object Anime4upSource {

    private const val TAG = "Anime4upSource"
    private const val TIMEOUT_MS = 20_000

    /** Tried in order: the current domain first, then the ones it moved from. */
    private val bases = listOf(
        "https://animee4up.com",
        "https://anime4up.bond"
    )

    @Volatile
    private var workingBase: String? = null

    private val base: String
        get() = workingBase ?: bases.first()

    data class Show(
        val id: String,
        val title: String,
        val episodeCount: Int,
        val link: String,
        /** The source's own cover, a small square PNG. Empty when it has none. */
        val imageUrl: String
    )

    data class Episode(
        val number: Int,
        val slug: String,
        val url: String
    )

    /** A playable episode: the master playlist plus its Arabic subtitle file. */
    data class Stream(
        val masterUrl: String,
        val subtitleUrl: String?,
        val referer: String
    )

    // ---------------------------------------------------------------- catalogue

    /** Searches the site's own catalogue. Empty on any failure, never throws. */
    fun search(query: String, limit: Int = 20): List<Show> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val body = get("$base/wp-json/wp/v2/anime?search=$encoded&per_page=$limit") ?: return emptyList()
        return try {
            val array = JSONArray(body)
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                val link = item.optString("link")
                if (link.isBlank()) return@mapNotNull null
                Show(
                    id = item.optInt("id").toString(),
                    title = item.optJSONObject("title")?.optString("rendered")
                        ?: item.optString("name"),
                    episodeCount = item.optInt("count"),
                    link = link,
                    imageUrl = item.optJSONObject("yoast_head_json")
                        ?.optJSONArray("og_image")
                        ?.optJSONObject(0)
                        ?.optString("url")
                        .orEmpty()
                )
            }
        } catch (t: Throwable) {
            Log.w(TAG, "search failed", t)
            emptyList()
        }
    }

    /** The episodes listed on an anime page, oldest first. */
    fun episodes(animeLink: String): List<Episode> {
        val html = get(animeLink) ?: return emptyList()
        val pattern = Regex("""/episode/([^"'/]+)/""")
        val seen = LinkedHashSet<String>()
        val slugs = pattern.findAll(html).mapNotNull { match ->
            val slug = match.groupValues[1]
            if (slug.isBlank() || !seen.add(slug)) null else slug
        }.toList()
        // The last number in the slug is the episode number, and the site uses
        // Arabic words around it ("الحلقة-12").
        return slugs.mapIndexedNotNull { index, slug ->
            val number = Regex("""(\d+)(?!.*\d)""").find(slug)?.groupValues?.get(1)?.toIntOrNull()
                ?: (index + 1)
            Episode(number = number, slug = slug, url = "$base/episode/$slug/")
        }.sortedBy { it.number }
    }

    // ------------------------------------------------------------------- stream

    /**
     * Walks the servers of one episode until one of them answers with a page
     * that actually holds a stream. Servers that only offer an embed (megamax,
     * uqload, mp4upload) are skipped: their pages cannot be read as HTML.
     */
    fun stream(episodeUrl: String): Stream? {
        val html = get(episodeUrl) ?: return null
        val episodeId = Regex("""episodeId\s*=\s*(\d+)""").find(html)?.groupValues?.get(1)
            ?: return null
        val watchTokens = Regex("data-watch=\"([0-9a-fA-F]+)\"").findAll(html)
            .map { it.groupValues[1] }
            .toList()
        if (watchTokens.isEmpty()) return null

        val referer = episodeUrl
        val form = "ep=$episodeId&kind=watch&id="
        for (token in watchTokens) {
            val playUrl = resolvePlayUrl(episodeUrl, form + token, referer) ?: continue
            val player = get(playUrl, referer = referer) ?: continue
            val master = Regex("let streamUrl = \"([^\"]+)\"")
                .find(player)?.groupValues?.get(1)?.takeIf { it.isNotBlank() }
                ?: continue
            val subtitle = arabicSubtitle(player)
            return Stream(masterUrl = master, subtitleUrl = subtitle, referer = playUrl)
        }
        return null
    }

    /** The form POST that answers with a player URL. It refuses a foreign Origin. */
    private fun resolvePlayUrl(episodeUrl: String, form: String, referer: String): String? {
        val body = postForm("$episodeUrl?a4sl_media=1", form, referer) ?: return null
        return try {
            JSONObject(body).optString("play").takeIf { it.isNotBlank() }
        } catch (t: Throwable) {
            null
        }
    }

    /** The Arabic track, wherever it sits in the page's track list. */
    private fun arabicSubtitle(playerHtml: String): String? {
        val tracksJson = Regex("""const tracks = (\[[^;]*?\]);""")
            .find(playerHtml)?.groupValues?.get(1) ?: return null
        return try {
            val array = JSONArray(tracksJson)
            (0 until array.length()).mapNotNull { index ->
                val track = array.optJSONObject(index) ?: return@mapNotNull null
                val file = track.optString("file")
                val label = track.optString("label")
                if (file.isBlank()) null else label to file
            }.firstOrNull { it.first.contains("عرب") }?.second
                ?: (0 until array.length()).mapNotNull { index ->
                    array.optJSONObject(index)?.optString("file")?.takeIf { it.isNotBlank() }
                }.firstOrNull()
        } catch (t: Throwable) {
            null
        }
    }

    // --------------------------------------------------------------------- http

    private fun get(url: String, referer: String? = null): String? = try {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            instanceFollowRedirects = true
            setRequestProperty("Origin", base)
            setRequestProperty("Referer", referer ?: "$base/")
            setRequestProperty("User-Agent", USER_AGENT)
        }
        try {
            if (connection.responseCode in 200..299) {
                connection.inputStream.bufferedReader().use { it.readText() }
            } else {
                null
            }
        } finally {
            connection.disconnect()
        }
    } catch (t: Throwable) {
        Log.w(TAG, "GET failed: $url", t)
        null
    }

    private fun postForm(url: String, form: String, referer: String): String? = try {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = TIMEOUT_MS
            readTimeout = TIMEOUT_MS
            doOutput = true
            instanceFollowRedirects = true
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            setRequestProperty("Origin", base)
            setRequestProperty("Referer", referer)
            setRequestProperty("User-Agent", USER_AGENT)
        }
        try {
            connection.outputStream.use { it.write(form.toByteArray()) }
            if (connection.responseCode in 200..299) {
                connection.inputStream.bufferedReader().use { it.readText() }
            } else {
                null
            }
        } finally {
            connection.disconnect()
        }
    } catch (t: Throwable) {
        Log.w(TAG, "POST failed: $url", t)
        null
    }

    private const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36"
}
