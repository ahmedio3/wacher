package com.aria.stream.data.remote.anime4up

import com.aria.stream.data.remote.HttpClients
import com.aria.stream.data.remote.moviebox.models.Subtitle
import com.aria.stream.data.remote.moviebox.models.VideoFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONTokener

/**
 * Second stream source next to MovieBox: the Arabic site Anime4up.
 *
 * Everything here is plain HTTP through OkHttp: no WebView, no JavaScript, no
 * cookies, no signed headers, no per-device secrets. The whole chain was run
 * live against the real site on 2026-12-17:
 *
 *  1. catalogue  GET  {BASE}/wp-json/wp/v2/anime?search=<romaji title>&per_page=8
 *                     -> [{"name":"Sousou no Frieren","link":"...","count":28}]
 *  2. episodes   GET  {BASE}/anime/<slug>/          (more pages at /page/N/)
 *                     -> <div class="ep_num"><a href="/episode/<arabic slug>/">
 *  3. servers    GET  {BASE}/episode/<slug>/        -> `episodeId = 104312`
 *                POST {BASE}/episode/<slug>/?a4sl_media=1
 *                     form ep=<episodeId>&kind=watch&id=<li data-watch value>
 *                     -> {"play":"https://4q.tjucnpr.shop/Anime4up-S1/mal/52991/1/sub/"}
 *  4. player     GET  that play url
 *                     -> let streamUrl = "https://cdn1.../?token=...m3u8"
 *                        const tracks = [{"file":"...vtt","label":"العربية"}]
 *
 * What the stream actually is: an HLS master playlist with 1920x1080,
 * 1280x720 and 640x360 variants whose segments are MPEG-TS (h264 + aac). The
 * CDN answers a bare GET with no Referer and no special User-Agent. Arabic
 * subtitles are a separate WebVTT file served from the site, one per episode.
 *
 * Two things the caller must not get wrong:
 *  - The stream URL carries a short-lived token, so [resolve] has to run for
 *    every playback. Cache the episode URL, never the stream URL.
 *  - The playlist URL the API hands back has no `.m3u8` in its path (it is
 *    `https://cdnN.xxxx.shop/?token=...`), and Media3 picks its source from
 *    the URI's extension. The CDN routes on the token alone, so [hlsUrl]
 *    rewrites the path to `.../stream.m3u8?token=...`, which was verified to
 *    return the same master playlist, the same variants and the same
 *    segments. With that, the existing player needs no change at all.
 *    [toVideoFile] still sets `streamType = "hls"` for the UI.
 *
 * The site rotates its domain (anime4up.bond -> 4q.tjucnpr.shop ->
 * animee4up.com), so [bases] holds the domains that answered when this was
 * written and [search] keeps whichever answered last. The `play` URL the API
 * hands back is absolute and always lives on the domain that is current then.
 */
class Anime4upSource(
    /**
     * Bounded on purpose. The site sits behind Cloudflare and can be blocked by
     * a mobile carrier, and an unbounded call on a blocked address spends one
     * connect timeout per resolved IP before it gives up: the screen would spin
     * for minutes and never say why.
     */
    private val client: OkHttpClient = HttpClients.withTimeouts(
        connectSeconds = 6,
        readSeconds = 12,
        callSeconds = 20
    ),
    private val bases: List<String> = Anime4upConfig.SITE_BASES,
    /** Where the site's own player lives; the `play` URLs it hands back use this host. */
    private val playBases: List<String> = listOf("https://4q.tjucnpr.shop")
) {

    /**
     * The site moves between domains. Both entries below answered the catalogue
     * API on 2026-12-17; [search] keeps whichever answered last.
     */
    @Volatile
    private var activeBase: String = bases.firstOrNull() ?: "https://animee4up.com"

    /**
     * Why the last request failed, as a short machine token ("dns", "timeout",
     * "blocked:403", "http:500", "io", "tls"). Null after a success. Every public
     * call leaves it set, so the UI can say what actually happened instead of an
     * empty list that looks like "no results".
     */
    @Volatile
    var lastFailure: String? = null
        private set

    /** A short Arabic sentence for [lastFailure], for the screen. */
    fun failureMessage(): String = when {
        lastFailure == null -> "Anime4up: مفيش رد من الموقع"
        lastFailure == "dns" ->
            "Anime4up: الموقع مش بيتفتح من الشبكة دي (فشل DNS) — غالبًا محجوب عند مزود الخدمة"
        lastFailure == "timeout" ->
            "Anime4up: السيرفر ماردّش في الوقت (مهلة الشبكة)"
        lastFailure == "tls" -> "Anime4up: اتصال مشفّر مرفوض من الشبكة"
        lastFailure?.startsWith("blocked") == true ->
            "Anime4up: الموقع رفض الطلب (${lastFailure?.removePrefix("blocked:")}) — حجب أو حماية"
        lastFailure?.startsWith("http") == true ->
            "Anime4up: السيرفر رد بخطأ ${lastFailure?.removePrefix("http:")}"
        else -> "Anime4up: تعذر الاتصال بالموقع"
    }

    private val base: String get() = activeBase

    companion object {

        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/120.0.0.0 Mobile Safari/537.36"

        private val EPISODE_LINK = Regex("""href="([^"]*/episode/[^"]+)"""")
        private val EPISODE_NUMBER = Regex("""الحلقة-(\d+(?:\.\d+)?)""")
        private val PAGE_LINK = Regex("""<a[^>]+class="page-numbers"[^>]+href="([^"]+)"""")
        /** The show page links to MyAnimeList; that number is the id the player uses. */
        private val MAL_LINK = Regex("""myanimelist\.net/anime/(\d+)""")
        private val EPISODE_ID = Regex("""episodeId\s*=\s*(\d+)""")
        private val SERVER_ITEM = Regex("""<li data-watch="([0-9a-fA-F]+)"[\s\S]*?watch-server-name">([^<]+)<""")
        private val STREAM_URL = Regex("""let streamUrl = ("(?:[^"\\]|\\.)*")""")
        private val TRACKS = Regex("""const tracks = (\[[\s\S]*?\]);""")
        private val RESOLUTION = Regex("""RESOLUTION=(\d+)x(\d+)""")

        /** The site's own player path, e.g. `/Anime4up-S1/mal/52991/1/sub/`. */
        private const val OWN_PLAYER = "/Anime4up-"

        /**
         * After a hard network failure (DNS, timeout, TLS, refusal) the source
         * stays quiet for a while, so a blocked host does not cost the viewer a
         * wait on every single playback. A forced choice ignores this.
         */
        @Volatile
        private var quietUntilMs: Long = 0L

        fun isCoolingDown(): Boolean = System.currentTimeMillis() < quietUntilMs

        private fun markHardFailure(token: String?) {
            if (token == null) return
            val hard = token == "dns" || token == "timeout" || token == "tls" ||
                token == "io" || token.startsWith("blocked")
            if (hard) quietUntilMs = System.currentTimeMillis() + 5 * 60 * 1000L
        }
    }

    /**
     * One entry of the site's own catalogue. [poster] is the 225x225 cover the
     * site puts in its own listing (og:image), [episodeCount] is the number of
     * episodes the catalogue says it has.
     */
    data class Show(
        val name: String,
        val url: String,
        val episodeCount: Int,
        val poster: String? = null
    )

    /** One page of a show's episode list, plus whether another page exists. */
    data class EpisodePage(val episodes: List<Episode>, val hasNext: Boolean)

    /** One episode row of a show page. [number] comes from the Arabic slug. */
    data class Episode(val number: Int, val title: String, val url: String)

    /** A resolved, playable stream plus its Arabic subtitle file. */
    data class Stream(
        val url: String,
        val subtitleUrl: String?,
        val subtitleLabel: String?,
        val quality: String,
        val serverName: String,
        val episodeUrl: String
    )

    // ------------------------------------------------------------------ public

    /** Catalogue search. Returns the site's own entries, best match is not sorted. */
    suspend fun search(title: String, limit: Int = 8): List<Show> = withContext(Dispatchers.IO) {
        for (candidate in listOf(activeBase) + bases.filter { it != activeBase }) {
            val url = "$candidate/wp-json/wp/v2/anime".toHttpUrlOrNull()?.newBuilder()
                ?.addQueryParameter("search", title)
                ?.addQueryParameter("per_page", limit.toString())
                ?.build() ?: continue
            val body = get(url.toString()) ?: continue
            val shows = parseShows(body)
            // An empty answer can be a dead domain as easily as a missing title,
            // so the next domain still gets its turn.
            if (shows.isEmpty()) continue
            activeBase = candidate
            return@withContext shows
        }
        if (lastFailure == null) lastFailure = "empty"
        emptyList()
    }

    /**
     * The catalogue's own newest-first listing, one page at a time. This is what
     * the browse grid walks: page 1 is the same order the site's home page shows,
     * and the WordPress endpoint answers an empty array past the last page, so
     * [browse] returns an empty list there and the grid stops.
     */
    suspend fun browse(page: Int = 1, perPage: Int = 24): List<Show> = withContext(Dispatchers.IO) {
        for (candidate in listOf(activeBase) + bases.filter { it != activeBase }) {
            val url = "$candidate/wp-json/wp/v2/anime".toHttpUrlOrNull()?.newBuilder()
                ?.addQueryParameter("page", page.toString())
                ?.addQueryParameter("per_page", perPage.toString())
                ?.addQueryParameter("orderby", "date")
                ?.addQueryParameter("order", "desc")
                ?.build() ?: continue
            val body = get(url.toString()) ?: continue
            activeBase = candidate
            return@withContext parseShows(body)
        }
        emptyList()
    }

    /**
     * One page of a show's episode list, for a lazily loaded detail screen. Page 1
     * is the show url itself, later pages are `/page/N/`. [hasNext] comes from the
     * page's own pagination links, so a 500-episode show never has to be walked
     * in full before the first screenful is shown.
     */
    suspend fun episodesPage(showUrl: String, page: Int): EpisodePage =
        withContext(Dispatchers.IO) {
            val pageUrl = if (page <= 1) showUrl else showUrl.trimEnd('/') + "/page/$page/"
            val html = get(pageUrl) ?: return@withContext EpisodePage(emptyList(), false)
            val out = LinkedHashMap<String, Episode>()
            for (match in EPISODE_LINK.findAll(html)) {
                val href = absolute(match.groupValues[1])
                if (out.containsKey(href)) continue
                val decoded = decodeArabic(href)
                val number = EPISODE_NUMBER.find(decoded)?.groupValues?.get(1)
                    ?.toDoubleOrNull() ?: continue
                out[href] = Episode(
                    number = number.toInt(),
                    title = decoded.substringAfterLast("/episode/").trim('/'),
                    url = href
                )
            }
            val hasNext = PAGE_LINK.findAll(html).any { m ->
                val next = absolute(m.groupValues[1])
                next != pageUrl && next.contains("/page/")
            }
            EpisodePage(out.values.sortedByDescending { it.number }, hasNext)
        }

    /** Catalogue JSON -> [Show] rows, skipping anything without a name and link. */
    private fun parseShows(body: String): List<Show> = runCatching {
        val array = JSONArray(body)
        (0 until array.length()).mapNotNull { i ->
            val item = array.optJSONObject(i) ?: return@mapNotNull null
            val name = item.optString("name").ifBlank { return@mapNotNull null }
            val link = item.optString("link").ifBlank { return@mapNotNull null }
            val poster = item.optJSONObject("yoast_head_json")
                ?.optJSONArray("og_image")
                ?.optJSONObject(0)
                ?.optString("url")
                ?.ifBlank { null }
            Show(name = name, url = link, episodeCount = item.optInt("count", 0), poster = poster)
        }
    }.getOrDefault(emptyList())

    /**
     * Episodes of a show page, newest first, walking `/page/N/` up to [maxPages].
     * One page holds ~44 rows, so a long runner needs several.
     */
    suspend fun episodes(showUrl: String, maxPages: Int = 8): List<Episode> =
        withContext(Dispatchers.IO) {
            val out = LinkedHashMap<String, Episode>()
            val queue = ArrayDeque(listOf(showUrl))
            val seenPages = HashSet<String>()
            var pages = 0
            while (queue.isNotEmpty() && pages < maxPages) {
                val pageUrl = queue.removeFirst()
                if (!seenPages.add(pageUrl)) continue
                pages++
                val html = get(pageUrl) ?: continue
                for (match in EPISODE_LINK.findAll(html)) {
                    val href = absolute(match.groupValues[1])
                    if (out.containsKey(href)) continue
                    val number = EPISODE_NUMBER.find(decodeArabic(href))?.groupValues?.get(1)
                        ?.toDoubleOrNull() ?: continue
                    out[href] = Episode(
                        number = number.toInt(),
                        title = decodeArabic(href).substringAfterLast("/episode/").trim('/'),
                        url = href
                    )
                }
                if (pages == 1) {
                    for (match in PAGE_LINK.findAll(html)) {
                        val next = absolute(match.groupValues[1])
                        if (next != pageUrl) queue.addLast(next)
                    }
                }
            }
            out.values.sortedByDescending { it.number }
        }

    /**
     * Turns one episode page into a playable stream. Returns null when the site
     * has no own-player server for this episode (then MovieBox should be used).
     */
    suspend fun resolve(episodeUrl: String): Stream? = withContext(Dispatchers.IO) {
        val page = get(episodeUrl) ?: return@withContext null
        val episodeId = EPISODE_ID.find(page)?.groupValues?.get(1) ?: return@withContext null

        val servers = SERVER_ITEM.findAll(page)
            .map { it.groupValues[1] to it.groupValues[2].trim() }
            .toList()
        if (servers.isEmpty()) return@withContext null

        // The site's own player is the only one that yields a direct HLS URL.
        val ordered = servers.sortedByDescending { (_, name) -> name.contains("anime4up", true) }
        for ((watchId, serverName) in ordered) {
            val play = resolveServer(episodeUrl, episodeId, watchId) ?: continue
            if (!play.contains(OWN_PLAYER)) continue
            streamFromPlayerPage(play, serverName, episodeUrl)?.let { return@withContext it }
        }
        null
    }

    /**
     * The MAL id of a show, read from the site's own show page, which links to
     * MyAnimeList. Cached per show url: it never changes, and one GET per show is
     * the whole mapping (TMDB carries no MAL id).
     */
    private val malIdCache = java.util.concurrent.ConcurrentHashMap<String, Int>()

    suspend fun malIdForShow(showUrl: String): Int? = withContext(Dispatchers.IO) {
        malIdCache[showUrl]?.let { return@withContext it }
        val html = get(showUrl) ?: return@withContext null
        val id = MAL_LINK.find(html)?.groupValues?.getOrNull(1)?.toIntOrNull()
        if (id != null) malIdCache[showUrl] = id
        id
    }

    /**
     * Shortest route: the site addresses its own player by MAL id and episode
     * number, so with a MAL id nothing has to be searched or scraped — one GET
     * to the player page and the stream plus its Arabic subtitle are there.
     * Verified 2026-12-17: MAL 5114 ep3, 40748 ep3, 21 ep3, 52991 ep5.
     * [episodeUrl] is only provenance for the caller; nothing is fetched there.
     */
    suspend fun resolveByMalId(malId: Int, episode: Int): Stream? = withContext(Dispatchers.IO) {
        for (host in playBases) {
            for (server in listOf("S1", "S2")) {
                val playUrl = "${host.trimEnd('/')}/Anime4up-$server/mal/$malId/$episode/sub/"
                streamFromPlayerPage(playUrl, "anime4up$server", playUrl)?.let { return@withContext it }
            }
        }
        null
    }

    /**
     * The convenience entry point: find the show by title, pick the episode by
     * number, resolve it. When [malId] is known it is used first, which also
     * sidesteps the site's own episode numbering. The caller decides what to do
     * when this fails.
     */
    suspend fun streamFor(
        title: String,
        episodeNumber: Int,
        malId: Int? = null,
        altTitle: String? = null
    ): Result<Stream> =
        withContext(Dispatchers.IO) {
            runCatching {
                if (malId != null) {
                    resolveByMalId(malId, episodeNumber)?.let { return@runCatching it }
                }
                // The catalogue is indexed by romaji name only: "Kimetsu no Yaiba"
                // hits, "Demon Slayer" and the Arabic titles return nothing
                // (verified 2026-12-17), so the caller passes TMDB's original
                // title first and the localized one as [altTitle].
                val show = listOfNotNull(title, altTitle).firstNotNullOfOrNull { candidate ->
                    search(candidate).bestMatch(candidate)
                } ?: throw IllegalStateException("Anime4up: لا يوجد عمل بهذا الاسم")
                // Preferred path: the MAL id turns the whole resolve into one GET on
                // the player page. The POST route below only runs when the show has
                // no MAL link or that page has no stream.
                val mal = malIdForShow(show.url)
                if (mal != null) {
                    resolveByMalId(mal, episodeNumber)?.let { return@runCatching it }
                }
                val episode = episodes(show.url).firstOrNull { it.number == episodeNumber }
                    ?: throw IllegalStateException("Anime4up: الحلقة $episodeNumber غير متاحة")
                resolve(episode.url)
                    ?: throw IllegalStateException("Anime4up: مفيش سيرفر مباشر للحلقة دي")
            }
        }

    /**
     * Shapes a [Stream] as the app's existing [VideoFile], so it travels the
     * same path a MovieBox link does. `streamType = "hls"` is the signal the
     * player needs (the URL has no `.m3u8` extension).
     */
    fun toVideoFile(stream: Stream, season: Int, episode: Int): VideoFile {
        val subtitles = if (stream.subtitleUrl != null) {
            listOf(
                Subtitle(
                    languageCode = "ar",
                    languageName = stream.subtitleLabel ?: "العربية",
                    url = stream.subtitleUrl
                )
            )
        } else {
            emptyList()
        }
        return VideoFile(
            url = stream.url,
            resolution = stream.quality.filter { it.isDigit() }.toIntOrNull() ?: 0,
            size = 0L,
            sizeString = "",
            season = season,
            episode = episode,
            resourceId = "anime4up:${stream.episodeUrl}",
            subtitlesAvailable = subtitles.isNotEmpty(),
            hasArabicSubtitle = subtitles.isNotEmpty(),
            arabicSubtitleUrl = stream.subtitleUrl,
            allSubtitles = subtitles,
            codec = "h264",
            duration = 0,
            sourceUrl = stream.episodeUrl,
            streamType = "hls",
            cookie = null,
            headers = null
        )
    }

    // ------------------------------------------------------------------ internals

    /** Best catalogue row for a title: exact name, then starts-with, then contains. */
    private fun List<Show>.bestMatch(title: String): Show? {
        val wanted = normalize(title)
        if (wanted.isEmpty()) return null
        return firstOrNull { normalize(it.name) == wanted }
            ?: firstOrNull { normalize(it.name).startsWith(wanted) }
            ?: firstOrNull { normalize(it.name).contains(wanted) }
            ?: firstOrNull { wanted.contains(normalize(it.name)) && normalize(it.name).length > 3 }
    }

    private fun normalize(value: String): String = value.lowercase()
        .replace(Regex("""\(tv\)|\(dub\)|\(sub\)|the |anime|انمي"""), " ")
        .replace(Regex("""[^a-z0-9\u0600-\u06FF]+"""), " ")
        .trim()

    /**
     * Player page -> [Stream]. The page answers 403 without a Referer
     * (verified 2026-12-17), so one is always sent.
     */
    private fun streamFromPlayerPage(
        playUrl: String,
        serverName: String,
        episodeUrl: String
    ): Stream? {
        val playerHtml = get(playUrl, referer = "$base/") ?: return null
        val rawUrl = STREAM_URL.find(playerHtml)?.groupValues?.get(1) ?: return null
        val streamUrl = runCatching { JSONTokener(rawUrl).nextValue() as String }.getOrNull()
            ?: return null
        if (streamUrl.isBlank()) return null
        val playableUrl = hlsUrl(streamUrl)
        val track = arabicTrack(playerHtml)
        return Stream(
            url = playableUrl,
            subtitleUrl = track?.first,
            subtitleLabel = track?.second,
            quality = masterQuality(playableUrl, playUrl),
            serverName = serverName,
            episodeUrl = episodeUrl
        )
    }

    private fun resolveServer(episodeUrl: String, episodeId: String, watchId: String): String? {
        val url = if (proxyBase.isEmpty()) "$episodeUrl?a4sl_media=1"
        else "$proxyBase/api/a4u/servers"
        val body = FormBody.Builder()
            .add("ep", episodeId)
            .add("kind", "watch")
            .add("id", watchId)
            .apply { if (proxyBase.isNotEmpty()) add("url", episodeUrl) }
            .build()
        val request = Request.Builder()
            .url(url)
            .post(body)
            .header("User-Agent", USER_AGENT)
            .header("Referer", episodeUrl)
            .header("Accept", "application/json")
            .header("X-Requested-With", "XMLHttpRequest")
            .build()
        return runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val text = response.body?.string().orEmpty()
                if (text.isBlank()) return null
                org.json.JSONObject(text).optString("play").ifBlank { null }
            }
        }.getOrNull()
    }

    /** `{file, label}` pairs the player page exposes; Arabic first. */
    private fun arabicTrack(playerHtml: String): Pair<String, String>? {
        val raw = TRACKS.find(playerHtml)?.groupValues?.get(1) ?: return null
        val array = runCatching { JSONArray(raw) }.getOrNull() ?: return null
        val tracks = (0 until array.length()).mapNotNull { i ->
            val item = array.optJSONObject(i) ?: return@mapNotNull null
            val file = item.optString("file")
            val label = item.optString("label")
            if (file.isBlank()) null else file to label
        }
        return tracks.firstOrNull { it.second.contains("عرب") } ?: tracks.firstOrNull()
    }

    /**
     * Gives the playlist a `.m3u8` path so Media3 infers HLS, keeping the token
     * query intact. The CDN ignores the path (verified 2026-12-17: same master
     * playlist, same variants, same segments).
     */
    private fun hlsUrl(raw: String): String {
        val queryStart = raw.indexOf('?')
        val path = if (queryStart >= 0) raw.substring(0, queryStart) else raw
        val query = if (queryStart >= 0) raw.substring(queryStart) else ""
        if (path.endsWith(".m3u8")) return raw
        val withFile = if (path.endsWith("/")) path + "stream.m3u8" else "$path/stream.m3u8"
        return withFile + query
    }

    /** Highest height in the master playlist, e.g. "1080p"; empty when unknown. */
    private fun masterQuality(masterUrl: String, referer: String): String {
        val body = get(masterUrl, referer = referer) ?: return ""
        val heights = RESOLUTION.findAll(body)
            .mapNotNull { it.groupValues.getOrNull(2)?.toIntOrNull() }
            .toList()
        val best = heights.maxOrNull() ?: return ""
        return "${best}p"
    }

    /** Our own origin when one is configured; empty means the site directly. */
    private val proxyBase: String = Anime4upConfig.PROXY_BASE.trimEnd('/')

    /**
     * Where a request actually goes. With a proxy configured, the catalogue and
     * every HTML page are fetched through it; media stays direct (see
     * [Anime4upConfig]). With no proxy this is the url unchanged.
     */
    private fun routed(url: String): String {
        if (proxyBase.isEmpty()) return url
        return when {
            url.contains("/wp-json/wp/v2/anime") -> {
                val query = if (url.contains('?')) url.substringAfter('?') else ""
                if (query.isEmpty()) "$proxyBase/api/a4u/catalog"
                else "$proxyBase/api/a4u/catalog?$query"
            }
            // The Arabic VTT lives on the site itself, not on the CDN, so it has to
            // ride the proxy like any other page; only media playlists stay direct.
            url.contains(".m3u8") -> url
            else -> "$proxyBase/api/a4u/page?url=" +
                java.net.URLEncoder.encode(url, "UTF-8")
        }
    }

    private fun get(url: String, referer: String? = null): String? {
        val target = routed(url)
        var attempt = 0
        while (true) {
            attempt++
            var retry = false
            val body = runCatching {
                val builder = Request.Builder()
                    .url(target)
                    .header("User-Agent", USER_AGENT)
                    .header("Accept-Language", "ar,en;q=0.9")
                if (referer != null) builder.header("Referer", referer)
                client.newCall(builder.build()).execute().use { response ->
                    if (!response.isSuccessful) {
                        lastFailure = if (
                            response.code == 403 || response.code == 451 || response.code == 503
                        ) "blocked:${response.code}" else "http:${response.code}"
                        markHardFailure(lastFailure)
                        // The site's own database throws intermittent 500s even to a
                        // direct request, so one quick retry turns most of them into
                        // a normal answer instead of a failure the viewer sees.
                        retry = response.code >= 500
                        null
                    } else {
                        lastFailure = null
                        quietUntilMs = 0L
                        response.body?.string()
                    }
                }
            }.getOrElse { error ->
                lastFailure = when (error) {
                    is java.net.UnknownHostException -> "dns"
                    is java.net.SocketTimeoutException -> "timeout"
                    is java.io.InterruptedIOException -> "timeout"
                    is javax.net.ssl.SSLException -> "tls"
                    is java.io.IOException -> "io"
                    else -> "unknown"
                }
                markHardFailure(lastFailure)
                retry = lastFailure == "timeout" || lastFailure == "io"
                null
            }
            if (body != null || !retry || attempt >= 3) return body
            runCatching { Thread.sleep(500) }
        }
    }

    private fun absolute(href: String): String =
        if (href.startsWith("http")) href else base.trimEnd('/') + "/" + href.trimStart('/')

    /** The slugs are percent-encoded Arabic; episode numbers are easier to read decoded. */
    private fun decodeArabic(value: String): String =
        runCatching { java.net.URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
}
