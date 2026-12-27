package com.aria.stream.mal

import android.content.Context
import com.aria.stream.data.remote.HttpClients
import com.aria.stream.utils.AriaPrefs
import com.aria.stream.utils.PrefsKeys
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Anime catalog data behind the MAL screens.
 *
 * Primary source is the official MyAnimeList API v2 (registered
 * client id, read-only header auth): search, detail, the real MAL
 * score, studios and status, measured live 2026-12-23 at about
 * 1.3-1.5 s per search. Jikan, the keyless mirror tried first,
 * stopped answering on the device and from the build environment.
 *
 * The official API exposes no episode list under client-id auth
 * (401), only the episode count, so episode titles/order still
 * come from Kitsu's public JSON:API, whose mappings carry each
 * title's real MAL id. Kitsu is also the silent fallback when the
 * official API fails, so a MAL outage degrades to the previous
 * catalog instead of an error screen. Saved provider matches key
 * on the MAL id and stay valid across both sources.
 *
 * Parsing is tree-based and fully optional-field tolerant: a shape
 * change degrades one field, never the whole screen.
 */
object MalClient {

    private const val MAL_BASE = "https://api.myanimelist.net/v2"
    // Public client id for read-only catalog requests, registered
    // for ARIA; same exposure class as the TMDB key in the app.
    private const val MAL_CLIENT_ID = "6ec0f34b1b729d224a525be0cfcbb5af"
    private const val MAL_FIELDS =
        "id,title,main_picture,alternative_titles,start_date,synopsis," +
            "mean,media_type,status,genres,num_episodes,start_season," +
            "studios,average_episode_duration"

    private const val BASE = "https://kitsu.io/api/edge"

    // Sparse fields keep a 20-result search near 45 KB instead of
    // the 109 KB full payload, which matters on a slow phone link.
    private const val ANIME_FIELDS =
        "canonicalTitle,titles,abbreviatedTitles,synopsis,averageRating," +
            "subtype,episodeCount,episodeLength,startDate,status," +
            "posterImage,coverImage,mappings,categories"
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

    suspend fun search(query: String, offset: Int = 0): Result<List<MalAnime>> {
        val key = query.trim().lowercase() + "|" + offset
        synchronized(searchCache) { searchCache[key] }?.let {
            return Result.success(it)
        }
        val official = searchOfficial(query, offset)
        // Kitsu can map two entries to the same MAL id; duplicate ids
        // crash keyed lists, so dedupe whichever source answered.
        val result = (if (official.isSuccess) official else searchKitsu(query, offset))
            .map { items -> items.distinctBy { it.malId } }
        return result.onSuccess { items ->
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
        }
    }

    /**
     * MAL's own ranking for the home rail (official API
     * /anime/ranking). Rows carry everything the detail page
     * needs, like search rows, and seed its cache the same way.
     */
    // Home ranking cache: the rail used to refetch this on every
    // Home entry, flashing its skeleton and costing a network round
    // trip each time. Ten minutes is fresh enough for a ranking.
    @Volatile private var rankingCache: List<MalAnime>? = null
    @Volatile private var rankingCacheAt: Long = 0L
    private val rankingMutex = Mutex()
    private const val RANKING_TTL_MS = 10 * 60 * 1000L

    /** The cached ranking, if any, for instant first composition. */
    fun cachedRanking(): List<MalAnime>? = rankingCache

    fun rankingFresh(): Boolean =
        rankingCache != null &&
            System.currentTimeMillis() - rankingCacheAt < RANKING_TTL_MS

    suspend fun ranking(limit: Int = 20): Result<List<MalAnime>> {
        if (rankingFresh()) return Result.success(rankingCache.orEmpty())
        return rankingMutex.withLock {
            if (rankingFresh()) return@withLock Result.success(rankingCache.orEmpty())
            fetchRanking(limit)
        }
    }

    private suspend fun fetchRanking(limit: Int): Result<List<MalAnime>> {
        val result = getJson(
            "$MAL_BASE/anime/ranking?ranking_type=all" +
                "&limit=$limit&fields=$MAL_FIELDS",
            official = true,
        ).mapCatching { root ->
            root.path("data").mapNotNull { parseMalAnime(it.path("node")) }
        }
        return result.map { items -> items.distinctBy { it.malId } }
            .onSuccess { items ->
            // An empty success must not poison the cache for ten
            // minutes (rail vanishes, no retry) nor overwrite a
            // previous good ranking.
            if (items.isNotEmpty()) {
                rankingCache = items
                rankingCacheAt = System.currentTimeMillis()
            }
            synchronized(detailCache) {
                items.forEach { detailCache[it.malId] = it }
                trim(detailCache)
            }
        }
    }

    private suspend fun searchOfficial(query: String, offset: Int): Result<List<MalAnime>> {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        return getJson(
            "$MAL_BASE/anime?q=$encoded&limit=20&offset=$offset&fields=$MAL_FIELDS",
            official = true,
        ).mapCatching { root ->
            root.path("data").mapNotNull { parseMalAnime(it.path("node")) }
        }
    }

    private suspend fun searchKitsu(query: String, offset: Int): Result<List<MalAnime>> {
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        return getJson(
            "$BASE/anime?filter[text]=$encoded&page[limit]=20&page[offset]=$offset&$SEARCH_QUERY"
        ).mapCatching { root ->
            val included = includedByKey(root)
            root.path("data").mapNotNull { parseAnime(it, included) }
        }
    }

    suspend fun detail(malId: Int): Result<MalAnime> {
        synchronized(detailCache) { detailCache[malId] }?.let {
            return Result.success(it)
        }
        if (malId > 0) {
            val official = getJson(
                "$MAL_BASE/anime/$malId?fields=$MAL_FIELDS",
                official = true,
            ).mapCatching { root ->
                parseMalAnime(root) ?: throw MalException(
                    "هذا العمل غير موجود في كتالوج الأنمي"
                )
            }
            if (official.isSuccess) {
                return official.onSuccess { anime ->
                    synchronized(detailCache) {
                        detailCache[anime.malId] = anime
                        trim(detailCache)
                    }
                }
            }
            // Silent fallback: Kitsu below.
        }
        return detailKitsu(malId)
    }

    private suspend fun detailKitsu(malId: Int): Result<MalAnime> {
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
                MalException("هذا العمل غير موجود في كتالوج الأنمي")
            )
        synchronized(detailCache) {
            detailCache[anime.malId] = anime
            trim(detailCache)
        }
        return Result.success(anime)
    }

    /**
     * Wide cover art for one entry, from Kitsu. MAL's official
     * API carries only the portrait main_picture, so the detail
     * header used to stretch the poster as its own backdrop;
     * Kitsu's coverImage is a true banner. Null when unmapped
     * or absent — the page then keeps its clean fallback.
     */
    suspend fun cover(malId: Int): String? {
        synchronized(detailCache) { detailCache[malId]?.backdropUrl }
            ?.let { return it }
        val kitsuId = resolveKitsuId(malId).getOrNull() ?: return null
        val root = getJson(
            "$BASE/anime/$kitsuId?fields[anime]=coverImage"
        ).getOrNull() ?: return null
        val cover = root.path("data").path("attributes")
            .path("coverImage")
        return cover.path("small").asText("").trim()
            .ifBlank { cover.path("tiny").asText("").trim() }
            .ifBlank { null }
    }

    /**
     * Every episode in order. The official MAL API has no episode
     * list under client-id auth, so titles and episode stills come
     * from Kitsu, which
     * pages episodes 20 at a time, so
     * a long runner would cost a request per 20 episodes; past 60
     * the numbered list from the known count is returned at once
     * (the detail screen already renders that shape) instead of
     * making the viewer wait on a dozen pages for titles.
     */
    suspend fun episodes(malId: Int): Result<List<MalEpisode>> {
        synchronized(episodesCache) { episodesCache[malId] }?.let {
            return Result.success(it)
        }
        val knownCount = synchronized(detailCache) { detailCache[malId]?.episodes }
            ?: detail(malId).getOrNull()?.episodes
        val kitsuId = resolveKitsuId(malId).getOrElse { error ->
            // No Kitsu mapping: the official count still gives the
            // numbered list, which is all playback needs. It is a
            // degraded answer, so it is returned but never cached:
            // the next open tries for the real titles again.
            return if (knownCount != null && knownCount > 0) {
                Result.success(numbered(knownCount))
            } else {
                Result.failure(error)
            }
        }
        if (knownCount != null && knownCount > 60) {
            return cacheEpisodes(malId, numbered(knownCount))
        }
        val all = mutableListOf<MalEpisode>()
        var offset = 0
        while (true) {
            val root = getJson(
                "$BASE/anime/$kitsuId/episodes?page[limit]=20" +
                    "&page[offset]=$offset" +
                    "&fields[episodes]=number,canonicalTitle,airdate,thumbnail"
            ).getOrElse { error ->
                // Titles are enrichment; the numbered list still
                // opens the episode when the page fetch fails, but
                // a fallback born of a failure is not cached.
                return if (knownCount != null && knownCount > 0) {
                    Result.success(numbered(knownCount))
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
        // An empty answer may be a hiccup, not the truth; caching
        // it would pin «no episodes» for the whole session.
        val sorted = all.sortedBy { it.number }
        return if (sorted.isEmpty()) {
            Result.success(sorted)
        } else {
            cacheEpisodes(malId, sorted)
        }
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
        // The official detail path never records a Kitsu id, so
        // resolve through Kitsu's mappings directly.
        return getJson(
            "$BASE/mappings?filter[externalSite]=myanimelist/anime" +
                "&filter[externalId]=$malId&include=item"
        ).mapCatching { root ->
            val anime = root.path("included")
                .firstOrNull { it.path("type").asText() == "anime" }
            val kitsuId = anime?.path("id")?.asText("")?.toIntOrNull()
                ?: throw MalException("هذا العمل غير موجود في كتالوج الأنمي")
            synchronized(kitsuIdByMalId) { kitsuIdByMalId[malId] = kitsuId }
            kitsuId
        }
    }

    // --------------------------------------------------------- watch order

    private const val RELATIONS_FIELDS =
        "id,title,main_picture,media_type,num_episodes,start_date,mean," +
            "related_anime{id,title,main_picture,media_type," +
            "num_episodes,start_date,mean}"

    // Relations rarely change; a week-old copy still orders the
    // story correctly and keeps the detail page instant offline.
    private const val RELATIONS_CACHE_MS = 7L * 24 * 60 * 60 * 1000

    private val relationsCache = LinkedHashMap<Int, MalNodeRelations>()
    private val watchOrderCache = LinkedHashMap<Int, MalWatchOrder>()

    /**
     * The watch order around one entry, from MAL's official
     * related_anime (verified live with the app's client id on
     * Attack on Titan and Bleach, nested node fields included).
     * Fetched beside the detail page, never blocking episodes or
     * the play button; each entry's relations are cached in
     * memory and on disk, so reopening is instant.
     */
    suspend fun watchOrder(
        context: Context,
        malId: Int,
    ): Result<MalWatchOrder> {
        if (malId <= 0) {
            return Result.failure(
                MalException("هذا العمل غير موجود في كتالوج الأنمي")
            )
        }
        synchronized(watchOrderCache) { watchOrderCache[malId] }?.let {
            return Result.success(it)
        }
        var failure: Throwable? = null
        val order = MalWatchOrderBuilder.build(malId) { id ->
            relations(context, id)
                .onFailure { if (failure == null) failure = it }
                .getOrNull()
        } ?: return Result.failure(
            failure ?: MalException(
                "تعذر الاتصال بكتالوج الأنمي، حاول مرة أخرى"
            )
        )
        // An order built while some relations failed to load may be
        // missing entries; it is shown once, never cached.
        if (failure == null) {
            synchronized(watchOrderCache) {
                watchOrderCache[malId] = order
                trim(watchOrderCache)
            }
        }
        return Result.success(order)
    }

    private suspend fun relations(
        context: Context,
        malId: Int,
    ): Result<MalNodeRelations> {
        synchronized(relationsCache) { relationsCache[malId] }?.let {
            return Result.success(it)
        }
        val prefs = AriaPrefs.get(context)
        val key = PrefsKeys.MAL_RELATIONS_PREFIX + malId
        prefs.getString(key, null)?.let { raw ->
            val savedAt = raw.substringBefore('|').toLongOrNull()
            val json = raw.substringAfter('|', "")
            if (savedAt != null && json.isNotBlank() &&
                System.currentTimeMillis() - savedAt < RELATIONS_CACHE_MS
            ) {
                runCatching { parseRelations(mapper.readTree(json)) }
                    .getOrNull()?.let { cached ->
                        synchronized(relationsCache) {
                            relationsCache[malId] = cached
                            trim(relationsCache)
                        }
                        return Result.success(cached)
                    }
            }
        }
        return getJson(
            "$MAL_BASE/anime/$malId?fields=$RELATIONS_FIELDS",
            official = true,
        ).mapCatching { root ->
            val parsed = parseRelations(root)
                ?: throw MalException(
                    "هذا العمل غير موجود في كتالوج الأنمي"
                )
            prefs.edit()
                .putString(
                    key,
                    "${System.currentTimeMillis()}|${mapper.writeValueAsString(root)}"
                )
                .apply()
            synchronized(relationsCache) {
                relationsCache[malId] = parsed
                trim(relationsCache)
            }
            parsed
        }
    }

    internal fun parseRelations(root: JsonNode): MalNodeRelations? {
        val node = parseRelatedNode(root) ?: return null
        val relations = root.path("related_anime").mapNotNull { entry ->
            val related = parseRelatedNode(entry.path("node"))
                ?: return@mapNotNull null
            val relation = entry.path("relation_type").asText("")
                .trim().ifBlank { return@mapNotNull null }
            MalRelation(related, relation)
        }
        return MalNodeRelations(node, relations)
    }

    internal fun parseRelatedNode(node: JsonNode): MalRelatedNode? {
        if (!node.isObject) return null
        val malId = node.path("id").takeIf { it.isNumber }?.asInt()
            ?: return null
        val title = node.path("title").asText("").trim()
        if (title.isBlank()) return null
        val picture = node.path("main_picture")
        return MalRelatedNode(
            malId = malId,
            title = title,
            posterUrl = picture.path("large").asText("")
                .ifBlank { picture.path("medium").asText("") }
                .ifBlank { null },
            type = when (node.path("media_type").asText("").trim()) {
                "tv" -> "TV"
                "movie" -> "Movie"
                "ova" -> "OVA"
                "ona" -> "ONA"
                "special" -> "Special"
                "tv_special" -> "Special"
                "music" -> "Music"
                else -> node.path("media_type").asText("").trim()
                    .ifBlank { null }
            },
            episodes = node.path("num_episodes")
                .takeIf { it.isNumber }?.asInt()?.takeIf { it > 0 },
            year = node.path("start_date").asText("").trim()
                .take(4).toIntOrNull(),
            score = node.path("mean").takeIf { it.isNumber }?.asDouble(),
        )
    }

    // ------------------------------------------------------------- parsing

    private fun includedByKey(root: JsonNode): Map<String, JsonNode> =
        root.path("included").associateBy {
            "${it.path("type").asText()}:${it.path("id").asText()}"
        }


    /** Official MAL API v2 anime node. */
    internal fun parseMalAnime(node: JsonNode): MalAnime? {
        if (!node.isObject) return null
        val malId = node.path("id").takeIf { it.isNumber }?.asInt()
            ?: return null
        val title = node.path("title").asText("").trim()
        if (title.isBlank()) return null
        val alt = node.path("alternative_titles")
        val picture = node.path("main_picture")
        val season = node.path("start_season")
        val startDate = node.path("start_date").asText("").trim()
        val durationSeconds = node.path("average_episode_duration")
            .takeIf { it.isNumber }?.asInt()
        return MalAnime(
            malId = malId,
            title = title,
            titleEnglish = alt.path("en").asText("").trim().ifBlank { null },
            titleJapanese = alt.path("ja").asText("").trim().ifBlank { null },
            synonyms = alt.path("synonyms").mapNotNull {
                it.asText("").trim().ifBlank { null }
            },
            posterUrl = picture.path("large").asText("")
                .ifBlank { picture.path("medium").asText("") }
                .ifBlank { null },
            score = node.path("mean").takeIf { it.isNumber }?.asDouble(),
            type = when (node.path("media_type").asText("").trim()) {
                "tv" -> "TV"
                "movie" -> "Movie"
                "ova" -> "OVA"
                "ona" -> "ONA"
                "special" -> "Special"
                "music" -> "Music"
                else -> node.path("media_type").asText("").trim()
                    .ifBlank { null }
            },
            // MAL reports 0 while the total is unannounced.
            episodes = node.path("num_episodes")
                .takeIf { it.isNumber }?.asInt()?.takeIf { it > 0 },
            year = season.path("year").takeIf { it.isNumber }?.asInt()
                ?: startDate.take(4).toIntOrNull(),
            season = season.path("season").asText("").trim().ifBlank { null },
            status = when (node.path("status").asText("").trim()) {
                "finished_airing" -> "Finished Airing"
                "currently_airing" -> "Currently Airing"
                "not_yet_aired" -> "Not yet aired"
                else -> node.path("status").asText("").trim().ifBlank { null }
            },
            synopsis = node.path("synopsis").asText("").trim().ifBlank { null },
            genres = node.path("genres").mapNotNull {
                it.path("name").asText("").trim().ifBlank { null }
            },
            studios = node.path("studios").mapNotNull {
                it.path("name").asText("").trim().ifBlank { null }
            },
            duration = durationSeconds?.takeIf { it > 0 }
                ?.let { "${(it + 30) / 60} min per ep" },
        )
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
            // Kitsu's cover is a real wide banner (840x200 at
            // «tiny», verified live); MAL itself offers none.
            backdropUrl = attrs.path("coverImage").path("small")
                .asText("").trim()
                .ifBlank {
                    attrs.path("coverImage").path("tiny")
                        .asText("").trim()
                }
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
            // Kitsu carries a real still per episode (verified live
            // on Attack on Titan, MAL 16498); absent stays null so
            // the row shows its number placeholder, never the poster.
            thumbnailUrl = attrs.path("thumbnail").path("original")
                .asText("").trim().ifBlank { null },
        )
    }

    // --------------------------------------------------------------- http

    private suspend fun getJson(
        url: String,
        official: Boolean = false,
    ): Result<JsonNode> {
        var lastFailure: Throwable? = null
        repeat(2) { attempt ->
            try {
                return Result.success(requestJson(url, official))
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

    private suspend fun requestJson(url: String, official: Boolean): JsonNode =
        withContext(Dispatchers.IO) {
            val builder = Request.Builder()
                .url(url)
                .header("User-Agent", "ARIA")
            if (official) {
                builder.header("X-MAL-CLIENT-ID", MAL_CLIENT_ID)
            } else {
                builder.header("Accept", "application/vnd.api+json")
            }
            val request = builder.build()
            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                when {
                    response.code == 429 -> throw MalException(
                        "يحدّ كتالوج الأنمي من الطلبات الآن (429)، " +
                            "انتظر ثوانٍ ثم حاول مرة أخرى"
                    )
                    response.code == 404 -> throw MalException(
                        "هذا العمل غير موجود في كتالوج الأنمي"
                    )
                    !response.isSuccessful -> throw MalException(
                        "كتالوج الأنمي رد بخطأ ${response.code}، حاول مرة أخرى"
                    )
                    body.isBlank() -> throw MalException(
                        "ردّ كتالوج الأنمي دون بيانات، حاول مرة أخرى"
                    )
                    else -> try {
                        mapper.readTree(body)
                    } catch (e: Exception) {
                        throw MalException(
                            "بيانات كتالوج الأنمي غير قابلة للقراءة، حاول مرة أخرى", e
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
            "تعذر الوصول إلى كتالوج الأنمي، تحقق من الشبكة وحاول مرة أخرى"
        is java.net.SocketTimeoutException, is java.net.ConnectException ->
            "لم يردّ كتالوج الأنمي في الوقت المناسب، حاول مرة أخرى"
        else -> com.aria.stream.utils.userMessageFor(
            error, "تعذر الاتصال بكتالوج الأنمي، حاول مرة أخرى"
        )
    }
}
