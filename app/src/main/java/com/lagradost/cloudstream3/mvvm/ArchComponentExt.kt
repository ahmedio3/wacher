package com.lagradost.cloudstream3.mvvm

import com.lagradost.cloudstream3.ErrorLoadingException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

const val DEBUG_EXCEPTION = "THIS IS A DEBUG EXCEPTION!"
const val DEBUG_PRINT = "DEBUG PRINT"

class DebugException(message: String) : Exception("$DEBUG_EXCEPTION\n$message")

fun logError(throwable: Throwable) {
    // android.util.Log is a stub in unit tests, so never let logging crash.
    runCatching {
        android.util.Log.d("ApiError", "safeApiCall: " + throwable.message, throwable)
    }.onFailure {
        System.err.println("ApiError: ${throwable.message}")
    }
}

fun <T> safe(apiCall: () -> T): T? = try {
    apiCall.invoke()
} catch (throwable: CancellationException) {
    throw throwable
} catch (throwable: Throwable) {
    logError(throwable)
    null
}

suspend fun <T> safeAsync(apiCall: suspend () -> T): T? = try {
    apiCall.invoke()
} catch (throwable: CancellationException) {
    throw throwable
} catch (throwable: Throwable) {
    logError(throwable)
    null
}

fun <T> normalSafeApiCall(apiCall: () -> T): T? = safe(apiCall)

suspend fun <T> suspendSafeApiCall(apiCall: suspend () -> T): T? = safeAsync(apiCall)

fun Throwable.getAllMessages(): String =
    (message ?: "") + (cause?.getAllMessages()?.let { "\n$it" } ?: "")

fun Throwable.getStackTracePretty(showMessage: Boolean = true): String {
    val prefix = if (showMessage) message?.let { "$it\n" } ?: "" else ""
    return prefix + stackTraceToString().lines()
        .mapNotNull { line ->
            val trimmed = line.trim()
            if (!trimmed.startsWith("at ")) return@mapNotNull null
            Regex("""\(([^)]+)\)$""").find(trimmed)?.groupValues?.get(1)
                ?.replace(":", " ")
        }
        .joinToString("\n")
}

sealed class Resource<out T> {
    data class Success<out T>(val value: T) : Resource<T>()
    data class Failure(
        val isNetworkError: Boolean,
        val errorString: String,
    ) : Resource<Nothing>()

    data class Loading(val url: String? = null) : Resource<Nothing>()

    companion object {
        fun <T> fromResult(result: Result<T>): Resource<T> {
            val value = result.getOrNull()
            return if (value != null) Success(value)
            else throwAbleToResource(
                result.exceptionOrNull() ?: Exception("this should not be possible")
            )
        }
    }
}

fun <T> safeFail(throwable: Throwable): Resource<T> =
    Resource.Failure(false, throwable.getStackTracePretty())

fun <T> throwAbleToResource(throwable: Throwable): Resource<T> = when (throwable) {
    is ErrorLoadingException -> Resource.Failure(true, throwable.message ?: "Error loading")
    is NotImplementedError -> Resource.Failure(false, "This operation is not implemented.")
    is CancellationException -> throwable.cause?.let { throwAbleToResource(it) }
        ?: safeFail(throwable)
    else -> safeFail(throwable)
}

suspend fun <T> safeApiCall(apiCall: suspend () -> T): Resource<T> = try {
    Resource.Success(apiCall.invoke())
} catch (throwable: CancellationException) {
    throw throwable
} catch (throwable: Throwable) {
    logError(throwable)
    throwAbleToResource(throwable)
}

fun CoroutineScope.launchSafe(
    context: CoroutineContext = EmptyCoroutineContext,
    start: kotlinx.coroutines.CoroutineStart = kotlinx.coroutines.CoroutineStart.DEFAULT,
    block: suspend CoroutineScope.() -> Unit,
): Job = launch(context, start) {
    try {
        block()
    } catch (throwable: CancellationException) {
        throw throwable
    } catch (throwable: Throwable) {
        logError(throwable)
    }
}
