package com.aria.stream.ui.viewmodel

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

object SubtitleMatching {
    private const val HASH_CHUNK = 64 * 1024
    private const val MIN_HASH_FILE_SIZE = 128L * 1024
    private const val MAX_SANE_FPS = 240.0

    private val RESOLUTION_REGEX =
        Regex("""(?i)\b(2160p|1080p|720p|480p|4k)\b""")
    private val FPS_TOKEN_REGEX =
        Regex("""(?i)(\d{2}(?:\.\d{1,3})?)\s*(?:fps|framerate)""")
    private val BRACKET_GROUP_REGEX =
        Regex("""[\[(]([^\])]{2,30})[\])]\s*$""")
    private val RELEASE_NOISE = setOf(
        "the", "and", "for", "with", "from",
        "2160p", "1080p", "720p", "480p", "4k", "uhd", "hdr", "dv",
        "web", "webdl", "webrip", "bluray", "brrip", "bdrip", "hdrip",
        "dvdrip", "remux", "proper", "repack", "extended", "uncut",
        "x264", "x265", "h264", "h265", "hevc", "avc", "10bit",
        "aac", "ac3", "dts", "ddp", "atmos", "truehd",
        "multi", "dual", "subs", "sub"
    )

    /**
     * Builds smart-matching metadata for a local video. Supports both plain
     * file paths and content:// URIs. Hash extraction reads only the first and
     * last 64 KiB, so it is cheap even for multi-gigabyte files.
     */
    suspend fun buildVideoFingerprint(
        context: Context,
        path: String
    ): VideoFingerprint? = withContext(Dispatchers.IO) {
        if (path.isBlank()) return@withContext null
        try {
            val uri = if (path.startsWith("content://")) Uri.parse(path) else null
            val fileName = if (uri != null) {
                contentDisplayName(context, uri) ?: path.substringAfterLast('/')
            } else {
                File(path).name
            }
            val hashPair = if (uri != null) {
                readOpenSubtitlesHash(context, uri)
            } else {
                readOpenSubtitlesHash(File(path))
            }
            VideoFingerprint(
                fileName = fileName,
                fileSize = hashPair?.first ?: if (uri == null) File(path).length() else 0L,
                movieHash = hashPair?.second,
                fps = readVideoFps(context, path)
            )
        } catch (caught: Exception) {
            if (caught is kotlinx.coroutines.CancellationException &&
                caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
            null
        }
    }

    private fun contentDisplayName(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver
                .query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) cursor.getString(0) else null
                }
        } catch (caught: Exception) {
            if (caught is kotlinx.coroutines.CancellationException &&
                caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
            null
        }
    }

    private fun readVideoFps(context: Context, path: String): Double? {
        val retriever = MediaMetadataRetriever()
        return try {
            if (path.startsWith("content://")) {
                retriever.setDataSource(context, Uri.parse(path))
            } else {
                retriever.setDataSource(path)
            }
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)
                ?.toDoubleOrNull()
                ?.takeIf { it in 1.0..MAX_SANE_FPS }
                ?: run {
                    val frames = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)
                        ?.toLongOrNull()
                    val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                        ?.toLongOrNull()
                    if (frames != null && frames > 0 && durationMs != null && durationMs > 0) {
                        (frames * 1000.0 / durationMs).takeIf { it in 1.0..MAX_SANE_FPS }
                    } else {
                        null
                    }
                }
        } catch (caught: Exception) {
            if (caught is kotlinx.coroutines.CancellationException &&
                caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
            null
        } finally {
            try { retriever.release() } catch (caught: Exception) {
                if (caught is kotlinx.coroutines.CancellationException &&
                    caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
                }
        }
    }

    private fun readOpenSubtitlesHash(file: File): Pair<Long, String>? {
        return try {
            val size = file.length()
            if (!file.isFile || size < MIN_HASH_FILE_SIZE) return null
            RandomAccessFile(file, "r").use { raf ->
                val buffer = ByteArray(HASH_CHUNK)
                var hash = size
                for (start in longArrayOf(0L, size - HASH_CHUNK)) {
                    raf.seek(start)
                    var read = 0
                    while (read < HASH_CHUNK) {
                        val count = raf.read(buffer, read, HASH_CHUNK - read)
                        if (count <= 0) return null
                        read += count
                    }
                    hash = addHashChunk(hash, buffer)
                }
                size to "%016x".format(hash)
            }
        } catch (caught: Exception) {
            if (caught is kotlinx.coroutines.CancellationException &&
                caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
            null
        }
    }

    private fun readOpenSubtitlesHash(context: Context, uri: Uri): Pair<Long, String>? {
        return try {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { descriptor ->
                val size = descriptor.statSize
                if (size < MIN_HASH_FILE_SIZE) return null
                FileInputStream(descriptor.fileDescriptor).use { stream ->
                    val channel = stream.channel
                    val buffer = ByteArray(HASH_CHUNK)
                    var hash = size
                    for (start in longArrayOf(0L, size - HASH_CHUNK)) {
                        channel.position(start)
                        val target = ByteBuffer.wrap(buffer)
                        var read = 0
                        while (read < HASH_CHUNK) {
                            target.position(read)
                            target.limit(HASH_CHUNK)
                            val count = channel.read(target)
                            if (count <= 0) return null
                            read += count
                        }
                        hash = addHashChunk(hash, buffer)
                    }
                    size to "%016x".format(hash)
                }
            }
        } catch (caught: Exception) {
            if (caught is kotlinx.coroutines.CancellationException &&
                caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
            null
        }
    }

    private fun addHashChunk(hash: Long, buffer: ByteArray): Long {
        var result = hash
        var index = 0
        while (index + 8 <= buffer.size) {
            var word = 0L
            for (byteIndex in 7 downTo 0) {
                word = (word shl 8) or (buffer[index + byteIndex].toLong() and 0xFFL)
            }
            result += word
            index += 8
        }
        return result
    }

    fun parseFpsFromRelease(name: String): Double? {
        if (name.isBlank()) return null
        FPS_TOKEN_REGEX.find(name)?.groupValues?.getOrNull(1)?.toDoubleOrNull()?.let { return it }
        return when {
            name.contains("23.976") -> 23.976
            name.contains("29.970") || name.contains("29.97") -> 29.97
            name.contains("59.940") || name.contains("59.94") -> 59.94
            else -> null
        }
    }

    private fun releaseTokens(name: String): Set<String> {
        if (name.isBlank()) return emptySet()
        return name.substringBeforeLast('.', name)
            .lowercase()
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .asSequence()
            .filter { it.length >= 3 && it !in RELEASE_NOISE }
            .toSet()
    }

    private fun resolutionOf(name: String): String? =
        RESOLUTION_REGEX.find(name)?.groupValues?.getOrNull(1)?.lowercase()
            ?.replace("4k", "2160p")

    private fun releaseGroupOf(name: String): String? {
        if (name.isBlank()) return null
        val base = name.substringBeforeLast('.', name)
        BRACKET_GROUP_REGEX.find(base)?.groupValues?.getOrNull(1)
            ?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }?.let { return it }
        val dash = base.substringAfterLast('-', "")
        return dash.lowercase().takeIf { candidate ->
            candidate.length in 2..30 && candidate.all { it.isLetter() }
        }
    }

    private fun matchScore(item: SubtitleItem, videoFileName: String, videoFps: Double?): Int {
        if (videoFileName.isBlank() && videoFps == null) return 0
        val release = item.releaseName.ifBlank { item.name }
        var score = 0

        val videoTokens = releaseTokens(videoFileName)
        if (videoTokens.isNotEmpty()) {
            val subTokens = releaseTokens(release)
            for (token in videoTokens.intersect(subTokens)) {
                score += if (token.length >= 5) 3 else 1
            }
        }

        val videoResolution = resolutionOf(videoFileName)
        val subResolution = resolutionOf(release)
        if (videoResolution != null && subResolution != null) {
            score += if (videoResolution == subResolution) 6 else -4
        }

        val videoGroup = releaseGroupOf(videoFileName)
        val subGroup = releaseGroupOf(release)
        if (!videoGroup.isNullOrBlank() && videoGroup == subGroup) score += 4

        val subFps = item.fps ?: parseFpsFromRelease(release)
        if (videoFps != null && subFps != null) {
            score += if (abs(videoFps - subFps) <= 0.1) 5 else -3
        }

        if (item.hashMatch) score += 100
        return score
    }

    /**
     * Ranks provider results by release-name similarity, resolution, release
     * group, FPS, and exact OpenSubtitles hash matches. Download count remains
     * the tiebreaker so popular releases stay visible.
     */
    fun rankSubtitleItems(
        items: List<SubtitleItem>,
        videoFileName: String = "",
        videoFps: Double? = null
    ): List<SubtitleItem> {
        if (items.isEmpty()) return items
        if (videoFileName.isBlank() && videoFps == null) {
            return items.sortedByDescending { it.downloadCount }
        }
        return items
            .map { item -> item to matchScore(item, videoFileName, videoFps) }
            .sortedWith(
                compareByDescending<Pair<SubtitleItem, Int>> { it.second }
                    .thenByDescending { it.first.downloadCount }
                    .thenByDescending { it.first.releaseName.length }
            )
            .map { it.first }
    }

    internal fun cleanVideoSearchName(fileName: String): String {
        val base = fileName.substringBeforeLast('.', fileName)
        if (base.isBlank()) return ""
        return base
            .replace(Regex("[._]+"), " ")
            .replace(
                Regex(
                    """(?i)\b(2160p|1080p|720p|480p|4k|uhd|hdr|web[- ]?dl|webrip|bluray|brrip|bdrip|hdrip|dvdrip|remux|x264|x265|h264|h265|hevc|aac|ac3|dts|ddp|atmos|10bit)\b"""
                ),
                " "
            )
            .replace(Regex("\\s+"), " ")
            .trim()
    }
    
}
