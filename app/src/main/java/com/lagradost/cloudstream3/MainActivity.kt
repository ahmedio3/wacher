package com.lagradost.cloudstream3

import com.lagradost.cloudstream3.utils.AppUtils
import com.lagradost.nicehttp.Requests
import com.lagradost.nicehttp.ResponseParser
import kotlin.reflect.KClass

@OptIn(InternalAPI::class)
private val jsonResponseParser = object : ResponseParser {
    override fun <T : Any> parse(text: String, kClass: KClass<T>): T =
        AppUtils.parseJson(text, kClass)

    override fun <T : Any> parseSafe(text: String, kClass: KClass<T>): T? =
        runCatching { parse(text, kClass) }.getOrNull()

    override fun writeValueAsString(obj: Any): String = with(AppUtils) { obj.toJson() }
}

/** The networking helper extensions call as `app`. */
var app = Requests(responseParser = jsonResponseParser).apply {
    defaultHeaders = mapOf("user-agent" to USER_AGENT)
}

/**
 * Same helper under the name extensions use for sites with broken SSL:
 * certificate checks are off, as in CloudStream, even when the
 * extension passes verify=true explicitly.
 */
@UnsafeSSL
var insecureApp = Requests(responseParser = jsonResponseParser).apply {
    defaultHeaders = mapOf("user-agent" to USER_AGENT)
    defaultVerify = false
}
