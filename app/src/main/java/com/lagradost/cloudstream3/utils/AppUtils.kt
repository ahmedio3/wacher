package com.lagradost.cloudstream3.utils

import com.fasterxml.jackson.module.kotlin.readValue
import com.lagradost.cloudstream3.InternalAPI
import com.lagradost.cloudstream3.json
import com.lagradost.cloudstream3.mapper
import com.lagradost.cloudstream3.mvvm.logError
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.serializer
import kotlinx.serialization.serializerOrNull
import kotlin.reflect.KClass

/** JSON conversion extensions expect: kotlinx first, Jackson as fallback. */
@OptIn(InternalAPI::class, kotlinx.serialization.InternalSerializationApi::class)
object AppUtils {
    fun Any.toJson(): String {
        if (this is String) return this
        return toJsonLiteral()
    }

    @InternalAPI
    fun Any.toJsonLiteral(): String {
        val serializer = runCatching { this::class.serializerOrNull() }.getOrNull()
        if (serializer != null) {
            try {
                @Suppress("UNCHECKED_CAST")
                return json.encodeToString(serializer as KSerializer<Any>, this)
            } catch (e: SerializationException) {
                logError(e)
            }
        }
        return mapper.writeValueAsString(this)
    }

    @InternalAPI
    fun <T : Any> parseJson(value: String, kClass: KClass<T>): T {
        val serializer = runCatching { kClass.serializerOrNull() }.getOrNull()
        if (serializer != null) {
            try {
                return json.decodeFromString(serializer, value)
            } catch (e: SerializationException) {
                logError(e)
            }
        }
        return mapper.readValue(value, kClass.java)
    }

    inline fun <reified T : Any> parseJson(value: String): T {
        val serializer = runCatching { serializer<T>() }.getOrNull()
        if (serializer != null) {
            try {
                return json.decodeFromString(serializer, value)
            } catch (e: SerializationException) {
                logError(e)
            } catch (_: Throwable) {
                // Fall through to Jackson below.
            }
        }
        return mapper.readValue(value)
    }

    inline fun <reified T> tryParseJson(value: String?): T? {
        return try {
            parseJson(value ?: return null)
        } catch (_: Exception) {
            null
        }
    }
}
