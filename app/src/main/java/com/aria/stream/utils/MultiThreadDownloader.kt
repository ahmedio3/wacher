package com.aria.stream.utils

import kotlinx.coroutines.*
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

object MultiThreadDownloader {

    private val activeDownloads = ConcurrentHashMap<String, Job>()

    /** Downloads that stopped because the device ran out of space, so the
     *  row can say so instead of a generic error. Consumed once. */
    private val insufficientSpaceIds: MutableSet<String> =
        ConcurrentHashMap.newKeySet()

    fun consumeInsufficientSpace(downloadId: String): Boolean =
        insufficientSpaceIds.remove(downloadId)

    private fun isNoSpace(e: Throwable): Boolean {
        var cause: Throwable? = e
        while (cause != null) {
            val message = cause.message ?: ""
            if (message.contains("No space left", ignoreCase = true) ||
                message.contains("ENOSPC", ignoreCase = true)
            ) return true
            cause = cause.cause
        }
        return false
    }

    /** True when [neededBytes] more bytes fit where [file] lives. An
     *  unknown need (0) never blocks; partial files already on disk are
     *  the caller's to subtract, so resume is judged on the remainder. */
    private fun hasSpaceFor(file: File, neededBytes: Long): Boolean {
        if (neededBytes <= 0L) return true
        val dir = if (file.isDirectory) file else file.parentFile
        if (dir != null && !dir.exists()) dir.mkdirs()
        val usable = dir?.usableSpace ?: return true
        return usable >= neededBytes
    }

    private fun failNoSpace(
        downloadId: String,
        neededBytes: Long,
        file: File
    ) {
        insufficientSpaceIds.add(downloadId)
        DownloadTrace.note(
            downloadId,
            "insufficient space needed=$neededBytes " +
                "usable=${file.parentFile?.usableSpace ?: -1L}"
        )
    }

    fun startDownload(
        downloadId: String,
        url: String,
        outputFile: File,
        scope: CoroutineScope,
        headers: Map<String, String>? = null,
        targetQuality: String = "1080p",
        onRefreshHeaders: (suspend () -> Pair<String, Map<String, String>?>?)? = null,
        /** Size the source declared before the download started, 0 if unknown. */
        expectedTotalBytes: Long = 0L,
        onProgress: (Int, Long, Long, String) -> Unit, // progress, downloadedBytes, totalBytes, speed string
        onComplete: (Boolean) -> Unit
    ) {
        synchronized(activeDownloads) {
            if (activeDownloads.containsKey(downloadId)) {
                DownloadTrace.note(
                    downloadId, "start ignored: a job for this id is still active"
                )
                return
            }
        }

        insufficientSpaceIds.remove(downloadId)
        val isDash = url.contains(".mpd") || url.contains("/dash/")
        DownloadTrace.note(
            downloadId,
            "start dash=$isDash host=${DownloadTrace.hostOf(url)} " +
                "headers=${headers?.keys?.joinToString(",") ?: "none"} " +
                "target=$targetQuality file=${outputFile.name}"
        )

        // Lazy, registered before it starts: a writer that finished
        // before registration would leave its id blocked forever.
        val job = scope.launch(Dispatchers.IO, CoroutineStart.LAZY) {
            try {
                if (isDash) {
                    downloadDashStream(
                        downloadId = downloadId,
                        url = url,
                        outputFile = outputFile,
                        headers = headers,
                        targetQuality = targetQuality,
                        onRefreshHeaders = onRefreshHeaders,
                        expectedTotalBytes = expectedTotalBytes,
                        onProgress = onProgress,
                        onComplete = onComplete
                    )
                } else {
                    downloadStandardFile(
                        downloadId = downloadId,
                        url = url,
                        outputFile = outputFile,
                        headers = headers,
                        expectedTotalBytes = expectedTotalBytes,
                        onProgress = onProgress,
                        onComplete = onComplete
                    )
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException &&
                    e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                if (isNoSpace(e)) failNoSpace(downloadId, 0L, outputFile)
                DownloadTrace.note(downloadId, "exception ${e.javaClass.simpleName}: ${e.message}")
                if (e is kotlinx.coroutines.CancellationException) {
                    // A cancelled job means a pause or a newer start, not a failed
                    // transfer. It is recorded in the trace and not reported as a
                    // crash, which is what made a pause look like an error before.
                } else {
                    CrashReporter.nonFatal(e, "download exception | ${DownloadTrace.dump(downloadId)}")
                }
                if (isActive) {
                    withContext(Dispatchers.Main) { onComplete(false) }
                }
            } finally {
                // Only this job releases its own id, and only once
                // the writer has actually stopped.
                coroutineContext[Job]?.let { activeDownloads.remove(downloadId, it) }
            }
        }
        val existing = activeDownloads.putIfAbsent(downloadId, job)
        if (existing != null && existing !== job) {
            DownloadTrace.note(
                downloadId, "start ignored: a job for this id is still active"
            )
            job.cancel()
        } else {
            job.start()
        }
    }

    private data class DashRep(
        val id: String,
        val mimeType: String,
        val height: Int,
        val bandwidth: Long,
        val isAudio: Boolean
    )

    /** Segment kinds, estimated separately: an init file and an audio
     *  segment say nothing about a video segment's size, and averaging
     *  them together is what made the displayed total jump (1.4.4). */
    private object DashKind {
        const val INIT = 0
        const val VIDEO = 1
        const val AUDIO = 2
    }

    private data class DashFileItem(
        val fileName: String,
        val fileUrl: String,
        val isBoundary: Boolean,
        val kind: Int = DashKind.VIDEO
    )

    /** The attributes of the SegmentTemplate that governs one representation, if the MPD has one. */
    private fun templateAttrsFor(mpd: String, repId: String): Map<String, String> {
        val adaptation = Regex(
            """<AdaptationSet\s+([^>]*?)>(.*?)</AdaptationSet>""",
            RegexOption.DOT_MATCHES_ALL
        )
        val templateTag = Regex("""<SegmentTemplate\s+([^>]*?)/?>""")
        for (match in adaptation.findAll(mpd)) {
            val attrs = match.groupValues[1]
            val body = match.groupValues[2]
            if (!body.contains("""id="$repId"""") && !attrs.contains("""id="$repId"""")) continue
            val repBlock = Regex(
                """<Representation\s+[^>]*id="${Regex.escape(repId)}"[^>]*>(.*?)</Representation>""",
                RegexOption.DOT_MATCHES_ALL
            ).find(body)?.groupValues?.get(1) ?: ""
            val tag = templateTag.find(repBlock)?.groupValues?.get(1)
                ?: templateTag.find(body)?.groupValues?.get(1)
                ?: templateTag.find(attrs)?.groupValues?.get(1)
            if (tag != null) return parseAttrs(tag)
        }
        val global = templateTag.find(mpd)?.groupValues?.get(1)
        return if (global != null) parseAttrs(global) else emptyMap()
    }

    private fun parseAttrs(tag: String): Map<String, String> =
        Regex("""([\w-]+)="([^"]*)"""")
            .findAll(tag)
            .associate { it.groupValues[1] to it.groupValues[2] }

    /**
     * Expands a SegmentTemplate into a concrete file name.
     *
     * The app used to assume MovieBox's own naming — `chunk-stream<id>-00001.m4s` —
     * for every manifest. A title whose MPD names its segments differently got
     * every chunk URL wrong, the server answered 404, and the 404s were read as
     * "the stream ended", so the download was declared finished with only the
     * init files on disk. The manifest's own `media` and `initialization` win now;
     * the old naming stays as the fallback for manifests without a template.
     */
    private fun expandTemplate(template: String, repId: String, number: Int): String? {
        if (template.contains("\$Time\$")) return null
        var out = template.replace("\$RepresentationID\$", repId)
        // A regular string, not a raw one: a raw string still interpolates `$`,
        // and `$Number` there names the class Number instead of the placeholder.
        out = Regex("\\\$Number(%0(\\d+)d)?\\\$").replace(out) { m ->
            val width = m.groupValues[2].toIntOrNull()
            if (width != null && width > 0) String.format("%0${width}d", number) else number.toString()
        }
        return if (out.contains("\$")) null else out
    }

    private suspend fun downloadDashStream(
        downloadId: String,
        url: String,
        outputFile: File,
        headers: Map<String, String>?,
        targetQuality: String,
        onRefreshHeaders: (suspend () -> Pair<String, Map<String, String>?>?)? = null,
        expectedTotalBytes: Long = 0L,
        onProgress: (Int, Long, Long, String) -> Unit,
        onComplete: (Boolean) -> Unit
    ) {
        val downloadDir = if (outputFile.isDirectory) outputFile else (outputFile.parentFile ?: outputFile)
        if (!downloadDir.exists()) {
            downloadDir.mkdirs()
        }
        // Judge resume on the remainder: segments already on disk are
        // not downloaded again, and they stay untouched on failure.
        if (expectedTotalBytes > 0L) {
            val onDisk = downloadDir.listFiles()
                ?.filter { it.isFile && !it.name.endsWith(".tmp") }
                ?.sumOf { it.length() } ?: 0L
            val needed = (expectedTotalBytes - onDisk).coerceAtLeast(0L)
            if (!hasSpaceFor(downloadDir, needed)) {
                failNoSpace(downloadId, needed, outputFile)
                withContext(Dispatchers.Main) { onComplete(false) }
                return
            }
        }

        var currentUrl = url
        var currentHeaders = headers

        // 1. Fetch index.mpd with auto-refresh if 401/403 and retries on network/DNS glitches
        var mpdText: String? = null
        var mpdCode = -1

        for (attempt in 1..3) {
            var conn: HttpURLConnection? = null
            try {
                conn = URL(currentUrl).openConnection() as HttpURLConnection
                conn.connectTimeout = 15000
                conn.readTimeout = 15000
                conn.setRequestProperty("User-Agent", "okhttp/4.10.0")
                currentHeaders?.forEach { (k, v) -> conn.setRequestProperty(k, v) }
                mpdCode = conn.responseCode

                if ((mpdCode == HttpURLConnection.HTTP_FORBIDDEN || mpdCode == HttpURLConnection.HTTP_UNAUTHORIZED) && onRefreshHeaders != null) {
                    conn.disconnect()
                    try {
                        val refreshed = onRefreshHeaders()
                        if (refreshed != null) {
                            currentUrl = refreshed.first
                            currentHeaders = refreshed.second
                            val retryConn = URL(currentUrl).openConnection() as HttpURLConnection
                            retryConn.connectTimeout = 15000
                            retryConn.readTimeout = 15000
                            retryConn.setRequestProperty("User-Agent", "okhttp/4.10.0")
                            currentHeaders?.forEach { (k, v) -> retryConn.setRequestProperty(k, v) }
                            mpdCode = retryConn.responseCode
                            conn = retryConn
                        }
                    } catch (caught: Exception) {
                        if (caught is kotlinx.coroutines.CancellationException &&
                            caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
                        }
                }

                if (mpdCode == HttpURLConnection.HTTP_OK) {
                    mpdText = conn.inputStream.bufferedReader().use { it.readText() }
                    conn.disconnect()
                    break
                } else {
                    conn.disconnect()
                }
            } catch (caught: Exception) {
                if (caught is kotlinx.coroutines.CancellationException &&
                    caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
                conn?.disconnect()
                if (attempt < 3) {
                    kotlinx.coroutines.delay(1000L * attempt)
                }
            }
        }

        val validMpdText = mpdText
        if (validMpdText == null) {
            DownloadTrace.note(downloadId, "mpd unavailable after 3 attempts, last code=$mpdCode")
            CrashReporter.nonFatal(
                IllegalStateException("mpd unavailable (last code $mpdCode, host ${DownloadTrace.hostOf(currentUrl)})"),
                "download failure | ${DownloadTrace.dump(downloadId)}"
            )
            withContext(Dispatchers.Main) { onComplete(false) }
            return
        }
        DownloadTrace.note(downloadId, "mpd ok bytes=${validMpdText.length}")

        // 2. Parse representations
        val reps = mutableListOf<DashRep>()
        val repRegex = Regex("""<Representation\s+([^>]+)>""", RegexOption.IGNORE_CASE)
        for (match in repRegex.findAll(validMpdText)) {
            val attrs = match.groupValues[1]
            val id = Regex("""id="([^"]+)"""").find(attrs)?.groupValues?.get(1) ?: continue
            val mime = Regex("""mimeType="([^"]+)"""").find(attrs)?.groupValues?.get(1) ?: ""
            val height = Regex("""height="(\d+)"""").find(attrs)?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val bw = Regex("""bandwidth="(\d+)"""").find(attrs)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
            val isAudio = mime.startsWith("audio") || id == "3" || height == 0
            reps.add(DashRep(id, mime, height, bw, isAudio))
        }

        if (reps.isEmpty()) {
            DownloadTrace.note(downloadId, "mpd has no Representation rows")
            CrashReporter.nonFatal(
                IllegalStateException("mpd has no representations (host ${DownloadTrace.hostOf(currentUrl)})"),
                "download failure | ${DownloadTrace.dump(downloadId)}"
            )
            withContext(Dispatchers.Main) { onComplete(false) }
            return
        }
        DownloadTrace.note(
            downloadId,
            "mpd reps=${reps.size} video=${reps.count { !it.isAudio }} audio=${reps.count { it.isAudio }}"
        )

        // 3. Select target video representation and audio representation
        val targetHeight = Regex("""(\d+)""").find(targetQuality)?.groupValues?.get(1)?.toIntOrNull() ?: 1080
        val videoReps = reps.filter { !it.isAudio }
        val audioReps = reps.filter { it.isAudio }

        val selectedVideo = videoReps.find { it.height == targetHeight }
            ?: videoReps.minByOrNull { Math.abs(it.height - targetHeight) }
            ?: videoReps.firstOrNull()

        val selectedAudio = audioReps.firstOrNull()

        if (selectedVideo == null) {
            withContext(Dispatchers.Main) { onComplete(false) }
            return
        }

        // 4. Calculate total presentation seconds
        var totalSeconds = 0.0
        val durMatch = Regex("""mediaPresentationDuration="([^"]+)"""").find(validMpdText)
        if (durMatch != null) {
            val durStr = durMatch.groupValues[1]
            val hours = Regex("""(\d+)H""").find(durStr)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
            val mins = Regex("""(\d+)M""").find(durStr)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
            val secs = Regex("""([\d.]+)S""").find(durStr)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
            totalSeconds = hours * 3600 + mins * 60 + secs
        }

        fun calculateChunksForRep(repId: String): Int {
            val adaptationPattern = Regex("""<AdaptationSet\s+([^>]*?)>(.*?)</AdaptationSet>""", RegexOption.DOT_MATCHES_ALL)
            for (match in adaptationPattern.findAll(validMpdText)) {
                val body = match.groupValues[2]
                if (body.contains("""id="$repId"""")) {
                    val timelineMatch = Regex("""<SegmentTimeline>(.*?)</SegmentTimeline>""", RegexOption.DOT_MATCHES_ALL).find(body)
                    if (timelineMatch != null) {
                        var count = 0
                        val sElements = Regex("""<S\s+([^>]+)/?>""").findAll(timelineMatch.groupValues[1])
                        for (s in sElements) {
                            val rAttr = Regex("""r="(\d+)"""").find(s.groupValues[1])?.groupValues?.get(1)?.toIntOrNull() ?: 0
                            count += (1 + rAttr)
                        }
                        if (count > 0) return count
                    }
                    val templateMatch = Regex("""<SegmentTemplate\s+([^>]+)>""").find(body)
                        ?: Regex("""<SegmentTemplate\s+([^>]+)>""").find(match.groupValues[1])
                    if (templateMatch != null) {
                        val tAttrs = templateMatch.groupValues[1]
                        val timescale = Regex("""timescale="(\d+)"""").find(tAttrs)?.groupValues?.get(1)?.toDoubleOrNull() ?: 1.0
                        val duration = Regex("""duration="(\d+)"""").find(tAttrs)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
                        if (timescale > 0 && duration > 0 && totalSeconds > 0) {
                            val chunkDuration = duration / timescale
                            if (chunkDuration > 0) {
                                return Math.ceil(totalSeconds / chunkDuration).toInt().coerceAtLeast(1)
                            }
                        }
                    }
                }
            }
            val globalTimeline = Regex("""<SegmentTimeline>(.*?)</SegmentTimeline>""", RegexOption.DOT_MATCHES_ALL).find(validMpdText)
            if (globalTimeline != null) {
                var count = 0
                val sElements = Regex("""<S\s+([^>]+)/?>""").findAll(globalTimeline.groupValues[1])
                for (s in sElements) {
                    val rAttr = Regex("""r="(\d+)"""").find(s.groupValues[1])?.groupValues?.get(1)?.toIntOrNull() ?: 0
                    count += (1 + rAttr)
                }
                if (count > 0) return count
            }
            val globalTemplate = Regex("""<SegmentTemplate\s+([^>]+)>""").find(validMpdText)
            if (globalTemplate != null) {
                val tAttrs = globalTemplate.groupValues[1]
                val timescale = Regex("""timescale="(\d+)"""").find(tAttrs)?.groupValues?.get(1)?.toDoubleOrNull() ?: 1.0
                val duration = Regex("""duration="(\d+)"""").find(tAttrs)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
                if (timescale > 0 && duration > 0 && totalSeconds > 0) {
                    val chunkDuration = duration / timescale
                    if (chunkDuration > 0) {
                        return Math.ceil(totalSeconds / chunkDuration).toInt().coerceAtLeast(1)
                    }
                }
            }
            return if (totalSeconds > 0) Math.ceil(totalSeconds / 5.0).toInt().coerceAtLeast(1) else 0
        }

        val videoChunks = calculateChunksForRep(selectedVideo.id)
        val audioChunks = selectedAudio?.let { calculateChunksForRep(it.id) } ?: 0

        if (videoChunks <= 0) {
            withContext(Dispatchers.Main) { onComplete(false) }
            return
        }

        // 5. Write filtered index.mpd locally so ExoPlayer only queries the downloaded representations
        var cleanMpd: String = validMpdText
        for (rep in reps) {
            if (rep.id != selectedVideo.id && (selectedAudio == null || rep.id != selectedAudio.id)) {
                val blockPattern = Regex("""<Representation\s+[^>]*id="${rep.id}"[^>]*>.*?</Representation>""", RegexOption.DOT_MATCHES_ALL)
                cleanMpd = if (blockPattern.containsMatchIn(cleanMpd)) {
                    blockPattern.replace(cleanMpd, "")
                } else {
                    val selfClosingPattern = Regex("""<Representation\s+[^>]*id="${rep.id}"[^>]*/>""", RegexOption.DOT_MATCHES_ALL)
                    selfClosingPattern.replace(cleanMpd, "")
                }
            }
        }
        val localMpdFile = File(downloadDir, "index.mpd")
        localMpdFile.writeText(cleanMpd)

        // 6. Build file list
        val baseUrl = if (currentUrl.contains("/")) currentUrl.substringBeforeLast("/") + "/" else currentUrl
        val initVideoName = "init-stream${selectedVideo.id}.m4s"
        val initAudioName = selectedAudio?.let { "init-stream${it.id}.m4s" }

        // The manifest's own naming, when it has one.
        val videoAttrs = templateAttrsFor(validMpdText, selectedVideo.id)
        val audioAttrs = selectedAudio?.let { templateAttrsFor(validMpdText, it.id) } ?: emptyMap()
        val videoMedia = videoAttrs["media"]
        val audioMedia = audioAttrs["media"]
        val videoStart = videoAttrs["startNumber"]?.toIntOrNull() ?: 1
        val audioStart = audioAttrs["startNumber"]?.toIntOrNull() ?: 1

        fun nameFor(template: String?, repId: String, number: Int, fallback: String): String =
            template?.let { expandTemplate(it, repId, number) }?.substringAfterLast("/") ?: fallback

        fun urlFor(template: String?, repId: String, number: Int, fallbackName: String): String {
            val expanded = template?.let { expandTemplate(it, repId, number) }
            return if (expanded != null && expanded.startsWith("http")) expanded else "$baseUrl$fallbackName"
        }

        val allFiles = mutableListOf<DashFileItem>()
        val initVideoResolved = videoAttrs["initialization"]?.let {
            expandTemplate(it, selectedVideo.id, 0)?.substringAfterLast("/")
        } ?: initVideoName
        allFiles.add(
            DashFileItem(
                initVideoResolved,
                if (videoAttrs["initialization"]?.startsWith("http") == true) {
                    videoAttrs["initialization"]!!
                } else "$baseUrl$initVideoResolved",
                isBoundary = false,
                kind = DashKind.INIT
            )
        )
        if (initAudioName != null && selectedAudio != null) {
            val initAudioResolved = audioAttrs["initialization"]?.let {
                expandTemplate(it, selectedAudio.id, 0)?.substringAfterLast("/")
            } ?: initAudioName
            allFiles.add(
                DashFileItem(
                    initAudioResolved,
                    if (audioAttrs["initialization"]?.startsWith("http") == true) {
                        audioAttrs["initialization"]!!
                    } else "$baseUrl$initAudioResolved",
                    isBoundary = false,
                    kind = DashKind.INIT
                )
            )
        }

        for (chunkIdx in 1..videoChunks) {
            val number = videoStart + chunkIdx - 1
            val fallback = "chunk-stream${selectedVideo.id}-${String.format("%05d", chunkIdx)}.m4s"
            val name = nameFor(videoMedia, selectedVideo.id, number, fallback)
            val isBoundary = (chunkIdx == videoChunks)
            allFiles.add(
                DashFileItem(name, urlFor(videoMedia, selectedVideo.id, number, name), isBoundary, DashKind.VIDEO)
            )
        }

        if (selectedAudio != null && audioChunks > 0) {
            for (chunkIdx in 1..audioChunks) {
                val number = audioStart + chunkIdx - 1
                val fallback = "chunk-stream${selectedAudio.id}-${String.format("%05d", chunkIdx)}.m4s"
                val name = nameFor(audioMedia, selectedAudio.id, number, fallback)
                val isBoundary = (chunkIdx == audioChunks)
                allFiles.add(
                    DashFileItem(name, urlFor(audioMedia, selectedAudio.id, number, name), isBoundary, DashKind.AUDIO)
                )
            }
        }

        DownloadTrace.note(
            downloadId,
            "chunks video=$videoChunks audio=$audioChunks items=${allFiles.size} " +
                "template=${if (videoMedia != null) "mpd" else "convention"} " +
                "start=$videoStart first=${allFiles.getOrNull(2)?.fileName ?: "-"}"
        )

        val totalItemsCount = allFiles.size
        // The MPD states each stream's bandwidth and how long the title
        // runs, so bandwidth x duration estimates the whole size up front,
        // audio included. It is an estimate, but a stable one: it is
        // locked once and shown for the whole download (1.4.4), instead of
        // being re-derived from every finished segment, which made the
        // displayed total jump up and down every second.
        val secondsPerChunk = if (videoChunks > 0 && totalSeconds > 0) totalSeconds / videoChunks else 5.0
        val estimatedVideoBytes = (selectedVideo.bandwidth * secondsPerChunk * videoChunks / 8.0).toLong()
        val estimatedAudioBytes = ((selectedAudio?.bandwidth ?: 0L) * secondsPerChunk * audioChunks / 8.0).toLong()
        val mpdEstimateBytes = estimatedVideoBytes + estimatedAudioBytes
        val mpdEstimateCredible = selectedVideo.bandwidth > 0L && totalSeconds > 0

        val completedCount = AtomicInteger(0)
        val totalDownloadedBytes = AtomicLong(0L)

        // Per-kind segment accounting, for the one estimate that is made
        // when neither the source nor the MPD declared a size. Video,
        // audio and init segments average separately; mixing them (a few
        // KB of init and small audio segments against large video ones,
        // in whatever order eight workers finish) is exactly what made
        // the old average, and so the total, swing.
        val kindTotalCount = IntArray(3)
        val kindDoneCount = IntArray(3)
        val kindDoneBytes = LongArray(3)
        allFiles.forEach { kindTotalCount[it.kind]++ }

        val pendingFiles = mutableListOf<DashFileItem>()
        for (item in allFiles) {
            val dest = File(downloadDir, item.fileName)
            if (dest.exists() && dest.length() > 0) {
                completedCount.incrementAndGet()
                totalDownloadedBytes.addAndGet(dest.length())
                // Segments already on disk count in their kind's average
                // too; leaving them out divided this run's bytes by the
                // whole finished count and collapsed the estimate.
                synchronized(kindDoneCount) {
                    kindDoneCount[item.kind]++
                    kindDoneBytes[item.kind] += dest.length()
                }
            } else {
                pendingFiles.add(item)
            }
        }

        /**
         * The total size shown for this download, decided once and kept:
         * the size the source declared, else the MPD estimate, else one
         * per-kind projection after enough segments have landed to mean
         * something. Until then it is 0 — unknown — and the row says the
         * size is being calculated instead of showing a guess. The only
         * later change is a single correction if the bytes on disk pass
         * the locked total and prove it wrong.
         */
        // The declared size wins when it agrees with the manifest; when
        // the two disagree by more than a third, the manifest's own
        // bandwidth and duration are the steadier witness (a declared
        // size can cover the video stream alone).
        val lockedTotalBytes = AtomicLong(
            when {
                mpdEstimateCredible && expectedTotalBytes > 0L &&
                    kotlin.math.abs(mpdEstimateBytes - expectedTotalBytes) > expectedTotalBytes * 35 / 100 ->
                    mpdEstimateBytes
                expectedTotalBytes > 0L -> expectedTotalBytes
                mpdEstimateCredible -> mpdEstimateBytes
                else -> 0L
            }
        )
        val totalCorrected = java.util.concurrent.atomic.AtomicBoolean(false)
        val maxProgressShown = AtomicInteger(0)

        fun projectedTotalBytes(): Long {
            var total = 0L
            synchronized(kindDoneCount) {
                for (kind in 0..2) {
                    if (kindTotalCount[kind] <= 0) continue
                    total += when {
                        kindDoneCount[kind] > 0 ->
                            kindDoneBytes[kind] / kindDoneCount[kind] * kindTotalCount[kind]
                        kind == DashKind.VIDEO && estimatedVideoBytes > 0L -> estimatedVideoBytes
                        kind == DashKind.AUDIO && estimatedAudioBytes > 0L -> estimatedAudioBytes
                        kind == DashKind.INIT -> 0L
                        else -> return 0L
                    }
                }
            }
            return total
        }

        fun displayTotalBytes(downloaded: Long): Long {
            var locked = lockedTotalBytes.get()
            if (locked <= 0L) {
                // No declared size: wait for a sample that can carry an
                // estimate — at least ten segments and a twentieth of
                // the stream, with video (and audio, when there is any)
                // actually represented — then lock it once.
                val done = completedCount.get()
                val sampled = synchronized(kindDoneCount) {
                    kindDoneCount[DashKind.VIDEO] > 0 &&
                        (kindTotalCount[DashKind.AUDIO] <= 0 || kindDoneCount[DashKind.AUDIO] > 0)
                }
                if (done >= 10 && done * 20 >= totalItemsCount && sampled) {
                    val projected = projectedTotalBytes()
                    if (projected > downloaded) {
                        lockedTotalBytes.compareAndSet(0L, projected)
                        locked = lockedTotalBytes.get()
                    }
                }
                return locked
            }
            if (downloaded > locked) {
                // Proven wrong by the disk itself: one quiet correction.
                if (totalCorrected.compareAndSet(false, true)) {
                    val projected = projectedTotalBytes()
                    if (projected > downloaded) {
                        lockedTotalBytes.set(projected)
                        return projected
                    }
                }
                return downloaded
            }
            return locked
        }

        /** Monotonic progress: by bytes when the total is known, by
         *  finished segments while it is still being calculated. */
        fun progressFor(downloaded: Long, displayTotal: Long): Int {
            val raw = if (displayTotal > 0L) {
                ((downloaded.toDouble() / displayTotal.toDouble()) * 100).toInt()
            } else if (totalItemsCount > 0) {
                completedCount.get() * 100 / totalItemsCount
            } else {
                0
            }
            val capped = raw.coerceIn(0, 99)
            return maxProgressShown.updateAndGet { maxOf(it, capped) }
        }

        // Publish the locked total straight away, so the row shows the
        // declared size from the first second and never another one.
        val startBytes = totalDownloadedBytes.get()
        val startTotal = displayTotalBytes(startBytes)
        onProgress(
            progressFor(startBytes, startTotal),
            startBytes,
            startTotal,
            if (completedCount.get() > 0) "استئناف التنزيل" else "جارٍ التنزيل"
        )

        // Every segment is already on disk (a previous attempt finished the work
        // but never reported it). Finalize here instead of fetching the whole
        // stream again, which is what made a finished episode re-download.
        if (pendingFiles.isEmpty()) {
            val finalBytes = totalDownloadedBytes.get()
            onProgress(100, finalBytes, finalBytes, "مكتمل")
            withContext(Dispatchers.Main) { onComplete(true) }
            return
        }

        val queue = ConcurrentLinkedQueue(pendingFiles)
        val lastDownloadTimes = mutableListOf<Long>()
        val lastDownloadBytes = mutableListOf<Long>()

        val numWorkers = 8
        coroutineScope {
            val workers = (0 until numWorkers).map {
                async(Dispatchers.IO) {
                    val buffer = ByteArray(64 * 1024)
                    while (isActive) {
                        val item = queue.poll() ?: break
                        val fileName = item.fileName
                        val fileUrl = item.fileUrl
                        val isBoundary = item.isBoundary
                        val targetFile = File(downloadDir, fileName)
                        val tmpFile = File(downloadDir, "$fileName.tmp")

                        var success = false
                        var retry = 0
                        while (retry < 5 && !success && isActive) {
                            var conn: HttpURLConnection? = null
                            // Bytes this attempt added to the running total,
                            // taken back out if the attempt fails: a retried
                            // segment used to count its bytes twice, which
                            // pushed the downloaded size past the real one.
                            var attemptBytes = 0L
                            try {
                                conn = URL(fileUrl).openConnection() as HttpURLConnection
                                conn.connectTimeout = 15000
                                conn.readTimeout = 15000
                                conn.setRequestProperty("User-Agent", "okhttp/4.10.0")
                                conn.setRequestProperty("Connection", "keep-alive")
                                currentHeaders?.forEach { (k, v) -> conn.setRequestProperty(k, v) }
                                conn.connect()

                                val code = conn.responseCode
                                if (code == HttpURLConnection.HTTP_OK) {
                                    conn.inputStream.use { input ->
                                        tmpFile.outputStream().use { output ->
                                            var read: Int
                                            while (input.read(buffer).also { read = it } != -1) {
                                                if (!isActive) {
                                                    return@async false
                                                }
                                                output.write(buffer, 0, read)
                                                attemptBytes += read.toLong()
                                                val curDownloaded = totalDownloadedBytes.addAndGet(read.toLong())

                                                synchronized(MultiThreadDownloader) {
                                                    val now = System.currentTimeMillis()
                                                    if (lastDownloadTimes.isEmpty() || now - lastDownloadTimes.last() >= 1000) {
                                                        lastDownloadTimes.add(now)
                                                        lastDownloadBytes.add(curDownloaded)
                                                        if (lastDownloadTimes.size > 5) {
                                                            lastDownloadTimes.removeAt(0)
                                                            lastDownloadBytes.removeAt(0)
                                                        }
                                                        val timeDiff = now - lastDownloadTimes.first()
                                                        var speedStr = "جارٍ التنزيل"
                                                        if (timeDiff > 0) {
                                                            val byteDiff = curDownloaded - lastDownloadBytes.first()
                                                            val bytesPerSec = (byteDiff * 1000) / timeDiff
                                                            speedStr = if (bytesPerSec > 1024 * 1024) {
                                                                String.format("%.1f MB/s", bytesPerSec / (1024f * 1024f))
                                                            } else {
                                                                String.format("%.1f KB/s", bytesPerSec / 1024f)
                                                            }
                                                        }
                                                        // The total is the locked one (1.4.4):
                                                        // it does not move while the
                                                        // downloaded bytes grow toward it.
                                                        val displayTotal = displayTotalBytes(curDownloaded)
                                                        onProgress(
                                                            progressFor(curDownloaded, displayTotal),
                                                            curDownloaded,
                                                            displayTotal,
                                                            speedStr
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    // A connection that ends early still returns -1 from
                                    // read(); compare against the length the server
                                    // announced so a half segment is never accepted.
                                    val expectedLength = conn.contentLengthLong
                                    val gotLength = tmpFile.length()
                                    if (expectedLength > 0L && gotLength != expectedLength) {
                                        throw Exception("Short segment: $gotLength of $expectedLength")
                                    }
                                    if (gotLength > 0L) {
                                        if (targetFile.exists()) targetFile.delete()
                                        tmpFile.renameTo(targetFile)
                                        synchronized(kindDoneCount) {
                                            kindDoneCount[item.kind]++
                                            kindDoneBytes[item.kind] += gotLength
                                        }
                                        completedCount.incrementAndGet()
                                        success = true
                                    } else {
                                        // A 200 with no body is not a segment. Counting
                                        // it as success let a whole download finish with
                                        // nothing on disk.
                                        DownloadTrace.note(
                                            downloadId,
                                            "empty body: ${fileName} code=$code"
                                        )
                                        throw Exception("Empty segment body: $fileName (code $code)")
                                    }
                                } else if (code == HttpURLConnection.HTTP_NOT_FOUND || code == HttpURLConnection.HTTP_GONE) {
                                    // The MPD can over-count segments (a template duration
                                    // that rounds up, or a last partial one), so a missing
                                    // FINAL segment of a stream can mean it ended here.
                                    // A missing segment anywhere else is a hole in the
                                    // middle, never a natural end: it retries and then
                                    // fails the download. A missing first segment means
                                    // the URLs are wrong for this manifest, and treating
                                    // that as the end is what declared a 4KB download
                                    // finished. The boundary is only proven once every
                                    // other worker succeeds, which the allSuccess check
                                    // below enforces.
                                    if (completedCount.get() <= 0 || !isBoundary) {
                                        DownloadTrace.note(
                                            downloadId,
                                            "segment 404 boundary=$isBoundary: " +
                                                "${fileName} code=$code"
                                        )
                                        throw Exception(
                                            "Segment not found (code $code): $fileName"
                                        )
                                    }
                                    tmpFile.delete()
                                    synchronized(kindDoneCount) {
                                        if (kindTotalCount[item.kind] > kindDoneCount[item.kind]) {
                                            kindTotalCount[item.kind]--
                                        }
                                    }
                                    completedCount.incrementAndGet()
                                    success = true
                                    break
                                } else {
                                    retry++
                                    delay(1000L * retry)
                                }
                            } catch (e: Exception) {
                                if (e is kotlinx.coroutines.CancellationException &&
                                    e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                                if (attemptBytes > 0L) {
                                    totalDownloadedBytes.addAndGet(-attemptBytes)
                                }
                                tmpFile.delete()
                                if (isNoSpace(e)) {
                                    // Retrying cannot free space; finished
                                    // segments stay for resume.
                                    failNoSpace(downloadId, 0L, outputFile)
                                    break
                                }
                                retry++
                                delay(1000L * retry)
                            } finally {
                                conn?.disconnect()
                            }
                        }
                        if (!success) {
                            DownloadTrace.note(
                                downloadId,
                                "segment failed after 5 tries: ${fileName} host=${DownloadTrace.hostOf(fileUrl)}"
                            )
                            return@async false
                        }
                    }
                    true
                }
            }

            val results = workers.awaitAll()
            // A worker returns false only when a segment failed for real after its
            // retries. Comparing the count against the MPD's segment count made a
            // finished download look failed whenever the MPD over-counted.
            val allSuccess = results.all { it }

            if (allSuccess && isActive) {
                val finalBytes = totalDownloadedBytes.get()
                DownloadTrace.note(downloadId, "dash done bytes=$finalBytes")
                onProgress(100, finalBytes, finalBytes, "مكتمل")
                withContext(Dispatchers.Main) { onComplete(true) }
            } else if (isActive) {
                DownloadTrace.note(
                    downloadId,
                    "dash failed: ${results.count { !it }} of ${results.size} segments"
                )
                CrashReporter.nonFatal(
                    IllegalStateException("dash segments failed: ${results.count { !it }}/${results.size}"),
                    "download failure | ${DownloadTrace.dump(downloadId)}"
                )
                withContext(Dispatchers.Main) { onComplete(false) }
            }
        }
    }

    private suspend fun downloadStandardFile(
        downloadId: String,
        url: String,
        outputFile: File,
        headers: Map<String, String>?,
        expectedTotalBytes: Long = 0L,
        onProgress: (Int, Long, Long, String) -> Unit,
        onComplete: (Boolean) -> Unit
    ) {
        // Determine file size
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.requestMethod = "HEAD"
        connection.connectTimeout = 10000
        connection.readTimeout = 10000
        connection.setRequestProperty("User-Agent", "okhttp/4.10.0")
        headers?.forEach { (k, v) -> connection.setRequestProperty(k, v) }
        val headCode = connection.responseCode
        // The HEAD length is the total, fixed for the whole download; the
        // size the source declared stands in only when HEAD gives none.
        val headLength = connection.contentLengthLong
        val fileSize = if (headLength > 0L) headLength else expectedTotalBytes
        connection.disconnect()

        if (fileSize <= 0) {
            DownloadTrace.note(
                downloadId,
                "head code=$headCode length=$fileSize host=${DownloadTrace.hostOf(url)}"
            )
            CrashReporter.nonFatal(
                IllegalStateException("no content length (code $headCode, host ${DownloadTrace.hostOf(url)})"),
                "download failure | ${DownloadTrace.dump(downloadId)}"
            )
            withContext(Dispatchers.Main) { onComplete(false) }
            return
        }
        DownloadTrace.note(downloadId, "head code=$headCode size=$fileSize")

        // Prepare file and random access bounds
        val hadContent = outputFile.exists() && outputFile.length() > 0L
        val randomAccessFile = RandomAccessFile(outputFile, "rw")
        if (randomAccessFile.length() != fileSize) {
            randomAccessFile.setLength(fileSize)
        }
        randomAccessFile.close()

        // A legacy download relayed through a "/api/proxy" serverless
        // function has a time ceiling: fewer threads, and each request
        // below is capped at 4 MiB, so no single request runs long
        // enough to be cut. Kept so such a download can still finish.
        val isProxy = url.contains("/api/proxy")
        val numThreads = if (isProxy) 4 else 8
        val chunkSize = fileSize / numThreads

        var totalDownloaded = 0L
        val lastDownloadTimes = mutableListOf<Long>()
        val lastDownloadBytes = mutableListOf<Long>()

        // Check for existing progress (for pause/resume)
        val progressFile = File(outputFile.parentFile, "${outputFile.name}.progress")
        val startOffsets = LongArray(numThreads)
        // Offsets from an earlier attempt only mean something when the bytes they
        // point at are still on disk.
        if (!hadContent) progressFile.delete()

        if (progressFile.exists()) {
            try {
                val lines = progressFile.readLines()
                if (lines.size == numThreads) {
                    for (i in 0 until numThreads) {
                        startOffsets[i] = lines[i].toLong()
                        val originalStartByte = i * chunkSize
                        totalDownloaded += (startOffsets[i] - originalStartByte)
                    }
                } else {
                    progressFile.delete()
                    for (i in 0 until numThreads) startOffsets[i] = i * chunkSize
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException &&
                    e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                progressFile.delete()
                for (i in 0 until numThreads) startOffsets[i] = i * chunkSize
            }
        } else {
            for (i in 0 until numThreads) startOffsets[i] = i * chunkSize
        }

        // The preallocated length is sparse, so judge the remainder
        // against real free space before writing anything. The partial
        // file and its progress stay for a later resume.
        val neededBytes = (fileSize - totalDownloaded).coerceAtLeast(0L)
        if (!hasSpaceFor(outputFile, neededBytes)) {
            failNoSpace(downloadId, neededBytes, outputFile)
            withContext(Dispatchers.Main) { onComplete(false) }
            return
        }

        coroutineScope {
            val downloadJobs = (0 until numThreads).map { i ->
                async(Dispatchers.IO) {
                    try {
                        val endByte = if (i == numThreads - 1) fileSize - 1 else ((i + 1) * chunkSize) - 1
                        var startByte = startOffsets[i]

                        if (startByte > endByte) return@async true

                        var retryCount = 0
                        var success = false
                        while (retryCount < 5 && !success && isActive) {
                            try {
                                val chunkConnection = URL(url).openConnection() as HttpURLConnection
                                chunkConnection.connectTimeout = 15000
                                chunkConnection.readTimeout = 15000
                                chunkConnection.setRequestProperty("User-Agent", "okhttp/4.10.0")
                                headers?.forEach { (k, v) -> chunkConnection.setRequestProperty(k, v) }
                                val requestEnd = if (isProxy) {
                                    minOf(endByte, startByte + 4L * 1024 * 1024 - 1)
                                } else endByte
                                chunkConnection.setRequestProperty("Range", "bytes=$startByte-$requestEnd")
                                chunkConnection.connect()

                                val responseCode = chunkConnection.responseCode
                                // A 200 to a ranged request means the server ignored the
                                // range and is sending the whole file: writing that at this
                                // offset would corrupt the download.
                                if (responseCode == HttpURLConnection.HTTP_OK && startByte > 0L) {
                                    throw Exception("Server ignored the range request")
                                }
                                if (responseCode != HttpURLConnection.HTTP_PARTIAL && responseCode != HttpURLConnection.HTTP_OK) {
                                    throw Exception("Invalid response code for range: $responseCode")
                                }

                                val input = chunkConnection.inputStream
                                val output = RandomAccessFile(outputFile, "rw")
                                output.seek(startByte)

                                val buffer = ByteArray(64 * 1024)
                                var bytesRead: Int
                                var currentOffset = startByte

                                while (input.read(buffer).also { bytesRead = it } != -1) {
                                    if (!isActive) {
                                        input.close()
                                        output.close()
                                        chunkConnection.disconnect()
                                        return@async false
                                    }
                                    output.write(buffer, 0, bytesRead)
                                    currentOffset += bytesRead
                                    startOffsets[i] = currentOffset
                                    // A retry resumes here, never re-reads
                                    // bytes already counted and written.
                                    startByte = currentOffset

                                    synchronized(this@MultiThreadDownloader) {
                                        totalDownloaded += bytesRead

                                        if (totalDownloaded % (512 * 1024) < 65536) {
                                            try {
                                                progressFile.writeText(startOffsets.joinToString("\n"))
                                            } catch (e: Exception) {
                                                if (e is kotlinx.coroutines.CancellationException &&
                                                    e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                                                }
                                        }

                                        val now = System.currentTimeMillis()

                                        if (lastDownloadTimes.isEmpty() || now - lastDownloadTimes.last() >= 1000) {
                                            lastDownloadTimes.add(now)
                                            lastDownloadBytes.add(totalDownloaded)
                                            if (lastDownloadTimes.size > 5) {
                                                lastDownloadTimes.removeAt(0)
                                                lastDownloadBytes.removeAt(0)
                                            }

                                            val progress = ((totalDownloaded.toDouble() / fileSize) * 100).toInt()
                                            val timeDiff = now - lastDownloadTimes.first()
                                            var speedStr = "جارٍ التنزيل"
                                            if (timeDiff > 0) {
                                                val byteDiff = totalDownloaded - lastDownloadBytes.first()
                                                val bytesPerSec = (byteDiff * 1000) / timeDiff
                                                speedStr = if (bytesPerSec > 1024 * 1024) {
                                                    String.format("%.1f MB/s", bytesPerSec / (1024f * 1024f))
                                                } else {
                                                    String.format("%.1f KB/s", bytesPerSec / 1024f)
                                                }
                                            }
                                            onProgress(progress.coerceIn(0, 100), totalDownloaded, fileSize, speedStr)
                                        }
                                    }
                                }
                                input.close()
                                output.close()
                                chunkConnection.disconnect()
                                if (currentOffset < requestEnd + 1) {
                                    // The connection ended before the chunk did. Keep the
                                    // bytes we have and ask for the rest instead of calling
                                    // a short file complete.
                                    startByte = currentOffset
                                    throw Exception("Short read, resuming at $startByte")
                                }
                                if (requestEnd >= endByte) {
                                    success = true
                                } else {
                                    // Next capped segment of this chunk.
                                    startByte = requestEnd + 1
                                }
                            } catch (e: Exception) {
                                if (e is kotlinx.coroutines.CancellationException &&
                                    e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                                if (isNoSpace(e)) {
                                    // Retrying cannot free space; the partial
                                    // file and progress stay for resume.
                                    failNoSpace(downloadId, 0L, outputFile)
                                    break
                                }
                                CrashReporter.nonFatal(e, "multi-thread downloader")
                                retryCount++
                                delay((2000L * retryCount).coerceAtMost(10000L))
                            }
                        }
                        success
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException &&
                            e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                        CrashReporter.nonFatal(e, "multi-thread downloader")
                        false
                    }
                }
            }

            val results = downloadJobs.awaitAll()
            val allSuccess = results.all { it } &&
                outputFile.exists() && outputFile.length() == fileSize

            if (allSuccess && isActive) {
                progressFile.delete()
                withContext(Dispatchers.Main) { onComplete(true) }
            } else if (isActive) {
                withContext(Dispatchers.Main) { onComplete(false) }
            }
        }
    }

    fun pauseDownload(downloadId: String) {
        // Cancel only: the id stays registered until the writer
        // job itself finishes (its finally removes it), so a resume
        // can never start a second writer on the same file while
        // the first is still flushing.
        activeDownloads[downloadId]?.cancel()
    }

    /** True while a writer for this id is still running. */
    fun isActive(downloadId: String): Boolean =
        activeDownloads[downloadId]?.isActive == true

    /** Waits until the writer for this id has fully stopped. */
    suspend fun awaitStopped(downloadId: String) {
        activeDownloads[downloadId]?.join()
    }
}
