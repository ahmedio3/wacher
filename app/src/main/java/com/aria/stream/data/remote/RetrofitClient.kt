package com.aria.stream.data.remote

import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory

object RetrofitClient {
    /** TheIntroDB answers 403 to a request with no browser User-Agent. */
    private const val BROWSER_UA =
        "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/120.0.0.0 Mobile Safari/537.36"

    val tmdbService: TmdbService by lazy {
        Retrofit.Builder()
            .baseUrl("https://api.themoviedb.org/3/")
            .client(HttpClients.tmdb)
            .addConverterFactory(MoshiConverterFactory.create())
            .build()
            .create(TmdbService::class.java)
    }

    val introDbService: IntroDbService by lazy {
        val client = HttpClients.gated.newBuilder()
            .addInterceptor { chain ->
                chain.proceed(
                    chain.request().newBuilder()
                        .header("User-Agent", BROWSER_UA)
                        .header("Accept", "application/json")
                        .build()
                )
            }
            .build()
        Retrofit.Builder()
            .baseUrl("https://api.theintrodb.org/")
            .client(client)
            .addConverterFactory(MoshiConverterFactory.create())
            .build()
            .create(IntroDbService::class.java)
    }

    val aniSkipService: AniSkipService by lazy {
        Retrofit.Builder()
            .baseUrl("https://api.aniskip.com/")
            .client(HttpClients.gated)
            .addConverterFactory(MoshiConverterFactory.create())
            .build()
            .create(AniSkipService::class.java)
    }
}
