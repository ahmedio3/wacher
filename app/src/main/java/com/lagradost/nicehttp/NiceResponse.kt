package com.lagradost.nicehttp

import okhttp3.Response
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import kotlin.reflect.KClass

/**
 * One HTTP response as extensions consume it: raw [text], a parsed HTML
 * [document], status [code], [headers] and [cookies]. The body is already
 * fully read by the time this exists, so reading it twice is safe.
 */
class NiceResponse(
    val okHttpResponse: Response,
    @PublishedApi internal val parser: ResponseParser? = null,
) {
    val text: String by lazy {
        runCatching { okHttpResponse.body?.string() ?: "" }.getOrDefault("")
    }

    val document: Document by lazy { Jsoup.parse(text, url) }

    val code: Int get() = okHttpResponse.code

    val isSuccessful: Boolean get() = okHttpResponse.isSuccessful

    val url: String get() = okHttpResponse.request.url.toString()

    /** Raw OkHttp headers, exactly as extensions compiled against nicehttp expect. */
    val headers: okhttp3.Headers
        get() = okHttpResponse.headers

    val body: okhttp3.ResponseBody?
        get() = okHttpResponse.body

    val cookies: Map<String, String>
        get() = okHttpResponse.headers("Set-Cookie").mapNotNull { header ->
            val pair = header.substringBefore(';').trim()
            val eq = pair.indexOf('=')
            if (eq <= 0) null else pair.substring(0, eq) to pair.substring(eq + 1)
        }.toMap()

    val size: Long?
        get() = headers["Content-Length"]?.toLongOrNull()

    fun <T : Any> parsed(kClass: KClass<T>): T {
        val p = parser ?: throw IllegalStateException("No response parser is set")
        return p.parse(text, kClass)
    }

    fun <T : Any> parsedSafe(kClass: KClass<T>): T? = parser?.parseSafe(text, kClass)

    inline fun <reified T : Any> parsed(): T = parsed(T::class)

    inline fun <reified T : Any> parsedSafe(): T? = parsedSafe(T::class)
}
