package com.lagradost.cloudstream3

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

/** Parallel map extensions use to resolve many items at once. */
suspend fun <A, B> List<A>.amap(transform: suspend (A) -> B): List<B> =
    coroutineScope {
        map { async { transform(it) } }.awaitAll()
    }

/** Parallel map that drops failures instead of failing the whole list. */
suspend fun <A, B> List<A>.apmap(transform: suspend (A) -> B?): List<B> =
    coroutineScope {
        map {
            async {
                try {
                    transform(it)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Throwable) {
                    null
                }
            }
        }
            .awaitAll()
            .filterNotNull()
    }
