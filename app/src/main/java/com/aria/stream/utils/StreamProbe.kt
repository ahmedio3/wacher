package com.aria.stream.utils

import com.aria.stream.data.remote.HttpClients
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request

/**
 * The real height of a stream whose label says nothing, for any source.
 * An mp4 is probed with MediaMetadataRetriever (these files are faststart,
 * so it answers from the first bytes); an HLS stream is read from the
 * variant playlist's own RESOLUTION attribute. Zero means neither probe
 * could answer. Results are cached per stream url: one probe per stream.
 */
object StreamProbe {

    private val probedResolutions = BoundedCache<String, Int>(128)

    suspend fun probeResolution(
        url: String,
        isHls: Boolean,
        headers: Map<String, String>
    ): Int = withContext(Dispatchers.IO) {
        probedResolutions[url]?.let { return@withContext it }
        val height = if (isHls) probeHls(url, headers) else probeMp4(url, headers)
        if (height != null && height > 0) probedResolutions[url] = height
        height ?: 0
    }

    private fun probeHls(url: String, headers: Map<String, String>): Int? = runCatching {
        val builder = Request.Builder().url(url).header("User-Agent", USER_AGENT)
        headers.forEach { (key, value) -> builder.header(key, value) }
        val body = HttpClients.withTimeouts(5, 8, 10)
            .newCall(builder.build()).execute().use { response ->
                if (!response.isSuccessful) null else response.body?.string()
            } ?: return null
        Regex("""RESOLUTION=\d+x(\d{3,4})""").findAll(body)
            .mapNotNull { it.groupValues.getOrNull(1)?.toIntOrNull() }
            .maxOrNull()
    }.getOrNull()

    private fun probeMp4(url: String, headers: Map<String, String>): Int? = runCatching {
        val retriever = android.media.MediaMetadataRetriever()
        try {
            if (headers.isEmpty()) retriever.setDataSource(url)
            else retriever.setDataSource(url, headers)
            retriever.extractMetadata(
                android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT
            )?.toIntOrNull()
        } finally {
            runCatching { retriever.release() }
        }
    }.getOrNull()

    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/120.0.0.0 Mobile Safari/537.36"
}
