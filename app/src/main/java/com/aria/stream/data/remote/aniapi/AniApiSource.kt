package com.aria.stream.data.remote.aniapi

import com.aria.stream.utils.PrefsKeys

import android.content.Context
import com.aria.stream.data.remote.HttpClients
import com.aria.stream.data.remote.moviebox.models.VideoFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.text.Normalizer

/**
 * Client for ani-api (ahmedio3/ani-api), the JSON wrapper around the
 * ani-cli-arabic providers. It returns direct CDN links only; the video
 * never passes through the API.
 *
 * Providers wired here, by Ahmed's choice (Arabic subtitles, no dub):
 *  - animeify: Arabic hardsub, served from Vercel with Wispbyte behind it
 *    only if it comes back.
 *  - hianime: English HLS, backup only.
 *
 * There is no TMDB or usable MAL id in the API answers, so matching is by
 * title + season, anime titles only, with the confirmed match cached.
 */
object AniApiSource {

    const val ANIMEIFY = "animeify"
    const val HIANIME = "hianime"

    private const val VERCEL = "https://ani-api-beige.vercel.app"
    private const val WISPBYTE = "http://78.154.103.33:14192"

    /**
     * Base URLs per provider, best first.
     *
     * Animeify's Mediafire links are bound to the resolving IP: from the
     * phone they 302 to an HTML repair page, which the player reports as
     * PARSING_CONTAINER_UNSUPPORTED. So one attempt resolves AND relays
     * through the same host, same IP end to end. Vercel is primary since
     * Wispbyte stopped the server for high CPU on 2026-12-18; Wispbyte
     * stays as a fallback if it ever returns.
     */
    private fun bases(provider: String): List<String> = listOf(VERCEL, WISPBYTE)

    /** Arabic hardsub providers: no external subtitle track on top. */
    fun hasHardsub(provider: String): Boolean =
        provider == ANIMEIFY ||
            com.aria.stream.data.remote.rules.RulesCatalog.source(provider)?.hardsub == true

    fun displayName(provider: String): String = when (provider) {
        ANIMEIFY -> "Animeify"
        HIANIME -> "HiAnime"
        else -> com.aria.stream.data.remote.rules.RulesCatalog
            .source(provider)?.name ?: provider
    }

    /** One search hit the user may have to pick between. */
    data class Candidate(
        val id: String,
        val title: String,
        val episodes: String,
        val type: String
    )

    sealed class Outcome {
        data class Files(val files: List<VideoFile>) : Outcome()
        data class Ambiguous(val candidates: List<Candidate>) : Outcome()
        data class Failed(val reason: String) : Outcome()
    }

    internal data class Hit(
        val id: String,
        val titles: List<String>,
        val type: String,
        val episodes: Int?,
        val score: Int,
        // Position in the provider's own search answer. Animeify indexes
        // by romaji name, so its top hit for an
        // English TMDB title ("Attack on Titan" -> "Shingeki no Kyojin")
        // shares no words with the query and title similarity alone
        // scores it zero. The provider already ranked it first for that
        // exact query, and that ranking is the match signal.
        val rank: Int = 99
    )

    /**
     * Resolve one episode (or a movie, season 0) from [provider].
     *
     * [titles] are the TMDB names to try, best first (original, English,
     * displayed). [episodeCount] is TMDB's count for the season when known.
     * A confirmed match is cached under tmdbId+season+provider; stream URLs
     * are never cached.
     */
    suspend fun resolve(
        context: Context,
        provider: String,
        tmdbId: Int?,
        titles: List<String>,
        season: Int,
        episode: Int,
        isTv: Boolean,
        episodeCount: Int? = null,
        forcedAnimeId: String? = null
    ): Outcome = withContext(Dispatchers.IO) {
        val prefs = context.getSharedPreferences(PrefsKeys.FILE_ANIAPI_MATCHES, Context.MODE_PRIVATE)
        val cacheKey = if (tmdbId != null) PrefsKeys.aniapiMatch(tmdbId, season, provider) else null

        var lastFailure = Outcome.Failed(
            "${displayName(provider)}: مفيش روابط للحلقة دي"
        )
        for ((index, base) in bases(provider).withIndex()) {
            // The fallback is only worth trying when it is actually up:
            // a dead host must not add its connect timeouts to a failure
            // the primary already answered.
            if (index > 0 && !isBaseUp(base)) continue
            when (val outcome = resolveOnBase(
                base, provider, titles, season, episode, isTv, episodeCount,
                forcedAnimeId ?: cacheKey?.let { prefs.getString(it, null) }
            )) {
                is BaseOutcome.Files -> {
                    if (cacheKey != null) {
                        prefs.edit().putString(cacheKey, outcome.animeId).apply()
                    }
                    return@withContext Outcome.Files(outcome.files)
                }
                is BaseOutcome.Ambiguous ->
                    return@withContext Outcome.Ambiguous(outcome.candidates)
                is BaseOutcome.Failed -> lastFailure = Outcome.Failed(outcome.reason)
            }
        }
        // A cached match that stopped answering everywhere is dropped,
        // not trusted.
        if (forcedAnimeId == null && cacheKey != null) {
            prefs.edit().remove(cacheKey).apply()
        }
        lastFailure
    }

    /** Files plus the match that produced them, for the cache. */
    private sealed class BaseOutcome {
        data class Files(val files: List<VideoFile>, val animeId: String) : BaseOutcome()
        data class Ambiguous(val candidates: List<Candidate>) : BaseOutcome()
        data class Failed(val reason: String) : BaseOutcome()
    }

    /**
     * One whole attempt on one host: search, match and stream links all
     * come from [base], so the proxy URL built from its links is relayed
     * by the same IP that resolved them.
     */
    private fun resolveOnBase(
        base: String,
        provider: String,
        titles: List<String>,
        season: Int,
        episode: Int,
        isTv: Boolean,
        episodeCount: Int?,
        knownAnimeId: String?
    ): BaseOutcome {
        val animeId = knownAnimeId ?: run {
            val hits = searchAll(base, provider, titles)
            if (hits.isEmpty()) {
                return BaseOutcome.Failed(
                    "${displayName(provider)}: مفيش نتيجة مطابقة"
                )
            }
            val ranked = hits
                .map { it.copy(score = score(it, titles, season, isTv, episodeCount)) }
                .filter { it.score > 0 }
                .sortedByDescending { it.score }
            if (ranked.isEmpty()) {
                return BaseOutcome.Failed(
                    "${displayName(provider)}: مفيش نتيجة مطابقة للموسم ده"
                )
            }
            val best = ranked.first()
            val second = ranked.getOrNull(1)
            // Close scores mean a real choice (arc names, split parts):
            // ask once, remember the answer, never guess a wrong season.
            if (second != null && best.score - second.score < 15) {
                return BaseOutcome.Ambiguous(
                    ranked.take(6).map {
                        Candidate(
                            id = it.id,
                            title = it.titles.firstOrNull().orEmpty(),
                            episodes = it.episodes?.toString().orEmpty(),
                            type = it.type
                        )
                    }
                )
            }
            best.id
        }

        val files = streams(
            base, provider, animeId, if (isTv) episode else 1, season, episode
        )
        if (files.isEmpty()) {
            return BaseOutcome.Failed(
                "${displayName(provider)}: مفيش روابط للحلقة دي"
            )
        }
        return BaseOutcome.Files(files, animeId)
    }

    /** Remember a manual pick so the same title never asks twice. */
    fun rememberMatch(context: Context, tmdbId: Int?, season: Int, provider: String, animeId: String) {
        if (tmdbId == null) return
        context.getSharedPreferences(PrefsKeys.FILE_ANIAPI_MATCHES, Context.MODE_PRIVATE)
            .edit().putString(PrefsKeys.aniapiMatch(tmdbId, season, provider), animeId).apply()
    }

    // ------------------------------------------------------------------ http

    private fun getJson(base: String, path: String): JSONObject? {
        // One retry on the primary: Animeify search times out, then
        // answers. The fallback gets one short attempt only, so a dead
        // Wispbyte cannot stall resolution behind its connect timeout.
        val attempts = if (base == VERCEL) 2 else 1
        val client = if (base == VERCEL) {
            HttpClients.withTimeouts(10, 30, 40)
        } else {
            HttpClients.withTimeouts(4, 15, 20)
        }
        repeat(attempts) {
            val body = runCatching {
                val request = Request.Builder()
                    .url(base + path)
                    .header("Accept", "application/json")
                    .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) null else response.body?.string()
                }
            }.getOrNull() ?: return@repeat
            val json = runCatching { JSONObject(body) }.getOrNull() ?: return@repeat
            if (json.optBoolean("ok")) return json.optJSONObject("data")
            // ok:false is the provider answering, not the host dying.
            return null
        }
        return null
    }

    /** Quick liveness check before spending a fallback attempt on a host. */
    private fun isBaseUp(base: String): Boolean =
        getJson(base, "/api/health")?.optString("status") == "up"

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")

    // ---------------------------------------------------------------- search

    private fun searchAll(base: String, provider: String, titles: List<String>): List<Hit> {
        val byId = LinkedHashMap<String, Hit>()
        for (title in titles.map { it.trim() }.filter { it.length >= 2 }.distinct()) {
            val data = getJson(base, "/api/search?q=${enc(title)}&provider=$provider")
                ?: continue
            val results = data.optJSONArray("results") ?: continue
            for (i in 0 until results.length()) {
                val item = results.optJSONObject(i) ?: continue
                val id = item.optString("id")
                if (id.isBlank() || byId.containsKey(id)) continue
                val names = listOf(
                    item.optString("title_en"),
                    item.optString("title_romaji"),
                    item.optString("title_ar"),
                    item.optString("title_jp")
                ).filter { it.isNotBlank() }.distinct()
                val other = item.optJSONArray("other_names")
                val allNames = if (other == null) names else names +
                    (0 until other.length()).map { other.optString(it) }
                        .filter { it.isNotBlank() }
                byId[id] = Hit(
                    id = id,
                    titles = allNames.distinct(),
                    type = item.optString("type"),
                    episodes = item.optString("episodes").toIntOrNull(),
                    score = 0,
                    rank = i
                )
            }
            if (byId.isNotEmpty()) break
        }
        return byId.values.toList()
    }

    // -------------------------------------------------------------- matching

    private fun normalize(value: String): String {
        val stripped = Normalizer.normalize(value, Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .lowercase()
            .replace("&", " and ")
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
            .replace(Regex("\\s+"), " ")
        return stripped
            .replace("shippuuden", "shippuden")
            .replace("yuukaku", "yukaku")
    }

    /** Season number a provider title claims, or null when it claims none. */
    private fun titleSeason(normalized: String): Int? {
        Regex("\\bseason (\\d+)\\b").find(normalized)?.let {
            return it.groupValues[1].toIntOrNull()
        }
        Regex("\\bs(\\d+)\\b").find(normalized)?.let {
            return it.groupValues[1].toIntOrNull()
        }
        Regex("\\b(\\d+)(?:st|nd|rd|th) season\\b").find(normalized)?.let {
            return it.groupValues[1].toIntOrNull()
        }
        return when {
            normalized.contains("final season") -> -1
            else -> null
        }
    }

    private fun isSpecial(hit: Hit): Boolean {
        val type = hit.type.uppercase()
        if (type.contains("MOVIE") || type.contains("OVA") ||
            type.contains("SPECIAL") || type.contains("ONA")
        ) return true
        val joined = hit.titles.joinToString(" ") { normalize(it) }
        return Regex("\\b(movie|ova|special|recap)\\b").containsMatchIn(joined)
    }

    internal fun score(
        hit: Hit,
        titles: List<String>,
        season: Int,
        isTv: Boolean,
        episodeCount: Int?
    ): Int {
        if (isTv && isSpecial(hit)) return 0
        if (!isTv && !isSpecial(hit) && hit.type.uppercase().contains("SERIES")) return 0

        val wanted = titles.map { normalize(it) }.filter { it.isNotBlank() }
        if (wanted.isEmpty()) return 0
        var best = 0
        for (name in hit.titles) {
            val candidate = normalize(name)
            if (candidate.isBlank()) continue
            for (want in wanted) {
                var value = when {
                    candidate == want -> 100
                    candidate.startsWith("$want ") -> 85
                    want.startsWith("$candidate ") -> 70
                    candidate.contains(want) || want.contains(candidate) -> 55
                    else -> {
                        val wantWords = want.split(" ").toSet()
                        val candWords = candidate.split(" ").toSet()
                        val common = wantWords.intersect(candWords).size
                        if (common == 0) 0
                        else (40.0 * common / maxOf(wantWords.size, candWords.size)).toInt()
                    }
                }
                if (value == 0) continue
                if (isTv && season > 0) {
                    when (val claimed = titleSeason(candidate)) {
                        season -> value += 25
                        null -> value += if (season == 1) 15 else -10
                        -1 -> value += 5
                        else -> value -= 60
                    }
                }
                if (value > best) best = value
            }
        }
        // Provider ranking: the first hits for the exact TMDB title are
        // the match even when the names share no words (romaji vs English).
        // Season claims still apply on top, so "Shingeki no Kyojin S2"
        // does not win season 1 just for ranking second.
        val rankBase = when (hit.rank) {
            0 -> 90
            1 -> 78
            2 -> 68
            3 -> 58
            4 -> 50
            else -> 0
        }
        if (rankBase > 0) {
            var ranked = rankBase
            if (isTv && season > 0) {
                val claimed = hit.titles
                    .mapNotNull { titleSeason(normalize(it)) }
                    .firstOrNull()
                ranked += when (claimed) {
                    season -> 25
                    null -> if (season == 1) 15 else -10
                    -1 -> 5
                    else -> -60
                }
            }
            if (ranked > best) best = ranked
        }
        if (best <= 0) return 0
        if (episodeCount != null && hit.episodes != null) {
            best += when {
                hit.episodes == episodeCount -> 10
                kotlin.math.abs(hit.episodes - episodeCount) <= 2 -> 4
                else -> -8
            }
        }
        return best
    }

    // --------------------------------------------------------------- streams

    private fun streams(
        base: String,
        provider: String,
        animeId: String,
        episodeForApi: Int,
        season: Int,
        episode: Int
    ): List<VideoFile> {
        val data = getJson(
            base,
            "/api/streams?id=${enc(animeId)}&episode=$episodeForApi&provider=$provider"
        ) ?: return emptyList()
        val qualities = data.optJSONObject("streams")?.optJSONArray("Qualities")
            ?: return emptyList()
        val files = mutableListOf<VideoFile>()
        for (i in 0 until qualities.length()) {
            val item = qualities.optJSONObject(i) ?: continue
            val url = item.optString("direct_url")
            // Only direct files: page/host links (Fembed, Mixdrop) are not
            // playable here and are dropped, like externalUrl in Stremio.
            if (!url.startsWith("http")) continue
            val ext = item.optString("ext").lowercase()
            val isHls = ext == "m3u8" || url.contains(".m3u8")
            if (!isHls && ext != "mp4" && ext != "mkv" &&
                !url.substringBefore("?").endsWith(".mp4") &&
                !url.substringBefore("?").endsWith(".mkv")
            ) continue
            val headers = mutableMapOf<String, String>()
            item.optJSONObject("headers")?.let { obj ->
                obj.keys().forEach { key -> headers[key] = obj.optString(key) }
            }
            val resolution = item.optString("res")
                .filter { it.isDigit() }.toIntOrNull()
                ?: Regex("(\\d{3,4})p").find(item.optString("name"))
                    ?.groupValues?.getOrNull(1)?.toIntOrNull()
                ?: 0
            // Animeify Mediafire links are bound to the resolving
            // server's IP: direct from the phone they answer 403 or an
            // HTML repair page. Relay through the same host that just
            // resolved them (Vercel first, Wispbyte only as fallback).
            val playUrl = if (provider == ANIMEIFY && url.contains("mediafire.com")) {
                "$base/api/proxy?url=${enc(url)}"
            } else url
            files.add(
                VideoFile(
                    url = playUrl,
                    resolution = resolution,
                    size = 0L,
                    sizeString = displayName(provider),
                    season = season,
                    episode = episode,
                    resourceId = "aniapi:$provider:$animeId:$episodeForApi",
                    subtitlesAvailable = hasHardsub(provider),
                    hasArabicSubtitle = hasHardsub(provider),
                    arabicSubtitleUrl = null,
                    allSubtitles = emptyList(),
                    codec = null,
                    duration = 0,
                    sourceUrl = url,
                    streamType = if (isHls) "hls" else "mp4",
                    cookie = null,
                    headers = headers.ifEmpty { null }
                )
            )
        }
        // Playback preference, not height order: 480p first (Ahmed's
        // default), then 720p, then 1080p, so a failed 480p falls
        // forward to a working higher quality. mp4 before mkv at a height.
        fun rank(resolution: Int): Int = when (resolution) {
            480 -> 0
            720 -> 1
            1080 -> 3
            else -> 2
        }
        return files.distinctBy { it.url }.sortedWith(
            compareBy<VideoFile> { rank(it.resolution) }
                .thenByDescending { it.resolution }
                .thenBy { if (it.sourceUrl.orEmpty().substringBefore("?")
                        .endsWith(".mkv")) 1 else 0 }
        )
    }
}
