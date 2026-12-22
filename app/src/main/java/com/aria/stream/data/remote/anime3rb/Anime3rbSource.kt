package com.aria.stream.data.remote.anime3rb

import android.content.Context
import com.aria.stream.data.remote.HttpClients
import com.aria.stream.data.remote.aniapi.AniApiSource
import com.aria.stream.data.remote.moviebox.models.VideoFile
import com.aria.stream.utils.PrefsKeys
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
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
 * Anime3rb (A3R): Arabic hardsub extracted on the phone itself.
 *
 * The site answers Cloudflare challenges to datacenter IPs, so resolving
 * from ani-api cannot work; resolving from the user's own network can,
 * the same way a browser extension would. What changes when the site
 * changes (domain, paths, selectors, patterns, headers) lives in a small
 * declarative rules file fetched from aria-source-rules, cached on
 * device, with a
 * bundled copy as the floor. The rules are data only: this engine
 * interprets a fixed set of fields and never executes server code.
 *
 * Endpoint and selector facts were cross-checked against the public
 * Anime3rb provider in Abodabodd/re-3arabi (CloudStream repository
 * "arb"); the implementation here is written for ARIA.
 */
object Anime3rbSource {

    const val KEY = "anime3rb"
    const val DISPLAY_NAME = "Anime3rb"

    private const val RULES_URL = "https://aria-source-rules.vercel.app/rules/anime3rb.json"
    private const val RULES_ASSET = "source-rules/anime3rb.json"
    private const val RULES_PREFS = "anime3rb_rules"
    private const val MAX_RULES_BYTES = 64 * 1024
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

    internal data class SearchRules(
        val homePath: String,
        val csrfSelector: String,
        val csrfAttribute: String,
        val updateUriAttribute: String,
        val fallbackUpdatePath: String,
        val formSelector: String,
        val snapshotAttribute: String,
        val snapshotName: String,
        val queryField: String,
        val resultSelector: String,
        val fallbackPath: String,
        val fallbackQueryParameter: String,
        val fallbackResultSelector: String,
        val titleSelector: String,
        val altTitleSelector: String,
        val badgeSelector: String,
        val posterSelector: String,
        val posterAttributes: List<String>,
        val titleHrefPattern: Regex
    )

    internal data class DetailsRules(
        val titlePath: String,
        val episodePath: String,
        val titleSelector: String,
        val altTitleSelector: String,
        val episodeLinkSelector: String,
        val fallbackEpisodeLinkSelector: String,
        val episodeHrefPattern: Regex
    )

    internal data class PlayerRules(
        val urlPattern: Regex,
        val sourcesPattern: Regex,
        val fallbackSourcesPattern: Regex,
        val sourceUrlField: String,
        val sourceLabelField: String,
        val sourceResolutionField: String,
        val sourcePremiumField: String,
        val pageHeaders: Map<String, String>,
        val streamHeaders: Map<String, String>
    )

    internal data class Rules(
        val version: Long,
        val baseUrl: String,
        val userAgent: String,
        val acceptLanguage: String,
        val search: SearchRules,
        val details: DetailsRules,
        val player: PlayerRules,
        val searchHeaders: Map<String, String>
    )

    internal data class SearchHit(
        val slug: String,
        val title: String,
        val titles: List<String>,
        val type: String,
        val episodes: Int?,
        val rank: Int
    )

    internal data class Details(
        val title: String,
        val altTitle: String,
        val episodeNumbers: Set<Int>
    )

    private class Failure(message: String) : Exception(message)

    private data class HttpResult(val status: Int, val body: String, val finalUrl: String)

    /** Cookies the site set during this resolve, carried request to request. */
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

    /**
     * Resolve one episode (or a movie, season 0) from Anime3rb.
     * Matching is by title + season like AFY; a confirmed slug is cached
     * under tmdbId+season+provider, stream URLs never are.
     */
    suspend fun resolve(
        context: Context,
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
        val cacheKey = if (tmdbId != null) {
            PrefsKeys.aniapiMatch(tmdbId, season, KEY)
        } else null
        val knownSlug = forcedSlug ?: cacheKey?.let { prefs.getString(it, null) }

        try {
            val rules = loadRules(context)
            val session = Session()
            val wantedEpisode = if (isTv) episode.coerceAtLeast(1) else 1

            if (!knownSlug.isNullOrBlank()) {
                try {
                    val files = streamsForSlug(
                        rules, session, knownSlug, season, wantedEpisode, isTv
                    )
                    if (cacheKey != null) {
                        prefs.edit().putString(cacheKey, knownSlug).apply()
                    }
                    return@withContext AniApiSource.Outcome.Files(files)
                } catch (failure: Failure) {
                    // A manual pick that fails is reported as-is; a stale
                    // cached match is dropped and searched again.
                    if (forcedSlug != null) throw failure
                    if (cacheKey != null) prefs.edit().remove(cacheKey).apply()
                }
            }

            val hits = search(rules, session, titles, season, isTv)
            if (hits.isEmpty()) {
                throw Failure("$DISPLAY_NAME: مفيش نتيجة مطابقة")
            }
            val ranked = hits.map { hit ->
                val scored = AniApiSource.Hit(
                    id = hit.slug,
                    titles = hit.titles,
                    type = hit.type,
                    episodes = hit.episodes,
                    score = 0,
                    rank = hit.rank
                )
                hit to AniApiSource.score(scored, titles, season, isTv, episodeCount)
            }.filter { it.second > 0 }
                .sortedWith(
                    compareByDescending<Pair<SearchHit, Int>> { it.second }
                        .thenBy { it.first.rank }
                )
            if (ranked.isEmpty()) {
                throw Failure("$DISPLAY_NAME: مفيش نتيجة مطابقة للموسم ده")
            }
            val best = ranked.first()
            val second = ranked.getOrNull(1)
            if (second != null && best.second - second.second < 15) {
                return@withContext AniApiSource.Outcome.Ambiguous(
                    ranked.take(6).map { (hit, _) ->
                        AniApiSource.Candidate(
                            id = hit.slug,
                            title = hit.title,
                            episodes = hit.episodes?.toString().orEmpty(),
                            type = hit.type
                        )
                    }
                )
            }

            val files = streamsForSlug(
                rules, session, best.first.slug, season, wantedEpisode, isTv
            )
            if (cacheKey != null) {
                prefs.edit().putString(cacheKey, best.first.slug).apply()
            }
            AniApiSource.Outcome.Files(files)
        } catch (failure: Failure) {
            AniApiSource.Outcome.Failed(failure.message ?: "$DISPLAY_NAME: تعذر جلب الروابط")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            AniApiSource.Outcome.Failed("$DISPLAY_NAME: تعذر الاتصال بالموقع")
        }
    }

    // ---------------------------------------------------------------- rules

    private fun loadRules(context: Context): Rules {
        val bundled = context.assets.open(RULES_ASSET).bufferedReader().use { it.readText() }
            .let { parseRules(it) }
            ?: throw Failure("$DISPLAY_NAME: ملف القواعد المدمج غير صالح")
        var current = bundled

        val cacheFile = File(context.filesDir, "source-rules/anime3rb.json")
        runCatching {
            if (cacheFile.isFile && cacheFile.length() in 1..MAX_RULES_BYTES.toLong()) {
                parseRules(cacheFile.readText())?.let { cached ->
                    if (cached.version >= current.version) current = cached
                }
            }
        }

        val prefs = context.getSharedPreferences(RULES_PREFS, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        val fetchedAt = prefs.getLong("fetched_at", 0L)
        val lastAttempt = prefs.getLong("last_attempt", 0L)
        val shouldFetch = fetchedAt == 0L || now - fetchedAt > RULES_FRESH_MS
        if (shouldFetch && now - lastAttempt >= RULES_RETRY_MS) {
            prefs.edit().putLong("last_attempt", now).apply()
            runCatching {
                val request = Request.Builder()
                    .url(RULES_URL)
                    .header("Accept", "application/json")
                    .build()
                HttpClients.withTimeouts(4, 6, 8).newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use
                    val body = readLimited(response, MAX_RULES_BYTES) ?: return@use
                    val remote = parseRules(body) ?: return@use
                    prefs.edit().putLong("fetched_at", now).apply()
                    if (remote.version >= current.version) {
                        cacheFile.parentFile?.mkdirs()
                        val tmp = File(cacheFile.parentFile, "anime3rb.json.tmp")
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
        return current
    }

    /** Strict schema check: anything unexpected makes the file unusable. */
    internal fun parseRules(json: String): Rules? {
        if (json.length > MAX_RULES_BYTES) return null
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return null
        if (root.optInt("schema", -1) != 1) return null
        if (root.optString("source") != KEY) return null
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
        val player = root.optJSONObject("player") ?: return null

        fun path(obj: JSONObject, key: String): String? =
            obj.optString(key).trim().takeIf { isSafePath(it) }
        fun selector(obj: JSONObject, key: String): String? =
            obj.optString(key).trim().takeIf { isSafeSelector(it) }
        fun attribute(obj: JSONObject, key: String): String? =
            obj.optString(key).trim().takeIf { ATTRIBUTE_NAME.matches(it) }
        fun field(obj: JSONObject, key: String): String? =
            obj.optString(key).trim().takeIf { FIELD_NAME.matches(it) }
        fun pattern(obj: JSONObject, key: String): Regex? =
            obj.optString(key).takeIf { isSafePattern(it) }
                ?.let { runCatching { Regex(it, RegexOption.DOT_MATCHES_ALL) }.getOrNull() }
        fun headers(obj: JSONObject?): Map<String, String>? {
            if (obj == null) return null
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

        val posterAttributes = mutableListOf<String>()
        val posterArray = search.optJSONArray("posterAttributes") ?: return null
        if (posterArray.length() !in 1..4) return null
        for (i in 0 until posterArray.length()) {
            val value = posterArray.optString(i).trim()
            if (!ATTRIBUTE_NAME.matches(value)) return null
            posterAttributes.add(value)
        }

        val titlePath = path(details, "titlePath") ?: return null
        val episodePath = path(details, "episodePath") ?: return null
        if (!titlePath.contains("{slug}") ||
            !episodePath.contains("{slug}") || !episodePath.contains("{episode}")
        ) return null

        return Rules(
            version = version,
            baseUrl = baseUrl,
            userAgent = userAgent,
            acceptLanguage = acceptLanguage,
            search = SearchRules(
                homePath = path(search, "homePath") ?: return null,
                csrfSelector = selector(search, "csrfSelector") ?: return null,
                csrfAttribute = attribute(search, "csrfAttribute") ?: return null,
                updateUriAttribute = attribute(search, "updateUriAttribute") ?: return null,
                fallbackUpdatePath = path(search, "fallbackUpdatePath") ?: return null,
                formSelector = selector(search, "formSelector") ?: return null,
                snapshotAttribute = attribute(search, "snapshotAttribute") ?: return null,
                snapshotName = field(search, "snapshotName") ?: return null,
                queryField = field(search, "queryField") ?: return null,
                resultSelector = selector(search, "resultSelector") ?: return null,
                fallbackPath = path(search, "fallbackPath") ?: return null,
                fallbackQueryParameter = field(search, "fallbackQueryParameter") ?: return null,
                fallbackResultSelector = selector(search, "fallbackResultSelector") ?: return null,
                titleSelector = selector(search, "titleSelector") ?: return null,
                altTitleSelector = selector(search, "altTitleSelector") ?: return null,
                badgeSelector = selector(search, "badgeSelector") ?: return null,
                posterSelector = selector(search, "posterSelector") ?: return null,
                posterAttributes = posterAttributes,
                titleHrefPattern = pattern(search, "titleHrefPattern") ?: return null
            ),
            details = DetailsRules(
                titlePath = titlePath,
                episodePath = episodePath,
                titleSelector = selector(details, "titleSelector") ?: return null,
                altTitleSelector = selector(details, "altTitleSelector") ?: return null,
                episodeLinkSelector = selector(details, "episodeLinkSelector") ?: return null,
                fallbackEpisodeLinkSelector =
                    selector(details, "fallbackEpisodeLinkSelector") ?: return null,
                episodeHrefPattern = pattern(details, "episodeHrefPattern") ?: return null
            ),
            player = PlayerRules(
                urlPattern = pattern(player, "urlPattern") ?: return null,
                sourcesPattern = pattern(player, "sourcesPattern") ?: return null,
                fallbackSourcesPattern = pattern(player, "fallbackSourcesPattern") ?: return null,
                sourceUrlField = field(player, "sourceUrlField") ?: return null,
                sourceLabelField = field(player, "sourceLabelField") ?: return null,
                sourceResolutionField = field(player, "sourceResolutionField") ?: return null,
                sourcePremiumField = field(player, "sourcePremiumField") ?: return null,
                pageHeaders = headers(player.optJSONObject("pageHeaders")) ?: return null,
                streamHeaders = headers(player.optJSONObject("streamHeaders")) ?: return null
            ),
            searchHeaders = headers(root.optJSONObject("searchHeaders")) ?: return null
        )
    }

    private fun isSafeHttpsUrl(value: String): Boolean {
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

    private fun isSafePath(value: String): Boolean =
        value.length in 1..300 &&
            value.startsWith("/") && !value.startsWith("//") &&
            !value.contains('\\') && value.none { it.isISOControl() || it == ' ' }

    private fun isSafeSelector(value: String): Boolean {
        if (value.length !in 1..180 || value.any { it.isISOControl() }) return false
        return runCatching { Jsoup.parse("").select(value) }.isSuccess
    }

    private fun isSafePattern(value: String): Boolean {
        if (value.length !in 1..400 || value.any { it.isISOControl() }) return false
        if (value.contains("(?") || Regex("""\\[1-9]""").containsMatchIn(value)) return false
        return runCatching { Regex(value) }.isSuccess
    }

    private fun isSafeHeaderValue(value: String, maxLength: Int): Boolean =
        value.length <= maxLength && value.none { it == '\r' || it == '\n' || it.isISOControl() }

    // ----------------------------------------------------------------- http

    private fun readLimited(response: okhttp3.Response, maxBytes: Int): String? {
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
        request: Request
    ): HttpResult {
        val response = try {
            HttpClients.withTimeouts(10, 20, 35).newCall(request).execute()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            throw Failure("$DISPLAY_NAME: تعذر الاتصال بالموقع")
        }
        response.use {
            session.capture(it.headers("Set-Cookie"))
            val body = readLimited(it, MAX_PAGE_BYTES)
                ?: throw Failure("$DISPLAY_NAME: رد الموقع أكبر من المتوقع")
            if (isCloudflareChallenge(it.code, body)) {
                throw Failure(
                    "$DISPLAY_NAME: الموقع محجوب على شبكتك حاليًا (Cloudflare)"
                )
            }
            return HttpResult(it.code, body, it.request.url.toString())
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
        url: String,
        extraHeaders: Map<String, String> = emptyMap()
    ): HttpResult = execute(rules, session, requestBuilder(rules, session, url, extraHeaders).build())

    private fun absolute(rules: Rules, value: String): String {
        val clean = value.trim().replace("&amp;", "&")
        return when {
            clean.startsWith("https://") || clean.startsWith("http://") -> clean
            clean.startsWith("//") -> "https:$clean"
            clean.startsWith("/") -> rules.baseUrl + clean
            else -> rules.baseUrl + "/" + clean
        }
    }

    // --------------------------------------------------------------- search

    private fun search(
        rules: Rules,
        session: Session,
        titles: List<String>,
        season: Int,
        isTv: Boolean
    ): List<SearchHit> {
        val cleanTitles = titles.map { it.trim() }
            .filter { it.length >= 2 }
            .distinct()
        if (cleanTitles.isEmpty()) return emptyList()
        val queries = mutableListOf<String>()
        if (isTv && season > 1) {
            cleanTitles.forEach { queries.add("$it Season $season") }
        }
        queries.addAll(cleanTitles)

        val bySlug = LinkedHashMap<String, SearchHit>()
        var livewireFailure: Failure? = null
        for (query in queries.distinct().take(5)) {
            val hits = try {
                livewireSearch(rules, session, query)
            } catch (failure: Failure) {
                livewireFailure = failure
                emptyList()
            }
            for (hit in hits) {
                val old = bySlug[hit.slug]
                if (old == null || hit.rank < old.rank) bySlug[hit.slug] = hit
            }
            val bestScore = bySlug.values.maxOfOrNull { hit ->
                AniApiSource.score(
                    AniApiSource.Hit(hit.slug, hit.titles, hit.type, hit.episodes, 0, hit.rank),
                    titles, season, isTv, null
                )
            } ?: 0
            if (bestScore >= 115) break
        }
        if (bySlug.isNotEmpty()) return bySlug.values.toList()

        // The plain titles page is the fallback when Livewire changes shape;
        // its cards are relevance-filtered in parseSearchHtml.
        for (query in queries.distinct().take(3)) {
            val url = rules.baseUrl + rules.search.fallbackPath +
                "?" + rules.search.fallbackQueryParameter + "=" +
                URLEncoder.encode(query, "UTF-8")
            val result = get(rules, session, url)
            if (result.status !in 200..399) continue
            val hits = parseSearchHtml(result.body, rules, fallback = true, query = query)
            for (hit in hits) bySlug.putIfAbsent(hit.slug, hit)
            if (bySlug.isNotEmpty()) break
        }
        if (bySlug.isEmpty() && livewireFailure != null) throw livewireFailure
        return bySlug.values.toList()
    }

    private fun livewireSearch(
        rules: Rules,
        session: Session,
        query: String
    ): List<SearchHit> {
        val home = get(rules, session, rules.baseUrl + rules.search.homePath)
        if (home.status !in 200..399) {
            throw Failure("$DISPLAY_NAME: الموقع رد بخطأ HTTP ${home.status}")
        }
        val doc = Jsoup.parse(home.body, rules.baseUrl + "/")
        val script = doc.selectFirst(rules.search.csrfSelector)
            ?: throw Failure("$DISPLAY_NAME: شكل صفحة البحث اتغير")
        val csrf = script.attr(rules.search.csrfAttribute).trim()
        if (csrf.isBlank()) throw Failure("$DISPLAY_NAME: شكل صفحة البحث اتغير")
        val updateUri = script.attr(rules.search.updateUriAttribute).trim()
        val updateUrl = if (updateUri.isNotBlank()) {
            absolute(rules, updateUri)
        } else {
            rules.baseUrl + rules.search.fallbackUpdatePath
        }
        if (!isSafeHttpsUrl(updateUrl)) {
            throw Failure("$DISPLAY_NAME: رابط بحث غير صالح")
        }

        val snapshots = doc.select(rules.search.formSelector).mapNotNull { form ->
            val raw = form.attr(rules.search.snapshotAttribute)
            if (raw.isBlank()) null else Parser.unescapeEntities(raw, true)
        }
        val snapshot = snapshots.firstOrNull {
            it.contains("\"name\":\"${rules.search.snapshotName}\"")
        } ?: snapshots.firstOrNull()
            ?: throw Failure("$DISPLAY_NAME: شكل صفحة البحث اتغير")

        val payload = JSONObject()
            .put("_token", csrf)
            .put(
                "components",
                JSONArray().put(
                    JSONObject()
                        .put("snapshot", snapshot)
                        .put(
                            "updates",
                            JSONObject().put(rules.search.queryField, query)
                        )
                        .put("calls", JSONArray())
                )
            )
        val request = requestBuilder(rules, session, updateUrl, rules.searchHeaders)
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()
        val result = execute(rules, session, request)
        if (result.status != 200) {
            throw Failure("$DISPLAY_NAME: البحث رد بخطأ HTTP ${result.status}")
        }
        val json = runCatching { JSONObject(result.body) }.getOrNull()
            ?: throw Failure("$DISPLAY_NAME: رد البحث غير مفهوم")
        val html = json.optJSONArray("components")
            ?.optJSONObject(0)
            ?.optJSONObject("effects")
            ?.optString("html")
            .orEmpty()
        if (html.isBlank()) return emptyList()
        return parseSearchHtml(html, rules, fallback = false, query = query)
    }

    internal fun parseSearchHtml(
        html: String,
        rules: Rules,
        fallback: Boolean,
        query: String
    ): List<SearchHit> {
        val doc = Jsoup.parse(html, rules.baseUrl + "/")
        val selector = if (fallback) {
            rules.search.fallbackResultSelector
        } else {
            rules.search.resultSelector
        }
        val queryWords = normalizeWords(query)
        val out = LinkedHashMap<String, SearchHit>()
        for ((index, element) in doc.select(selector).withIndex()) {
            val href = element.attr("href").ifBlank { element.absUrl("href") }
            val slug = rules.search.titleHrefPattern.find(href)
                ?.groupValues?.getOrNull(1)?.trim()
                ?: continue
            if (!SLUG.matches(slug) || slug in out) continue
            if (slug in setOf("list", "tv", "movie", "ova", "ona", "special")) continue

            val title = cleanTitle(
                element.selectFirst(rules.search.titleSelector)?.text().orEmpty()
            ).ifBlank { slug.replace('-', ' ') }
            val altTitle = cleanTitle(
                element.selectFirst(rules.search.altTitleSelector)?.text().orEmpty()
            )
            val badge = element.selectFirst(rules.search.badgeSelector)
                ?.text()?.trim().orEmpty()
            val slugTitle = slug.replace('-', ' ')
            val titles = listOf(title, altTitle, slugTitle)
                .filter { it.isNotBlank() }
                .distinct()

            if (fallback && queryWords.isNotEmpty()) {
                val candidateWords = titles.flatMap { normalizeWords(it) }.toSet()
                if (queryWords.intersect(candidateWords).isEmpty()) continue
            }

            val typeText = "$badge $title $altTitle $slug".lowercase()
            val type = when {
                "movie" in typeText || "film" in typeText || "فيلم" in typeText -> "Movie"
                "ova" in typeText || "أوفا" in typeText -> "OVA"
                "ona" in typeText || "أونا" in typeText -> "ONA"
                "special" in typeText || "خاصة" in typeText -> "Special"
                else -> "TV"
            }
            val episodes = Regex("""(\d+)\s*(?:حلقة|حلقات|episodes?|eps?)""", RegexOption.IGNORE_CASE)
                .find(element.text())?.groupValues?.getOrNull(1)?.toIntOrNull()

            out[slug] = SearchHit(
                slug = slug,
                title = if (altTitle.isNotBlank() && altTitle != title) {
                    "$title · $altTitle"
                } else title,
                titles = titles,
                type = type,
                episodes = episodes,
                rank = index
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

    internal fun cleanTitle(value: String): String = value
        .replace("\\n", " ")
        .replace("\n", " ")
        .replace(Regex("بترجمة.*"), "")
        .replace(Regex("الحلقة\\s+\\d+"), "")
        .replace(Regex("\\s+"), " ")
        .trim()

    // -------------------------------------------------------------- streams

    private fun streamsForSlug(
        rules: Rules,
        session: Session,
        slug: String,
        season: Int,
        episode: Int,
        isTv: Boolean
    ): List<VideoFile> {
        if (!SLUG.matches(slug)) throw Failure("$DISPLAY_NAME: نتيجة غير صالحة")
        val episodeUrl = rules.baseUrl + rules.details.episodePath
            .replace("{slug}", slug)
            .replace("{episode}", episode.toString())
        val episodePage = get(rules, session, episodeUrl)
        var pageHtml: String? = null
        if (episodePage.status in 200..399) {
            pageHtml = episodePage.body
        } else if (episode == 1) {
            val titleUrl = rules.baseUrl + rules.details.titlePath.replace("{slug}", slug)
            val titlePage = get(rules, session, titleUrl)
            if (titlePage.status in 200..399) pageHtml = titlePage.body
        }
        if (pageHtml == null) {
            throw Failure(
                if (isTv) "$DISPLAY_NAME: الحلقة $episode مش موجودة"
                else "$DISPLAY_NAME: الفيلم مش موجود"
            )
        }

        val playerUrl = extractPlayerUrl(pageHtml, rules)
            ?: throw Failure("$DISPLAY_NAME: مش لاقي مشغّل الحلقة")
        if (!isSafeHttpsUrl(playerUrl)) {
            throw Failure("$DISPLAY_NAME: رابط المشغّل غير صالح")
        }
        val playerPage = get(rules, session, playerUrl, rules.player.pageHeaders)
        if (playerPage.status !in 200..399) {
            throw Failure("$DISPLAY_NAME: المشغّل رد بخطأ HTTP ${playerPage.status}")
        }
        val files = parsePlayerSources(
            playerPage.body, rules, slug, season,
            if (isTv) episode else 0
        )
        if (files.isEmpty()) {
            throw Failure("$DISPLAY_NAME: مفيش روابط للحلقة دي")
        }
        return files
    }

    internal fun extractPlayerUrl(html: String, rules: Rules): String? {
        // Episode pages embed the player URL both plainly and JSON-escaped.
        val normalized = html
            .replace("\\/", "/")
            .replace("&amp;", "&")
            .replace("\\u0026", "&")
        return rules.player.urlPattern.find(normalized)?.value
            ?.replace("\\", "")
            ?.trimEnd('"', '\'', '<', '>', ')', ']')
    }

    internal fun parsePlayerSources(
        html: String,
        rules: Rules,
        slug: String,
        season: Int,
        episode: Int
    ): List<VideoFile> {
        val arrays = mutableListOf<String>()
        rules.player.sourcesPattern.findAll(html).forEach { match ->
            match.groupValues.getOrNull(1)?.let { arrays.add(it) }
        }
        if (arrays.isEmpty()) {
            rules.player.fallbackSourcesPattern.findAll(html).forEach { match ->
                match.groupValues.getOrNull(1)?.let { arrays.add(it) }
            }
        }

        val files = mutableListOf<VideoFile>()
        for (arrayText in arrays) {
            val array = runCatching {
                JSONArray(arrayText.replace("\\/", "/").replace("\\u0026", "&"))
            }.getOrNull() ?: continue
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val premium = item.opt(rules.player.sourcePremiumField)
                if (premium == true || premium?.toString() == "true") continue
                val url = item.optString(rules.player.sourceUrlField)
                    .replace("\\/", "/")
                    .replace("\\", "")
                    .replace("&amp;", "&")
                    .replace("\\u0026", "&")
                    .trim()
                if (!isSafeHttpsUrl(url)) continue
                val label = item.optString(rules.player.sourceLabelField)
                val resolutionText = item.optString(rules.player.sourceResolutionField)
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
                headers.putAll(rules.player.streamHeaders)
                files.add(
                    VideoFile(
                        url = url,
                        resolution = resolution,
                        size = 0L,
                        sizeString = DISPLAY_NAME,
                        season = season,
                        episode = episode,
                        resourceId = "$KEY:$slug:$episode",
                        subtitlesAvailable = true,
                        hasArabicSubtitle = true,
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

        fun rank(resolution: Int): Int = when (resolution) {
            480 -> 0
            720 -> 1
            1080 -> 3
            else -> 2
        }
        return files.distinctBy { it.url }
            .sortedWith(compareBy<VideoFile> { rank(it.resolution) }
                .thenByDescending { it.resolution })
    }

    internal fun parseDetails(html: String, rules: Rules): Details {
        val doc = Jsoup.parse(html, rules.baseUrl + "/")
        val title = cleanTitle(
            doc.selectFirst(rules.details.titleSelector)?.text().orEmpty()
        )
        val altTitle = cleanTitle(
            doc.selectFirst(rules.details.altTitleSelector)?.text().orEmpty()
        )
        var links = doc.select(rules.details.episodeLinkSelector)
        if (links.isEmpty()) links = doc.select(rules.details.fallbackEpisodeLinkSelector)
        val episodes = links.mapNotNull { element ->
            rules.details.episodeHrefPattern.find(element.attr("href"))
                ?.groupValues?.getOrNull(1)?.toIntOrNull()
        }.toSet()
        return Details(title, altTitle, episodes)
    }
}
