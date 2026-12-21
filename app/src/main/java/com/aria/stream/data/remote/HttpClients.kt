package com.aria.stream.data.remote

import android.util.Log
import com.aria.stream.BuildConfig
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * The app's single OkHttp client: one connection pool, one dispatcher and one
 * thread pool for TMDB, MovieBox and everything else.
 *
 * A call that needs to wait longer asks for a derived client with
 * [withReadTimeout] instead of building its own, so the shared pool survives.
 */
object HttpClients {

    private const val CONNECT_SECONDS = 15L
    private const val READ_SECONDS = 20L
    private const val TMDB_CALL_SECONDS = 20L

    private val debugLogInterceptor = Interceptor { chain ->
        val request = chain.request()
        val response = chain.proceed(request)
        if (BuildConfig.DEBUG) {
            Log.d("Http", "${request.method} ${request.url} -> ${response.code}")
        }
        response
    }

    /**
     * A socket cannot answer when the phone has no network, so waiting for it is
     * pure delay: the call fails here at once with the offline line instead of
     * sitting through a 15 s connect and a 20 s read.
     *
     * It never refuses outright: [com.aria.stream.utils.NetworkMonitor.attemptAllowed]
     * lets one real attempt through every half minute and always lets a retry
     * through, so a VPN or a hotspot that the system cannot validate does not
     * leave the app blank.
     */
    private val offlineGuard = Interceptor { chain ->
        if (!com.aria.stream.utils.NetworkMonitor.attemptAllowed()) {
            throw com.aria.stream.utils.NoNetworkException()
        }
        chain.proceed(chain.request())
    }

    /**
     * Plain client, no offline gate: posters, stills and avatars go through here.
     * An image that fails leaves the fallback drawable, which is the right answer
     * for an image; it must never be refused before it is even tried.
     */
    val base: OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(debugLogInterceptor)
        .connectTimeout(CONNECT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(READ_SECONDS, TimeUnit.SECONDS)
        .build()

    /** Everything the app fetches as data: gated, so a dead network fails fast. */
    val gated: OkHttpClient = base.newBuilder()
        .addInterceptor(offlineGuard)
        .build()

    /**
     * TMDB only: the whole call is bounded, connect and read included. A link
     * that trickles can hold a connect and a read back to back, which is how the
     * home screen ended up sitting for half a minute.
     *
     * Deliberately not on [base]: the Stremio and AniApi clients derive from it,
     * and a call cut in the middle there would kill stream resolution.
     */
    val tmdb: OkHttpClient = gated.newBuilder()
        .callTimeout(TMDB_CALL_SECONDS, TimeUnit.SECONDS)
        .build()

    /**
     * Same pool, but every phase is bounded, including the whole call. Used by
     * sources that can sit on a blocked or unreachable host: without a call
     * timeout a dead address costs one connect timeout per resolved IP, and a
     * screen that waits on it never learns anything.
     */
    fun withTimeouts(
        connectSeconds: Long,
        readSeconds: Long,
        callSeconds: Long
    ): OkHttpClient = gated.newBuilder()
        .connectTimeout(connectSeconds, TimeUnit.SECONDS)
        .readTimeout(readSeconds, TimeUnit.SECONDS)
        .callTimeout(callSeconds, TimeUnit.SECONDS)
        .build()

    /** Same pool, longer read timeout, for the rare slow call. */
    fun withReadTimeout(seconds: Long): OkHttpClient =
        if (seconds == READ_SECONDS) gated
        else gated.newBuilder().readTimeout(seconds, TimeUnit.SECONDS).build()
}
