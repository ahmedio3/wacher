package com.aria.stream.data.remote.rules

import android.content.Context
import com.aria.stream.data.remote.HttpClients
import com.aria.stream.data.remote.aniapi.AniApiSource
import com.aria.stream.data.remote.moviebox.models.VideoFile
import com.aria.stream.utils.PrefsKeys
import com.aria.stream.utils.UserMessageException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.io.File
import java.net.URI
import java.net.URLEncoder

/**
 * Rule-driven sources: Arabic hardsub sites resolved on the phone itself.
 *
 * These sites answer Cloudflare challenges to datacenter IPs, so resolving
 * from a server cannot work; resolving from the user's own network can,
 * the same way a browser extension would. What changes when a site
 * changes (domain, paths, selectors, patterns, headers) lives in small
 * declarative JSON files in the aria-source-rules repository, served from
 * Vercel, cached on device, with bundled copies as the floor. The catalog
 * (index.json) lists the sources, so a new source appears in search,
 * settings and the player picker by publishing a rules file alone.
 *
 * The rules are data only: this engine interprets a fixed set of fields
 * and never executes server code. Endpoint and selector facts for the
 * first source (Anime3rb) were cross-checked against the public provider
 * in Abodabodd/re-3arabi (CloudStream repository "arb"); the
 * implementation here is written for ARIA.
 */
data class RuleSource(
    val id: String,
    val name: String,
    val shortName: String,
    val description: String,
    val language: String,
    val subtitleMode: String,
    val contentTypes: List<String>,
    val rulesPath: String,
    val order: Int
) {
    val hardsub: Boolean get() = subtitleMode == "hardsub"
    val servesAnime: Boolean get() = "anime" in contentTypes
    val servesOther: Boolean get() = "tv" in contentTypes || "movie" in contentTypes
}

data class RuleItem(
    val slug: String,
    val title: String,
    val altTitle: String,
    val posterUrl: String,
    val type: String,
    val episodes: Int?
)

data class RuleEpisode(
    val number: Int,
    val title: String,
    val posterUrl: String,
    val duration: String
)

data class RuleDetails(
    val title: String,
    val altTitle: String,
    val posterUrl: String,
    val backdropUrl: String,
    val overview: String,
    val genres: List<String>,
    val rating: Double,
    val year: String,
    val meta: List<Pair<String, String>>,
    val episodes: List<RuleEpisode>
)

/** Identity of a rule-source work inside its own source: rules:<id>:<slug>. */
object RulesIdentity {
    private const val PREFIX = "rules:"

    fun parentId(sourceId: String, slug: String): String = "$PREFIX$sourceId:$slug"

    fun episodeId(sourceId: String, slug: String, episode: Int): String =
        "${parentId(sourceId, slug)}-s1-e$episode"

    /** (sourceId, slug) when [parentId] belongs to a rule source. */
    fun parseParent(parentId: String): Pair<String, String>? {
        if (!parentId.startsWith(PREFIX)) return null
        val rest = parentId.removePrefix(PREFIX)
        val sourceId = rest.substringBefore(':', "")
        val slug = rest.substringAfter(':', "")
        if (sourceId.isBlank() || slug.isBlank()) return null
        return sourceId to slug
    }

    fun isRulesParent(parentId: String): Boolean = parseParent(parentId) != null
}

object RulesCatalog {

    private const val INDEX_URL = "https://aria-source-rules.vercel.app/index.json"
    private const val INDEX_ASSET = "source-rules/index.json"
    private const val PREFS = "source_rules_catalog"
    private const val MAX_INDEX_BYTES = 64 * 1024
    private const val FRESH_MS = 6 * 60 * 60 * 1000L
    private const val RETRY_MS = 30 * 60 * 1000L
    private val SOURCE_ID = Regex("[a-z0-9][a-z0-9_-]{1,40}")

    private val _sources = MutableStateFlow<List<RuleSource>>(emptyList())
    val sources: StateFlow<List<RuleSource>> = _sources

    @Volatile
    private var loaded = false

    @Volatile
    private var currentVersion = 0L

    /** Sources shipped inside the APK: the floor a cached or remote
     *  catalog may update per id but never silently drop. A catalog
     *  cached by an older build (or a refresh that landed mid-search)
     *  used to replace the list wholesale, so a source the user had
     *  explicitly chosen vanished from the catalog and search reported
     *  a generic "source unavailable" even though its bundled rules
     *  were sitting in the APK. */
    @Volatile
    private var bundledSources: List<RuleSource> = emptyList()

    fun source(id: String): RuleSource? = _sources.value.firstOrNull { it.id == id }

    fun isRuleSource(id: String): Boolean = source(id) != null

    /**
     * Bundled catalog first, then the last valid cached one, then a
     * throttled remote refresh. Safe to call from anywhere; the remote
     * part runs on IO and only replaces the list with a newer catalog.
     */
    suspend fun load(context: Context) {
        // Never latch "loaded" on an empty catalog: a poisoned cache file
        // (an index that parses to zero sources under today's rules) used
        // to win over the bundled catalog by version, empty the picker,
        // and then block every retry for the life of the process.
        if (!loaded || _sources.value.isEmpty()) {
            val bundled = runCatching {
                context.assets.open(INDEX_ASSET).bufferedReader().use { it.readText() }
            }.getOrNull()?.let { parseIndex(it) }
            var cached: Pair<Long, List<RuleSource>>? = null
            val cacheFile = File(context.filesDir, "source-rules/index.json")
            runCatching {
                if (cacheFile.isFile && cacheFile.length() in 1..MAX_INDEX_BYTES.toLong()) {
                    cached = parseIndex(cacheFile.readText())
                    if (cached == null || cached!!.second.isEmpty()) {
                        // Poisoned cache: drop it and its freshness stamp so
                        // the next refresh can actually fetch a good index.
                        cacheFile.delete()
                        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                            .edit().remove("fetched_at").remove("last_attempt").apply()
                        cached = null
                    }
                }
            }
            if (bundled != null && bundled.second.isNotEmpty()) {
                bundledSources = bundled.second
            }
            val current = mergeWithBundled(bundled, chooseCatalog(bundled, cached))
            if (current != null && current.second.isNotEmpty()) {
                _sources.value = current.second
                currentVersion = current.first
                loaded = true
            }
        }
        refresh(context)
    }

    /**
     * Which of two parsed catalogs wins. An empty catalog never beats a
     * non-empty one, whatever its version says; otherwise the newer
     * version wins.
     */
    internal fun chooseCatalog(
        bundled: Pair<Long, List<RuleSource>>?,
        cached: Pair<Long, List<RuleSource>>?
    ): Pair<Long, List<RuleSource>>? = when {
        cached == null -> bundled
        bundled == null -> cached
        cached.second.isEmpty() -> bundled
        bundled.second.isEmpty() -> cached
        cached.first >= bundled.first -> cached
        else -> bundled
    }

    /**
     * Union of the bundled floor and the chosen catalog: the chosen
     * catalog wins per id (so remote updates apply), but a bundled
     * source it omits stays available instead of vanishing.
     */
    internal fun mergeWithBundled(
        bundled: Pair<Long, List<RuleSource>>?,
        chosen: Pair<Long, List<RuleSource>>?
    ): Pair<Long, List<RuleSource>>? {
        if (bundled == null || bundled.second.isEmpty()) return chosen
        if (chosen == null || chosen.second.isEmpty()) return bundled
        val byId = LinkedHashMap<String, RuleSource>()
        bundled.second.forEach { byId[it.id] = it }
        chosen.second.forEach { byId[it.id] = it }
        return maxOf(bundled.first, chosen.first) to
            byId.values.sortedBy { it.order }
    }

    /**
     * The source the user explicitly chose, loading the catalog first
     * and falling back to the bundled entry when a cached/remote
     * catalog does not list it. Null only when the id is in neither.
     */
    suspend fun ensureSource(context: Context, id: String): RuleSource? {
        load(context)
        source(id)?.let { return it }
        val bundled = runCatching {
            context.assets.open(INDEX_ASSET).bufferedReader().use { it.readText() }
        }.getOrNull()?.let { parseIndex(it) } ?: return null
        val entry = bundled.second.firstOrNull { it.id == id } ?: return null
        bundledSources = bundled.second
        _sources.value = mergeWithBundled(bundled, currentVersion to _sources.value)
            ?.second ?: listOf(entry)
        return entry
    }

    private suspend fun refresh(context: Context) = withContext(Dispatchers.IO) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val fetchedAt = prefs.getLong("fetched_at", 0L)
        val lastAttempt = prefs.getLong("last_attempt", 0L)
        val shouldFetch = fetchedAt == 0L || now - fetchedAt > FRESH_MS
        if (!shouldFetch || now - lastAttempt < RETRY_MS) return@withContext
        prefs.edit().putLong("last_attempt", now).apply()
        runCatching {
            val request = Request.Builder()
                .url(INDEX_URL)
                .header("Accept", "application/json")
                .build()
            HttpClients.withTimeouts(4L, 6L, 8L).newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use
                val body = RulesEngine.readLimited(response, MAX_INDEX_BYTES) ?: return@use
                val remote = parseIndex(body) ?: return@use
                // An index that parses to zero sources is a broken publish,
                // not a reason to empty the picker: never cache it, never
                // stamp it fresh, and never let an older catalog replace
                // the one already serving.
                if (remote.second.isEmpty()) return@use
                if (remote.first < currentVersion) return@use
                prefs.edit().putLong("fetched_at", now).apply()
                val cacheFile = File(context.filesDir, "source-rules/index.json")
                cacheFile.parentFile?.mkdirs()
                val tmp = File(cacheFile.parentFile, "index.json.tmp")
                tmp.writeText(body)
                if (!tmp.renameTo(cacheFile)) {
                    cacheFile.writeText(body)
                    tmp.delete()
                }
                _sources.value = mergeWithBundled(
                    bundledSources.takeIf { it.isNotEmpty() }
                        ?.let { currentVersion to it },
                    remote
                )?.second ?: remote.second
                currentVersion = remote.first
                loaded = true
            }
        }
        Unit
    }

    /** (version, enabled sources in catalog order); null when unusable. */
    internal fun parseIndex(json: String): Pair<Long, List<RuleSource>>? {
        if (json.length > MAX_INDEX_BYTES) return null
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return null
        if (root.optInt("schema", -1) != 1) return null
        val version = root.optLong("version", 0L)
        if (version <= 0L) return null
        val array = root.optJSONArray("sources") ?: return null
        if (array.length() > 40) return null
        val out = mutableListOf<RuleSource>()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            if (!item.optBoolean("enabled", true)) continue
            val id = item.optString("id").trim().lowercase()
            if (!SOURCE_ID.matches(id)) continue
            val name = item.optString("name").trim().take(60)
            val shortName = item.optString("shortName").trim().take(8)
                .ifBlank { name.take(4).uppercase() }
            // Tolerate a leading slash: a format drift in the published
            // index must not silently drop the source from the picker.
            val rulesPath = item.optString("rules").trim().removePrefix("/")
            if (name.isBlank() || !RulesEngine.isSafeRulesPath(rulesPath)) continue
            val types = mutableListOf<String>()
            val typeArray = item.optJSONArray("contentTypes")
            if (typeArray != null) {
                for (j in 0 until typeArray.length()) {
                    val type = typeArray.optString(j).trim().lowercase()
                    if (type in setOf("anime", "tv", "movie")) types.add(type)
                }
            }
            if (types.isEmpty()) types.add("anime")
            out.add(
                RuleSource(
                    id = id,
                    name = name,
                    shortName = shortName,
                    description = item.optString("description").trim().take(120),
                    language = item.optString("language").trim().take(8),
                    subtitleMode = item.optString("subtitleMode").trim().lowercase().take(20),
                    contentTypes = types.distinct(),
                    rulesPath = rulesPath,
                    order = item.optInt("order", 100)
                )
            )
        }
        return version to out.distinctBy { it.id }.sortedBy { it.order }
    }
}

object RulesEngine {

    private const val RULES_BASE = "https://aria-source-rules.vercel.app/"
    private const val MAX_RULES_BYTES = 128 * 1024
    private const val MAX_PAGE_BYTES = 2_500_000
    private const val RULES_FRESH_MS = 6 * 60 * 60 * 1000L
    private const val RULES_RETRY_MS = 30 * 60 * 1000L

    private val ALLOWED_HEADERS = setOf(
        "accept", "accept-language", "origin", "referer", "user-agent",
        "x-livewire", "sec-fetch-dest", "sec-fetch-mode", "sec-fetch-site"
    )
    private val ATTRIBUTE_NAME = Regex("[A-Za-z][A-Za-z0-9:_-]{0,63}")
    private val FIELD_NAME = Regex("[A-Za-z][A-Za-z0-9_]{0,63}")
    private val SLUG = Regex("[A-Za-z0-9._~%!$&'()*+,;=:@-]{1,180}")

    class Failure(message: String) : UserMessageException(message)

    internal data class Rules(
        val version: Long,
        val sourceId: String,
        val baseUrl: String,
        val userAgent: String,
        val acceptLanguage: String,
        val search: JSONObject,
        val details: JSONObject,
        val playback: JSONObject,
        val searchHeaders: Map<String, String>,
        val cleanTitlePatterns: List<Regex>
    )

    private data class HttpResult(val status: Int, val body: String)

    /** Cookies the site set during this session, carried request to request. */
    private class Session {
        val cookies = LinkedHashMap<String, String>()

        fun capture(headers: List<String>) {
            for (header in headers) {
                val pair = header.substringBefore(';').trim()
                val name = pair.substringBefore('=', "").trim()
                val value = pair.substringAfter('=', "").trim()
                if (name.isNotBlank() && value.isNotBlank()) cookies[name] = value
            }
        }

        fun cookieHeader(): String? =
            cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
                .takeIf { it.isNotBlank() }
    }

    // ------------------------------------------------------------ public API

    suspend fun search(
        context: Context,
        source: RuleSource,
        query: String
    ): Result<List<RuleItem>> = withContext(Dispatchers.IO) {
        try {
            val rules = loadRules(context, source)
            Result.success(searchItems(rules, Session(), query.trim()))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Failure) {
            Result.failure(failure)
        } catch (error: Exception) {
            Result.failure(Failure("${source.name}: تعذر الاتصال بالموقع"))
        }
    }

    suspend fun details(
        context: Context,
        source: RuleSource,
        slug: String
    ): Result<RuleDetails> = withContext(Dispatchers.IO) {
        try {
            val rules = loadRules(context, source)
            Result.success(fetchDetails(rules, Session(), slug))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Failure) {
            Result.failure(failure)
        } catch (error: Exception) {
            Result.failure(Failure("${source.name}: تعذر الاتصال بالموقع"))
        }
    }

    /** Stream files for one episode (or a movie) of a known work. */
    suspend fun streams(
        context: Context,
        source: RuleSource,
        slug: String,
        episode: Int,
        isTv: Boolean
    ): Result<List<VideoFile>> = withContext(Dispatchers.IO) {
        try {
            val rules = loadRules(context, source)
            Result.success(streamsForSlug(rules, source, Session(), slug, episode, isTv))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Failure) {
            Result.failure(failure)
        } catch (error: Exception) {
            Result.failure(Failure("${source.name}: تعذر الاتصال بالموقع"))
        }
    }

    /**
     * Resolve by title for a work that came from elsewhere (the player
     * source picker on a TMDB title). The user picked this source
     * explicitly; a close match asks once and is remembered per work.
     */
    suspend fun resolveByTitles(
        context: Context,
        source: RuleSource,
        tmdbId: Int?,
        titles: List<String>,
        season: Int,
        episode: Int,
        isTv: Boolean,
        episodeCount: Int? = null,
        forcedSlug: String? = null
    ): AniApiSource.Outcome = withContext(Dispatchers.IO) {
        val prefs = context.getSharedPreferences(
            PrefsKeys.FILE_ANIAPI_MATCHES, Context.MODE_PRIVATE
        )
        val cacheKey = tmdbId?.let { PrefsKeys.aniapiMatch(it, season, source.id) }
        val knownSlug = forcedSlug ?: cacheKey?.let { prefs.getString(it, null) }
        val wantedEpisode = if (isTv) episode.coerceAtLeast(1) else 1
        try {
            val rules = loadRules(context, source)
            val session = Session()
            if (!knownSlug.isNullOrBlank()) {
                try {
                    val files = streamsForSlug(
                        rules, source, session, knownSlug, wantedEpisode, isTv, season
                    )
                    if (cacheKey != null) {
                        prefs.edit().putString(cacheKey, knownSlug).apply()
                    }
                    return@withContext AniApiSource.Outcome.Files(files)
                } catch (failure: Failure) {
                    if (forcedSlug != null) throw failure
                    if (cacheKey != null) prefs.edit().remove(cacheKey).apply()
                }
            }

            val cleanTitles = titles.map { it.trim() }
                .filter { it.length >= 2 }
                .distinct()
            val queries = mutableListOf<String>()
            if (isTv && season > 1) cleanTitles.forEach { queries.add("$it Season $season") }
            queries.addAll(cleanTitles)

            val bySlug = LinkedHashMap<String, RuleItem>()
            var lastFailure: Failure? = null
            for (query in queries.distinct().take(5)) {
                val items = try {
                    searchItems(rules, session, query)
                } catch (failure: Failure) {
                    lastFailure = failure
                    emptyList()
                }
                for (item in items) bySlug.putIfAbsent(item.slug, item)
                val bestScore = bySlug.values.maxOfOrNull { item ->
                    AniApiSource.score(hitOf(item), titles, season, isTv, null)
                } ?: 0
                if (bestScore >= 115) break
            }
            if (bySlug.isEmpty()) {
                throw lastFailure ?: Failure("${source.name}: مفيش نتيجة مطابقة")
            }
            val ranked = bySlug.values.map { item ->
                item to AniApiSource.score(hitOf(item), titles, season, isTv, episodeCount)
            }.filter { it.second > 0 }
                .sortedByDescending { it.second }
            if (ranked.isEmpty()) {
                throw Failure("${source.name}: مفيش نتيجة مطابقة للموسم ده")
            }
            val best = ranked.first()
            val second = ranked.getOrNull(1)
            if (second != null && best.second - second.second < 15) {
                return@withContext AniApiSource.Outcome.Ambiguous(
                    ranked.take(6).map { (item, _) ->
                        AniApiSource.Candidate(
                            id = item.slug,
                            title = listOf(item.title, item.altTitle)
                                .filter { it.isNotBlank() }.distinct()
                                .joinToString(" · "),
                            episodes = item.episodes?.toString().orEmpty(),
                            type = item.type
                        )
                    }
                )
            }
            val files = streamsForSlug(
                rules, source, session, best.first.slug, wantedEpisode, isTv, season
            )
            if (cacheKey != null) {
                prefs.edit().putString(cacheKey, best.first.slug).apply()
            }
            AniApiSource.Outcome.Files(files)
        } catch (failure: Failure) {
            AniApiSource.Outcome.Failed(failure.message ?: "${source.name}: تعذر جلب الروابط")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            AniApiSource.Outcome.Failed("${source.name}: تعذر الاتصال بالموقع")
        }
    }

    private fun hitOf(item: RuleItem): AniApiSource.Hit = AniApiSource.Hit(
        id = item.slug,
        titles = listOf(item.title, item.altTitle, item.slug.replace('-', ' '))
            .filter { it.isNotBlank() }.distinct(),
        type = item.type,
        episodes = item.episodes,
        score = 0,
        rank = 0
    )

    // ---------------------------------------------------------------- rules

    private fun loadRules(context: Context, source: RuleSource): Rules {
        var current: Rules? = runCatching {
            context.assets.open("source-rules/${source.id}.json")
                .bufferedReader().use { it.readText() }
        }.getOrNull()?.let { parseRules(it, source.id) }

        val cacheFile = File(context.filesDir, "source-rules/${source.id}.json")
        runCatching {
            if (cacheFile.isFile && cacheFile.length() in 1..MAX_RULES_BYTES.toLong()) {
                parseRules(cacheFile.readText(), source.id)?.let { cached ->
                    val snapshot = current
                    if (snapshot == null || cached.version >= snapshot.version) current = cached
                }
            }
        }

        val prefs = context.getSharedPreferences(
            "source_rules_${source.id}", Context.MODE_PRIVATE
        )
        val now = System.currentTimeMillis()
        val fetchedAt = prefs.getLong("fetched_at", 0L)
        val lastAttempt = prefs.getLong("last_attempt", 0L)
        val shouldFetch = current == null || fetchedAt == 0L ||
            now - fetchedAt > RULES_FRESH_MS
        if (shouldFetch && now - lastAttempt >= RULES_RETRY_MS) {
            prefs.edit().putLong("last_attempt", now).apply()
            runCatching {
                val request = Request.Builder()
                    .url(RULES_BASE + source.rulesPath)
                    .header("Accept", "application/json")
                    .build()
                HttpClients.withTimeouts(4L, 6L, 8L).newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use
                    val body = readLimited(response, MAX_RULES_BYTES) ?: return@use
                    val remote = parseRules(body, source.id) ?: return@use
                    prefs.edit().putLong("fetched_at", now).apply()
                    val snapshot = current
                    if (snapshot == null || remote.version >= snapshot.version) {
                        cacheFile.parentFile?.mkdirs()
                        val tmp = File(cacheFile.parentFile, "${source.id}.json.tmp")
                        tmp.writeText(body)
                        if (!tmp.renameTo(cacheFile)) {
                            cacheFile.writeText(body)
                            tmp.delete()
                        }
                        current = remote
                    }
                }
            }
        }
        return current ?: throw Failure("${source.name}: ملف قواعد المصدر غير متاح")
    }

    /** Strict schema check: anything unexpected makes the file unusable. */
    internal fun parseRules(json: String, sourceId: String): Rules? {
        if (json.length > MAX_RULES_BYTES) return null
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return null
        if (root.optInt("schema", -1) != 2) return null
        if (root.optString("source") != sourceId) return null
        val version = root.optLong("version", 0L)
        if (version <= 0L) return null
        val baseUrl = root.optString("baseUrl").trim().trimEnd('/')
        if (!isSafeHttpsUrl(baseUrl)) return null
        val userAgent = root.optString("userAgent").trim()
        val acceptLanguage = root.optString("acceptLanguage").trim()
        if (!isSafeHeaderValue(userAgent, 300) || userAgent.isBlank()) return null
        if (!isSafeHeaderValue(acceptLanguage, 160)) return null

        val search = root.optJSONObject("search") ?: return null
        val details = root.optJSONObject("details") ?: return null
        val playback = root.optJSONObject("playback") ?: return null
        if (search.optString("mode") !in setOf("livewire", "get")) return null
        if (!isSafePath(details.optString("path"))) return null
        if (!isSafePath(playback.optString("episodePath"))) return null
        if (patternOf(playback, "playerUrlPattern") == null) return null
        if (patternOf(playback, "sourcesPattern") == null) return null

        val cleanPatterns = mutableListOf<Regex>()
        val cleanArray = root.optJSONArray("cleanTitlePatterns")
        if (cleanArray != null) {
            if (cleanArray.length() > 8) return null
            for (i in 0 until cleanArray.length()) {
                val value = cleanArray.optString(i)
                if (!isSafePattern(value)) return null
                cleanPatterns.add(Regex(value))
            }
        }

        return Rules(
            version = version,
            sourceId = sourceId,
            baseUrl = baseUrl,
            userAgent = userAgent,
            acceptLanguage = acceptLanguage,
            search = search,
            details = details,
            playback = playback,
            searchHeaders = headersOf(root.optJSONObject("searchHeaders"), baseUrl)
                ?: return null,
            cleanTitlePatterns = cleanPatterns
        )
    }

    internal fun isSafeHttpsUrl(value: String): Boolean {
        if (value.length > 300 || value.any { it.isISOControl() || it == ' ' }) return false
        val uri = runCatching { URI(value) }.getOrNull() ?: return false
        if (!uri.scheme.equals("https", ignoreCase = true)) return false
        if (uri.userInfo != null) return false
        val host = uri.host?.lowercase() ?: return false
        if (host == "localhost" || host.endsWith(".local")) return false
        if (host.all { it.isDigit() || it == '.' }) {
            val parts = host.split('.').mapNotNull { it.toIntOrNull() }
            if (parts.size != 4) return false
            val first = parts[0]
            val second = parts[1]
            if (first == 10 || first == 127 || first == 0 ||
                (first == 172 && second in 16..31) ||
                (first == 192 && second == 168) ||
                (first == 169 && second == 254)
            ) return false
        }
        return host.contains('.')
    }

    /** Catalog rules paths are relative to the rules host, e.g.
     *  "rules/anime3rb.json": plain segments, no traversal. */
    internal fun isSafeRulesPath(value: String): Boolean =
        value.length in 1..300 &&
            !value.startsWith("/") && !value.startsWith(".") &&
            !value.contains("..") && !value.contains("//") &&
            !value.contains('\\') && !value.contains(':') &&
            value.none { it.isISOControl() || it == ' ' || it == '?' || it == '#' }

    internal fun isSafePath(value: String): Boolean =
        value.length in 1..300 &&
            value.startsWith("/") && !value.startsWith("//") &&
            !value.contains('\\') && value.none { it.isISOControl() || it == ' ' }

    private fun isSafeSelector(value: String): Boolean {
        if (value.length !in 1..220 || value.any { it.isISOControl() }) return false
        return runCatching { Jsoup.parse("").select(value) }.isSuccess
    }

    private fun isSafePattern(value: String): Boolean {
        if (value.length !in 1..400 || value.any { it.isISOControl() }) return false
        if (Regex("""\(\?(?![:=!]|<=[=!]|[imsx-])""").containsMatchIn(value)) return false
        if (Regex("""\\[1-9]""").containsMatchIn(value)) return false
        return runCatching { Regex(value) }.isSuccess
    }

    private fun isSafeHeaderValue(value: String, maxLength: Int): Boolean =
        value.length <= maxLength && value.none { it == '\r' || it == '\n' || it.isISOControl() }

    private fun selectorOf(obj: JSONObject, key: String): String? =
        obj.optString(key).trim().takeIf { isSafeSelector(it) }

    private fun attributeOf(obj: JSONObject, key: String): String? =
        obj.optString(key).trim().takeIf { ATTRIBUTE_NAME.matches(it) }

    private fun fieldOf(obj: JSONObject, key: String): String? =
        obj.optString(key).trim().takeIf { FIELD_NAME.matches(it) }

    private fun patternOf(obj: JSONObject, key: String): Regex? =
        obj.optString(key).takeIf { isSafePattern(it) }
            ?.let { runCatching { Regex(it, RegexOption.DOT_MATCHES_ALL) }.getOrNull() }

    private fun headersOf(obj: JSONObject?, baseUrl: String): Map<String, String>? {
        if (obj == null) return emptyMap()
        val out = LinkedHashMap<String, String>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (key.lowercase() !in ALLOWED_HEADERS) return null
            val value = obj.optString(key).trim()
            if (!isSafeHeaderValue(value, 500)) return null
            out[key] = value.replace("{baseUrl}", baseUrl)
        }
        return out
    }

    private fun attributesOf(obj: JSONObject, key: String): List<String> {
        val array = obj.optJSONArray(key) ?: return listOf("src")
        val out = mutableListOf<String>()
        for (i in 0 until minOf(array.length(), 4)) {
            val value = array.optString(i).trim()
            if (ATTRIBUTE_NAME.matches(value)) out.add(value)
        }
        return out.ifEmpty { listOf("src") }
    }

    // ----------------------------------------------------------------- http

    internal fun readLimited(response: okhttp3.Response, maxBytes: Int): String? {
        val body = response.body ?: return null
        if (body.contentLength() > maxBytes) return null
        val bytes = body.byteStream().use { input ->
            val buffer = ByteArray(16 * 1024)
            val out = java.io.ByteArrayOutputStream()
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                if (out.size() + read > maxBytes) return null
                out.write(buffer, 0, read)
            }
            out.toByteArray()
        }
        return bytes.toString(Charsets.UTF_8)
    }

    private fun execute(
        rules: Rules,
        session: Session,
        sourceName: String,
        request: Request
    ): HttpResult {
        val response = try {
            HttpClients.withTimeouts(10L, 20L, 35L).newCall(request).execute()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            throw Failure("$sourceName: تعذر الاتصال بالموقع")
        }
        response.use {
            session.capture(it.headers("Set-Cookie"))
            val body = readLimited(it, MAX_PAGE_BYTES)
                ?: throw Failure("$sourceName: رد الموقع أكبر من المتوقع")
            if (isCloudflareChallenge(it.code, body)) {
                throw Failure("$sourceName: الموقع محجوب على شبكتك حاليًا (Cloudflare)")
            }
            return HttpResult(it.code, body)
        }
    }

    internal fun isCloudflareChallenge(status: Int, body: String): Boolean {
        if (status !in setOf(403, 429, 503)) return false
        val lower = body.lowercase()
        return "just a moment" in lower ||
            "cf-chl" in lower ||
            "challenge-platform" in lower ||
            ("attention required" in lower && "cloudflare" in lower)
    }

    private fun requestBuilder(
        rules: Rules,
        session: Session,
        url: String,
        extraHeaders: Map<String, String> = emptyMap()
    ): Request.Builder {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", rules.userAgent)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
        if (rules.acceptLanguage.isNotBlank()) {
            builder.header("Accept-Language", rules.acceptLanguage)
        }
        for ((key, value) in extraHeaders) builder.header(key, value)
        session.cookieHeader()?.let { builder.header("Cookie", it) }
        return builder
    }

    private fun get(
        rules: Rules,
        session: Session,
        sourceName: String,
        url: String,
        extraHeaders: Map<String, String> = emptyMap()
    ): HttpResult = execute(
        rules, session, sourceName,
        requestBuilder(rules, session, url, extraHeaders).build()
    )

    private fun absolute(rules: Rules, value: String): String {
        val clean = value.trim().replace("&amp;", "&")
        return when {
            clean.startsWith("https://") || clean.startsWith("http://") -> clean
            clean.startsWith("//") -> "https:$clean"
            clean.startsWith("/") -> rules.baseUrl + clean
            clean.isBlank() -> ""
            else -> rules.baseUrl + "/" + clean
        }
    }

    // --------------------------------------------------------------- search

    private fun searchItems(rules: Rules, session: Session, query: String): List<RuleItem> {
        if (query.length < 2) return emptyList()
        val mode = rules.search.optString("mode")
        var failure: Failure? = null
        if (mode == "livewire") {
            try {
                val items = livewireSearch(rules, session, query)
                if (items.isNotEmpty()) return items
            } catch (caught: Failure) {
                failure = caught
            }
        }
        // Plain search page: the only mode for "get" sources, and the
        // fallback when a Livewire shape changes under us.
        val fallbackPath = rules.search.optString("fallbackPath")
            .ifBlank { rules.search.optString("path") }
        if (isSafePath(fallbackPath)) {
            val parameter = fieldOf(rules.search, "fallbackQueryParameter")
                ?: fieldOf(rules.search, "queryParameter") ?: "q"
            val url = rules.baseUrl + fallbackPath + "?" + parameter + "=" +
                URLEncoder.encode(query, "UTF-8")
            val result = get(rules, session, displayName(rules), url)
            if (result.status in 200..399) {
                val selector = selectorOf(rules.search, "fallbackResultSelector")
                    ?: selectorOf(rules.search, "resultSelector")
                if (selector != null) {
                    val items = parseSearchHtml(rules, result.body, selector, query, filter = true)
                    if (items.isNotEmpty()) return items
                }
            }
        }
        if (failure != null) throw failure
        return emptyList()
    }

    private fun displayName(rules: Rules): String =
        RulesCatalog.source(rules.sourceId)?.name ?: rules.sourceId

    private fun livewireSearch(
        rules: Rules,
        session: Session,
        query: String
    ): List<RuleItem> {
        val name = displayName(rules)
        val search = rules.search
        val homePath = search.optString("homePath").takeIf { isSafePath(it) } ?: "/"
        val home = get(rules, session, name, rules.baseUrl + homePath)
        if (home.status !in 200..399) {
            throw Failure("$name: الموقع رد بخطأ HTTP ${home.status}")
        }
        val doc = Jsoup.parse(home.body, rules.baseUrl + "/")
        val csrfSelector = selectorOf(search, "csrfSelector")
            ?: throw Failure("$name: شكل صفحة البحث اتغير")
        val script = doc.selectFirst(csrfSelector)
            ?: throw Failure("$name: شكل صفحة البحث اتغير")
        val csrfAttribute = attributeOf(search, "csrfAttribute") ?: "data-csrf"
        val csrf = script.attr(csrfAttribute).trim()
        if (csrf.isBlank()) throw Failure("$name: شكل صفحة البحث اتغير")
        val updateUriAttribute = attributeOf(search, "updateUriAttribute") ?: "data-update-uri"
        val updateUri = script.attr(updateUriAttribute).trim()
        val fallbackUpdatePath = search.optString("fallbackUpdatePath")
            .takeIf { isSafePath(it) } ?: "/livewire/update"
        val updateUrl = if (updateUri.isNotBlank()) {
            absolute(rules, updateUri)
        } else {
            rules.baseUrl + fallbackUpdatePath
        }
        if (!isSafeHttpsUrl(updateUrl)) throw Failure("$name: رابط بحث غير صالح")

        val formSelector = selectorOf(search, "formSelector") ?: "form[wire:id]"
        val snapshotAttribute = attributeOf(search, "snapshotAttribute") ?: "wire:snapshot"
        val snapshotName = fieldOf(search, "snapshotName") ?: "search"
        val snapshots = doc.select(formSelector).mapNotNull { form ->
            val raw = form.attr(snapshotAttribute)
            if (raw.isBlank()) null else Parser.unescapeEntities(raw, true)
        }
        val snapshot = snapshots.firstOrNull {
            it.contains("\"name\":\"$snapshotName\"")
        } ?: snapshots.firstOrNull()
            ?: throw Failure("$name: شكل صفحة البحث اتغير")

        val queryField = fieldOf(search, "queryField") ?: "query"
        val payload = JSONObject()
            .put("_token", csrf)
            .put(
                "components",
                JSONArray().put(
                    JSONObject()
                        .put("snapshot", snapshot)
                        .put("updates", JSONObject().put(queryField, query))
                        .put("calls", JSONArray())
                )
            )
        val request = requestBuilder(rules, session, updateUrl, rules.searchHeaders)
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()
        val result = execute(rules, session, name, request)
        if (result.status != 200) {
            throw Failure("$name: البحث رد بخطأ HTTP ${result.status}")
        }
        val json = runCatching { JSONObject(result.body) }.getOrNull()
            ?: throw Failure("$name: رد البحث غير مفهوم")
        val html = json.optJSONArray("components")
            ?.optJSONObject(0)
            ?.optJSONObject("effects")
            ?.optString("html")
            .orEmpty()
        if (html.isBlank()) return emptyList()
        val selector = selectorOf(search, "resultSelector")
            ?: throw Failure("$name: شكل صفحة البحث اتغير")
        return parseSearchHtml(rules, html, selector, query, filter = false)
    }

    internal fun parseSearchHtml(
        rules: Rules,
        html: String,
        selector: String,
        query: String,
        filter: Boolean
    ): List<RuleItem> {
        val itemRules = rules.search.optJSONObject("item") ?: JSONObject()
        val idPattern = patternOf(itemRules, "idHrefPattern")
            ?: patternOf(rules.search, "titleHrefPattern")
            ?: return emptyList()
        val titleSelector = selectorOf(itemRules, "titleSelector") ?: "h4, h3, h2"
        val altTitleSelector = selectorOf(itemRules, "altTitleSelector") ?: "h5, small"
        val badgeSelector = selectorOf(itemRules, "badgeSelector") ?: ".badge"
        val posterSelector = selectorOf(itemRules, "posterSelector") ?: "img"
        val posterAttributes = attributesOf(itemRules, "posterAttributes")
        val episodeCountPattern = patternOf(itemRules, "episodeCountPattern")
        val typeKeywords = itemRules.optJSONObject("typeKeywords")

        fun keywords(key: String, fallback: List<String>): List<String> {
            val array = typeKeywords?.optJSONArray(key) ?: return fallback
            val out = mutableListOf<String>()
            for (i in 0 until minOf(array.length(), 12)) {
                array.optString(i).trim().lowercase().takeIf { it.isNotBlank() }
                    ?.let { out.add(it) }
            }
            return out.ifEmpty { fallback }
        }
        val movieWords = keywords("movie", listOf("movie", "film", "فيلم"))
        val tvWords = keywords("tv", listOf("tv", "series", "مسلسل"))
        val specialWords = keywords("special", listOf("ova", "ona", "special", "خاصة"))

        val doc = Jsoup.parse(html, rules.baseUrl + "/")
        val queryWords = normalizeWords(query)
        val out = LinkedHashMap<String, RuleItem>()
        for (element in doc.select(selector)) {
            val href = element.attr("href").ifBlank { element.absUrl("href") }
            val slug = idPattern.find(href)?.groupValues?.getOrNull(1)?.trim() ?: continue
            if (!SLUG.matches(slug) || slug in out) continue
            if (slug in setOf("list", "tv", "movie", "ova", "ona", "special")) continue

            val title = cleanTitle(rules, element.selectFirst(titleSelector)?.text().orEmpty())
                .ifBlank { slug.replace('-', ' ') }
            val altTitle = cleanTitle(
                rules, element.selectFirst(altTitleSelector)?.text().orEmpty()
            ).takeIf { it != title }.orEmpty()
            val badge = element.selectFirst(badgeSelector)?.text()?.trim().orEmpty()
            val posterElement = element.selectFirst(posterSelector)
            val poster = posterAttributes.firstNotNullOfOrNull { attribute ->
                posterElement?.attr(attribute)?.trim()?.takeIf { it.isNotBlank() }
            }.orEmpty()

            if (filter && queryWords.isNotEmpty()) {
                val candidateWords = listOf(title, altTitle, slug.replace('-', ' '))
                    .flatMap { normalizeWords(it) }.toSet()
                if (queryWords.intersect(candidateWords).isEmpty()) continue
            }

            val typeText = "$badge $title $altTitle $slug".lowercase()
            val type = when {
                movieWords.any { it in typeText } -> "Movie"
                specialWords.any { it in typeText } -> "Special"
                tvWords.any { it in typeText } -> "TV"
                else -> "TV"
            }
            val episodes = episodeCountPattern?.find(element.text())
                ?.groupValues?.getOrNull(1)?.toIntOrNull()

            out[slug] = RuleItem(
                slug = slug,
                title = title,
                altTitle = altTitle,
                posterUrl = absolute(rules, poster),
                type = type,
                episodes = episodes
            )
        }
        return out.values.toList()
    }

    private fun normalizeWords(value: String): Set<String> =
        value.lowercase()
            .replace(Regex("[^a-z0-9\\u0600-\\u06FF]+"), " ")
            .split(' ')
            .filter { it.length >= 2 }
            .toSet()

    internal fun cleanTitle(rules: Rules, value: String): String {
        var out = value.replace("\\n", " ").replace("\n", " ")
        for (pattern in rules.cleanTitlePatterns) out = out.replace(pattern, "")
        return out.replace(Regex("\\s+"), " ").trim()
    }

    // -------------------------------------------------------------- details

    private fun fetchDetails(rules: Rules, session: Session, slug: String): RuleDetails {
        val name = displayName(rules)
        if (!SLUG.matches(slug)) throw Failure("$name: نتيجة غير صالحة")
        val path = rules.details.optString("path")
            .replace("{id}", slug).replace("{slug}", slug)
        val result = get(rules, session, name, rules.baseUrl + path)
        if (result.status !in 200..399) {
            throw Failure("$name: العمل مش موجود (HTTP ${result.status})")
        }
        return parseDetails(rules, result.body, slug)
    }

    internal fun parseDetails(rules: Rules, html: String, slug: String): RuleDetails {
        val details = rules.details
        val doc = Jsoup.parse(html, rules.baseUrl + "/")

        fun textOf(key: String, fallback: String): String {
            val selector = selectorOf(details, key) ?: fallback
            return cleanTitle(rules, doc.selectFirst(selector)?.text().orEmpty())
        }
        fun imageOf(selectorKey: String, attributesKey: String): String {
            val selector = selectorOf(details, selectorKey) ?: return ""
            val element = doc.selectFirst(selector) ?: return ""
            val raw = attributesOf(details, attributesKey).firstNotNullOfOrNull { attribute ->
                element.attr(attribute).trim().takeIf { it.isNotBlank() }
            }.orEmpty()
            return absolute(rules, raw)
        }

        val title = textOf("titleSelector", "h1").ifBlank { slug.replace('-', ' ') }
        val altTitle = textOf("altTitleSelector", "h2").takeIf { it != title }.orEmpty()
        val poster = imageOf("posterSelector", "posterAttributes")
        val backdrop = imageOf("backdropSelector", "backdropAttributes")
            .ifBlank { poster }

        val overviewSelector = selectorOf(details, "overviewSelector") ?: "p"
        val overviewMin = details.optInt("overviewMinLength", 40)
        val exclude = mutableListOf<String>()
        val excludeArray = details.optJSONArray("overviewExcludeKeywords")
        if (excludeArray != null) {
            for (i in 0 until minOf(excludeArray.length(), 12)) {
                excludeArray.optString(i).trim().takeIf { it.isNotBlank() }
                    ?.let { exclude.add(it) }
            }
        }
        val overview = doc.select(overviewSelector)
            .map { it.text().trim() }
            .filter { it.length >= overviewMin }
            .filter { text -> exclude.none { it in text } }
            .maxByOrNull { it.length }
            .orEmpty()

        val genreSelector = selectorOf(details, "genreSelector")
        val genres = if (genreSelector == null) emptyList() else {
            doc.select(genreSelector).map { it.text().trim() }
                .filter { it.isNotBlank() && it.length <= 40 }
                .distinct().take(12)
        }

        val pageText = doc.body()?.text().orEmpty()
        val rating = patternOf(details, "ratingPattern")?.find(pageText)
            ?.groupValues?.getOrNull(1)?.toDoubleOrNull() ?: 0.0
        val year = patternOf(details, "yearPattern")?.find(pageText)
            ?.groupValues?.getOrNull(1).orEmpty()

        val meta = mutableListOf<Pair<String, String>>()
        val metaPatterns = details.optJSONObject("metaPatterns")
        if (metaPatterns != null) {
            val keys = metaPatterns.keys()
            while (keys.hasNext() && meta.size < 8) {
                val label = keys.next()
                val patternText = metaPatterns.optString(label)
                if (!isSafePattern(patternText)) continue
                val value = Regex(patternText).find(pageText)
                    ?.groupValues?.getOrNull(1)?.trim()?.take(80).orEmpty()
                if (value.isNotBlank()) meta.add(label.take(40) to value)
            }
        }

        val episodeRules = details.optJSONObject("episode") ?: JSONObject()
        val episodeSelector = selectorOf(details, "episodeSelector")
            ?: "a[href*='/episode/']"
        val idPattern = patternOf(episodeRules, "idHrefPattern")
            ?: patternOf(episodeRules, "numberPattern")
        val episodeTitleSelector = selectorOf(episodeRules, "titleSelector") ?: "p"
        val durationSelector = selectorOf(episodeRules, "durationSelector") ?: ".duration"
        val episodePosterSelector = selectorOf(episodeRules, "posterSelector") ?: "img"
        val episodePosterAttributes = attributesOf(episodeRules, "posterAttributes")

        val episodesByNumber = LinkedHashMap<Int, RuleEpisode>()
        if (idPattern != null) {
            for (element in doc.select(episodeSelector)) {
                val href = element.attr("href").ifBlank { element.absUrl("href") }
                val number = idPattern.find(href)?.groupValues?.getOrNull(1)
                    ?.toIntOrNull() ?: continue
                if (number < 1 || number in episodesByNumber) continue
                val episodeTitle = cleanTitle(
                    rules, element.selectFirst(episodeTitleSelector)?.text().orEmpty()
                )
                val duration = element.selectFirst(durationSelector)?.text()?.trim()
                    ?.take(20).orEmpty()
                val posterElement = element.selectFirst(episodePosterSelector)
                val episodePoster = episodePosterAttributes.firstNotNullOfOrNull { attribute ->
                    posterElement?.attr(attribute)?.trim()?.takeIf { it.isNotBlank() }
                }.orEmpty()
                episodesByNumber[number] = RuleEpisode(
                    number = number,
                    title = episodeTitle,
                    posterUrl = absolute(rules, episodePoster),
                    duration = duration
                )
            }
        }

        return RuleDetails(
            title = title,
            altTitle = altTitle,
            posterUrl = poster,
            backdropUrl = backdrop,
            overview = overview,
            genres = genres,
            rating = rating,
            year = year,
            meta = meta,
            episodes = episodesByNumber.values.sortedBy { it.number }
        )
    }

    // -------------------------------------------------------------- streams

    private fun streamsForSlug(
        rules: Rules,
        source: RuleSource,
        session: Session,
        slug: String,
        episode: Int,
        isTv: Boolean,
        season: Int = 1
    ): List<VideoFile> {
        if (!SLUG.matches(slug)) throw Failure("${source.name}: نتيجة غير صالحة")
        val playback = rules.playback
        val episodePath = playback.optString("episodePath")
            .replace("{id}", slug).replace("{slug}", slug)
            .replace("{episode}", episode.toString())
        val moviePath = playback.optString("moviePath")
            .replace("{id}", slug).replace("{slug}", slug)
            .replace("{episode}", "1")
        val fallbackPath = playback.optString("fallbackPath")
            .replace("{id}", slug).replace("{slug}", slug)

        var pageHtml: String? = null
        val firstPath = if (isTv) episodePath else moviePath.ifBlank { episodePath }
        if (isSafePath(firstPath)) {
            val page = get(rules, session, source.name, rules.baseUrl + firstPath)
            if (page.status in 200..399) pageHtml = page.body
        }
        if (pageHtml == null && episode == 1 && isSafePath(fallbackPath)) {
            val page = get(rules, session, source.name, rules.baseUrl + fallbackPath)
            if (page.status in 200..399) pageHtml = page.body
        }
        if (pageHtml == null) {
            throw Failure(
                if (isTv) "${source.name}: الحلقة $episode مش موجودة"
                else "${source.name}: الفيلم مش موجود"
            )
        }

        val playerUrl = extractPlayerUrl(rules, pageHtml)
            ?: throw Failure("${source.name}: مش لاقي مشغّل الحلقة")
        if (!isSafeHttpsUrl(playerUrl)) {
            throw Failure("${source.name}: رابط المشغّل غير صالح")
        }
        val pageHeaders = headersOf(playback.optJSONObject("pageHeaders"), rules.baseUrl)
            ?: emptyMap()
        val playerPage = get(rules, session, source.name, playerUrl, pageHeaders)
        if (playerPage.status !in 200..399) {
            throw Failure("${source.name}: المشغّل رد بخطأ HTTP ${playerPage.status}")
        }
        val files = parsePlayerSources(
            rules, source, playerPage.body, slug,
            if (isTv) season else 0, if (isTv) episode else 0
        )
        if (files.isEmpty()) throw Failure("${source.name}: مفيش روابط للحلقة دي")
        return files
    }

    internal fun extractPlayerUrl(rules: Rules, html: String): String? {
        // Episode pages embed the player URL both plainly and JSON-escaped.
        val normalized = html
            .replace("\\/", "/")
            .replace("&amp;", "&")
            .replace("\\u0026", "&")
        val pattern = patternOf(rules.playback, "playerUrlPattern") ?: return null
        return pattern.find(normalized)?.value
            ?.replace("\\", "")
            ?.trimEnd('"', '\'', '<', '>', ')', ']')
    }

    internal fun parsePlayerSources(
        rules: Rules,
        source: RuleSource,
        html: String,
        slug: String,
        season: Int,
        episode: Int
    ): List<VideoFile> {
        val playback = rules.playback
        val arrays = mutableListOf<String>()
        patternOf(playback, "sourcesPattern")?.findAll(html)?.forEach { match ->
            match.groupValues.getOrNull(1)?.let { arrays.add(it) }
        }
        if (arrays.isEmpty()) {
            patternOf(playback, "fallbackSourcesPattern")?.findAll(html)?.forEach { match ->
                match.groupValues.getOrNull(1)?.let { arrays.add(it) }
            }
        }

        val urlField = fieldOf(playback, "sourceUrlField") ?: "src"
        val labelField = fieldOf(playback, "sourceLabelField") ?: "label"
        val resolutionField = fieldOf(playback, "sourceResolutionField") ?: "res"
        val premiumField = fieldOf(playback, "sourcePremiumField") ?: "premium"
        val streamHeaders = headersOf(
            playback.optJSONObject("streamHeaders"), rules.baseUrl
        ) ?: emptyMap()

        val files = mutableListOf<VideoFile>()
        for (arrayText in arrays) {
            val array = runCatching {
                JSONArray(arrayText.replace("\\/", "/").replace("\\u0026", "&"))
            }.getOrNull() ?: continue
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val premium = item.opt(premiumField)
                if (premium == true || premium?.toString() == "true") continue
                val url = item.optString(urlField)
                    .replace("\\/", "/")
                    .replace("\\", "")
                    .replace("&amp;", "&")
                    .replace("\\u0026", "&")
                    .trim()
                if (!isSafeHttpsUrl(url)) continue
                val label = item.optString(labelField)
                val resolutionText = item.optString(resolutionField)
                val resolution = resolutionText.filter { it.isDigit() }.toIntOrNull()
                    ?: Regex("""(\d{3,4})p""", RegexOption.IGNORE_CASE)
                        .find(label)?.groupValues?.getOrNull(1)?.toIntOrNull()
                    ?: label.filter { it.isDigit() }.toIntOrNull()
                    ?: 0
                val type = item.optString("type").lowercase()
                val isHls = type.contains("mpegurl") || url.substringBefore('?')
                    .endsWith(".m3u8", ignoreCase = true)
                val headers = LinkedHashMap<String, String>()
                headers["User-Agent"] = rules.userAgent
                headers.putAll(streamHeaders)
                files.add(
                    VideoFile(
                        url = url,
                        resolution = resolution,
                        size = 0L,
                        sizeString = source.name,
                        season = season,
                        episode = episode,
                        resourceId = "${source.id}:$slug:$episode",
                        subtitlesAvailable = source.hardsub,
                        hasArabicSubtitle = source.hardsub,
                        arabicSubtitleUrl = null,
                        allSubtitles = emptyList(),
                        codec = null,
                        duration = 0,
                        sourceUrl = url,
                        streamType = if (isHls) "hls" else "mp4",
                        cookie = null,
                        headers = headers
                    )
                )
            }
            if (files.isNotEmpty()) break
        }

        // Direct links with no sources array (some players inline one file).
        if (files.isEmpty()) {
            val directPattern = patternOf(playback, "directUrlPattern")
            val direct = directPattern?.find(
                html.replace("\\/", "/").replace("&amp;", "&")
            )?.value?.replace("\\", "")?.trimEnd('"', '\'', '<', '>', ')', ']')
            if (direct != null && isSafeHttpsUrl(direct)) {
                val headers = LinkedHashMap<String, String>()
                headers["User-Agent"] = rules.userAgent
                headers.putAll(streamHeaders)
                files.add(
                    VideoFile(
                        url = direct,
                        resolution = 0,
                        size = 0L,
                        sizeString = source.name,
                        season = season,
                        episode = episode,
                        resourceId = "${source.id}:$slug:$episode",
                        subtitlesAvailable = source.hardsub,
                        hasArabicSubtitle = source.hardsub,
                        arabicSubtitleUrl = null,
                        allSubtitles = emptyList(),
                        codec = null,
                        duration = 0,
                        sourceUrl = direct,
                        streamType = if (direct.substringBefore('?')
                                .endsWith(".m3u8", ignoreCase = true)
                        ) "hls" else "mp4",
                        cookie = null,
                        headers = headers
                    )
                )
            }
        }

        val qualityOrder = mutableListOf<Int>()
        val orderArray = playback.optJSONArray("qualityOrder")
        if (orderArray != null) {
            for (i in 0 until orderArray.length()) {
                orderArray.optInt(i).takeIf { it > 0 }?.let { qualityOrder.add(it) }
            }
        }
        fun rank(resolution: Int): Int {
            val index = qualityOrder.indexOf(resolution)
            return if (index >= 0) index else qualityOrder.size + 1
        }
        return files.distinctBy { it.url }
            .sortedWith(compareBy<VideoFile> { rank(it.resolution) }
                .thenByDescending { it.resolution })
    }
}
