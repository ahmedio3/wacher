package com.aria.stream.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Opening, recap and credits timings from TheIntroDB.
 *
 * Playback never waits on this: the lookup has a short budget of its own, a
 * failure is simply "no segments", and answers are kept for the session so
 * re-opening the same episode costs nothing.
 */
object SkipSegments {

    private const val TIMEOUT_MS = 5_000L
    private const val MAX_ENTRIES = 200

    private val cache = object : LinkedHashMap<String, IntroDbResponse>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, IntroDbResponse>?): Boolean =
            size > MAX_ENTRIES
    }

    suspend fun load(
        tmdbId: Int,
        isTv: Boolean,
        season: Int,
        episode: Int,
        durationMs: Long
    ): IntroDbResponse? = withContext(Dispatchers.IO) {
        if (tmdbId <= 0) return@withContext null
        val key = if (isTv) "$tmdbId-$season-$episode" else "$tmdbId-movie"
        synchronized(cache) { cache[key] }?.let { return@withContext it }
        val answer = try {
            withTimeoutOrNull(TIMEOUT_MS) {
                RetrofitClient.introDbService.media(
                    tmdbId = tmdbId,
                    season = if (isTv) season else null,
                    episode = if (isTv) episode else null,
                    durationMs = durationMs.takeIf { it > 1_000L }
                )
            }
        } catch (_: Exception) {
            null
        }
        if (answer != null) synchronized(cache) { cache[key] = answer }
        answer
    }
}
