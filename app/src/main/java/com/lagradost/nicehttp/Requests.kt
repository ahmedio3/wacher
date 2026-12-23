package com.lagradost.nicehttp

import com.aria.stream.data.remote.HttpClients
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody.Companion.toResponseBody
import java.util.concurrent.TimeUnit

/**
 * The HTTP client extensions call as `app`. It rides on the app's single
 * shared OkHttp client ([HttpClients.base]) so extensions share its pool;
 * a call that needs redirects off, its own timeout or an interceptor gets
 * a derived client from that same pool. Cache times are accepted for
 * signature compatibility and ignored: the shared client has no disk cache.
 */
class Requests(
    var baseClient: OkHttpClient = HttpClients.base,
    var responseParser: ResponseParser? = null,
    var defaultHeaders: Map<String, String> = mapOf(),
    var defaultCookies: Map<String, String> = mapOf(),
    var defaultReferer: String? = null,
    var defaultCacheTime: Int = 0,
    var defaultCacheTimeUnit: TimeUnit = TimeUnit.MINUTES,
    var defaultTimeout: Long = 0L,
) {
    suspend fun get(
        url: String,
        headers: Map<String, String> = mapOf(),
        referer: String? = null,
        params: Map<String, String> = mapOf(),
        cookies: Map<String, String> = mapOf(),
        allowRedirects: Boolean = true,
        cacheTime: Int = defaultCacheTime,
        cacheUnit: TimeUnit = defaultCacheTimeUnit,
        timeout: Long = defaultTimeout,
        interceptor: Interceptor? = null,
    ): NiceResponse = custom(
        "GET", url, headers, referer, params, cookies,
        null, null, null, allowRedirects, cacheTime, cacheUnit, timeout, interceptor
    )

    suspend fun head(
        url: String,
        headers: Map<String, String> = mapOf(),
        referer: String? = null,
        params: Map<String, String> = mapOf(),
        cookies: Map<String, String> = mapOf(),
        allowRedirects: Boolean = true,
        cacheTime: Int = defaultCacheTime,
        cacheUnit: TimeUnit = defaultCacheTimeUnit,
        timeout: Long = defaultTimeout,
        interceptor: Interceptor? = null,
    ): NiceResponse = custom(
        "HEAD", url, headers, referer, params, cookies,
        null, null, null, allowRedirects, cacheTime, cacheUnit, timeout, interceptor
    )

    suspend fun options(
        url: String,
        headers: Map<String, String> = mapOf(),
        referer: String? = null,
        params: Map<String, String> = mapOf(),
        cookies: Map<String, String> = mapOf(),
        allowRedirects: Boolean = true,
        cacheTime: Int = defaultCacheTime,
        cacheUnit: TimeUnit = defaultCacheTimeUnit,
        timeout: Long = defaultTimeout,
        interceptor: Interceptor? = null,
    ): NiceResponse = custom(
        "OPTIONS", url, headers, referer, params, cookies,
        null, null, null, allowRedirects, cacheTime, cacheUnit, timeout, interceptor
    )

    suspend fun delete(
        url: String,
        headers: Map<String, String> = mapOf(),
        referer: String? = null,
        params: Map<String, String> = mapOf(),
        cookies: Map<String, String> = mapOf(),
        data: Map<String, String>? = null,
        json: Any? = null,
        requestBody: RequestBody? = null,
        allowRedirects: Boolean = true,
        cacheTime: Int = defaultCacheTime,
        cacheUnit: TimeUnit = defaultCacheTimeUnit,
        timeout: Long = defaultTimeout,
        interceptor: Interceptor? = null,
    ): NiceResponse = custom(
        "DELETE", url, headers, referer, params, cookies,
        data, json, requestBody, allowRedirects, cacheTime, cacheUnit, timeout, interceptor
    )

    suspend fun post(
        url: String,
        headers: Map<String, String> = mapOf(),
        referer: String? = null,
        params: Map<String, String> = mapOf(),
        cookies: Map<String, String> = mapOf(),
        data: Map<String, String>? = null,
        json: Any? = null,
        requestBody: RequestBody? = null,
        allowRedirects: Boolean = true,
        cacheTime: Int = defaultCacheTime,
        cacheUnit: TimeUnit = defaultCacheTimeUnit,
        timeout: Long = defaultTimeout,
        interceptor: Interceptor? = null,
    ): NiceResponse = custom(
        "POST", url, headers, referer, params, cookies,
        data, json, requestBody, allowRedirects, cacheTime, cacheUnit, timeout, interceptor
    )

    suspend fun put(
        url: String,
        headers: Map<String, String> = mapOf(),
        referer: String? = null,
        params: Map<String, String> = mapOf(),
        cookies: Map<String, String> = mapOf(),
        data: Map<String, String>? = null,
        json: Any? = null,
        requestBody: RequestBody? = null,
        allowRedirects: Boolean = true,
        cacheTime: Int = defaultCacheTime,
        cacheUnit: TimeUnit = defaultCacheTimeUnit,
        timeout: Long = defaultTimeout,
        interceptor: Interceptor? = null,
    ): NiceResponse = custom(
        "PUT", url, headers, referer, params, cookies,
        data, json, requestBody, allowRedirects, cacheTime, cacheUnit, timeout, interceptor
    )

    suspend fun patch(
        url: String,
        headers: Map<String, String> = mapOf(),
        referer: String? = null,
        params: Map<String, String> = mapOf(),
        cookies: Map<String, String> = mapOf(),
        data: Map<String, String>? = null,
        json: Any? = null,
        requestBody: RequestBody? = null,
        allowRedirects: Boolean = true,
        cacheTime: Int = defaultCacheTime,
        cacheUnit: TimeUnit = defaultCacheTimeUnit,
        timeout: Long = defaultTimeout,
        interceptor: Interceptor? = null,
    ): NiceResponse = custom(
        "PATCH", url, headers, referer, params, cookies,
        data, json, requestBody, allowRedirects, cacheTime, cacheUnit, timeout, interceptor
    )

    suspend fun custom(
        method: String,
        url: String,
        headers: Map<String, String> = mapOf(),
        referer: String? = null,
        params: Map<String, String> = mapOf(),
        cookies: Map<String, String> = mapOf(),
        data: Map<String, String>? = null,
        json: Any? = null,
        requestBody: RequestBody? = null,
        allowRedirects: Boolean = true,
        cacheTime: Int = defaultCacheTime,
        cacheUnit: TimeUnit = defaultCacheTimeUnit,
        timeout: Long = defaultTimeout,
        interceptor: Interceptor? = null,
    ): NiceResponse {
        val request = buildRequest(method, url, headers, referer, params, cookies, data, json, requestBody)
        val client = clientFor(allowRedirects, timeout, interceptor)
        return withContext(Dispatchers.IO) {
            val response = client.newCall(request).execute()
            // Read the whole body now and hand back a response carrying those
            // bytes, so .text and .document can both be read afterwards.
            val bytes = response.body?.bytes() ?: ByteArray(0)
            val rebuilt = response.newBuilder()
                .body(bytes.toResponseBody(response.body?.contentType()))
                .build()
            NiceResponse(rebuilt, responseParser)
        }
    }

    private fun clientFor(
        allowRedirects: Boolean,
        timeout: Long,
        interceptor: Interceptor?,
    ): OkHttpClient {
        if (allowRedirects && timeout <= 0L && interceptor == null) return baseClient
        val builder = baseClient.newBuilder()
            .followRedirects(allowRedirects)
            .followSslRedirects(allowRedirects)
        if (timeout > 0L) {
            builder.callTimeout(timeout, TimeUnit.SECONDS)
            builder.readTimeout(timeout, TimeUnit.SECONDS)
        }
        if (interceptor != null) builder.addInterceptor(interceptor)
        return builder.build()
    }

    private fun buildRequest(
        method: String,
        url: String,
        headers: Map<String, String>,
        referer: String?,
        params: Map<String, String>,
        cookies: Map<String, String>,
        data: Map<String, String>?,
        json: Any?,
        requestBody: RequestBody?,
    ): Request {
        val builder = Request.Builder()
        val fullUrl = if (params.isEmpty()) {
            url
        } else {
            val separator = if (url.contains('?')) '&' else '?'
            url + separator + params.entries.joinToString("&") { (key, value) ->
                "${encode(key)}=${encode(value)}"
            }
        }
        builder.url(fullUrl)
        for ((key, value) in defaultHeaders) builder.header(key, value)
        for ((key, value) in headers) builder.header(key, value)
        val effectiveReferer = referer ?: defaultReferer
        if (!effectiveReferer.isNullOrBlank() &&
            headers.keys.none { it.equals("referer", ignoreCase = true) }
        ) {
            builder.header("referer", effectiveReferer)
        }
        val allCookies = defaultCookies + cookies
        if (allCookies.isNotEmpty() &&
            headers.keys.none { it.equals("cookie", ignoreCase = true) }
        ) {
            builder.header(
                "cookie",
                allCookies.entries.joinToString("; ") { (key, value) -> "$key=$value" }
            )
        }
        val body = requestBody ?: when {
            json != null -> {
                val text = if (json is String) json
                else responseParser?.writeValueAsString(json) ?: json.toString()
                text.toRequestBody(RequestBodyTypes.JSON.toMediaType())
            }
            data != null -> FormBody.Builder().apply {
                for ((key, value) in data) add(key, value)
            }.build()
            else -> null
        }
        val upper = method.uppercase()
        when {
            upper == "GET" || upper == "HEAD" -> builder.method(upper, null)
            body != null -> builder.method(upper, body)
            else -> builder.method(upper, ByteArray(0).toRequestBody(null))
        }
        return builder.build()
    }

    private fun encode(value: String): String =
        java.net.URLEncoder.encode(value, "UTF-8")
}
