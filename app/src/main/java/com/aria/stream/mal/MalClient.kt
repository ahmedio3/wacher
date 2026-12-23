package com.aria.stream.mal

import com.aria.stream.data.remote.HttpClients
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

/**
 * MyAnimeList data through Jikan, the keyless public mirror of MAL's
 * own pages. The official MAL API needs a registered client id,
 * which needs a MAL account and a browser registration; Jikan needs
 * neither and carries the same titles, scores and episode order, so
 * it is the source until a client id exists. Its public limits
 * (about 3 requests a second) are respected with a minimum interval
 * and one patient retry on 429.
 *
 * Parsing is tree-based and fully optional-field tolerant: a shape
 * change degrades one field, never the whole screen.
 */
object MalClient {

    private const val BASE = "https://api.jikan.moe/v4"
    private const val MIN_INTERVAL_MS = 400L

    private val mapper = ObjectMapper()
    private val gate = Mutex()
    private var lastRequestAt = 0L

    private val searchCache = LinkedHashMap<String, List<MalAnime>>()
    private val detailCache = LinkedHashMap<Int, MalAnime>()
    private val episodesCache = LinkedHashMap<Int, List<MalEpisode>>()

    class MalException(message: String, cause: Throwable? = null) :
        Exception(message, cause)

    suspend fun search(query: String): Result<List<MalAnime>> {
        val key = query.trim().lowercase()
        synchronized(searchCache) { searchCache[key] }?.let {
            return Result.success(it)
        }
        val encoded = URLEncoder.encode(query.trim(), "UTF-8")
        return getJson("$BASE/anime?q=$encoded&limit=24&order_by=members&sort=desc")
            .mapCatching { root ->
                val items = root.path("data").mapNotNull { parseAnime(it) }
                synchronized(searchCache) {
                    searchCache[key] = items
                    trim(searchCache)
                }
                items
            }
    }

    suspend fun detail(malId: Int): Result<MalAnime> {
        synchronized(detailCache) { detailCache[malId] }?.let {
            return Result.success(it)
        }
        return getJson("$BASE/anime/$malId").mapCatching { root ->
            val anime = parseAnime(root.path("data"))
                ?: throw MalException("MAL مرجّعش بيانات للعمل ده")
            synchronized(detailCache) {
                detailCache[malId] = anime
                trim(detailCache)
            }
            anime
        }
    }

    /**
     * Every MAL episode in order. Jikan pages 100 at a time; a long
     * runner costs a few paced requests, then the cache serves it.
     */
    suspend fun episodes(malId: Int): Result<List<MalEpisode>> {
        synchronized(episodesCache) { episodesCache[malId] }?.let {
            return Result.success(it)
        }
        val all = mutableListOf<MalEpisode>()
        var page = 1
        while (true) {
            val root = getJson("$BASE/anime/$malId/episodes?page=$page")
                .getOrElse { return Result.failure(it) }
            val data = root.path("data")
            if (!data.isArray || data.size() == 0) break
            data.forEach { node -> parseEpisode(node)?.let { all += it } }
            val hasNext = root.path("pagination").path("has_next_page")
                .asBoolean(false)
            if (!hasNext || page >= 30) break
            page++
        }
        val ordered = all.sortedBy { it.number }
        synchronized(episodesCache) {
            episodesCache[malId] = ordered
            trim(episodesCache)
        }
        return Result.success(ordered)
    }

    // ------------------------------------------------------------- parsing

    internal fun parseAnime(node: JsonNode): MalAnime? {
        if (!node.isObject) return null
        val malId = node.path("mal_id").asInt(0)
        val title = node.path("title").asText("").trim()
        if (malId <= 0 || title.isBlank()) return null
        val images = node.path("images").path("jpg")
        val poster = images.path("large_image_url").asText("")
            .ifBlank { images.path("image_url").asText("") }
            .ifBlank { null }
        return MalAnime(
            malId = malId,
            title = title,
            titleEnglish = node.path("title_english").asText("").trim()
                .ifBlank { null },
            titleJapanese = node.path("title_japanese").asText("").trim()
                .ifBlank { null },
            synonyms = node.path("title_synonyms").mapNotNull {
                it.asText("").trim().ifBlank { null }
            },
            posterUrl = poster,
            score = node.path("score").takeIf { it.isNumber }?.asDouble(),
            type = node.path("type").asText("").trim().ifBlank { null },
            episodes = node.path("episodes").takeIf { it.isNumber }?.asInt(),
            year = node.path("year").takeIf { it.isNumber }?.asInt()
                ?: node.path("aired").path("prop").path("from")
                    .path("year").takeIf { it.isNumber }?.asInt(),
            season = node.path("season").asText("").trim().ifBlank { null },
            status = node.path("status").asText("").trim().ifBlank { null },
            synopsis = node.path("synopsis").asText("").trim().ifBlank { null },
            genres = node.path("genres").mapNotNull {
                it.path("name").asText("").trim().ifBlank { null }
            },
            studios = node.path("studios").mapNotNull {
                it.path("name").asText("").trim().ifBlank { null }
            },
            duration = node.path("duration").asText("").trim().ifBlank { null },
        )
    }

    internal fun parseEpisode(node: JsonNode): MalEpisode? {
        if (!node.isObject) return null
        val number = node.path("mal_id").asInt(0)
        if (number <= 0) return null
        return MalEpisode(
            number = number,
            title = node.path("title").asText("").trim().ifBlank { null },
            aired = node.path("aired").asText("").trim().ifBlank { null },
            score = node.path("score").takeIf { it.isNumber }?.asDouble(),
            filler = node.path("filler").asBoolean(false),
            recap = node.path("recap").asBoolean(false),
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
                // a 404 will still be a 404 in a second.
                if (e.message?.contains("429") != true &&
                    e.message?.contains("50") != true
                ) {
                    return Result.failure(e)
                }
            } catch (e: IOException) {
                lastFailure = e
            }
            if (attempt == 0) delay(1_200L)
        }
        return Result.failure(
            lastFailure ?: MalException("تعذر الاتصال بـMAL، حاول مرة أخرى")
        )
    }

    private suspend fun requestJson(url: String): JsonNode {
        // Pace requests under Jikan's public limit.
        gate.withLock {
            val wait = lastRequestAt + MIN_INTERVAL_MS -
                System.currentTimeMillis()
            if (wait > 0) delay(wait)
            lastRequestAt = System.currentTimeMillis()
        }
        return withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .build()
            HttpClients.base.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                when {
                    response.code == 429 -> throw MalException(
                        "MAL بيحدد الطلبات دلوقتي (429)، استنى ثواني وحاول تاني"
                    )
                    response.code == 404 -> throw MalException(
                        "العمل ده مش موجود على MAL"
                    )
                    !response.isSuccessful -> throw MalException(
                        "MAL رد بخطأ ${response.code}، حاول مرة أخرى"
                    )
                    body.isBlank() -> throw MalException(
                        "MAL رد من غير بيانات، حاول مرة أخرى"
                    )
                    else -> try {
                        mapper.readTree(body)
                    } catch (e: Exception) {
                        throw MalException("بيانات MAL مش مقروءة، حاول مرة أخرى", e)
                    }
                }
            }
        }
    }

    private fun <K, V> trim(cache: LinkedHashMap<K, V>) {
        while (cache.size > 40) {
            cache.remove(cache.keys.first())
        }
    }

    /** One plain Arabic line for a MAL failure. */
    fun errorMessage(error: Throwable?): String = when (error) {
        is MalException -> error.message ?: "تعذر الاتصال بـMAL، حاول مرة أخرى"
        is java.net.UnknownHostException ->
            "تعذر الوصول لـMAL، تحقق من الشبكة وحاول مرة أخرى"
        is java.net.SocketTimeoutException, is java.net.ConnectException ->
            "MAL ما ردش في الوقت المناسب، حاول مرة أخرى"
        else -> com.aria.stream.utils.userMessageFor(
            error, "تعذر الاتصال بـMAL، حاول مرة أخرى"
        )
    }
}
