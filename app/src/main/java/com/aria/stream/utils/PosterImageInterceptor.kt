package com.aria.stream.utils

import coil.intercept.Interceptor
import coil.request.ImageResult

private const val FULL_QUALITY_MARK = "#full"
private val TMDB_SMALL_SIZE = Regex("/t/p/(?:w92|w154|w185|w300|w342|w500)/")

/** Marks a MovieBox image URL so it is loaded at original quality (details page only). */
fun fullQualityImageUrl(url: String): String =
    if (url.contains("aoneroom.com") && !url.contains(FULL_QUALITY_MARK)) url + FULL_QUALITY_MARK else url

/**
 * The one canonical form of a locally kept image.
 *
 * The same poster used to be requested as w185 in one section, w342 in
 * another and w500 in a third, so Coil quite correctly kept three separate
 * files and a poster already on the phone still "loaded" (or failed offline)
 * in the next section. Every list-sized TMDB image now resolves to w500 and
 * every MovieBox list image to one fixed CDN size, so home, history,
 * downloads, watchlist, likes and stats all read the same single file.
 * Detail heroes (w780/original) and the full-quality viewer are untouched.
 */
fun canonicalSharedImageUrl(raw: String): String {
    val value = raw.trim()
    if (value.isBlank()) return ""
    if (!value.startsWith("http")) {
        val path = if (value.startsWith("/")) value else "/$value"
        return "https://image.tmdb.org/t/p/w500$path"
    }
    if (value.contains("image.tmdb.org")) {
        return TMDB_SMALL_SIZE.replace(value, "/t/p/w500/")
    }
    if (value.contains("aoneroom.com")) {
        val withoutMark = value.removeSuffix(FULL_QUALITY_MARK)
        val withoutResize = withoutMark
            .replace(Regex("([?&])x-oss-process=[^&]*&?"), "$1")
            .trimEnd('?', '&')
        val sep = if (withoutResize.contains("?")) "&" else "?"
        return "$withoutResize${sep}x-oss-process=image/resize,s_640/quality,q_85"
    }
    return value
}

/** Stable identity of a shared image, independent of the size a section asked for. */
fun sharedImageCacheKey(raw: String): String {
    val canonical = canonicalSharedImageUrl(raw)
    val tmdbPath = canonical.substringAfter("/t/p/w500", "")
    return if (tmdbPath.isNotBlank()) "shared-image:tmdb$tmdbPath" else "shared-image:$canonical"
}

/**
 * Keeps one on-disk file per poster/still across the whole app: list-sized
 * TMDB requests are canonicalised and MovieBox posters always ask the CDN
 * for the same fixed size, unless marked with [fullQualityImageUrl].
 */
class PosterImageInterceptor : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val request = chain.request
        val data = request.data
        if (data is String && data.isNotBlank() && !data.contains(FULL_QUALITY_MARK)) {
            val canonical = canonicalSharedImageUrl(data)
            if (canonical != data) {
                return chain.proceed(
                    request.newBuilder()
                        .data(canonical)
                        .diskCacheKey(sharedImageCacheKey(data))
                        .build()
                )
            }
        }
        return chain.proceed(request)
    }
}
