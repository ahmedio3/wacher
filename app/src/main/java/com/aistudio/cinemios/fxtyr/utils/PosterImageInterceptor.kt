package com.aistudio.cinemios.fxtyr.utils

import coil.intercept.Interceptor
import coil.request.ImageResult
import coil.size.Dimension

private const val FULL_QUALITY_MARK = "#full"

/** Marks a MovieBox image URL so it is loaded at original quality (details page only). */
fun fullQualityImageUrl(url: String): String =
    if (url.contains("aoneroom.com") && !url.contains(FULL_QUALITY_MARK)) url + FULL_QUALITY_MARK else url

/**
 * MovieBox posters are served at up to 2000x3000 (hundreds of KB to over 1 MB each).
 * Ask the CDN for a version sized to the display area instead, unless the URL is
 * marked with [fullQualityImageUrl]. Never upscales.
 */
class PosterImageInterceptor : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val request = chain.request
        val data = request.data
        if (data is String && data.contains("aoneroom.com") &&
            !data.contains(FULL_QUALITY_MARK) && !data.contains("x-oss-process")
        ) {
            val w = (chain.size.width as? Dimension.Pixels)?.px ?: 0
            val h = (chain.size.height as? Dimension.Pixels)?.px ?: 0
            val target = maxOf(w, h)
            if (target in 1..4000) {
                val sep = if (data.contains("?")) "&" else "?"
                val resized = "$data${sep}x-oss-process=image/resize,s_$target/quality,q_85"
                return chain.proceed(request.newBuilder().data(resized).build())
            }
        }
        return chain.proceed(request)
    }
}
