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
    /** False for the insecure helper: certificate checks stay off even
     *  when a compiled extension passes verify=true explicitly. */
    var defaultVerify: Boolean = true,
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
        verify: Boolean = true,
        responseParser: ResponseParser? = null,
    ): NiceResponse = custom(
        "GET", url, headers, referer, params, cookies,
        null, null, null, null, allowRedirects, cacheTime, cacheUnit, timeout,
        interceptor, verify, responseParser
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
        verify: Boolean = true,
        responseParser: ResponseParser? = null,
    ): NiceResponse = custom(
        "HEAD", url, headers, referer, params, cookies,
        null, null, null, null, allowRedirects, cacheTime, cacheUnit, timeout,
        interceptor, verify, responseParser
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
        verify: Boolean = true,
        responseParser: ResponseParser? = null,
    ): NiceResponse = custom(
        "OPTIONS", url, headers, referer, params, cookies,
        null, null, null, null, allowRedirects, cacheTime, cacheUnit, timeout,
        interceptor, verify, responseParser
    )

    suspend fun delete(
        url: String,
        headers: Map<String, String> = mapOf(),
        referer: String? = null,
        params: Map<String, String> = mapOf(),
        cookies: Map<String, String> = mapOf(),
        data: Map<String, String>? = null,
        files: List<FormFile>? = null,
        json: Any? = null,
        requestBody: RequestBody? = null,
        allowRedirects: Boolean = true,
        cacheTime: Int = defaultCacheTime,
        cacheUnit: TimeUnit = defaultCacheTimeUnit,
        timeout: Long = defaultTimeout,
        interceptor: Interceptor? = null,
        verify: Boolean = true,
        responseParser: ResponseParser? = null,
    ): NiceResponse = custom(
        "DELETE", url, headers, referer, params, cookies,
        data, files, json, requestBody, allowRedirects, cacheTime, cacheUnit,
        timeout, interceptor, verify, responseParser
    )

    suspend fun post(
        url: String,
        headers: Map<String, String> = mapOf(),
        referer: String? = null,
        params: Map<String, String> = mapOf(),
        cookies: Map<String, String> = mapOf(),
        data: Map<String, String>? = null,
        files: List<FormFile>? = null,
        json: Any? = null,
        requestBody: RequestBody? = null,
        allowRedirects: Boolean = true,
        cacheTime: Int = defaultCacheTime,
        cacheUnit: TimeUnit = defaultCacheTimeUnit,
        timeout: Long = defaultTimeout,
        interceptor: Interceptor? = null,
        verify: Boolean = true,
        responseParser: ResponseParser? = null,
    ): NiceResponse = custom(
        "POST", url, headers, referer, params, cookies,
        data, files, json, requestBody, allowRedirects, cacheTime, cacheUnit,
        timeout, interceptor, verify, responseParser
    )

    suspend fun put(
        url: String,
        headers: Map<String, String> = mapOf(),
        referer: String? = null,
        params: Map<String, String> = mapOf(),
        cookies: Map<String, String> = mapOf(),
        data: Map<String, String>? = null,
        files: List<FormFile>? = null,
        json: Any? = null,
        requestBody: RequestBody? = null,
        allowRedirects: Boolean = true,
        cacheTime: Int = defaultCacheTime,
        cacheUnit: TimeUnit = defaultCacheTimeUnit,
        timeout: Long = defaultTimeout,
        interceptor: Interceptor? = null,
        verify: Boolean = true,
        responseParser: ResponseParser? = null,
    ): NiceResponse = custom(
        "PUT", url, headers, referer, params, cookies,
        data, files, json, requestBody, allowRedirects, cacheTime, cacheUnit,
        timeout, interceptor, verify, responseParser
    )

    suspend fun patch(
        url: String,
        headers: Map<String, String> = mapOf(),
        referer: String? = null,
        params: Map<String, String> = mapOf(),
        cookies: Map<String, String> = mapOf(),
        data: Map<String, String>? = null,
        files: List<FormFile>? = null,
        json: Any? = null,
        requestBody: RequestBody? = null,
        allowRedirects: Boolean = true,
        cacheTime: Int = defaultCacheTime,
        cacheUnit: TimeUnit = defaultCacheTimeUnit,
        timeout: Long = defaultTimeout,
        interceptor: Interceptor? = null,
        verify: Boolean = true,
        responseParser: ResponseParser? = null,
    ): NiceResponse = custom(
        "PATCH", url, headers, referer, params, cookies,
        data, files, json, requestBody, allowRedirects, cacheTime, cacheUnit,
        timeout, interceptor, verify, responseParser
    )

    suspend fun custom(
        method: String,
        url: String,
        headers: Map<String, String> = mapOf(),
        referer: String? = null,
        params: Map<String, String> = mapOf(),
        cookies: Map<String, String> = mapOf(),
        data: Map<String, String>? = null,
        files: List<FormFile>? = null,
        json: Any? = null,
        requestBody: RequestBody? = null,
        allowRedirects: Boolean = true,
        cacheTime: Int = defaultCacheTime,
        cacheUnit: TimeUnit = defaultCacheTimeUnit,
        timeout: Long = defaultTimeout,
        interceptor: Interceptor? = null,
        verify: Boolean = true,
        responseParser: ResponseParser? = null,
    ): NiceResponse {
        val effectiveParser = responseParser ?: this.responseParser
        val request = buildRequest(
            method, url, headers, referer, params, cookies, data,
            files, json, requestBody, effectiveParser,
        )
        val client = clientFor(allowRedirects, timeout, interceptor, verify && defaultVerify)
        return withContext(Dispatchers.IO) {
            val response = client.newCall(request).execute()
            // Read the whole body now and hand back a response carrying those
            // bytes, so .text and .document can both be read afterwards.
            val bytes = response.body?.bytes() ?: ByteArray(0)
            val rebuilt = response.newBuilder()
                .body(bytes.toResponseBody(response.body?.contentType()))
                .build()
            NiceResponse(rebuilt, effectiveParser)
        }
    }

    private fun clientFor(
        allowRedirects: Boolean,
        timeout: Long,
        interceptor: Interceptor?,
        verify: Boolean = true,
    ): OkHttpClient {
        // Extensions rely on session/Cloudflare cookies surviving between
        // calls the way they do in CloudStream, so every derived client
        // shares one in-memory cookie jar over the app's single pool.
        val builder = baseClient.newBuilder()
            .cookieJar(ExtensionCookieJar)
            .followRedirects(allowRedirects)
            .followSslRedirects(allowRedirects)
        if (timeout > 0L) {
            builder.callTimeout(timeout, TimeUnit.SECONDS)
            builder.readTimeout(timeout, TimeUnit.SECONDS)
        }
        if (!verify) {
            val trustAll = object : javax.net.ssl.X509TrustManager {
                override fun checkClientTrusted(
                    chain: Array<java.security.cert.X509Certificate>?, authType: String?,
                ) = Unit
                override fun checkServerTrusted(
                    chain: Array<java.security.cert.X509Certificate>?, authType: String?,
                ) = Unit
                override fun getAcceptedIssuers():
                    Array<java.security.cert.X509Certificate> = emptyArray()
            }
            val ssl = javax.net.ssl.SSLContext.getInstance("TLS")
            ssl.init(null, arrayOf(trustAll), java.security.SecureRandom())
            builder.sslSocketFactory(ssl.socketFactory, trustAll)
            builder.hostnameVerifier { _, _ -> true }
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
        files: List<FormFile>?,
        json: Any?,
        requestBody: RequestBody?,
        parser: ResponseParser?,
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
                else parser?.writeValueAsString(json) ?: json.toString()
                text.toRequestBody(RequestBodyTypes.JSON.toMediaType())
            }
            !files.isNullOrEmpty() -> okhttp3.MultipartBody.Builder()
                .setType(okhttp3.MultipartBody.FORM)
                .apply {
                    for ((key, value) in data.orEmpty()) addFormDataPart(key, value)
                    for (file in files) {
                        addFormDataPart(
                            file.name, file.fileName,
                            file.bytes.toRequestBody(file.contentType?.toMediaType())
                        )
                    }
                }.build()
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


/** One multipart file part, as extensions pass it to post/put. */
class FormFile(
    val name: String,
    val fileName: String,
    val bytes: ByteArray,
    val contentType: String? = null,
)

/**
 * Process-wide in-memory cookie jar for extension traffic. CloudStream
 * keeps cookies between extension calls; without this, sites that set a
 * session or Cloudflare cookie on the first response fail every later
 * search/load from the same extension.
 */
object ExtensionCookieJar : okhttp3.CookieJar {
    private val store = mutableMapOf<String, MutableList<okhttp3.Cookie>>()

    @Synchronized
    override fun saveFromResponse(
        url: okhttp3.HttpUrl,
        cookies: List<okhttp3.Cookie>,
    ) {
        val list = store.getOrPut(url.host) { mutableListOf() }
        for (cookie in cookies) {
            list.removeAll { it.name == cookie.name && it.path == cookie.path }
            if (cookie.expiresAt > System.currentTimeMillis()) list.add(cookie)
        }
    }

    @Synchronized
    override fun loadForRequest(url: okhttp3.HttpUrl): List<okhttp3.Cookie> {
        val now = System.currentTimeMillis()
        return store.values.flatten().filter {
            it.expiresAt > now && it.matches(url)
        }
    }

    /** Cookie header value stored for [host], for CloudflareKiller. */
    @Synchronized
    fun cookieHeaderFor(host: String): String =
        store[host].orEmpty()
            .filter { it.expiresAt > System.currentTimeMillis() }
            .joinToString("; ") { "${it.name}=${it.value}" }
}
