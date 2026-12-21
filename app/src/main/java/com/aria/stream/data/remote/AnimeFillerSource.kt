package com.aria.stream.data.remote

import android.content.Context
import com.aria.stream.data.local.FillerEpisodeEntity
import com.aria.stream.data.local.FillerShowEntity
import com.aria.stream.data.local.MovieDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.Request

/**
 * Per-episode filler classification from animefillerlist.com.
 *
 * That site has no API: each show is one HTML page whose episode rows carry
 * `filler`, `manga_canon` or `mixed_canon/filler`. Its robots.txt allows those
 * pages but asks for a ten second crawl delay, so requests are spaced out and a
 * show is fetched at most once and then answered from the database.
 *
 * Nothing here is allowed to disturb the screen: a show that is not tracked, a
 * network error or a page that no longer parses all end in an empty map, which
 * the UI renders exactly like the app before this feature.
 */
class AnimeFillerSource(
    private val context: Context,
    private val dao: MovieDao
) {

    companion object {
        private const val BASE = "https://www.animefillerlist.com"
        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/120.0.0.0 Mobile Safari/537.36"
        private const val CRAWL_DELAY_MS = 10_000L
        private const val ASSET = "animefiller_shows.txt"

        const val KIND_FILLER = "filler"
        const val KIND_MIXED = "mixed"
        const val KIND_CANON = "canon"

        private val rowRegex = Regex(
            "<tr[^>]*class=\"([^\"]*(?:filler|canon)[^\"]*)\"[^>]*>(.*?)</tr>",
            RegexOption.DOT_MATCHES_ALL
        )
        private val numberRegex = Regex("<td class=\"Number\">\\s*(\\d+)\\s*</td>")
    }

    private var lastRequestAt = 0L
    private var slugs: Set<String>? = null

    private fun slugs(): Set<String> {
        slugs?.let { return it }
        val loaded = try {
            context.assets.open(ASSET).bufferedReader().useLines { lines ->
                lines.map { it.trim() }.filter { it.isNotEmpty() }.toSet()
            }
        } catch (caught: Exception) {
            if (caught is kotlinx.coroutines.CancellationException &&
                caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
            emptySet()
        }
        slugs = loaded
        return loaded
    }

    /** The site's slug for a show title, matched on letters and digits only. */
    private fun slugFor(title: String): String? {
        val all = slugs()
        if (all.isEmpty()) return null
        val wanted = title.lowercase().filter { it.isLetterOrDigit() }
        if (wanted.length < 3) return null
        return all.firstOrNull { it.replace("-", "") == wanted }
            ?: all.firstOrNull { it.replace("-", "") == "$wanted-" }
            ?: all.filter { it.replace("-", "").startsWith(wanted) }
                .minByOrNull { it.length }
                ?.takeIf { wanted.length >= 6 }
    }

    /**
     * Episode number -> kind, absolute across the series. Empty when the show is
     * not tracked or nothing could be read.
     */
    suspend fun fillerMap(tmdbId: Int, title: String): Map<Int, String> = withContext(Dispatchers.IO) {
        try {
            val known = dao.fillerShow(tmdbId)
            if (known != null) {
                val cached = dao.fillerEpisodes(tmdbId).associate { it.absoluteEpisode to it.kind }
                if (cached.isNotEmpty()) return@withContext cached
                // A row with no episodes is a failed earlier attempt — a placeholder
                // title or a page that did not parse — not an answer. Ask again so it
                // can heal instead of hiding the tags on every screen for good.
            }
            val slug = slugFor(title)
            if (slug == null) {
                // No slug means this title did not match, not that the show has no
                // filler. Nothing is written, so a better title can still succeed.
                return@withContext emptyMap()
            }
            val wait = CRAWL_DELAY_MS - (System.currentTimeMillis() - lastRequestAt)
            if (wait > 0) delay(wait)
            lastRequestAt = System.currentTimeMillis()
            val html = fetch("$BASE/shows/$slug") ?: return@withContext emptyMap()
            val parsed = parse(html)
            // Only a real parse is remembered; an empty one is retried next time.
            if (parsed.isEmpty()) return@withContext emptyMap()
            dao.putFillerShow(FillerShowEntity(tmdbId, slug, System.currentTimeMillis()))
            dao.putFillerEpisodes(
                parsed.map { (episode, kind) -> FillerEpisodeEntity(tmdbId, episode, kind) }
            )
            parsed
        } catch (caught: Exception) {
            if (caught is kotlinx.coroutines.CancellationException &&
                caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
            emptyMap()
        }
    }

    private fun fetch(url: String): String? {
        return try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .build()
            HttpClients.gated.newCall(request).execute().use { response ->
                if (!response.isSuccessful) null else response.body?.string()
            }
        } catch (caught: Exception) {
            if (caught is kotlinx.coroutines.CancellationException &&
                caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
            null
        }
    }

    /** Reads the episode table: number plus one of the three classes. */
    internal fun parse(html: String): Map<Int, String> {
        val out = LinkedHashMap<Int, String>()
        rowRegex.findAll(html).forEach { match ->
            val classes = match.groupValues[1]
            val body = match.groupValues[2]
            val number = numberRegex.find(body)?.groupValues?.get(1)?.toIntOrNull() ?: return@forEach
            val kind = when {
                classes.contains("mixed") -> KIND_MIXED
                classes.contains("filler") -> KIND_FILLER
                else -> KIND_CANON
            }
            out[number] = kind
        }
        return out
    }
}
