package com.aistudio.cinemios.fxtyr.data.remote

import android.util.Log
import com.aistudio.cinemios.fxtyr.BuildConfig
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

    private val debugLogInterceptor = Interceptor { chain ->
        val request = chain.request()
        val response = chain.proceed(request)
        if (BuildConfig.DEBUG) {
            Log.d("Http", "${request.method} ${request.url} -> ${response.code}")
        }
        response
    }

    val base: OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(debugLogInterceptor)
        .connectTimeout(CONNECT_SECONDS, TimeUnit.SECONDS)
        .readTimeout(READ_SECONDS, TimeUnit.SECONDS)
        .build()

    /** Same pool, longer read timeout, for the rare slow call. */
    fun withReadTimeout(seconds: Long): OkHttpClient =
        if (seconds == READ_SECONDS) base
        else base.newBuilder().readTimeout(seconds, TimeUnit.SECONDS).build()
}
