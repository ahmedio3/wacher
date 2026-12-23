package com.aria.stream.mal

import com.aria.stream.data.remote.HttpClients
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Anime catalog data behind the MAL screens.
 *
 * Jikan, the keyless MAL mirror this used first, stopped answering:
 * search sat on skeletons on the device and timed out from the build
 * environment too (no response in 15 s, and its public status check
 * reported no response in 20 s). AniList's GraphQL answered 403 from
 * the build environment, so it could not be proven either.
 *
 * Kitsu's public JSON:API answered live in about a second for the
 * same searches and, through its mappings, carries each title's real
 * MyAnimeList id, so saved provider matches and MAL identity stay
 * exactly as they were. Titles (romaji/english/native), episode
 * counts and episode order are the catalog's own; the score shown is
 * Kitsu's community rating out of 10. The official MAL API still
 * needs a registered client id (a browser registration) and can
 * replace this source behind the same interface later.
 *
 * Parsing is tree-based and fully optional-field tolerant: a shape
 * change degrades one field, never the whole screen.
 */
object MalClient {

    private const val BASE = "https://kitsu.io/api/edge"

    // Sparse fields keep a 20-result search near 45 KB instead of
    // the 109 KB full payload, which matters on a slow phone link.
    private const val ANIME_FIELDS =
        "canonicalTitle,titles,abbreviatedTitles,synopsis,averageRating," +
            "subtype,episodeCount,episodeLength,startDate,status," +
            "posterImage,mappings,categories"
    private const val SEARCH_QUERY =
        "include=mappings,categories" +
            "&fields[anime]=$ANIME_FIELDS" +
            "&fields[mappings]=externalSite,externalId" +
            "&fields[categories]=title"

    // One bounded call: a catalog search must answer or fail in
    // seconds, never sit on skeletons through a 20 s read timeout
    // twice. Derived from the shared client, like the TMDB client.
    private val client = HttpClients.base.newBuilder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.SECONDS)
        .build()

    private val mapper = ObjectMapper()

    private val searchCache = LinkedHashMap<String, List<MalAnime>>()
    private val detailCache = LinkedHashMap<Int, MalAnime>()
    private val episodesCache = LinkedHashMap<Int, List<MalEpisode>>()

    /** MAL id (or negative Kitsu id when unmapped) to Kitsu id. */
    private val kitsuIdByMalId = HashMap<Int, Int>()

    class MalException(message: String, cause: Throwable? = null) :
        Exception(message, cause)

    suspend fun search(query: String): Result<List<MalAnime>> {
        val key = query.trim().lowercase()
        synchronized(searchCache) { searchCache[key] }?.let {
            return Result.success(it)
        }
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        return getJson(
            "$BASE/anime?filter[text]=$encoded&page[limit]=20&$SEARCH_QUERY"
        ).mapCatching { root ->
            val included = includedByKey(root)
            val items = root.path("data").mapNotNull {
                parseAnime(it, included)
            }
            synchronized(searchCache) {
                searchCache[key] = items
                trim(searchCache)
            }
            // Search rows already carry everything the detail screen
            // shows, so opening one is instant instead of a second
            // request.
            synchronized(detailCache) {
                items.forEach { detailCache[it.malId] = it }
                trim(detailCache)
            }
            items
        }
    }

    suspend fun detail(malId: Int): Result<MalAnime> {
        synchronized(detailCache) { detailCache[malId] }?.let {
            return Result.success(it)
        }
        val root = if (malId < 0) {
            getJson("$BASE/anime/${-malId}?$SEARCH_QUERY")
        } else {
            // Cold open (history, continue watching): resolve the
            // MAL id through Kitsu's mappings to its own entry.
            getJson(
                "$BASE/mappings?filter[externalSite]=myanimelist/anime" +
                    "&filter[externalId]=$malId&include=item"
            )
        }.getOrElse { return Result.failure(it) }
        val included = includedByKey(root)
        val node = if (malId < 0) {
            root.path("data")
        } else {
            root.path("included").firstOrNull { it.path("type").asText() == "anime" }
        }
        val anime = node?.let { parseAnime(it, included) }
            ?: return Result.failure(
                MalException("العمل ده مش موجود في كتالوج الأنمي")
            )
        synchronized(detailCache) {
            detailCache[anime.malId] = anime
            trim(detailCache)
        }
        return Result.success(anime)
    }

    /**
     * Every episode in order. Kitsu pages episodes 20 at a time, so
     * a long runner would cost a request per 20 episodes; past 60
     * the numbered list from the known count is returned at once
     * (the detail screen already renders that shape) instead of
     * making the viewer wait on a dozen pages for titles.
     */
    suspend fun episodes(malId: Int): Result<List<MalEpisode>> {
        synchronized(episodesCache) { episodesCache[malId] }?.let {
            return Result.success(it)
        }
        val kitsuId = resolveKitsuId(malId)
            .getOrElse { return Result.failure(it) }
        val knownCount = synchronized(detailCache) { detailCache[malId]?.episodes }
        if (knownCount != null && knownCount > 60) {
            return cacheEpisodes(malId, numbered(knownCount))
        }
        val all = mutableListOf<MalEpisode>()
        var offset = 0
        while (true) {
            val root = getJson(
                "$BASE/anime/$kitsuId/episodes?page[limit]=20" +
                    "&page[offset]=$offset" +
                    "&fields[episodes]=number,canonicalTitle,airdate"
            ).getOrElse { error ->
                // Titles are enrichment; the numbered list still
                // opens the episode when the page fetch fails.
                return if (knownCount != null && knownCount > 0) {
                    cacheEpisodes(malId, numbered(knownCount))
                } else {
                    Result.failure(error)
                }
            }
            val total = root.path("meta").path("count").asInt(0)
            if (total > 60) return cacheEpisodes(malId, numbered(total))
            val data = root.path("data")
            if (!data.isArray || data.size() == 0) break
            data.forEach { node -> parseEpisode(node)?.let { all += it } }
            offset += data.size()
            if (offset >= total || offset >= 60) break
        }
        return cacheEpisodes(malId, all.sortedBy { it.number })
    }

    private fun numbered(count: Int): List<MalEpisode> =
        (1..count).map { MalEpisode(it, null, null, null) }

    private fun cacheEpisodes(
        malId: Int,
        episodes: List<MalEpisode>,
    ): Result<List<MalEpisode>> {
        synchronized(episodesCache) {
            episodesCache[malId] = episodes
            trim(episodesCache)
        }
        return Result.success(episodes)
    }

    private suspend fun resolveKitsuId(malId: Int): Result<Int> {
        if (malId < 0) return Result.success(-malId)
        synchronized(kitsuIdByMalId) { kitsuIdByMalId[malId] }?.let {
            return Result.success(it)
        }
        // detail() through the mapping records the Kitsu id.
        return detail(malId).mapCatching {
            synchronized(kitsuIdByMalId) { kitsuIdByMalId[malId] }
                ?: throw MalException("العمل ده مش موجود في كتالوج الأنمي")
        }
    }

    // ------------------------------------------------------------- parsing

    private fun includedByKey(root: JsonNode): Map<String, JsonNode> =
        root.path("included").associateBy {
            "${it.path("type").asText()}:${it.path("id").asText()}"
        }

    internal fun parseAnime(
        node: JsonNode,
        included: Map<String, JsonNode> = emptyMap(),
    ): MalAnime? {
        if (!node.isObject) return null
        val kitsuId = node.path("id").asText("").toIntOrNull() ?: return null
        val attrs = node.path("attributes")
        val titles = attrs.path("titles")
        val romaji = titles.path("en_jp").asText("").trim()
        val canonical = attrs.path("canonicalTitle").asText("").trim()
        val title = romaji.ifBlank { canonical }
        if (title.isBlank()) return null

        val relationships = node.path("relationships")
        val malId = relationships.path("mappings").path("data")
            .mapNotNull { included["mappings:${it.path("id").asText()}"] }
            .firstOrNull {
                it.path("attributes").path("externalSite").asText() ==
                    "myanimelist/anime"
            }
            ?.path("attributes")?.path("externalId")?.asText("")
            ?.toIntOrNull()
            // Unmapped on MAL: keep the entry reachable under a
            // negative Kitsu id instead of dropping it.
            ?: -kitsuId
        synchronized(kitsuIdByMalId) { kitsuIdByMalId[malId] = kitsuId }

        val genres = relationships.path("categories").path("data")
            .mapNotNull { included["categories:${it.path("id").asText()}"] }
            .mapNotNull {
                it.path("attributes").path("title").asText("")
                    .trim().ifBlank { null }
            }
        val poster = attrs.path("posterImage")
        val startDate = attrs.path("startDate").asText("").trim()
        val year = startDate.take(4).toIntOrNull()
        val month = startDate.drop(5).take(2).toIntOrNull()
        return MalAnime(
            malId = malId,
            title = title,
            titleEnglish = titles.path("en").asText("").trim()
                .ifBlank { titles.path("en_us").asText("").trim() }
                .ifBlank { null },
            titleJapanese = titles.path("ja_jp").asText("").trim()
                .ifBlank { null },
            synonyms = attrs.path("abbreviatedTitles").mapNotNull {
                it.asText("").trim().ifBlank { null }
            } + listOfNotNull(canonical.ifBlank { null }),
            posterUrl = poster.path("large").asText("")
                .ifBlank { poster.path("medium").asText("") }
                .ifBlank { poster.path("original").asText("") }
                .ifBlank { null },
            // Kitsu rates out of 100; the screens show out of 10.
            score = attrs.path("averageRating").asText("").toDoubleOrNull()
                ?.div(10.0),
            type = when (attrs.path("subtype").asText("").trim()) {
                "movie" -> "Movie"
                "special" -> "Special"
                "music" -> "Music"
                else -> attrs.path("subtype").asText("").trim()
                    .ifBlank { null }
            },
            episodes = attrs.path("episodeCount")
                .takeIf { it.isNumber }?.asInt(),
            year = year,
            season = when (month) {
                12, 1, 2 -> "winter"
                3, 4, 5 -> "spring"
                6, 7, 8 -> "summer"
                9, 10, 11 -> "fall"
                else -> null
            },
            status = when (attrs.path("status").asText("").trim()) {
                "finished" -> "Finished Airing"
                "current" -> "Currently Airing"
                "upcoming", "unreleased", "tba" -> "Not yet aired"
                else -> attrs.path("status").asText("").trim()
                    .ifBlank { null }
            },
            synopsis = attrs.path("synopsis").asText("").trim()
                .ifBlank { null },
            genres = genres,
            studios = emptyList(),
            duration = attrs.path("episodeLength")
                .takeIf { it.isNumber }?.asInt()
                ?.let { "$it min per ep" },
        )
    }

    internal fun parseEpisode(node: JsonNode): MalEpisode? {
        if (!node.isObject) return null
        val attrs = node.path("attributes")
        val number = attrs.path("number").asInt(0)
        if (number <= 0) return null
        return MalEpisode(
            number = number,
            title = attrs.path("canonicalTitle").asText("").trim()
                .ifBlank { null },
            aired = attrs.path("airdate").asText("").trim().ifBlank { null },
            score = null,
            filler = false,
            recap = false,
        )
    }

    // --------------------------------------------------------------- http

    private suspend fun getJson(url: String): Result<JsonNode> {
        var lastFailure: Throwable? = null
        repeat(2) { attempt ->
            try {
                return Result.success(requestJson(url))
            } catch (e: CancellationException) {
                throw e
            } catch (e: MalException) {
                lastFailure = e
                // Only a rate limit or a server wobble earns a retry;
                // a 404 will still be a 404 in a second, and a timeout
                // retry would just double the skeleton time.
                if (e.message?.contains("429") != true &&
                    e.message?.contains("50") != true
                ) {
                    return Result.failure(e)
                }
            } catch (e: IOException) {
                return Result.failure(e)
            }
            if (attempt == 0) delay(600L)
        }
        return Result.failure(
            lastFailure
                ?: MalException("تعذر الاتصال بكتالوج الأنمي، حاول مرة أخرى")
        )
    }

    private suspend fun requestJson(url: String): JsonNode =
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/vnd.api+json")
                .header("User-Agent", "ARIA")
                .build()
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                when {
                    response.code == 429 -> throw MalException(
                        "كتالوج الأنمي بيحدد الطلبات دلوقتي (429)، " +
                            "استنى ثواني وحاول تاني"
                    )
                    response.code == 404 -> throw MalException(
                        "العمل ده مش موجود في كتالوج الأنمي"
                    )
                    !response.isSuccessful -> throw MalException(
                        "كتالوج الأنمي رد بخطأ ${response.code}، حاول مرة أخرى"
                    )
                    body.isBlank() -> throw MalException(
                        "كتالوج الأنمي رد من غير بيانات، حاول مرة أخرى"
                    )
                    else -> try {
                        mapper.readTree(body)
                    } catch (e: Exception) {
                        throw MalException(
                            "بيانات كتالوج الأنمي مش مقروءة، حاول مرة أخرى", e
                        )
                    }
                }
            }
        }

    private fun <K, V> trim(cache: LinkedHashMap<K, V>) {
        while (cache.size > 40) {
            cache.remove(cache.keys.first())
        }
    }

    /** One plain Arabic line for a catalog failure. */
    fun errorMessage(error: Throwable?): String = when (error) {
        is MalException -> error.message
            ?: "تعذر الاتصال بكتالوج الأنمي، حاول مرة أخرى"
        is java.net.UnknownHostException ->
            "تعذر الوصول لكتالوج الأنمي، تحقق من الشبكة وحاول مرة أخرى"
        is java.net.SocketTimeoutException, is java.net.ConnectException ->
            "كتالوج الأنمي ما ردش في الوقت المناسب، حاول مرة أخرى"
        else -> com.aria.stream.utils.userMessageFor(
            error, "تعذر الاتصال بكتالوج الأنمي، حاول مرة أخرى"
        )
    }
}
