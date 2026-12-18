package com.aria.stream.data.remote.stremio

import com.aria.stream.data.remote.HttpClients
import com.aria.stream.data.remote.moviebox.models.VideoFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * A client for the Stremio addon protocol, plus the two Arabic addons that
 * survived testing on 2026-12-18.
 *
 * The protocol is plain HTTP JSON: no auth, no cookies, no browser.
 *
 *  GET {base}/manifest.json                          -> id, name, types, resources, idPrefixes
 *  GET {base}/stream/{type}/{id}.json                -> {"streams":[...]}
 *  GET {base}/catalog/{type}/{catalogId}.json?search= -> {"metas":[...]}
 *  GET {base}/subtitles/{type}/{id}.json             -> {"subtitles":[...]}  (not used: see below)
 *
 * `type` is "movie" or "series". An id is `tt1234567` for a movie and
 * `tt1234567:1:4` for a series episode; addons also accept `tmdb:`, `kitsu:`,
 * `mal:`, `anilist:` and `tvdb:` prefixes. Tarboosh accepts `tmdb:`, which is
 * the id this app already owns, so no title matching happens anywhere here.
 *
 * One stream object looks like:
 *  {
 *    "name": "1080P",
 *    "description": "✎ Demon Slayer | S01 · E01\n▣ HLS\n⛉ Tarboosh · LuluStream\n⛿ ᴊᴀ · sᴜʙ (ᴀʀ)",
 *    "url": "https://host/path.m3u8?t=...",
 *    "behaviorHints": {
 *      "bingeGroup": "turkar-LuluStream-dub",
 *      "notWebReady": true,
 *      "proxyHeaders": { "request": { "User-Agent": "...", "Accept-Language": "ar,en;q=0.8" } }
 *    }
 *  }
 *
 * Four things that bite if ignored, all verified against the live addons:
 *  1. `behaviorHints.proxyHeaders.request` must be sent with the stream.
 *     LuluStream answers 403 to a mobile User-Agent and 200 to the addon's own
 *     desktop User-Agent plus `Accept-Language: ar`. Skip them and the source
 *     looks dead.
 *  2. `url` tokens expire (LuluStream carries e=28800, eight hours), so resolve
 *     per playback; never cache the URL.
 *  3. `description` labels are hints, not facts. Streams labelled "sᴜʙ (ᴀʀ)"
 *     were checked frame by frame and carried Japanese + romaji + Chinese
 *     hardcoded, no Arabic. Arabic *dubbing* (`bingeGroup` ending in "-dub") is
 *     the reliable Arabic option; Arabic subtitles for the JP streams should
 *     come from the app's own subtitle sources, which already run automatically.
 *  4. A stream may carry only `externalUrl` (a web page) or `infoHash`+`fileIdx`
 *     (a torrent). Neither is playable here, so both are dropped.
 */
class StremioAddon(
    manifestUrl: String = StremioSources.TARBOOSH,
    private val client: OkHttpClient = HttpClients.withReadTimeout(30)
) {

    companion object {
        /** Real heights already probed, keyed by stream url: one probe per stream. */
        private val probedResolutions = java.util.concurrent.ConcurrentHashMap<String, Int>()

        /**
         * The real height of a stream whose label says nothing. An mp4 is probed
         * with MediaMetadataRetriever (these files are faststart, so it answers
         * from the first bytes); an HLS stream is read from the variant playlist's
         * own RESOLUTION attribute. Zero means neither probe could answer.
         */
        suspend fun probeResolution(
            url: String,
            isHls: Boolean,
            headers: Map<String, String>
        ): Int = withContext(Dispatchers.IO) {
            probedResolutions[url]?.let { return@withContext it }
            val height = if (isHls) probeHls(url, headers) else probeMp4(url, headers)
            if (height != null && height > 0) probedResolutions[url] = height
            height ?: 0
        }

        private fun probeHls(url: String, headers: Map<String, String>): Int? = runCatching {
            val builder = Request.Builder().url(url).header("User-Agent", USER_AGENT)
            headers.forEach { (key, value) -> builder.header(key, value) }
            val body = HttpClients.withTimeouts(5, 8, 10)
                .newCall(builder.build()).execute().use { response ->
                    if (!response.isSuccessful) null else response.body?.string()
                } ?: return null
            Regex("""RESOLUTION=\d+x(\d{3,4})""").findAll(body)
                .mapNotNull { it.groupValues.getOrNull(1)?.toIntOrNull() }
                .maxOrNull()
        }.getOrNull()

        private fun probeMp4(url: String, headers: Map<String, String>): Int? = runCatching {
            val retriever = android.media.MediaMetadataRetriever()
            try {
                if (headers.isEmpty()) retriever.setDataSource(url)
                else retriever.setDataSource(url, headers)
                retriever.extractMetadata(
                    android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT
                )?.toIntOrNull()
            } finally {
                runCatching { retriever.release() }
            }
        }.getOrNull()

        private const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/120.0.0.0 Mobile Safari/537.36"

        /**
         * Shapes a candidate as the app's [VideoFile] so it rides the existing
         * player path. `streamType` is "hls" for playlists and "mp4" otherwise
         * (MKV goes through the same progressive path); [VideoFile.headers]
         * carries the proxy headers, and the player already forwards those to
         * DefaultHttpDataSource. Subtitles stay empty on purpose: the app's own
         * Arabic subtitle path fills them in.
         */
        fun toVideoFile(stream: AddonStream, season: Int, episode: Int): VideoFile = VideoFile(
            url = stream.url,
            resolution = stream.resolution,
            size = 0L,
            sizeString = "",
            season = season,
            episode = episode,
            resourceId = "stremio:${stream.bingeGroup ?: stream.label}",
            subtitlesAvailable = false,
            hasArabicSubtitle = false,
            arabicSubtitleUrl = null,
            allSubtitles = emptyList(),
            codec = null,
            duration = 0,
            sourceUrl = stream.url,
            streamType = if (stream.isHls) "hls" else "mp4",
            cookie = null,
            headers = stream.headers.ifEmpty { null }
        )
    }

    /** `https://host`, i.e. the manifest URL without its last segment. */
    val base: String = manifestUrl.substringBeforeLast("/manifest.json").trimEnd('/')

    /** What the addon says it can serve. */
    data class Manifest(
        val id: String,
        val name: String,
        val types: List<String>,
        val streamIdPrefixes: List<String>,
        /** Catalog ids this addon publishes, so a search catalog can be found. */
        val catalogIds: List<String> = emptyList()
    ) {
        fun serves(type: String, id: String): Boolean =
            (types.isEmpty() || types.contains(type)) &&
                (streamIdPrefixes.isEmpty() || streamIdPrefixes.any { id.startsWith(it) })
    }

    /** One playable candidate. [headers] is what the player must send with it. */
    data class AddonStream(
        val addonName: String,
        val label: String,
        val description: String,
        val url: String,
        val headers: Map<String, String>,
        val bingeGroup: String?,
        val isDub: Boolean,
        val isHls: Boolean,
        val resolution: Int,
        /** The addon says this entry carries Arabic subtitles. */
        val hasArabic: Boolean = false
    )

    /** Typed failure so the UI can say something useful in Arabic. */
    class Failure(val kind: Kind, message: String) : Exception(message) {
        enum class Kind { MANIFEST_UNREACHABLE, STREAM_CALL_FAILED, NO_PLAYABLE_STREAMS, ADDON_DOES_NOT_SERVE }
    }

    // ------------------------------------------------------------------ public

    suspend fun manifest(): Result<Manifest> = withContext(Dispatchers.IO) {
        runCatching {
            val body = get("$base/manifest.json")
                ?: throw Failure(Failure.Kind.MANIFEST_UNREACHABLE, "تعذّر الوصول إلى إضافة $base")
            val json = JSONObject(body)
            val streamPrefixes = mutableListOf<String>()
            val resources = json.optJSONArray("resources")
            if (resources != null) {
                for (i in 0 until resources.length()) {
                    val entry = resources.optJSONObject(i) ?: continue
                    if (entry.optString("name") != "stream") continue
                    val prefixes = entry.optJSONArray("idPrefixes") ?: continue
                    for (j in 0 until prefixes.length()) streamPrefixes.add(prefixes.optString(j))
                }
            }
            Manifest(
                id = json.optString("id"),
                name = json.optString("name").ifBlank { base },
                types = json.optJSONArray("types")?.let { arr ->
                    (0 until arr.length()).map { arr.optString(it) }
                }.orEmpty(),
                streamIdPrefixes = streamPrefixes,
                catalogIds = json.optJSONArray("catalogs")?.let { arr ->
                    (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString("id") }
                }.orEmpty()
            )
        }
    }

    /**
     * Every playable candidate for one id, best first: HLS before progressive,
     * higher resolution first, Arabic dub first inside the same resolution. An
     * empty list is a [Failure.NO_PLAYABLE_STREAMS], not a silent success, so
     * the caller can fall through to the next source.
     */
    suspend fun candidates(type: String, id: String): Result<List<AddonStream>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val body = get("$base/stream/$type/$id.json")
                    ?: throw Failure(Failure.Kind.STREAM_CALL_FAILED, failureMessage())
                val json = JSONObject(body)
                val array = json.optJSONArray("streams")
                val addonName = json.optString("addonName").ifBlank { base }
                val all = if (array == null) emptyList() else (0 until array.length())
                    .mapNotNull { i -> array.optJSONObject(i)?.toAddonStream(addonName) }
                if (all.isEmpty()) {
                    throw Failure(Failure.Kind.NO_PLAYABLE_STREAMS, "لا توجد روابط قابلة للتشغيل لهذا العمل")
                }
                // Arabic first, then resolution: a 480p with Arabic outranks a 1080p
                // without it. Nothing is filtered and nothing is collapsed: two 480p
                // rows can be two different servers, and the second may be the one
                // that plays.
                all.sortedWith(
                    compareByDescending<AddonStream> { it.hasArabic }
                        .thenByDescending { it.resolution }
                        .thenByDescending { it.isHls }
                        .thenByDescending { it.isDub }
                )
            }
        }

    /** TMDB movie id -> candidates. The id space Tarboosh accepts directly. */
    suspend fun movieCandidates(tmdbId: Int): Result<List<AddonStream>> =
        candidates("movie", "tmdb:$tmdbId")

    /** TMDB episode -> candidates, with the Arabic-dub flag on each one. */
    suspend fun episodeCandidates(tmdbId: Int, season: Int, episode: Int): Result<List<AddonStream>> =
        candidates("series", "tmdb:$tmdbId:$season:$episode")

    /**
     * The addon's own id for a title, from its search catalogue. Some addons
     * (Arabic Nuvio) do not accept tmdb ids at all and only answer their own
     * escaped ids, so this is the step before their stream call. The id is passed
     * back byte-exact: it contains percent-encoded Arabic.
     */
    suspend fun searchCatalogId(type: String, catalogId: String, title: String): String? =
        searchCatalogIds(type, catalogId, title).firstOrNull()

    /**
     * Candidate ids for a title, best first. Some sources answer nothing for the
     * same episode that another answers with nine streams, so the caller walks
     * these until one returns streams. Ids with a real source prefix (akwam_ and
     * friends) come before bare tt ids, which were the ones that came back empty.
     */
    suspend fun searchCatalogIds(
        type: String,
        catalogId: String,
        title: String
    ): List<String> = withContext(Dispatchers.IO) {
            // Stremio's search catalog is a path segment, not a query parameter.
            val query = java.net.URLEncoder.encode(title, "UTF-8")
            val body = get("$base/catalog/$type/$catalogId/search=$query.json")
                ?: return@withContext emptyList<String>()
            val metas = runCatching { JSONObject(body).optJSONArray("metas") }.getOrNull()
                ?: return@withContext emptyList()
            val rows = (0 until metas.length()).mapNotNull { i ->
                val meta = metas.optJSONObject(i) ?: return@mapNotNull null
                val id = meta.optString("id").ifBlank { return@mapNotNull null }
                id to meta.optString("name")
            }
            if (rows.isEmpty()) return@withContext emptyList()
            val wanted = title.trim().lowercase()
            val exact = rows.filter { it.second.trim().lowercase() == wanted }
            val loose = rows.filter { it.second.lowercase().contains(wanted) }
            (exact + loose + rows)
                .map { it.first }
                .distinct()
                .sortedBy { if (it.startsWith("tt")) 1 else 0 }
                .take(3)
        }

    /** The addon's own catalogue, for addons that do not take TMDB ids. */
    suspend fun catalog(type: String, catalogId: String, search: String? = null): Result<List<CatalogItem>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val query = if (search.isNullOrBlank()) "" else "?search=" + java.net.URLEncoder.encode(search, "UTF-8")
                val body = get("$base/catalog/$type/$catalogId.json$query")
                    ?: throw Failure(Failure.Kind.STREAM_CALL_FAILED, "تعذّر قراءة فهرس $base")
                val metas = JSONObject(body).optJSONArray("metas")
                    ?: return@runCatching emptyList<CatalogItem>()
                (0 until metas.length()).mapNotNull { i ->
                    val meta = metas.optJSONObject(i) ?: return@mapNotNull null
                    val id = meta.optString("id").ifBlank { return@mapNotNull null }
                    CatalogItem(id = id, name = meta.optString("name"), type = type, catalogId = catalogId)
                }
            }
        }

    data class CatalogItem(val id: String, val name: String, val type: String, val catalogId: String)

    // ---------------------------------------------------------------- internals

    private fun JSONObject.toAddonStream(addonName: String): AddonStream? {
        val url = optString("url")
        if (url.isBlank()) return null // externalUrl / infoHash / ytId: nothing to play
        val description = optString("description")
        val hints = optJSONObject("behaviorHints")
        val bingeGroup = hints?.optString("bingeGroup")?.ifBlank { null }
        val headers = mutableMapOf<String, String>()
        val request = hints?.optJSONObject("proxyHeaders")?.optJSONObject("request")
        if (request != null) {
            for (key in request.keys()) {
                val value = request.optString(key)
                if (value.isNotBlank()) headers[key] = value
            }
        }
        val label = optString("name").ifBlank { description.lineSequence().firstOrNull().orEmpty() }
        // FenixFlix states it outright ("resolution": "2160p"), others only say
        // it in the name or the description, and "4K" has no digits at all.
        // The addon's own field first, then its label. Tarboosh writes the quality
        // in Arabic on the Arabic entries: فل اتش دي 1080، اتش دي 720، اس دي 480.
        val resolution = optString("resolution").toResolutionOrZero()
            ?: (label + " " + description).toResolutionOrZero()
            ?: 0
        // The addon states Arabic availability in words: "الترجمة العربية متوفرة"
        // in the Arabic format, "sᴜʙ (ᴀʀ🇸🇦)" in the English one.
        val hasArabic = description.contains("الترجمة العربية متوفرة") ||
            description.contains("العربية متوفرة") ||
            Regex("""s[ᴜu]b\s*\(\s*ᴀ?[aA]?ʀ?[rR]""").containsMatchIn(description) ||
            Regex("""\(ᴀʀ""").containsMatchIn(description)
        val isHls = url.contains(".m3u8", ignoreCase = true) ||
            description.contains("HLS", ignoreCase = true)
        val isDub = bingeGroup?.contains("dub", ignoreCase = true) == true ||
            description.contains("مدبلج")
        return AddonStream(
            addonName = addonName,
            label = label,
            description = description,
            url = url,
            headers = headers,
            bingeGroup = bingeGroup,
            isDub = isDub,
            isHls = isHls,
            resolution = resolution,
            hasArabic = hasArabic
        )
    }

    /** "2160p" -> 2160, "4K" -> 2160, anything else -> null. */
    private fun String.toResolutionOrZero(): Int? {
        if (isBlank()) return null
        if (Regex("""(4k|uhd|2160)""", RegexOption.IGNORE_CASE).containsMatchIn(this)) return 2160
        // Arabic labels the addon actually writes.
        if (contains("فل اتش دي")) return 1080
        if (contains("فل اتش")) return 1080
        if (contains("غير معروفة")) return 0
        if (contains("اتش دي")) return 720
        if (contains("اس دي")) return 480
        return Regex("""(\d{3,4})""").find(this)?.groupValues?.get(1)?.toIntOrNull()
    }

    /**
     * Why the last request failed ("dns", "timeout", "blocked:403", "http:500",
     * "io", "tls"). The addon host can be blocked on a mobile network, and a
     * silent null would look like "no streams" instead of "unreachable".
     */
    @Volatile
    var lastFailure: String? = null
        private set

    fun failureMessage(): String = when {
        lastFailure == null -> "Stremio: الإضافة مردّتش"
        lastFailure == "dns" -> "Stremio: فشل DNS"
        lastFailure == "timeout" -> "Stremio: مفيش رد في الوقت"
        lastFailure == "tls" -> "Stremio: اتصال مشفّر مرفوض من الشبكة"
        lastFailure?.startsWith("blocked") == true ->
            "Stremio: الإضافة رفضت الطلب (${lastFailure?.removePrefix("blocked:")})"
        lastFailure?.startsWith("http") == true ->
            "Stremio: الإضافة ردت بخطأ ${lastFailure?.removePrefix("http:")}"
        else -> "Stremio: تعذر الاتصال بالإضافة"
    }

    private fun get(url: String): String? = runCatching {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                lastFailure = if (
                    response.code == 403 || response.code == 451 || response.code == 503
                ) "blocked:${response.code}" else "http:${response.code}"
                null
            } else {
                lastFailure = null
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
        null
    }
}

/**
 * The addons, in the order the app should try them. Add one line here to add a
 * source; nothing else in the adapter changes.
 */
object StremioSources {

    /** Arabic addon with direct HTTP streams from Arabic sites. Takes tmdb:/tt/kitsu:/mal:. */
    const val TARBOOSH = "https://tarboosh.wixct.cc/manifest.json"

    /**
     * Arabic Nuvio: aggregates 48+ Arabic sources. It does not accept tmdb ids, so
     * a catalog search resolves its own id first (see StremioAddon.searchCatalogId).
     */
    const val NUVIO = "https://arabic-nuvio-addon.arabic-nuvio.workers.dev/manifest.json"

    /** Arabic-dubbed animation index. Small catalogue, direct MKV files, tt ids only. */
    const val ARMATION = "https://armation.vercel.app/manifest.json"

    /**
     * AKO Arabic sources. The addon's whole config is base64 inside the path, so
     * this is the constant to use as-is. Honest resolution labels (360/480/720/
     * 1080) where Tarboosh often says unknown, and Arabic verified in the picture.
     */
    const val AKO = "https://akotv.sweenyxq.me/c_eyJjIjpbImFyYWJpYy1tb3ZpZXMiLCJhcmFiaWMtc2VyaWVzIiwicmFtYWRhbiIsInR1cmtpc2giLCJmb3JlaWduIiwiY2xhc3NpYy1jYXJ0b29ucyJdLCJxIjpbIjIxNjBwIiwiMTA4MHAiLCI3MjBwIiwiNDgwcCJdLCJzIjpbInNob29mbGl2ZSIsImVzaGVlZXEiLCJzaG9vZnZvZCIsInZpbmlwbGF5Iiwia3JtenkiLCJzdGFyZGltYSIsInR4Y2ltYSIsImFyYWJmbGV4IiwidG9wY2luZW1hIiwiZGltYXRvb24iLCJhcmFic2VlZCJdLCJvIjoiZGVzYyIsIm1xIjowLCJtcCI6MH0/manifest.json"

    /**
     * Best free quality of the addons tested: 2160p HEVC for a movie, 1080p for
     * series and anime, direct mp4 over plain HTTP, no account. No Arabic
     * anything: audio is en/pt-BR and it carries no subtitles at all.
     */
    const val FENIXFLIX = "https://fenixflix.fenixhub.online/manifest.json"

    /**
     * Try order for playback. Tarboosh first because it is the Arabic one
     * (burned-in Arabic subtitles and Arabic dubs); FenixFlix next for quality;
     * Armation last because its catalogue is tiny.
     */
    // FenixFlix is deliberately not in the list: it carries no Arabic at all and
    // its selling point is 4K, which is not what this app is for.
    val ALL: List<String> = listOf(TARBOOSH, NUVIO, AKO, ARMATION)

    /** Result of asking every addon in turn. [manifestUrl] says who answered. */
    data class Sourced(val manifestUrl: String, val addonName: String, val streams: List<StremioAddon.AddonStream>)

    /**
     * Asks every addon in [ALL] and merges what they return, so one dead addon
     * costs a request rather than a failed playback, and a stream one addon
     * cannot label does not hide a labelled 480p from another. Sorted Arabic
     * first, then resolution, then HLS, then dub; nothing is dropped and no
     * duplicate url is shown twice.
     */
    /** Fast addons: they answer in a second or two and start playback. */
    val FAST: List<String> = listOf(TARBOOSH, ARMATION)

    /** Nuvio answers by catalog id, which costs a search first: never on the fast path. */
    val NUVIO_ONLY: List<String> = listOf(NUVIO)

    /** Slow addon: queried on its own so it can never delay the fast ones. */
    val SLOW: List<String> = listOf(AKO)

    /** Id per (type, title) for addons that only answer their own ids. Never media urls. */
    private val idCache = java.util.concurrent.ConcurrentHashMap<String, String>()

    suspend fun resolve(
        type: String,
        id: String,
        manifests: List<String> = ALL,
        title: String? = null
    ): Result<Sourced> = withContext(Dispatchers.IO) {
        val merged = mutableListOf<StremioAddon.AddonStream>()
        var firstManifest: String? = null
        var firstAddonName: String? = null
        var lastFailure: Throwable? = null
        for (manifestUrl in manifests) {
            val addon = StremioAddon(manifestUrl)
            val manifest = addon.manifest().getOrNull()
            var addonId = id
            if (manifest != null && !manifest.serves(type, id)) {
                // The addon wants its own id: search its catalog once per title.
                val key = "$type|${title.orEmpty()}"
                val catalog = if (type == "series") "arabic_search_series"
                else "arabic_search_movies"
                if (catalog !in (manifest?.catalogIds ?: emptyList())) continue
                val cached = idCache[key]
                val candidates = if (cached != null) listOf(cached)
                else title?.takeIf { it.isNotBlank() }?.let { t ->
                    addon.searchCatalogIds(type, catalog, t)
                }.orEmpty()
                if (candidates.isEmpty()) continue
                val parts = id.split(":")
                var best: List<StremioAddon.AddonStream> = emptyList()
                for (candidate in candidates) {
                    val candidateId = if (type == "series") {
                        "$candidate:${parts.getOrNull(2) ?: 1}:${parts.getOrNull(3) ?: 1}"
                    } else {
                        candidate
                    }
                    val got = addon.candidates(type, candidateId).getOrNull().orEmpty()
                    if (got.isNotEmpty()) {
                        idCache[key] = candidate
                        best = got
                        break
                    }
                }
                if (best.isEmpty()) continue
                if (firstManifest == null) {
                    firstManifest = manifestUrl
                    firstAddonName = manifest?.name ?: manifestUrl
                }
                merged += best
                continue
            }
            val candidates = addon.candidates(type, addonId)
            val streams = candidates.getOrNull()
            if (streams.isNullOrEmpty()) {
                lastFailure = candidates.exceptionOrNull() ?: lastFailure
                continue
            }
            if (firstManifest == null) {
                firstManifest = manifestUrl
                firstAddonName = manifest?.name ?: manifestUrl
            }
            merged += streams
        }
        if (merged.isEmpty()) {
            return@withContext Result.failure(
                lastFailure ?: StremioAddon.Failure(
                    StremioAddon.Failure.Kind.NO_PLAYABLE_STREAMS,
                    "لا توجد روابط قابلة للتشغيل لهذا العمل"
                )
            )
        }
        val ordered = merged.distinctBy { it.url }.sortedWith(
            compareByDescending<StremioAddon.AddonStream> { it.hasArabic }
                .thenByDescending { it.resolution }
                .thenByDescending { it.isHls }
                .thenByDescending { it.isDub }
        )
        Result.success(Sourced(firstManifest ?: "", firstAddonName ?: "", ordered))
    }

}
