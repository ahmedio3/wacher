package com.aistudio.cinemios.fxtyr.data.remote

import com.aistudio.cinemios.fxtyr.BuildConfig
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import android.util.Log
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.util.concurrent.TimeUnit

object RetrofitClient {
    /**
     * Debug-only request log. The okhttp logging-interceptor library is not on
     * the classpath any more, so the release APK carries no logging code at all.
     */
    private val loggingInterceptor = Interceptor { chain ->
        val request = chain.request()
        val response: Response = chain.proceed(request)
        if (BuildConfig.DEBUG) {
            Log.d("RetrofitClient", "${request.method} ${request.url} -> ${response.code}")
        }
        response
    }

    private val okHttpClient = OkHttpClient.Builder()
        .addInterceptor(loggingInterceptor)
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    val tmdbService: TmdbService by lazy {
        Retrofit.Builder()
            .baseUrl("https://api.themoviedb.org/3/")
            .client(okHttpClient)
            .addConverterFactory(MoshiConverterFactory.create())
            .build()
            .create(TmdbService::class.java)
    }
}
