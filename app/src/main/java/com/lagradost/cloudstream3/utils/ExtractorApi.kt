package com.lagradost.cloudstream3.utils

import com.lagradost.cloudstream3.AudioFile
import com.lagradost.cloudstream3.IDownloadableMinimum
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.mvvm.logError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import java.util.Collections
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

enum class ExtractorLinkType {
    VIDEO, M3U8, DASH, TORRENT, MAGNET;

    fun getMimeType(): String = when (this) {
        VIDEO -> "video/mp4"
        M3U8 -> "application/x-mpegURL"
        DASH -> "application/dash+xml"
        TORRENT -> "application/x-bittorrent"
        MAGNET -> "application/x-bittorrent"
    }
}

private fun inferTypeFromUrl(url: String): ExtractorLinkType {
    val path = runCatching {
        java.net.URI(url).path?.lowercase()
    }.getOrNull()
    return when {
        path?.endsWith(".m3u8") == true -> ExtractorLinkType.M3U8
        path?.endsWith(".mpd") == true -> ExtractorLinkType.DASH
        path?.endsWith(".torrent") == true -> ExtractorLinkType.TORRENT
        url.startsWith("magnet:") -> ExtractorLinkType.MAGNET
        else -> ExtractorLinkType.VIDEO
    }
}

val INFER_TYPE: ExtractorLinkType? = null

@OptIn(ExperimentalUuidApi::class)
val CLEARKEY_DRM_UUID: Uuid = Uuid.fromLongs(-0x1d8e62a7567a4c37L, 0x781AB030AF78D30EL)

@OptIn(ExperimentalUuidApi::class)
val WIDEVINE_DRM_UUID: Uuid = Uuid.fromLongs(-0x121074568629b532L, -0x5c37d8232ae2de13L)

@OptIn(ExperimentalUuidApi::class)
val PLAYREADY_DRM_UUID: Uuid = Uuid.fromLongs(-0x65fb0f8667bfbd7aL, -0x546d19a41f77a06bL)

enum class Qualities(var value: Int, val defaultPriority: Int) {
    Unknown(400, 4),
    P144(144, 0),
    P240(240, 2),
    P360(360, 3),
    P480(480, 4),
    P720(720, 5),
    P1080(1080, 6),
    P1440(1440, 7),
    P2160(2160, 8);

    companion object {
        fun getStringByInt(qual: Int?): String = when (qual) {
            0 -> "Auto"
            Unknown.value -> ""
            P2160.value -> "4K"
            null -> ""
            else -> "${qual}p"
        }

        fun getStringByIntFull(quality: Int): String = when (quality) {
            0 -> "Auto"
            Unknown.value -> "Unknown"
            P2160.value -> "4K"
            else -> "${quality}p"
        }
    }
}

fun getQualityFromName(qualityName: String?): Int {
    if (qualityName == null) return Qualities.Unknown.value
    // Extractors label the same heights many ways ("Full HD", "1080i",
    // "UHD"); CloudStream maps them all, and an unmapped name used to
    // surface as a bogus 400 in the quality picker and break sorting.
    val match = qualityName.lowercase().replace(" ", "").trim()
    return when (match) {
        "4k", "uhd" -> Qualities.P2160.value
        "qhd", "2k" -> Qualities.P1440.value
        "fhd", "fullhd" -> Qualities.P1080.value
        "hd" -> Qualities.P720.value
        "sd" -> Qualities.P480.value
        else -> match.removeSuffix("p").removeSuffix("i").toIntOrNull()
            ?: Qualities.Unknown.value
    }
}

/** One playable stream an extension found. */
open class ExtractorLink(
    open val source: String,
    open val name: String,
    override val url: String,
    override var referer: String,
    open var quality: Int,
    override var headers: Map<String, String> = mapOf(),
    open var extractorData: String? = null,
    open var type: ExtractorLinkType,
    open var audioTracks: List<AudioFile> = emptyList(),
) : IDownloadableMinimum {
    val isM3u8: Boolean get() = type == ExtractorLinkType.M3U8
    val isDash: Boolean get() = type == ExtractorLinkType.DASH

    fun getAllHeaders(): Map<String, String> {
        if (referer.isBlank()) return headers
        if (headers.keys.none { it.equals("referer", ignoreCase = true) }) {
            return headers + mapOf("referer" to referer)
        }
        return headers
    }

    constructor(
        source: String,
        name: String,
        url: String,
        referer: String? = null,
        quality: Int? = null,
        type: ExtractorLinkType? = INFER_TYPE,
        headers: Map<String, String> = mapOf(),
        extractorData: String? = null,
    ) : this(
        source = source,
        name = name,
        url = url,
        referer = referer ?: "",
        quality = quality ?: Qualities.Unknown.value,
        headers = headers,
        extractorData = extractorData,
        type = type ?: inferTypeFromUrl(url),
    )

    constructor(
        source: String,
        name: String,
        url: String,
        referer: String,
        quality: Int,
        type: ExtractorLinkType?,
        headers: Map<String, String> = mapOf(),
        extractorData: String? = null,
    ) : this(
        source = source,
        name = name,
        url = url,
        referer = referer,
        quality = quality,
        headers = headers,
        extractorData = extractorData,
        type = type ?: inferTypeFromUrl(url),
    )

    constructor(
        source: String,
        name: String,
        url: String,
        referer: String,
        quality: Int,
        isM3u8: Boolean = false,
        headers: Map<String, String> = mapOf(),
        extractorData: String? = null,
    ) : this(source, name, url, referer, quality, isM3u8, headers, extractorData, false)

    constructor(
        source: String,
        name: String,
        url: String,
        referer: String,
        quality: Int,
        isM3u8: Boolean = false,
        headers: Map<String, String> = mapOf(),
        extractorData: String? = null,
        isDash: Boolean,
    ) : this(
        source = source,
        name = name,
        url = url,
        referer = referer,
        quality = quality,
        headers = headers,
        extractorData = extractorData,
        type = when {
            isDash -> ExtractorLinkType.DASH
            isM3u8 -> ExtractorLinkType.M3U8
            else -> ExtractorLinkType.VIDEO
        },
    )

    override fun toString(): String =
        "ExtractorLink(name=$name, url=$url, referer=$referer, type=$type)"
}

suspend fun newExtractorLink(
    source: String,
    name: String,
    url: String,
    type: ExtractorLinkType? = null,
    initializer: suspend ExtractorLink.() -> Unit = { },
): ExtractorLink {
    val builder = ExtractorLink(source = source, name = name, url = url, type = type)
    builder.initializer()
    return builder
}

data class PlayListItem(
    val url: String,
    val durationUs: Long,
)

fun Long.toUs(): Long = this * 1_000_000

class ExtractorLinkPlayList(
    override val source: String,
    override val name: String,
    val playlist: List<PlayListItem>,
    override var referer: String,
    override var quality: Int,
    override var headers: Map<String, String> = mapOf(),
    override var extractorData: String? = null,
    override var type: ExtractorLinkType,
    override var audioTracks: List<AudioFile> = emptyList(),
) : ExtractorLink(
    source = source, name = name, url = "", referer = referer,
    quality = quality, headers = headers, extractorData = extractorData,
    type = type, audioTracks = audioTracks,
) {
    constructor(
        source: String,
        name: String,
        playlist: List<PlayListItem>,
        referer: String,
        quality: Int,
        isM3u8: Boolean = false,
        headers: Map<String, String> = mapOf(),
        extractorData: String? = null,
    ) : this(
        source = source, name = name, playlist = playlist, referer = referer,
        quality = quality,
        type = if (isM3u8) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO,
        headers = headers, extractorData = extractorData,
    )
}

/**
 * Extractors registered by loaded extensions only. This host ships no
 * built-in extractors, so [loadExtractor] can only ever dispatch to an
 * extractor an installed extension registered itself.
 */
val extractorApis: MutableList<ExtractorApi> =
    Collections.synchronizedList(mutableListOf<ExtractorApi>())

abstract class ExtractorApi {
    abstract val name: String
    abstract val mainUrl: String
    abstract val requiresReferer: Boolean
    var sourcePlugin: String? = null

    open suspend fun getUrl(
        url: String,
        referer: String? = null,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
    ) {
        getUrl(url, referer)?.forEach(callback)
    }

    suspend fun getSafeUrl(
        url: String,
        referer: String? = null,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
    ) {
        try {
            getUrl(url, referer, subtitleCallback, callback)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            logError(e)
        }
    }

    open suspend fun getUrl(url: String, referer: String? = null): List<ExtractorLink>? =
        emptyList()

    open fun getExtractorUrl(id: String): String = id
}

fun ExtractorApi.fixUrl(url: String): String {
    if (url.startsWith("http") || url.startsWith("{\"")) return url
    if (url.isEmpty()) return ""
    if (url.startsWith("//")) return "https:$url"
    return if (url.startsWith('/')) mainUrl + url else "$mainUrl/$url"
}

fun httpsify(url: String): String =
    if (url.startsWith("//")) "https:$url" else url

fun getExtractorApiFromName(name: String): ExtractorApi =
    synchronized(extractorApis) {
        extractorApis.firstOrNull { it.name == name }
            ?: throw NoSuchElementException("No extractor named $name")
    }

fun requireReferer(name: String): Boolean =
    runCatching { getExtractorApiFromName(name).requiresReferer }.getOrDefault(false)

suspend fun loadExtractor(
    url: String,
    subtitleCallback: (SubtitleFile) -> Unit,
    callback: (ExtractorLink) -> Unit,
): Boolean = loadExtractor(url, null, subtitleCallback, callback)

suspend fun loadExtractor(
    url: String,
    referer: String? = null,
    subtitleCallback: (SubtitleFile) -> Unit,
    callback: (ExtractorLink) -> Unit,
): Boolean {
    coroutineScope { ensureActive() }
    val compareUrl = stripSchema(url.lowercase())
    val snapshot = synchronized(extractorApis) { extractorApis.toList() }
    // Newest registration wins, matching how extensions override each other.
    for (extractor in snapshot.asReversed()) {
        val host = stripSchema(extractor.mainUrl.lowercase()).trimEnd('/')
        // Host boundary: "example.com" must not claim
        // "example.com.evil.com/..." or "example.com@evil.com/...".
        val boundary = compareUrl.getOrNull(host.length)
        val matches = host.isNotBlank() && compareUrl.startsWith(host) &&
            (boundary == null || boundary in "/?#:")
        if (matches) {
            var delivered = false
            try {
                extractor.getUrl(
                    url, referer,
                    { subtitle -> delivered = true; subtitleCallback(subtitle) },
                    { link -> delivered = true; callback(link) },
                )
            } catch (e: Exception) {
                logError(e)
                if (e is CancellationException) throw e
            }
            // True only when something was delivered: extensions fall
            // back to their own link when loadExtractor returns false,
            // and a failed extractor must not block that fallback.
            return delivered
        }
    }
    return false
}

private fun stripSchema(url: String): String =
    url.removePrefix("https://").removePrefix("http://").removePrefix("www.")

/** Regex that strips scheme and www. from a URL, as extensions use it. */
val schemaStripRegex: Regex = Regex("^(?:https?://)?(?:www\\.)?")
