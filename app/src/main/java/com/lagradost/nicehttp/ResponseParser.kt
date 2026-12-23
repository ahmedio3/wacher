package com.lagradost.nicehttp

import kotlin.reflect.KClass

/**
 * Parses a response body into a typed object. The host supplies the
 * implementation; extensions only see this interface.
 */
interface ResponseParser {
    fun <T : Any> parse(text: String, kClass: KClass<T>): T
    fun <T : Any> parseSafe(text: String, kClass: KClass<T>): T?
    fun writeValueAsString(obj: Any): String
}

object RequestBodyTypes {
    const val JSON = "application/json;charset=utf-8"
    const val FORM = "application/x-www-form-urlencoded"
}
