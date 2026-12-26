package com.aria.stream.ui.viewmodel

import com.aria.stream.utils.CrashReporter
import com.aria.stream.utils.userMessageFor
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.aria.stream.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream
import kotlin.math.abs
import com.aria.stream.ui.viewmodel.SubtitleHelper.SubtitleError
import com.aria.stream.ui.viewmodel.SubtitleHelper.SubtitleItem
import com.aria.stream.ui.viewmodel.SubtitleHelper.VideoFingerprint
import com.aria.stream.ui.viewmodel.SubtitleHelper.TvMediaInfo

object SubtitleSources {
    /** A plain GET answer: status, body and the Retry-After header, if any. */
    internal class TextResponse(val code: Int, val body: String, val retryAfter: String?)

    /**
     * Every provider GET goes through here: same user agent, same timeouts,
     * same redirect and error handling, same disconnect. Providers keep only
     * their parsing.
     */
    internal fun httpGetText(
        url: String,
        accept: String = "application/json",
        headers: Map<String, String> = emptyMap(),
        timeoutMs: Int = 20000
    ): TextResponse? {
        // Same reason as fetchSubtitles: a dead link is not worth a 15 s wait.
        if (!com.aria.stream.utils.NetworkMonitor.isOnline) return null
        var conn: HttpURLConnection? = null
        return try {
            conn = URL(url).openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.connectTimeout = 15000
            conn.readTimeout = timeoutMs
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", SubtitleHelper.USER_AGENT)
            conn.setRequestProperty("Accept", accept)
            headers.forEach { (name, value) -> conn.setRequestProperty(name, value) }
            conn.connect()

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = try {
                stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            } catch (caught: Exception) {
                if (caught is kotlinx.coroutines.CancellationException &&
                    caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
                ""
            }
            TextResponse(code, body, conn.getHeaderField("Retry-After"))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException &&
                e !is kotlinx.coroutines.TimeoutCancellationException) throw e
            null
        } finally {
            try { conn?.disconnect() } catch (caught: Exception) {
                if (caught is kotlinx.coroutines.CancellationException &&
                    caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
                }
        }
    }

    /**
     * What a subtitle search came back with. "Nothing matched" and "the phone
     * had no network" are different answers, and the screen says them
     * differently: an empty list must never stand for a failed search.
     */
    sealed class SubtitleFetch {
        data class Found(val items: List<SubtitleItem>) : SubtitleFetch()
        /** No network at all: no provider was ever reached. */
        object NoNetwork : SubtitleFetch()
        /** The providers answered and nothing matched. */
        object Empty : SubtitleFetch()

        fun itemsOrEmpty(): List<SubtitleItem> = (this as? Found)?.items.orEmpty()
    }

    suspend fun fetchSubtitles(tmdbId: String, isTv: Boolean, season: Int = 0, episode: Int = 0, searchTitle: String? = null): SubtitleFetch = withContext(Dispatchers.IO) {
        // With no network there is nothing to ask: return at once instead of
        // paying a connect timeout for every subtitle provider in turn.
        if (!com.aria.stream.utils.NetworkMonitor.isOnline) {
            return@withContext SubtitleFetch.NoNetwork
        }
        val list = mutableListOf<SubtitleItem>()

        // First try: use tmdbId directly as subject_id (works for
        // MovieBox IDs). A non-numeric work id (ext_…, ext_mal…)
        // is not a subject id and is never sent as one; those
        // works search by title only, below.
        val resourceId = if (tmdbId.all { it.isDigit() }) {
            findResourceId(tmdbId, isTv, season, episode)
        } else {
            null
        }
        if (resourceId != null) {
            fetchSubtitlesByResource(tmdbId, resourceId, list)
        }

        // If no results and we have a title, try searching MovieBox to find the subject_id
        if (list.isEmpty() && !searchTitle.isNullOrBlank()) {
            try {
                val searchUrl = "https://moviebox-fastapi.vercel.app/search?query=${java.net.URLEncoder.encode(searchTitle, "UTF-8")}&limit=5"
                val searchConn = URL(searchUrl).openConnection() as HttpURLConnection
                searchConn.requestMethod = "GET"
                searchConn.connect()
                if (searchConn.responseCode == 200) {
                    val searchResponse = searchConn.inputStream.bufferedReader().readText()
                    val searchJson = JSONObject(searchResponse)
                    if (searchJson.optString("status") == "success") {
                        val results = searchJson.optJSONArray("results")
                        if (results != null) {
                            for (i in 0 until results.length()) {
                                val item = results.getJSONObject(i)
                                val subjectId = item.optString("subject_id", "")
                                if (subjectId.isNotEmpty()) {
                                    val rid = findResourceId(subjectId, isTv, season, episode)
                                    if (rid != null) {
                                        fetchSubtitlesByResource(subjectId, rid, list)
                                        if (list.isNotEmpty()) break
                                    }
                                }
                            }
                        }
                    }
                }
                searchConn.disconnect()
            } catch (caught: Exception) {
                if (caught is kotlinx.coroutines.CancellationException &&
                    caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
                }
        }

        // Sort by 'AR' first, then others
        val sorted = list.distinctBy { it.url }.sortedByDescending { it.langCode.lowercase() == "ar" }
        if (sorted.isEmpty()) SubtitleFetch.Empty else SubtitleFetch.Found(sorted)
    }

    private suspend fun findResourceId(subjectId: String, isTv: Boolean, season: Int, episode: Int): String? = withContext(Dispatchers.IO) {
        // No network: no point paying a connect timeout to learn it.
        if (!com.aria.stream.utils.NetworkMonitor.isOnline) return@withContext null
        try {
            val urlStr = "https://moviebox-fastapi.vercel.app/get_download_links?subject_id=$subjectId"
            val conn = URL(urlStr).openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.connect()
            var resourceId: String? = null
            if (conn.responseCode == 200) {
                val response = conn.inputStream.bufferedReader().readText()
                val json = JSONObject(response)
                if (json.optString("status") == "success") {
                    val links = json.optJSONArray("download_links")
                    if (links != null) {
                        for (i in 0 until links.length()) {
                            val linkObj = links.getJSONObject(i)
                            val rSeason = linkObj.optInt("season", 0)
                            val rEpisode = linkObj.optInt("episode", 0)

                            if (isTv) {
                                if (rSeason == season && rEpisode == episode) {
                                    resourceId = linkObj.optString("resource_id")
                                    break
                                }
                            } else {
                                resourceId = linkObj.optString("resource_id")
                                break
                            }
                        }
                    }
                }
            }
            conn.disconnect()
            resourceId
        } catch (caught: Exception) {
            if (caught is kotlinx.coroutines.CancellationException &&
                caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
            null }
    }

    private suspend fun fetchSubtitlesByResource(subjectId: String, resourceId: String, list: MutableList<SubtitleItem>) = withContext(Dispatchers.IO) {
        if (!com.aria.stream.utils.NetworkMonitor.isOnline) return@withContext
        try {
            val subUrlStr = "https://moviebox-fastapi.vercel.app/get_subtitles?subject_id=$subjectId&resource_id=$resourceId"
            val subConn = URL(subUrlStr).openConnection() as HttpURLConnection
            subConn.requestMethod = "GET"
            subConn.connect()
            if (subConn.responseCode == 200) {
                val subResponse = subConn.inputStream.bufferedReader().readText()
                val subJson = JSONObject(subResponse)
                if (subJson.optString("status") == "success") {
                    val hasArabic = subJson.optBoolean("has_arabic", false)
                    if (hasArabic) {
                        val arSub = subJson.optJSONObject("arabic_subtitle")
                        if (arSub != null) {
                            val url = arSub.optString("url", "")
                            val langName = arSub.optString("language_name", "العربية")
                            if (url.isNotEmpty()) {
                                list.add(SubtitleItem(langName, "Arabic", url, "ar"))
                            }
                        }
                    }
                    val allSubs = subJson.optJSONArray("all_subtitles")
                    if (allSubs != null) {
                        for (i in 0 until allSubs.length()) {
                            val s = allSubs.getJSONObject(i)
                            val url = s.optString("url", "")
                            val langName = s.optString("language_name", "")
                            val langCode = s.optString("language_code", "")
                            if (url.isNotEmpty()) {
                                list.add(SubtitleItem(langName, langName, url, langCode))
                            }
                        }
                    }
                }
            }
            subConn.disconnect()
        } catch (caught: Exception) {
            if (caught is kotlinx.coroutines.CancellationException &&
                caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
            }
    }

    // ===== Shared download plumbing =====

    // ===== NEW: Direct Subdl API =====
    /** One SubDL search: either a TMDB id with a type, or a plain name search. */
    private data class SubdlQuery(
        val tmdbId: String? = null,
        val filmName: String? = null,
        val type: String? = null,
        val season: Int = 0,
        val episode: Int = 0
    )

    suspend fun fetchSubdlSubtitles(
        tmdbId: String,
        isTv: Boolean,
        season: Int = 0,
        episode: Int = 0,
        videoFileName: String = "",
        videoFps: Double? = null,
        onError: ((SubtitleError) -> Unit)? = null,
        searchTitle: String = ""
    ): List<SubtitleItem> = withContext(Dispatchers.IO) {
        if (BuildConfig.SUBDL_API_KEY.isBlank()) {
            SubtitleDownloader.reportError(onError, SubtitleError.MissingKey)
            return@withContext emptyList()
        }

        val numericTmdbId = tmdbId.toLongOrNull() != null
        // A non-numeric work id searches by title only: the title
        // stands in for the file name a local video would give.
        val searchName = SubtitleMatching.cleanVideoSearchName(videoFileName)
            .ifBlank {
                SubtitleMatching.cleanVideoSearchName(
                    searchTitle.substringBefore(" - ").trim()
                )
            }
        if (!numericTmdbId && searchName.isBlank()) {
            SubtitleDownloader.reportError(onError, SubtitleError.NoResults)
            return@withContext emptyList()
        }

        // SubDL does not always file a title the way TMDB does: the anime
        // "Overflow" is a series here and a movie there, so the tv query with a
        // season and episode comes back empty while three Arabic files exist.
        // The first query stays exactly as it was; only an empty answer falls
        // back to the other type and then to a plain name search.
        val ownType = if (isTv) "tv" else "movie"
        val queries = mutableListOf<SubdlQuery>()
        if (numericTmdbId) {
            queries += SubdlQuery(tmdbId = tmdbId, type = ownType, season = season, episode = episode)
            if (isTv) {
                queries += SubdlQuery(tmdbId = tmdbId, type = "movie")
            }
        }
        if (searchName.isNotBlank()) {
            // The typed name search is what this app has always sent for a local
            // file; the untyped one is only a second chance.
            queries += SubdlQuery(filmName = searchName, type = ownType)
            queries += SubdlQuery(filmName = searchName)
        }

        var lastError: SubtitleError? = null
        for (query in queries) {
            val items = fetchSubdlPage(query) { lastError = it }
            if (items.isNotEmpty()) {
                return@withContext SubtitleMatching.rankSubtitleItems(
                    items.distinctBy { it.url },
                    videoFileName,
                    videoFps
                )
            }
        }
        lastError?.let { SubtitleDownloader.reportError(onError, it) }
        emptyList()
    }

    private suspend fun fetchSubdlPage(
        query: SubdlQuery,
        onError: (SubtitleError) -> Unit
    ): List<SubtitleItem> = withContext(Dispatchers.IO) {
        val list = mutableListOf<SubtitleItem>()
        var conn: HttpURLConnection? = null
        try {
            val url = StringBuilder("https://api.subdl.com/api/v1/subtitles")
                .append("?api_key=").append(BuildConfig.SUBDL_API_KEY)
            if (query.tmdbId != null) {
                url.append("&tmdb_id=").append(query.tmdbId)
            } else {
                url.append("&film_name=")
                    .append(java.net.URLEncoder.encode(query.filmName ?: "", "UTF-8"))
            }
            if (query.type != null) {
                url.append("&type=").append(query.type)
            }
            url.append("&languages=AR")
                .append("&unpack=1")
                .append("&subs_per_page=30")
                .append("&client=cinemios")
            val withEpisodes = query.type == "tv" && query.season > 0
            if (withEpisodes) {
                url.append("&season_number=").append(query.season)
                if (query.episode > 0) url.append("&episode_number=").append(query.episode)
            }

            val response = httpGetText(url.toString())
                ?: run {
                    onError(SubtitleError.Network("تعذّر الاتصال بمزوّد الترجمة"))
                    return@withContext emptyList()
                }

            if (response.code != 200) {
                onError(SubtitleDownloader.mapHttpError(response.code, response.retryAfter))
                return@withContext emptyList()
            }

            val json = JSONObject(response.body)
            if (!json.optBoolean("status")) {
                val statusCode = json.optInt("statusCode", 0)
                onError(
                    when (statusCode) {
                        401, 403 -> SubtitleError.Unauthorized
                        429 -> SubtitleError.RateLimited()
                        in 400..599 -> SubtitleError.Http(statusCode)
                        else -> SubtitleError.ServerRefused
                    }
                )
                return@withContext emptyList()
            }

            val subtitles = json.optJSONArray("subtitles")
            if (subtitles != null) {
                for (i in 0 until subtitles.length()) {
                    val sub = subtitles.getJSONObject(i)
                    val subUrl = sub.optString("url", "")
                    val lang = sub.optString("language", "")
                    val releaseName = sub.optString("release_name", "")
                    val subFormat = sub.optString("format", "")
                    val fps = sub.optDouble("fps", 0.0).takeIf { it > 0.0 }
                        ?: sub.optDouble("framerate", 0.0).takeIf { it > 0.0 }
                    val downloadCount = sub.optInt("download_count", 0)
                    val name = sub.optString("name", releaseName)
                    var matchedAny = false

                    // Check for unpacked files (individual files)
                    val unpackFiles = sub.optJSONArray("unpack_files")
                    if (unpackFiles != null && unpackFiles.length() > 0) {
                        for (j in 0 until unpackFiles.length()) {
                            val f = unpackFiles.getJSONObject(j)
                            val fileUrl = f.optString("url", "")
                            val fileName = f.optString("name", "")
                            val fileLang = f.optString("language", lang)
                            val fileFormat = f.optString("format", subFormat)
                            val fileFps = f.optDouble("fps", 0.0).takeIf { it > 0.0 }
                                ?: f.optDouble("framerate", 0.0).takeIf { it > 0.0 }
                                ?: fps
                            val ep = f.optInt("episode", 0)
                            // 0 / missing means "unknown", not "wrong episode".
                            if (fileUrl.isNotEmpty() && (!withEpisodes || ep <= 0 || ep == query.episode)) {
                                list.add(SubtitleItem(
                                    name = fileName.ifEmpty { name },
                                    lang = SubtitleDownloader.localizedLanguageName(fileLang),
                                    url = SubtitleDownloader.normalizeDownloadUrl(fileUrl),
                                    langCode = fileLang.lowercase(),
                                    source = "Subdl",
                                    downloadCount = downloadCount,
                                    releaseName = releaseName,
                                    fps = fileFps,
                                    format = fileFormat
                                ))
                                matchedAny = true
                            }
                        }
                    }

                    // Parent archive is a valid fallback when no per-file match exists.
                    if (!matchedAny && subUrl.isNotEmpty()) {
                        list.add(SubtitleItem(
                            name = name,
                            lang = SubtitleDownloader.localizedLanguageName(lang),
                            url = SubtitleDownloader.normalizeDownloadUrl(subUrl),
                            langCode = lang.lowercase(),
                            source = "Subdl",
                            downloadCount = downloadCount,
                            releaseName = releaseName,
                            fps = fps,
                            format = subFormat
                        ))
                    }
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException &&
                e !is kotlinx.coroutines.TimeoutCancellationException) throw e
            CrashReporter.nonFatal(e, "subtitle sources")
            onError(SubtitleError.Network(userMessageFor(e, "خطأ غير متوقع")))
        } finally {
            try { conn?.disconnect() } catch (caught: Exception) {
                if (caught is kotlinx.coroutines.CancellationException &&
                    caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
                }
        }
        list
    }

    // ===== NEW: OpenSubtitles API =====
    suspend fun fetchOpenSubtitles(
        tmdbId: String,
        isTv: Boolean,
        season: Int = 0,
        episode: Int = 0,
        videoFileName: String = "",
        videoFps: Double? = null,
        movieHash: String? = null,
        movieFileSize: Long? = null,
        onError: ((SubtitleError) -> Unit)? = null,
        searchTitle: String = ""
    ): List<SubtitleItem> = withContext(Dispatchers.IO) {
        if (BuildConfig.OPENSUBTITLES_API_KEY.isBlank()) {
            SubtitleDownloader.reportError(onError, SubtitleError.MissingKey)
            return@withContext emptyList()
        }

        fun buildUrl(useHash: Boolean): String {
            val url = StringBuilder(
                "https://api.opensubtitles.com/api/v1/subtitles?languages=ar&order_by=download_count"
            )
            if (useHash && !movieHash.isNullOrBlank()) {
                url.append("&moviehash=").append(movieHash)
                if (movieFileSize != null && movieFileSize > 0L) {
                    url.append("&moviebytesize=").append(movieFileSize)
                }
            } else if (tmdbId.toLongOrNull() == null) {
                // Non-numeric work id: title search only, never a
                // made-up tmdb_id.
                val query = searchTitle.substringBefore(" - ").trim()
                url.append("&query=")
                    .append(java.net.URLEncoder.encode(query, "UTF-8"))
                url.append(if (isTv) "&type=episode" else "&type=movie")
                if (isTv && season > 0) {
                    url.append("&season_number=").append(season)
                }
                if (isTv && episode > 0) {
                    url.append("&episode_number=").append(episode)
                }
            } else if (isTv) {
                url.append("&parent_tmdb_id=").append(tmdbId).append("&type=episode")
                if (season > 0) url.append("&season_number=").append(season)
                if (episode > 0) url.append("&episode_number=").append(episode)
            } else {
                url.append("&tmdb_id=").append(tmdbId).append("&type=movie")
            }
            return url.toString()
        }

        fun parseItems(json: JSONObject): List<SubtitleItem> {
            val parsed = mutableListOf<SubtitleItem>()
            val data = json.optJSONArray("data") ?: return parsed
            for (i in 0 until data.length()) {
                val item = data.getJSONObject(i)
                val attrs = item.optJSONObject("attributes") ?: continue
                val lang = attrs.optString("language", "")
                val subId = attrs.optString("subtitle_id", "")
                val downloadCount = attrs.optInt("download_count", 0)
                val release = attrs.optString("release", "")
                val subFormat = attrs.optString("format", "")
                val fps = attrs.optDouble("fps", 0.0).takeIf { it > 0.0 }
                val hashMatch = attrs.optBoolean("moviehash_match", false)
                val featureTitle = attrs.optJSONObject("feature_details")
                    ?.optString("title", "")
                    .orEmpty()
                val files = attrs.optJSONArray("files") ?: continue
                for (j in 0 until files.length()) {
                    val file = files.getJSONObject(j)
                    val fileId = file.optInt("file_id", 0)
                    val fileName = file.optString("file_name", "")
                    if (fileId > 0) {
                        parsed.add(
                            SubtitleItem(
                                name = fileName.ifEmpty { "OpenSubtitles #$subId" },
                                lang = SubtitleDownloader.localizedLanguageName(lang),
                                url = "",
                                langCode = when (lang.uppercase()) {
                                    "ARABIC" -> "ar"
                                    "ENGLISH" -> "en"
                                    else -> lang.lowercase().take(2)
                                },
                                source = "OpenSubtitles",
                                fileId = fileId.toString(),
                                downloadCount = downloadCount,
                                releaseName = release.ifEmpty { featureTitle },
                                fps = fps,
                                format = subFormat,
                                hashMatch = hashMatch
                            )
                        )
                    }
                }
            }
            return parsed
        }

        fun requestItems(url: String, reportFailure: Boolean): List<SubtitleItem>? {
            val response = httpGetText(
                url = url,
                headers = mapOf("Api-Key" to BuildConfig.OPENSUBTITLES_API_KEY)
            )
            if (response == null) {
                if (reportFailure) {
                    SubtitleDownloader.reportError(onError, SubtitleError.Network("خطأ غير متوقع"))
                }
                return null
            }
            if (response.code != 200) {
                if (reportFailure) {
                    SubtitleDownloader.reportError(onError, SubtitleDownloader.mapHttpError(response.code, response.retryAfter))
                }
                return null
            }
            return try {
                parseItems(JSONObject(response.body))
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException &&
                    e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                if (reportFailure) {
                    SubtitleDownloader.reportError(onError, SubtitleError.Network(userMessageFor(e, "خطأ غير متوقع")))
                }
                null
            }
        }

        val collected = mutableListOf<SubtitleItem>()
        // Exact hash search is the most accurate path, but only when the local
        // video is available. Failures fall back silently to the TMDB search.
        if (!movieHash.isNullOrBlank()) {
            collected += requestItems(buildUrl(useHash = true), reportFailure = false).orEmpty()
        }
        if (collected.isEmpty() &&
            (tmdbId.toLongOrNull() != null || searchTitle.isNotBlank())
        ) {
            collected += requestItems(buildUrl(useHash = false), reportFailure = true).orEmpty()
        }
        if (collected.isEmpty()) {
            SubtitleDownloader.reportError(onError, SubtitleError.NoResults)
        }
        SubtitleMatching.rankSubtitleItems(
            collected.distinctBy { it.fileId ?: it.url },
            videoFileName,
            videoFps
        )
    }

    // ===== NEW: Get actual download URL from OpenSubtitles =====
    // ===== TheSubtitleDB (TSDB) =====
    // Anonymous use is capped at 100 searches and 1000 downloads per hour, so a
    // result set is cached for a while and a failed request is reported once
    // instead of being retried in a loop.
    private data class TsdbEntry(val at: Long, val items: List<SubtitleItem>)
    private val tsdbCache = com.aria.stream.utils.BoundedCache<String, TsdbEntry>(32)
    private const val TSDB_TTL_MS = 15 * 60 * 1000L

    suspend fun fetchTsdbSubtitles(
        tmdbId: String,
        isTv: Boolean,
        season: Int = 0,
        episode: Int = 0,
        videoFileName: String = "",
        videoFps: Double? = null,
        onError: ((SubtitleError) -> Unit)? = null
    ): List<SubtitleItem> = withContext(Dispatchers.IO) {
        val numeric = tmdbId.toLongOrNull()
        if (numeric == null) {
            SubtitleDownloader.reportError(onError, SubtitleError.NoResults)
            return@withContext emptyList()
        }

        // TSDB files a title under one type only, so a miss on the type this app
        // has falls back once to the other one: a movie it knows as a series, or
        // the first episode of a series it knows as a movie.
        val candidates = mutableListOf<String>()
        if (isTv && season > 0 && episode > 0) {
            candidates += "https://api.thesubtitledb.org/v1/by-tmdb/tv/$numeric/season/$season/episode/$episode"
            candidates += "https://api.thesubtitledb.org/v1/by-tmdb/movie/$numeric"
        } else {
            candidates += "https://api.thesubtitledb.org/v1/by-tmdb/movie/$numeric"
            candidates += "https://api.thesubtitledb.org/v1/by-tmdb/tv/$numeric/season/1/episode/1"
        }

        var failure: SubtitleError? = null

        fun requestPage(url: String, stamp: Long): List<SubtitleItem>? {
            val response = httpGetText("$url?limit=100")
            if (response == null) {
                failure = SubtitleError.ServerRefused
                return null
            }
            return try {
                val code = response.code
                if (code == 404) {
                    // Not filed in TSDB under this type; the next candidate decides.
                    tsdbCache[url] = TsdbEntry(stamp, emptyList())
                    null
                } else if (code != 200) {
                    failure = SubtitleDownloader.mapHttpError(code, response.retryAfter)
                    null
                } else {
                    val json = JSONObject(response.body)
                    val items = json.optJSONObject("subtitles")?.optJSONArray("items")
                    val parsed = mutableListOf<SubtitleItem>()
                    if (items != null) {
                        for (i in 0 until items.length()) {
                            val sub = items.optJSONObject(i) ?: continue
                            // Only Arabic; TSDB returns every language in one list.
                            if (!sub.optString("language", "").equals("ar", ignoreCase = true)) continue
                            val downloadUrl = sub.optString("download_url", "")
                            if (downloadUrl.isBlank()) continue
                            val releaseName = sub.optString("release_name", "")
                            parsed += SubtitleItem(
                                name = releaseName.ifBlank { "TSDB " + sub.optString("id", "") },
                                lang = "العربية",
                                url = downloadUrl,
                                langCode = "ar",
                                source = "TSDB",
                                downloadCount = 0,
                                releaseName = releaseName,
                                fps = sub.optDouble("fps", 0.0).takeIf { it > 0.0 },
                                format = sub.optString("format", "")
                            )
                        }
                    }
                    tsdbCache[url] = TsdbEntry(stamp, parsed)
                    parsed
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException &&
                    e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                failure = SubtitleError.ServerRefused
                null
            }
        }

        for (url in candidates) {
            val now = System.currentTimeMillis()
            val cached = tsdbCache[url]
            if (cached != null && now - cached.at < TSDB_TTL_MS) {
                if (cached.items.isNotEmpty()) {
                    return@withContext SubtitleMatching.rankSubtitleItems(cached.items, videoFileName, videoFps)
                }
                continue
            }
            val parsed = requestPage(url, now)
            if (!parsed.isNullOrEmpty()) {
                return@withContext SubtitleMatching.rankSubtitleItems(parsed, videoFileName, videoFps)
            }
        }

        SubtitleDownloader.reportError(onError, failure ?: SubtitleError.NoResults)
        emptyList()
    }

    // ===== subf2m =====
    // The public page for a title is /subtitles/<slug>, and the Arabic list is
    // /subtitles/<slug>/arabic. The slug is built from the title and cached,
    // because it is not always the name TMDB shows.
    private data class Subf2mEntry(val at: Long, val items: List<SubtitleItem>)
    private val subf2mCache = com.aria.stream.utils.BoundedCache<String, Subf2mEntry>(32)
    private val subf2mSlugCache = com.aria.stream.utils.BoundedCache<String, String>(128)
    private const val SUBF2M_TTL_MS = 15 * 60 * 1000L

    private fun slugFromTitle(title: String): String {
        val sb = StringBuilder()
        for (ch in title.lowercase()) {
            if (ch in 'a'..'z' || ch in '0'..'9') {
                sb.append(ch)
            } else if (sb.isNotEmpty() && sb.last() != '-') {
                sb.append('-')
            }
        }
        return sb.toString().trim('-')
    }

    suspend fun fetchSubf2mSubtitles(
        title: String,
        isTv: Boolean,
        season: Int = 0,
        episode: Int = 0,
        videoFileName: String = "",
        videoFps: Double? = null,
        onError: ((SubtitleError) -> Unit)? = null
    ): List<SubtitleItem> = withContext(Dispatchers.IO) {
        val cleanTitle = title.substringBefore(" (").substringBefore(" - ").trim()
        val slug = subf2mSlugCache[cleanTitle] ?: slugFromTitle(cleanTitle)
        if (slug.isBlank()) {
            SubtitleDownloader.reportError(onError, SubtitleError.NoResults)
            return@withContext emptyList()
        }
        subf2mSlugCache[cleanTitle] = slug
        val url = "https://subf2m.co/subtitles/$slug/arabic"

        val now = System.currentTimeMillis()
        val cached = subf2mCache[url]
        if (cached != null && now - cached.at < SUBF2M_TTL_MS) {
            return@withContext SubtitleMatching.rankSubtitleItems(cached.items, videoFileName, videoFps)
        }

        try {
            val response = httpGetText(url, accept = "text/html", timeoutMs = 25000)
                ?: run {
                    SubtitleDownloader.reportError(onError, SubtitleError.ServerRefused)
                    return@withContext emptyList()
                }

            val code = response.code
            if (code == 404 || code == 410) {
                SubtitleDownloader.reportError(onError, SubtitleError.NoResults)
                return@withContext emptyList()
            }
            if (code != 200) {
                SubtitleDownloader.reportError(
                    onError,
                    SubtitleDownloader.mapHttpError(code, response.retryAfter)
                )
                return@withContext emptyList()
            }

            val html = response.body
            val hrefRegex = Regex("""href='(/subtitles/[^']+/arabic/(\d+))'""")
            val nameRegex = Regex("""<ul class='scrolllist'>\s*<li>(.*?)</li>""", RegexOption.DOT_MATCHES_ALL)
            val parsed = mutableListOf<SubtitleItem>()
            for (chunk in html.split("<li class='item")) {
                val href = hrefRegex.find(chunk) ?: continue
                val fileId = href.groupValues[2]
                val rawName = nameRegex.find(chunk)?.groupValues?.get(1)?.trim().orEmpty()
                val name = rawName
                    .replace("&amp;", "&")
                    .replace("&#039;", "'")
                    .replace("&quot;", "\"")
                    .replace("&lt;", "<")
                    .replace("&gt;", ">")
                parsed += SubtitleItem(
                    name = name.ifBlank { "subf2m " + fileId },
                    lang = "العربية",
                    url = "https://subf2m.co" + href.groupValues[1] + "/download",
                    langCode = "ar",
                    source = "subf2m",
                    fileId = fileId,
                    releaseName = name,
                    format = "zip"
                )
            }

            // One Arabic file usually covers a whole season, so an episode match
            // narrows the list but never hides it completely.
            val selected = if (isTv && season > 0 && episode > 0) {
                val s2 = season.toString().padStart(2, '0')
                val e2 = episode.toString().padStart(2, '0')
                val variants = listOf(
                    "S${s2}E${e2}", "S${season}E${episode}",
                    "${season}x${e2}", "${season}x${episode}",
                    "- $e2", "-$e2", "- $episode", "-$episode"
                )
                val matched = parsed.filter { item -> variants.any { item.name.contains(it, ignoreCase = true) } }
                if (matched.isNotEmpty()) matched else parsed
            } else {
                parsed
            }

            val distinct = selected.distinctBy { it.url }
            subf2mCache[url] = Subf2mEntry(now, distinct)
            if (distinct.isEmpty()) {
                SubtitleDownloader.reportError(onError, SubtitleError.NoResults)
                return@withContext emptyList()
            }
            SubtitleMatching.rankSubtitleItems(distinct.take(60), videoFileName, videoFps)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException &&
                e !is kotlinx.coroutines.TimeoutCancellationException) throw e
            SubtitleDownloader.reportError(onError, SubtitleError.ServerRefused)
            emptyList()
        }
    }

    // ===== Mirai Anime =====
    // One HTML page per title at miraianime.net/subtitle/<slug>/, linking the
    // Arabic files directly as zips under /wp-content/uploads/. Pages are large,
    // so only the upload links are pulled out of them.
    private data class MiraiEntry(val at: Long, val items: List<SubtitleItem>)
    private val miraiCache = com.aria.stream.utils.BoundedCache<String, MiraiEntry>(32)
    private val miraiSlugCache = com.aria.stream.utils.BoundedCache<String, String>(128)
    private const val MIRAI_TTL_MS = 15 * 60 * 1000L

    suspend fun fetchMiraiSubtitles(
        title: String,
        isTv: Boolean,
        season: Int = 0,
        episode: Int = 0,
        videoFileName: String = "",
        videoFps: Double? = null,
        onError: ((SubtitleError) -> Unit)? = null
    ): List<SubtitleItem> = withContext(Dispatchers.IO) {
        val cleanTitle = title.substringBefore(" (").substringBefore(" - ").trim()
        val slug = miraiSlugCache[cleanTitle] ?: slugFromTitle(cleanTitle)
        if (slug.isBlank()) {
            SubtitleDownloader.reportError(onError, SubtitleError.NoResults)
            return@withContext emptyList()
        }
        miraiSlugCache[cleanTitle] = slug
        val url = "https://miraianime.net/subtitle/$slug/"

        val now = System.currentTimeMillis()
        val cached = miraiCache[url]
        if (cached != null && now - cached.at < MIRAI_TTL_MS) {
            return@withContext SubtitleMatching.rankSubtitleItems(cached.items, videoFileName, videoFps)
        }

        try {
            val response = httpGetText(url, accept = "text/html", timeoutMs = 25000)
                ?: run {
                    SubtitleDownloader.reportError(onError, SubtitleError.ServerRefused)
                    return@withContext emptyList()
                }

            val code = response.code
            if (code == 404 || code == 410) {
                SubtitleDownloader.reportError(onError, SubtitleError.NoResults)
                return@withContext emptyList()
            }
            if (code != 200) {
                SubtitleDownloader.reportError(
                    onError,
                    SubtitleDownloader.mapHttpError(code, response.retryAfter)
                )
                return@withContext emptyList()
            }

            val html = response.body
            val zipRegex = Regex("""https://miraianime\.net/wp-content/uploads/[^"'\s]+\.zip""")
            val links = zipRegex.findAll(html).map { it.value }.distinct().toList()
            val parsed = mutableListOf<SubtitleItem>()
            for (link in links) {
                val fileName = link.substringAfterLast('/')
                val label = try {
                    java.net.URLDecoder.decode(fileName.removeSuffix(".zip"), "UTF-8")
                } catch (caught: Exception) {
                    if (caught is kotlinx.coroutines.CancellationException &&
                        caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
                    fileName.removeSuffix(".zip")
                }
                parsed += SubtitleItem(
                    name = label,
                    lang = "العربية",
                    url = link,
                    langCode = "ar",
                    source = "Mirai",
                    releaseName = label,
                    format = "zip"
                )
            }

            // Many titles ship one season pack (…-01-24.zip) instead of a file per
            // episode, so a range that covers the episode counts as a match.
            val selected = if (isTv && season > 0 && episode > 0) {
                val e2 = episode.toString().padStart(2, '0')
                val variants = listOf("-${e2}", "-$episode", "e${e2}", "e$episode", " ${e2} ", " ${episode} ")
                val rangeRegex = Regex("""(\d{1,3})-(\d{1,3})""")
                val matched = parsed.filter { item ->
                    variants.any { item.name.contains(it, ignoreCase = true) } ||
                        rangeRegex.find(item.name)?.let { m ->
                            val from = m.groupValues[1].toIntOrNull() ?: -1
                            val to = m.groupValues[2].toIntOrNull() ?: -1
                            from in 0..episode && to >= episode
                        } == true
                }
                if (matched.isNotEmpty()) matched else parsed
            } else {
                parsed
            }

            val distinct = selected.distinctBy { it.url }
            miraiCache[url] = MiraiEntry(now, distinct)
            if (distinct.isEmpty()) {
                SubtitleDownloader.reportError(onError, SubtitleError.NoResults)
                return@withContext emptyList()
            }
            SubtitleMatching.rankSubtitleItems(distinct.take(60), videoFileName, videoFps)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException &&
                e !is kotlinx.coroutines.TimeoutCancellationException) throw e
            SubtitleDownloader.reportError(onError, SubtitleError.ServerRefused)
            emptyList()
        }
    }

    suspend fun getOpenSubtitleDownloadUrl(fileId: String, onError: ((SubtitleError) -> Unit)? = null): String? = withContext(Dispatchers.IO) {
        if (!com.aria.stream.utils.NetworkMonitor.isOnline) return@withContext null
        var conn: HttpURLConnection? = null
        try {
            if (BuildConfig.OPENSUBTITLES_API_KEY.isBlank()) {
                SubtitleDownloader.reportError(onError, SubtitleError.MissingKey)
                return@withContext null
            }
            conn = URL("https://api.opensubtitles.com/api/v1/download").openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.setRequestProperty("Api-Key", BuildConfig.OPENSUBTITLES_API_KEY)
            conn.setRequestProperty("User-Agent", SubtitleHelper.USER_AGENT)
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Accept", "application/json")
            conn.connectTimeout = 15000
            conn.readTimeout = 20000
            val body = "{\"file_id\":$fileId}"
            conn.outputStream.write(body.toByteArray())
            conn.connect()

            val responseCode = conn.responseCode
            if (responseCode != 200) {
                SubtitleDownloader.reportError(onError, SubtitleDownloader.mapHttpError(responseCode, conn.getHeaderField("Retry-After")))
                return@withContext null
            }

            val json = JSONObject(conn.inputStream.bufferedReader().readText())
            val link = json.optString("link", "")
            if (link.isBlank() || link == "null") {
                SubtitleDownloader.reportError(onError, SubtitleError.Empty)
                null
            } else {
                link
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException &&
                e !is kotlinx.coroutines.TimeoutCancellationException) throw e
            CrashReporter.nonFatal(e, "subtitle sources")
            SubtitleDownloader.reportError(onError, SubtitleError.Network(userMessageFor(e, "خطأ غير متوقع")))
            null
        } finally {
            try { conn?.disconnect() } catch (caught: Exception) {
                if (caught is kotlinx.coroutines.CancellationException &&
                    caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
                }
        }
    }

    /**
     * The one place a new Arabic subtitle source plugs in.
     *
     * Today the chain is the existing providers (MovieBox, then SubDL /
     * OpenSubtitles / subf2m / Mirai, all reached from
     * [fetchAndSaveMovieBoxSubtitle]). A new subtitle provider only needs
     * to return a subtitle url for (tmdbId, season, episode); it goes in as one
     * more step below, before the null.
     */
    suspend fun fetchAndSaveArabicSubtitle(
        context: Context,
        tmdbId: String,
        isTv: Boolean,
        season: Int,
        episode: Int,
        title: String,
        mediaId: String,
        durationMs: Long = 0L,
        onDiagnostics: (String) -> Unit = {}
    ): File? {
        // A stream has no file name, so the release-name score has nothing to work
        // with and the ranking collapses to popularity: that is how a subtitle cut
        // for a different version gets picked. The player's own duration is the one
        // signal that is always there, so it decides first.
        val candidates = runCatching {
            fetchSubtitles(tmdbId, isTv, season, episode, title).itemsOrEmpty()
        }.getOrDefault(emptyList())
        val arabic = candidates.filter {
            it.langCode.equals("ar", true) ||
                it.lang.contains("عرب") ||
                it.lang.contains("Arabic", true)
        }
        val ranked = SubtitleMatching.rankSubtitleItems(arabic, "", null)
        val outcome = pickByDuration(ranked, durationMs)
        val chosen = outcome.item ?: ranked.firstOrNull()
        // Visible in the subtitle menu while this is being tuned: how far the
        // pipeline got, and whether the duration or the old order decided.
        onDiagnostics(
            "مرشحين ${candidates.size} • عربي ${arabic.size} • " +
                "${outcome.detail} • طُبِّق: ${if (outcome.item != null) "بالمدة" else "الترتيب القديم"}"
        )
        if (chosen != null) {
            val file = SubtitleDownloader.downloadAndExtractSubtitle(context, chosen.url, mediaId)
            if (file != null) return file
        }
        // Existing single-source path, and the place a new provider plugs in.
        fetchAndSaveMovieBoxSubtitle(context, tmdbId, isTv, season, episode, title, mediaId)
            ?.let { return it }
        return null
    }

    /**
     * The candidate whose last cue lands where the video ends, within a small
     * tolerance. Null means "no opinion" and the caller keeps today's order: a
     * candidate that cannot be read or carries no timings is never dropped.
     */
    private data class PickOutcome(val item: SubtitleItem?, val detail: String)

    private suspend fun pickByDuration(
        items: List<SubtitleItem>,
        durationMs: Long
    ): PickOutcome {
        if (durationMs <= 0L) return PickOutcome(null, "المدة غير معروفة")
        if (items.isEmpty()) return PickOutcome(null, "لا يوجد مرشحون")
        // 90s, not "closest wins": in the measurements the closest file was the bad
        // one in 2 of 5 episodes, with the good file 100-120s further away.
        val tolerance = 90_000L
        var bestItem: SubtitleItem? = null
        var bestDelta = Long.MAX_VALUE
        var textPass = 0
        var timingPass = 0
        for (item in items.take(6)) {
            val text = fetchSubtitleText(item.url) ?: continue
            if (!passesTextGates(text, durationMs)) continue
            textPass++
            val end = lastCueEndMs(text) ?: continue
            // A last cue far past the episode is a multi-episode pack, not a wrong
            // cut, and must never be applied automatically.
            if (end - durationMs > 180_000L) continue
            val delta = kotlin.math.abs(end - durationMs)
            if (delta <= tolerance) {
                timingPass++
                if (delta < bestDelta) {
                    bestDelta = delta
                    bestItem = item
                }
            }
        }
        return PickOutcome(bestItem, "نص $textPass • مدة $timingPass")
    }

    /**
     * The gates the good files cleared and the bad ones failed: mostly Arabic
     * text, at least six cues a minute, at least fifteen characters a cue.
     */
    private fun passesTextGates(text: String, durationMs: Long): Boolean {
        val arabic = text.count { it in '\u0600'..'\u06FF' }
        if (arabic == 0) return false
        val letters = text.count { it.isLetter() }
        if (letters == 0) return false
        if (arabic.toDouble() / letters < 0.85) return false
        val cues = text.split("-->").size - 1
        if (cues < 3) return false
        val minutes = durationMs / 60_000.0
        if (minutes > 0 && cues / minutes < 6.0) return false
        if (arabic / cues < 15) return false
        return true
    }

    /** Small subtitle files only; a zip (or anything unreadable) returns null. */
    private suspend fun fetchSubtitleText(url: String): String? = withContext(Dispatchers.IO) {
        if (!com.aria.stream.utils.NetworkMonitor.isOnline) return@withContext null
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 12_000
                readTimeout = 12_000
                setRequestProperty("Accept", "*/*")
            }
            if (conn.responseCode != 200) return@withContext null
            val bytes = conn.inputStream.use { it.readBytes() }
            if (bytes.size < 2 || (bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte())) {
                return@withContext null
            }
            String(bytes, Charsets.UTF_8)
        } catch (caught: Exception) {
            if (caught is kotlinx.coroutines.CancellationException &&
                caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
            null
        } finally {
            try { conn?.disconnect() } catch (caught: Exception) {
                if (caught is kotlinx.coroutines.CancellationException &&
                    caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
                }
        }
    }

    /** The last cue end in a WebVTT or SRT file, in milliseconds. */
    internal fun lastCueEndMs(text: String): Long? {
        val full = Regex("""(\d{1,2}):(\d{2}):(\d{2})[,.](\d{1,3})""")
        val short = Regex("""(\d{1,2}):(\d{2})[,.](\d{1,3})""")
        var best = -1L
        for (m in full.findAll(text)) {
            val h = m.groupValues[1].toLongOrNull() ?: continue
            val mi = m.groupValues[2].toLongOrNull() ?: continue
            val sec = m.groupValues[3].toLongOrNull() ?: continue
            val ms = m.groupValues[4].padEnd(3, '0').toLongOrNull() ?: continue
            val value = ((h * 60 + mi) * 60 + sec) * 1000 + ms
            if (value > best) best = value
        }
        if (best > 0) return best
        for (m in short.findAll(text)) {
            val mi = m.groupValues[1].toLongOrNull() ?: continue
            val sec = m.groupValues[2].toLongOrNull() ?: continue
            val ms = m.groupValues[3].padEnd(3, '0').toLongOrNull() ?: continue
            val value = (mi * 60 + sec) * 1000 + ms
            if (value > best) best = value
        }
        return if (best > 0) best else null
    }

    // Shared: fetch MovieBox Arabic subtitle → download → save to Room → return File
    suspend fun fetchAndSaveMovieBoxSubtitle(
        context: Context,
        tmdbId: String,
        isTv: Boolean,
        season: Int,
        episode: Int,
        title: String,
        mediaId: String
    ): File? = withContext(Dispatchers.IO) {
        try {
            val subs = fetchSubtitles(
                tmdbId, isTv, season, episode, title.substringBefore(" - ")
            ).itemsOrEmpty()
            val arSub = subs.firstOrNull { it.langCode.equals("ar", ignoreCase = true) }
                ?: subs.firstOrNull { it.lang.contains("AR", ignoreCase = true) }
                ?: subs.firstOrNull() ?: return@withContext null
            val file = SubtitleDownloader.downloadAndExtractSubtitle(context, arSub.url, mediaId) ?: return@withContext null

            SubtitleDownloader.registerDownloadedSubtitle(
                context = context,
                file = file,
                tmdbId = tmdbId,
                mediaId = mediaId,
                title = title,
                mediaType = if (isTv) "tv" else "movie",
                season = season,
                episode = episode,
                language = arSub.lang,
                languageCode = arSub.langCode,
                source = arSub.source,
                fileName = arSub.name,
                releaseName = arSub.releaseName,
                fps = arSub.fps,
                originalUrl = arSub.url,
                batchId = "auto_$mediaId"
            )

            file
        } catch (caught: Exception) {
            if (caught is kotlinx.coroutines.CancellationException &&
                caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
            null }
    }
}
