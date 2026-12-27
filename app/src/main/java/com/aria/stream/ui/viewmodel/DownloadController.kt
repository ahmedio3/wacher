package com.aria.stream.ui.viewmodel

import android.app.Application
import android.util.Log
import android.widget.Toast
import com.aria.stream.data.local.DownloadEntity
import com.aria.stream.downloads.DownloadService
import com.aria.stream.data.repository.MovieRepository
import com.aria.stream.data.remote.moviebox.repository.MovieBoxRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The network hold on the queue after a queue check: held only while the
 * phone is actually offline. The flag used to be set by a download that
 * ended offline and cleared only by the online collector, so if the network
 * was already back when the flag was set, no new emission ever cleared it
 * and the queue (manual resume included) waited forever.
 */
internal fun pausedForNetworkAfterCheck(isOnline: Boolean): Boolean = !isOnline

/**
 * True when a completed row still has its file on disk: the DASH
 * index plus at least one chunk for a DASH download, a non-empty
 * file for anything else. A completed row whose file vanished must
 * not block re-downloading or pose as playable.
 */
internal fun completedDownloadFileExists(row: DownloadEntity): Boolean {
    val path = row.localFilePath
    if (path.isBlank()) return false
    val file = File(path)
    if (!file.exists() || file.length() <= 0L) return false
    return if (path.endsWith(".mpd")) {
        file.parentFile?.listFiles()?.any { it.name.startsWith("chunk-") } == true
    } else {
        true
    }
}

/**
 * Single-queue (one at a time, FIFO) download manager: queueing, pause/resume/delete,
 * link refresh and progress persistence.
 *
 * It is a process-wide singleton with its own scope, so a download outlives the
 * screen that started it; [DownloadService] keeps the process alive and shows
 * the progress while the app is in the background.
 */
class DownloadController private constructor(
    private val application: Application,
    private val repository: MovieRepository,
    private val movieBoxRepository: MovieBoxRepository
) {

    /** Lives as long as the process, not as long as a ViewModel. */
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    init {
        // A queue held for lack of a network picks itself up the moment the phone
        // has one again, without a tap.
        scope.launch {
            com.aria.stream.utils.NetworkMonitor.online.collect { online ->
                if (online && pausedForNetwork) {
                    pausedForNetwork = false
                    processQueue()
                }
            }
        }
        // The same for the Wi-Fi-only setting (1.4.3): leaving Wi-Fi holds
        // the running download where it is, coming back resumes the queue.
        scope.launch {
            com.aria.stream.utils.NetworkMonitor.onWifi.collect { onWifi ->
                if (!com.aria.stream.utils.PlaybackSettings.wifiOnlyDownloads(application)) {
                    return@collect
                }
                if (onWifi) {
                    if (pausedForWifi) {
                        pausedForWifi = false
                        processQueue()
                    }
                } else {
                    holdForWifi()
                }
            }
        }
    }

    /**
     * Holds the running download because Wi-Fi-only is on and the phone
     * left Wi-Fi. The row goes back to queued (not paused: the user did
     * not pause it) and says what it is waiting for.
     */
    private fun holdForWifi() {
        val running = currentDownloadId ?: run {
            pausedForWifi = true
            return
        }
        pausedForWifi = true
        com.aria.stream.utils.MultiThreadDownloader.pauseDownload(running)
        scope.launch {
            val entity = repository.getDownload(running)
            if (entity != null &&
                (entity.status == "downloading" || entity.status == "queued")
            ) {
                repository.addDownload(
                    entity.copy(status = "queued", downloadSpeed = "في انتظار Wi-Fi")
                )
            }
            // The queue slot is released only once the writer has
            // stopped; if Wi-Fi came back meanwhile, resume then.
            com.aria.stream.utils.MultiThreadDownloader.awaitStopped(running)
            if (currentDownloadId == running) {
                currentDownloadId = null
            }
            if (!pausedForWifi) {
                processQueue()
            }
        }
    }

    /**
     * Re-reads the Wi-Fi-only setting after Settings changes it: turning
     * it off releases a held queue at once, turning it on while a download
     * runs on mobile data holds that download.
     */
    fun applyWifiPolicy() {
        if (com.aria.stream.utils.PlaybackSettings.wifiOnlyDownloads(application) &&
            !com.aria.stream.utils.NetworkMonitor.isOnWifi
        ) {
            holdForWifi()
        } else {
            pausedForWifi = false
            processQueue()
        }
    }

    // DOWNLOAD OPERATIONS - Single queue (one at a time, FIFO)
    private var currentDownloadId: String? = null

    private val _activeState = MutableStateFlow<ActiveDownloadState?>(null)

    /** What the foreground service draws: the running item, or null when idle. */
    val activeState: StateFlow<ActiveDownloadState?> = _activeState.asStateFlow()

    /** True while the queue is held because the phone has no network. A row
     *  that stopped for that reason waits; it is not a failure. */
    private var pausedForNetwork = false

    /** True while the queue is held by the Wi-Fi-only setting (1.4.3). */
    private var pausedForWifi = false

    private var queuedCount = 0
    private var lastPublishedAt = 0L

    /** What the download that just ended did, so the service can say so once. */
    data class FinishedDownload(val title: String, val success: Boolean)

    private val _lastFinished = MutableStateFlow<FinishedDownload?>(null)
    val lastFinished: StateFlow<FinishedDownload?> = _lastFinished.asStateFlow()

    /**
     * Downloads that reached a final state in this process.
     *
     * Progress is persisted from coroutines queued on the main thread while the
     * transfer runs, and completion is written from another one. Room writes are
     * REPLACE-by-id and can land in any order, so a progress update queued a
     * moment before completion could overwrite the finished row with
     * "downloading": the file was complete but the row stayed active and could
     * not be opened until a pause and resume wrote it again.
     */
    private val finalizedDownloads =
        com.aria.stream.utils.BoundedSet<String>(128)

    /** Serialises the progress and completion writes for a row. */
    private val rowWriteMutex = Mutex()

    // Room writes for progress used to land on every pulse the downloader
    // emitted. Two seconds, or five percent of the file, is plenty for a row
    // nobody can read faster than that.
    private val lastProgressWrite =
        com.aria.stream.utils.BoundedCache<String, Pair<Long, Float>>(64)

    /**
     * When each download finished in this process. The row has no completedAt
     * column and adding one would need a Room migration, so this map carries
     * the time instead: it only has to cover a file still being flushed to
     * disk right after its row was written.
     */
    private val completedAtMillis = com.aria.stream.utils.BoundedCache<String, Long>(128)

    /**
     * One size/progress guard per download (1.4.4): whatever estimate a
     * source reports, the stored and shown total locks on the first
     * credible value and the progress never goes backwards.
     */
    private val progressTrackers =
        com.aria.stream.utils.BoundedCache<String, com.aria.stream.utils.DownloadProgressTracker>(64)

    fun requestDownload(
        mediaId: String,
        title: String,
        posterPath: String,
        stillPath: String = "",
        mediaType: String,
        season: Int = 0,
        episode: Int = 0,
        quality: String = "1080p",
        customUrl: String? = null,
        customHeaders: Map<String, String>? = null,
        source: String = "",
        /** Size the source declared for this file, 0 when it declared none. */
        expectedSizeBytes: Long = 0L
    ) {
        // One work, whatever the source: an episode id ("123-s1-e2") must
        // never become the parent, or downloads group as a separate
        // poster-less series next to the MovieBox one.
        val resolvedSource = source
        // A download with a season and episode is an episode, whatever
        // the caller called it: recording it as a movie hid its episode list.
        val effectiveMediaType = if (season > 0 && episode > 0 &&
            (mediaType == "tv" ||
                resolvedSource.startsWith("ext:") ||
                SubtitleHelper.parseTvMediaId(mediaId) != null)
        ) "tv" else mediaType
        val parentId = SubtitleHelper.parseTvMediaId(mediaId)?.parentId
            ?: parentMediaId(mediaId, effectiveMediaType)
        val downloadId = downloadIdFor(parentId, effectiveMediaType, season, episode, resolvedSource)
        scope.launch {
            val existing = repository.getDownload(downloadId)
            // Poster/still inherit from a sibling download of the same work
            // when the caller had none: merged rows must look like the
            // MovieBox ones, poster and episode still.
            val siblings = repository.downloads.first()
                .filter { parentMediaId(it.mediaId, if (it.season > 0 && it.episode > 0) "tv" else it.mediaType) == parentId }
            val effectivePoster = posterPath.ifBlank {
                siblings.firstOrNull { it.posterPath.isNotBlank() }?.posterPath ?: ""
            }
            val effectiveStill = stillPath.ifBlank {
                siblings.firstOrNull {
                    it.season == season && it.episode == episode && it.stillPath.isNotBlank()
                }?.stillPath ?: ""
            }
            // This scope runs on IO; a Toast needs the main thread (issue #71).
            if (existing != null && existing.status == "completed" &&
                completedDownloadFileExists(existing)
            ) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(application, "هذا المحتوى تم تنزيله مسبقاً", Toast.LENGTH_SHORT).show()
                }
                return@launch
            }
            if (existing != null && (existing.status == "queued" || existing.status == "downloading")) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(application, "هذا المحتوى موجود بالفعل في قائمة التنزيل", Toast.LENGTH_SHORT).show()
                }
                return@launch
            }

            val nameSuffix = if (effectiveMediaType == "tv") " - الموسم $season الحلقة $episode" else ""
            val fullTitle = "$title$nameSuffix"

            val storedUrl = if (!customHeaders.isNullOrEmpty()) {
                val headersJson = org.json.JSONObject(customHeaders as Map<*, *>).toString()
                "${customUrl ?: ""}|HEADERS|$headersJson"
            } else {
                customUrl ?: ""
            }

            val entity = DownloadEntity(
                id = downloadId,
                mediaId = parentId,
                title = fullTitle,
                posterPath = effectivePoster,
                stillPath = effectiveStill,
                mediaType = effectiveMediaType,
                season = season,
                episode = episode,
                progress = 0,
                status = "queued",
                quality = quality,
                downloadedBytes = 0L,
                // The declared size is the total from the first second;
                // it used to start at 0 and be replaced by a fresh
                // estimate every second (1.4.4).
                totalBytes = expectedSizeBytes.coerceAtLeast(0L),
                downloadSpeed = "في الانتظار",
                sourceUrl = storedUrl,
                source = resolvedSource
            )
            repository.addDownload(entity)
            // Keep the work's description beside its download, so the
            // downloads page can reopen the right detail page even
            // when this is the first time the work is seen here. The
            // merge keeps any provider/detail url already saved.
            com.aria.stream.data.local.WorkRefStore.putAsync(
                application,
                com.aria.stream.data.local.WorkRefEntity(
                    parentId = parentId,
                    kind = com.aria.stream.utils.WorkRouting.kindNameFor(parentId),
                    title = title,
                    posterUrl = effectivePoster,
                    mediaType = effectiveMediaType,
                    extensionLabel = com.aria.stream.extensions.ExtensionHost
                        .downloadLabelFor(resolvedSource).orEmpty(),
                    lastSeason = season,
                    lastEpisode = episode
                )
            )
            // Segments are fetched beside the download, never inside it: the queue
            // is not delayed, and a failure only means this episode has no skip
            // points offline. A stored episode is skipped inside SkipSegments.
            if (effectiveMediaType == "tv" || effectiveMediaType == "movie") {
                prefetchSkipSegments(parentId, effectiveMediaType == "tv", season, episode)
            }
            processQueue()
        }
    }

    /**
     * Fetches one episode's intro/recap/credits and stores them for offline use.
     * Fire and forget: it shares the controller scope, never the download path.
     */
    private fun prefetchSkipSegments(mediaId: String, isTv: Boolean, season: Int, episode: Int) {
        val tmdbId = mediaId.toIntOrNull() ?: return
        if (tmdbId <= 0) return
        scope.launch {
            try {
                com.aria.stream.data.remote.SkipSegments.load(
                    tmdbId = tmdbId,
                    isTv = isTv,
                    season = season,
                    episode = episode,
                    durationMs = 0L,
                    dao = com.aria.stream.data.local.MovieDatabase.getDatabase(application).movieDao
                )
            } catch (caught: Throwable) {
                if (caught is kotlinx.coroutines.CancellationException &&
                    caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
                // No skip data is a normal outcome, not an error to surface.
            }
        }
    }

    fun pauseDownload(downloadId: String, reason: String = "unknown") {
        scope.launch {
            com.aria.stream.utils.DownloadTrace.note(downloadId, "pause requested by $reason")
            com.aria.stream.utils.MultiThreadDownloader.pauseDownload(downloadId)
            val entity = repository.getDownload(downloadId)
            if (entity != null && entity.status != "completed") {
                val updated = entity.copy(status = "paused", downloadSpeed = "متوقف مؤقتاً")
                repository.addDownload(updated)
            }
            // Neither the downloader id nor the queue slot is
            // released before the writer has actually stopped, so
            // a quick resume cannot run two writers on one file.
            com.aria.stream.utils.MultiThreadDownloader.awaitStopped(downloadId)
            if (currentDownloadId == downloadId) {
                currentDownloadId = null
            }
            processQueue()
        }
    }

    fun resumeDownload(downloadId: String) {
        scope.launch {
            val entity = repository.getDownload(downloadId) ?: return@launch
            val updated = entity.copy(status = "queued", downloadSpeed = "في الانتظار")
            repository.addDownload(updated)
            processQueue()
        }
    }

    fun deleteDownload(downloadId: String) {
        scope.launch {
            com.aria.stream.utils.MultiThreadDownloader.pauseDownload(downloadId)
            com.aria.stream.utils.MultiThreadDownloader.awaitStopped(downloadId)
            if (currentDownloadId == downloadId) {
                currentDownloadId = null
            }
            val file = File(application.filesDir, "downloads/$downloadId.mp4")
            if (file.exists()) {
                file.delete()
            }
            val dashDir = File(application.filesDir, "downloads/$downloadId")
            if (dashDir.exists()) {
                dashDir.deleteRecursively()
            }
            val progressFile = File(application.filesDir, "downloads/$downloadId.mp4.progress")
            if (progressFile.exists()) {
                progressFile.delete()
            }
            val vttFile = File(application.filesDir, "downloads/$downloadId.vtt")
            if (vttFile.exists()) {
                vttFile.delete()
            }
            repository.removeDownload(downloadId)
            finalizedDownloads.remove(downloadId)
            processQueue()
        }
    }

    // Process the queue: start the oldest queued download if nothing is running
    private fun processQueue() {
        scope.launch {
            // Nothing can start without a network, and starting it only turns a
            // wait into a red row: hold the queue until it comes back. The
            // check also releases a stale hold: a download that ended during
            // a short outage set the flag after the network was already back,
            // and the online collector would never emit again to clear it, so
            // even a manual resume could not move the queue.
            pausedForNetwork = pausedForNetworkAfterCheck(
                com.aria.stream.utils.NetworkMonitor.isOnline
            )
            if (pausedForNetwork) {
                // Nothing is running; the foreground notification must
                // not stay frozen on the last active item.
                _activeState.value = null
                return@launch
            }
            // Wi-Fi-only (1.4.3): on mobile data the queue waits, and the
            // waiting rows say so instead of looking stuck. The onWifi
            // collector releases this the moment Wi-Fi returns.
            if (com.aria.stream.utils.PlaybackSettings.wifiOnlyDownloads(application) &&
                !com.aria.stream.utils.NetworkMonitor.isOnWifi
            ) {
                pausedForWifi = true
                repository.downloads.first()
                    .filter { it.status == "queued" && it.downloadSpeed != "في انتظار Wi-Fi" }
                    .forEach {
                        repository.addDownload(it.copy(downloadSpeed = "في انتظار Wi-Fi"))
                    }
                _activeState.value = null
                return@launch
            }
            pausedForWifi = false
            // If something is already downloading, return
            if (currentDownloadId != null) {
                val runningId = currentDownloadId!!
                val cur = repository.getDownload(runningId)
                if (cur != null && cur.status == "downloading") {
                    return@launch
                }
                // Its writer is still stopping after a pause/hold:
                // the pause/hold coroutine re-runs the queue once it
                // has stopped, so nothing starts over it meanwhile.
                if (com.aria.stream.utils.MultiThreadDownloader.isActive(runningId)) {
                    return@launch
                }
                // Current download might have finished/failed, clear it
                currentDownloadId = null
            }

            // Find the oldest queued item
            val all = repository.downloads.first()
            val next = all
                .filter { it.status == "queued" }
                .minByOrNull { it.addedAt }

            if (next != null) {
                val updated = next.copy(status = "downloading", downloadSpeed = "0 KB/s")
                repository.addDownload(updated)
                currentDownloadId = next.id
                finalizedDownloads.remove(next.id)
                queuedCount = (all.count { it.status == "queued" } - 1).coerceAtLeast(0)
                publishState(next.id, next.title, next.progress, "0 KB/s")
                com.aria.stream.utils.DownloadTrace.note(
                    next.id,
                    "queue start status=${next.status} quality=${next.quality} " +
                        "source=${com.aria.stream.utils.DownloadTrace.hostOf(next.sourceUrl)}"
                )
                DownloadService.start(application)
                var (rawUrl, headers) = unpackSourceUrl(next.sourceUrl)
                val isDash = rawUrl.contains(".mpd") || rawUrl.contains("/dash/")
                val isStale = (System.currentTimeMillis() - next.addedAt) > 15 * 60 * 1000L
                if (isDash && (headers == null || !headers.containsKey("Cookie") || isStale)) {
                    val refreshed = refreshDownloadHeaders(next.id, forceRefresh = isStale)
                    if (refreshed.url.isNotBlank()) {
                        rawUrl = refreshed.url
                        headers = refreshed.headers
                    }
                    if (rawUrl.isBlank() && refreshed.failure != null) {
                        // The row says what actually happened, the way the rest of
                        // the app does, instead of one generic red line.
                        repository.addDownload(
                            next.copy(status = "error", downloadSpeed = refreshed.failure)
                        )
                        currentDownloadId = null
                        processQueue()
                        return@launch
                    }
                }
                if (rawUrl.isBlank()) {
                    // No usable source: fail the item instead of leaving the
                    // notification stuck at 0% forever.
                    repository.addDownload(next.copy(status = "error", downloadSpeed = "خطأ في التنزيل"))
                    currentDownloadId = null
                    processQueue()
                    return@launch
                }
                val expectedTotal = repository.getDownload(next.id)?.totalBytes
                    ?.takeIf { it > 0L } ?: next.totalBytes
                triggerNetworkDownload(next.id, next.quality, rawUrl, headers, expectedTotal)
            } else {
                // Nothing left to run: let the foreground service stop itself.
                queuedCount = 0
                _activeState.value = null
            }
        }
    }

    /**
     * A refreshed link, or the reason there is none. The row used to say only
     * "خطأ في التنزيل" whatever happened, so a service outage and a bad
     * connection looked the same to him.
     */
    private data class Refreshed(
        val url: String,
        val headers: Map<String, String>?,
        val failure: String? = null
    )

    private suspend fun refreshDownloadHeaders(downloadId: String, forceRefresh: Boolean = true): Refreshed {
        return withContext(Dispatchers.IO) {
            try {
                val entity = repository.getDownload(downloadId)
                    ?: return@withContext Refreshed("", null, "التنزيل غير موجود")
                val rawSource = entity.sourceUrl.substringBefore("|HEADERS|")

                // An extension download's link belongs to the extension,
                // not MovieBox: asking MovieBox for it found no subject
                // and marked a healthy row as an error. Its stored link
                // and headers are used as they are.
                if (entity.source.startsWith("ext:")) {
                    val storedHeaders = unpackSourceUrl(entity.sourceUrl).second
                    return@withContext Refreshed(rawSource, storedHeaders)
                }

                // Extract MovieBox subjectId from sourceUrl (e.g. /dash/6391474290696802080_... or /stream/...)
                // or fallback to entity.mediaId if numeric and long enough
                val subjectIdFromUrl = Regex("""/(?:dash|stream)/(\d+)""").find(rawSource)?.groupValues?.get(1)
                val subjectId = subjectIdFromUrl
                    ?: if (entity.mediaId.length >= 10 && entity.mediaId.all { it.isDigit() }) entity.mediaId else null

                if (subjectId == null) {
                    return@withContext Refreshed("", null, "تعذّر تحديد العمل على MovieBox")
                }

                val res = kotlinx.coroutines.withTimeoutOrNull(25_000L) {
                    movieBoxRepository.getDownloadLinks(
                        subjectId = subjectId,
                        season = if (entity.mediaType == "tv") entity.season else null,
                        episode = if (entity.mediaType == "tv") entity.episode else null,
                        forceRefresh = forceRefresh
                    )
                } ?: return@withContext Refreshed("", null, "لم تردّ MovieBox في الوقت المحدد")

                val links = res.getOrNull() ?: return@withContext Refreshed(
                    "",
                    null,
                    com.aria.stream.utils.userMessageFor(
                        res.exceptionOrNull(),
                        "تعذر جلب رابط التنزيل"
                    )
                )
                val targetQualityInt = Regex("""(\d+)""").find(entity.quality)?.groupValues?.get(1)?.toIntOrNull() ?: 1080

                val matched = if (entity.mediaType == "tv") {
                    links.find { it.season == entity.season && it.episode == entity.episode && it.resolution == targetQualityInt }
                        ?: links.filter { it.season == entity.season && it.episode == entity.episode }.minByOrNull { Math.abs(it.resolution - targetQualityInt) }
                } else {
                    links.find { it.resolution == targetQualityInt }
                        ?: links.minByOrNull { Math.abs(it.resolution - targetQualityInt) }
                } ?: links.firstOrNull()
                    ?: return@withContext Refreshed("", null, "لم تُرجع MovieBox روابط لهذا العمل")

                val freshHeaders = matched.headers
                val freshUrl = if (matched.url.isNotEmpty()) matched.url else rawSource

                if (!freshHeaders.isNullOrEmpty() || (entity.totalBytes <= 0L && matched.size > 0L)) {
                    val newSourceUrl = if (!freshHeaders.isNullOrEmpty()) {
                        val headersJson = org.json.JSONObject(freshHeaders as Map<*, *>).toString()
                        "$freshUrl|HEADERS|$headersJson"
                    } else {
                        entity.sourceUrl
                    }
                    repository.addDownload(
                        entity.copy(
                            sourceUrl = newSourceUrl,
                            totalBytes = if (entity.totalBytes > 0L) entity.totalBytes else matched.size
                        )
                    )
                }

                Refreshed(freshUrl, freshHeaders)
            } catch (caught: Exception) {
                // Cancellation is not a failure: it keeps its own path (1.3.93).
                if (caught is kotlinx.coroutines.CancellationException &&
                    caught !is kotlinx.coroutines.TimeoutCancellationException
                ) {
                    throw caught
                }
                Refreshed(
                    "",
                    null,
                    com.aria.stream.utils.userMessageFor(caught, "تعذر تحديث رابط التنزيل")
                )
            }
        }
    }

    private fun unpackSourceUrl(sourceUrl: String): Pair<String, Map<String, String>?> {
        if (sourceUrl.contains("|HEADERS|")) {
            val parts = sourceUrl.split("|HEADERS|", limit = 2)
            val url = parts[0]
            val headersMap = mutableMapOf<String, String>()
            try {
                val json = org.json.JSONObject(parts[1])
                val keys = json.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = json.optString(k)
                    if (v.isNotEmpty()) headersMap[k] = v
                }
            } catch (caught: Exception) {
                if (caught is kotlinx.coroutines.CancellationException &&
                    caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
                }
            return Pair(url, if (headersMap.isNotEmpty()) headersMap else null)
        }
        return Pair(sourceUrl, null)
    }

    fun triggerNetworkDownload(
        downloadId: String,
        quality: String,
        customUrl: String? = null,
        customHeaders: Map<String, String>? = null,
        expectedTotalBytes: Long = 0L
    ) {
        val finalUrl = customUrl ?: return
        _lastFinished.value = null
        val isDash = finalUrl.contains(".mpd") || finalUrl.contains("/dash/")
        
        val file = if (isDash) {
            File(application.filesDir, "downloads/$downloadId/index.mpd")
        } else {
            File(application.filesDir, "downloads/$downloadId.mp4")
        }
        if (!file.parentFile!!.exists()) {
            file.parentFile!!.mkdirs()
        }

        com.aria.stream.utils.MultiThreadDownloader.startDownload(
            downloadId = downloadId,
            url = finalUrl,
            outputFile = file,
            scope = scope,
            headers = customHeaders,
            targetQuality = quality,
            expectedTotalBytes = expectedTotalBytes,
            onRefreshHeaders = {
                // The downloader wants the link only; the reason is for the row.
                val refreshed = refreshDownloadHeaders(downloadId)
                if (refreshed.url.isBlank()) null else Pair(refreshed.url, refreshed.headers)
            },
            onProgress = { rawProgress, rawDownloaded, rawTotal, speedStr ->
                // Locked total, monotonic progress (1.4.4), whatever the
                // source's latest estimate says.
                // Seeded empty on purpose: the downloader's first total
                // is the anchor (declared size checked against the
                // manifest), and the tracker locks onto it.
                val tracker = progressTrackers[downloadId]
                    ?: com.aria.stream.utils.DownloadProgressTracker()
                        .also { progressTrackers[downloadId] = it }
                val display = tracker.update(rawDownloaded, rawTotal, rawProgress)
                val progress = display.progress
                val downloaded = display.downloadedBytes
                val total = display.totalBytes
                val now = System.currentTimeMillis()
                val last = lastProgressWrite[downloadId]
                val due = last == null ||
                    now - last.first >= 2_000L ||
                    progress - last.second >= 5f
                if (!due) return@startDownload
                lastProgressWrite[downloadId] = now to progress.toFloat()
                scope.launch(Dispatchers.Main) {
                    rowWriteMutex.withLock {
                        // A write that started before completion must not land
                        // after it: that is what left a finished file marked as
                        // still downloading.
                        if (finalizedDownloads.contains(downloadId)) return@withLock
                        val current = repository.getDownload(downloadId) ?: return@withLock
                        if (current.status == "paused" ||
                            current.status == "completed" ||
                            current.status == "error"
                        ) {
                            return@withLock
                        }
                        repository.addDownload(current.copy(
                            progress = progress,
                            downloadedBytes = downloaded,
                            totalBytes = total,
                            status = "downloading",
                            downloadSpeed = speedStr
                        ))
                        publishProgress(downloadId, current.title, progress, speedStr)
                    }
                }
            },
            onComplete = { success ->
                // Terminal from this instant: any progress update still queued
                // gives up instead of overwriting the finished row.
                finalizedDownloads.add(downloadId)
                lastProgressWrite.remove(downloadId)
                scope.launch(Dispatchers.Main) {
                    if (currentDownloadId == downloadId) {
                        currentDownloadId = null
                    }
                    rowWriteMutex.withLock {
                    val current = repository.getDownload(downloadId)
                    // No network is not a failure, and it must not reach the
                    // notification either: the row waits and the queue stops.
                    val onDiskNow = current != null && (if (isDash) {
                        file.exists() && file.length() > 0L &&
                            (file.parentFile?.listFiles()
                                ?.any { it.name.startsWith("chunk-") } == true)
                    } else {
                        file.exists() && file.length() > 0L &&
                            (current.totalBytes <= 0L ||
                                file.length() >= current.totalBytes)
                    })
                    // A download that already succeeded on disk is
                    // completed, whatever the network did afterwards:
                    // a disconnect after completion must not turn it
                    // back into waiting-for-network.
                    val succeededOnDisk = success && onDiskNow
                    val offlineEnd = !succeededOnDisk &&
                        (!com.aria.stream.utils.NetworkMonitor.isOnline ||
                            com.aria.stream.utils.DownloadTrace.hasNoNetwork(downloadId))
                    // Leaving Wi-Fi with Wi-Fi-only on is the same kind of
                    // wait: the row stays queued for Wi-Fi, never an error.
                    val wifiHoldEnd = !succeededOnDisk && !success &&
                        com.aria.stream.utils.PlaybackSettings.wifiOnlyDownloads(application) &&
                        !com.aria.stream.utils.NetworkMonitor.isOnWifi
                    // A full device is its own clear reason, never a
                    // generic error or a network wait. Partial files stay
                    // so the download can resume after space is freed.
                    val noSpaceEnd = !succeededOnDisk && !success &&
                        com.aria.stream.utils.MultiThreadDownloader
                            .consumeInsufficientSpace(downloadId)
                    if (current != null && noSpaceEnd && current.status != "paused" &&
                        current.status != "completed"
                    ) {
                        _lastFinished.value = FinishedDownload(
                            title = current.title,
                            success = false
                        )
                        repository.addDownload(current.copy(
                            status = "error",
                            downloadSpeed = "مساحة غير كافية"
                        ))
                        return@withLock
                    }
                    if (current != null && wifiHoldEnd && current.status != "paused" &&
                        current.status != "completed"
                    ) {
                        pausedForWifi = true
                        repository.addDownload(current.copy(
                            status = "queued",
                            downloadSpeed = "في انتظار Wi-Fi"
                        ))
                        return@withLock
                    }
                    if (current != null && offlineEnd && current.status != "paused" &&
                        current.status != "completed"
                    ) {
                        com.aria.stream.utils.DownloadTrace.note(
                            downloadId,
                            "offline -> waiting for network"
                        )
                        pausedForNetwork = true
                        repository.addDownload(current.copy(
                            status = "queued",
                            downloadSpeed = "في انتظار الشبكة"
                        ))
                        return@withLock
                    }
                    if (current != null) {
                          // A finished row has to mean a finished file on disk. A
                          // connection that dropped mid-transfer used to be reported
                          // as success, which left a row marked complete that could
                          // never play until it was paused and resumed.
                          val onDisk = onDiskNow
                          _lastFinished.value = FinishedDownload(
                              title = current.title,
                              success = success && onDisk
                          )
                          if (success && onDisk) {
                              completedAtMillis[downloadId] = System.currentTimeMillis()
                              // The finished row carries the real size on
                              // disk, not the estimate it started with.
                              val actualBytes = if (isDash) {
                                  file.parentFile?.listFiles()
                                      ?.filter { it.isFile && it.name != "index.mpd" && !it.name.endsWith(".tmp") }
                                      ?.sumOf { it.length() } ?: current.totalBytes
                              } else {
                                  file.length()
                              }
                              progressTrackers.remove(downloadId)
                              repository.addDownload(current.copy(
                                  progress = 100,
                                  status = "completed",
                                  localFilePath = file.absolutePath,
                                  downloadedBytes = actualBytes,
                                  totalBytes = actualBytes,
                                  downloadSpeed = "مكتمل"
                              ))
                              com.aria.stream.utils.DownloadTrace.clear(downloadId)
                              Log.d("DownloadController", "DOWNLOADED: ${current.title}")
                         } else if (current.status != "paused") {
                             com.aria.stream.utils.DownloadTrace.note(
                                 downloadId,
                                 "marked error success=$success onDisk=$onDisk " +
                                     "total=${current.totalBytes} downloaded=${current.downloadedBytes}"
                             )
                             // The downloader reports its own exceptions; this covers
                             // every failure that ended without one.
                             if (!com.aria.stream.utils.DownloadTrace.hasException(downloadId)) {
                                 com.aria.stream.utils.CrashReporter.nonFatal(
                                     IllegalStateException(
                                         "download failed without an exception: " +
                                             "success=$success onDisk=$onDisk " +
                                             "total=${current.totalBytes} " +
                                             "downloaded=${current.downloadedBytes}"
                                     ),
                                     "download failure | ${com.aria.stream.utils.DownloadTrace.dump(downloadId)}"
                                 )
                             }
                             repository.addDownload(current.copy(
                                 status = "error",
                                 downloadSpeed = "خطأ في التنزيل"
                             ))
                         }
                    }
                    }
                    // Process next item in queue
                    processQueue()
                }
            }
        )
    }

    // Resume any pending downloads on startup
    /**
     * Parent work id: strips an episode suffix a caller may have passed.
     * The optional "-afy" is a legacy shim: downloads made before that
     * source was removed carry it, and they must keep grouping with the
     * same work.
     */
    private fun parentMediaId(mediaId: String, mediaType: String): String =
        if (mediaType == "tv") {
            mediaId.replace(Regex("-s\\d+-e\\d+(-afy|-ext)?$"), "")
        } else {
            SubtitleHelper.canonicalMediaId(mediaId)
        }

    /**
     * Extension rows get their own id so the same episode can exist from
     * more than one source. The "animeify" suffix is a legacy shim only:
     * no new download carries that source, but repair below must compute
     * the same id an old row already has instead of renaming it away
     * from its file.
     */
    private fun downloadIdFor(
        parentId: String, mediaType: String, season: Int, episode: Int, source: String
    ): String {
        val suffix = when {
            source == "animeify" -> "-afy"
            source.startsWith("ext:") -> "-ext"
            else -> ""
        }
        return if (mediaType == "tv") {
            "$parentId-s$season-e$episode$suffix"
        } else {
            parentId + suffix
        }
    }

    /**
     * Merges downloads saved before episode rows carried the parent id:
     * an old episode has the episode id as its mediaId and no poster, so
     * it sat in Downloads as a separate poster-less work. Rewriting
     * mediaId (and inheriting poster/still from a MovieBox sibling) folds
     * it into the same series; the file itself is untouched. A legacy
     * "animeify" / "-afy" row is never renamed: its id is what ties the
     * row to the file on disk.
     */
    private suspend fun repairLegacyDownloadRows() {
        val all = repository.downloads.first()
        if (all.isEmpty()) return
        fun effectiveType(row: com.aria.stream.data.local.DownloadEntity): String {
            // A legacy episode saved as a movie (its "-afy" id did not
            // parse as TV) is still an episode: the id, or season+episode
            // on an "animeify" row, says so.
            val parsed = SubtitleHelper.parseTvMediaId(row.id)
                ?: SubtitleHelper.parseTvMediaId(row.mediaId)
            return if (row.mediaType == "tv" || parsed != null ||
                (row.source == "animeify" && row.season > 0 && row.episode > 0)
            ) "tv" else row.mediaType
        }
        val byParent = all.groupBy { parentMediaId(it.mediaId, effectiveType(it)) }
        val takenIds = all.map { it.id }.toMutableSet()
        for (row in all) {
            val mediaType = effectiveType(row)
            val parsed = SubtitleHelper.parseTvMediaId(row.id)
                ?: SubtitleHelper.parseTvMediaId(row.mediaId)
            val season = if (row.season > 0) row.season else parsed?.season ?: 0
            val episode = if (row.episode > 0) row.episode else parsed?.episode ?: 0
            val parentId = parsed?.parentId ?: parentMediaId(row.mediaId, mediaType)
            val source = row.source
            val siblings = byParent[parentId].orEmpty()
            val poster = row.posterPath.ifBlank {
                siblings.firstOrNull { it.posterPath.isNotBlank() }?.posterPath ?: ""
            }
            val still = row.stillPath.ifBlank {
                siblings.firstOrNull {
                    it.season == season && it.episode == episode && it.stillPath.isNotBlank()
                }?.stillPath ?: ""
            }
            if (parentId == row.mediaId && source == row.source &&
                mediaType == row.mediaType && season == row.season &&
                episode == row.episode &&
                poster == row.posterPath && still == row.stillPath
            ) continue
            // Never steal a live download's row from under the queue.
            if (row.id == currentDownloadId) continue
            val wantedId = downloadIdFor(parentId, mediaType, season, episode, source)
            // Never rename a legacy "animeify" / "-afy" row: renaming it
            // would detach the row from the file already on disk.
            val isLegacyAfyRow = row.source == "animeify" || row.id.endsWith("-afy")
            val newId = if (isLegacyAfyRow) row.id
            else if (wantedId == row.id || wantedId !in takenIds) wantedId else row.id
            val repaired = row.copy(
                id = newId, mediaId = parentId, source = source,
                mediaType = mediaType, season = season, episode = episode,
                posterPath = poster, stillPath = still
            )
            if (newId != row.id) {
                repository.addDownload(repaired)
                repository.removeDownload(row.id)
                takenIds.remove(row.id); takenIds.add(newId)
            } else {
                repository.addDownload(repaired)
            }
        }
    }

    fun resumePendingDownloads() {
        scope.launch {
            repairLegacyDownloadRows()
            val all = repository.downloads.first()
            // Only reset items that are not actually running in this process: the
            // controller now outlives the UI, so a re-created screen must not
            // knock a live download back into the queue.
            all.filter { it.status == "downloading" && it.id != currentDownloadId }.forEach {
                repository.addDownload(it.copy(status = "queued", downloadSpeed = "في الانتظار"))
            }
            markCompletedFilesThatVanished(all)
            if (currentDownloadId == null) processQueue()
        }
    }

    /**
     * Re-checks the completed rows of [rows] against the disk and updates only
     * the ones whose file is gone. Called on startup and when the downloads
     * screen opens: a restored backup brings the rows back but not the videos.
     */
    private suspend fun markCompletedFilesThatVanished(rows: List<DownloadEntity>) {
        val candidates = rows.filter { it.status == "completed" }
        if (candidates.isEmpty()) return
        // The same lock the queue writes under, so a row being finished right
        // now cannot be read halfway through that write.
        rowWriteMutex.withLock {
            val now = System.currentTimeMillis()
            for (candidate in candidates) {
                val current = repository.getDownload(candidate.id) ?: continue
                // It may have changed since the snapshot was taken.
                if (current.status != "completed") continue
                // Finished a moment ago in this process: the file may still be
                // flushing, so give it a moment instead of calling it missing.
                val finishedAt = completedAtMillis[current.id]
                if (finishedAt != null && now - finishedAt < COMPLETION_GRACE_MS) continue
                if (completedFileStillThere(current)) continue
                Log.d("DownloadController", "MISSING FILE: ${current.title}")
                repository.addDownload(current.copy(status = "error", downloadSpeed = "الملف غير موجود"))
            }
        }
    }

    /** Same check, runnable on demand (the downloads screen calls it when it opens). */
    fun verifyCompletedFiles() {
        scope.launch {
            repairLegacyDownloadRows()
            markCompletedFilesThatVanished(repository.downloads.first())
        }
    }

    /**
     * True when a completed row still has its file on disk: the DASH index plus
     * at least one chunk for a DASH download, a non-empty file for anything else.
     */
    private fun completedFileStillThere(row: DownloadEntity): Boolean =
        completedDownloadFileExists(row)

    /**
     * The notification's stop action (and the service timeout): hold the
     * whole queue. Pausing only the running item let processQueue start
     * the next queued download, so "stop" spent the data/battery it was
     * pressed to save. Queued rows become paused first, in the same
     * coroutine, so nothing can start while the writer stops.
     */
    fun pauseActiveFromNotification() {
        scope.launch {
            repository.downloads.first()
                .filter { it.status == "queued" }
                .forEach {
                    repository.addDownload(
                        it.copy(status = "paused", downloadSpeed = "متوقف مؤقتاً")
                    )
                }
            val running = currentDownloadId
            if (running != null) {
                com.aria.stream.utils.DownloadTrace.note(running, "pause requested by notification")
                com.aria.stream.utils.MultiThreadDownloader.pauseDownload(running)
                val entity = repository.getDownload(running)
                if (entity != null && entity.status != "completed") {
                    repository.addDownload(
                        entity.copy(status = "paused", downloadSpeed = "متوقف مؤقتاً")
                    )
                }
                com.aria.stream.utils.MultiThreadDownloader.awaitStopped(running)
                if (currentDownloadId == running) currentDownloadId = null
            }
            queuedCount = 0
            _activeState.value = null
        }
    }

    private fun publishState(downloadId: String, title: String, progress: Int, speed: String) {
        lastPublishedAt = System.currentTimeMillis()
        _activeState.value = ActiveDownloadState(
            downloadId = downloadId,
            title = title,
            progress = progress.coerceIn(0, 100),
            speed = speed,
            queued = queuedCount
        )
    }

    /** Notification updates are throttled to roughly one a second. */
    private fun publishProgress(downloadId: String, title: String, progress: Int, speed: String) {
        val now = System.currentTimeMillis()
        if (progress != 100 && now - lastPublishedAt < 900L) return
        publishState(downloadId, title, progress, speed)
    }

    companion object {
        /** A completed row younger than this is not checked against the disk. */
        private const val COMPLETION_GRACE_MS = 10_000L

        @Volatile
        private var instance: DownloadController? = null

        /** One controller per process, shared by every screen. */
        fun shared(
            application: Application,
            repository: MovieRepository,
            movieBoxRepository: MovieBoxRepository
        ): DownloadController = instance ?: synchronized(this) {
            instance ?: DownloadController(application, repository, movieBoxRepository).also { instance = it }
        }

        fun current(): DownloadController? = instance
    }
}

/** State the download notification renders. */
data class ActiveDownloadState(
    val downloadId: String,
    val title: String,
    val progress: Int,
    val speed: String,
    val queued: Int
)
