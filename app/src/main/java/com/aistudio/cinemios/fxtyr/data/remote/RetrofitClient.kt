package com.aistudio.cinemios.fxtyr.data.remote

import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.util.concurrent.TimeUnit

object RetrofitClient {
    val tmdbService: TmdbService by lazy {
        Retrofit.Builder()
            .baseUrl("https://api.themoviedb.org/3/")
            .client(HttpClients.base)
            .addConverterFactory(MoshiConverterFactory.create())
            .build()
            .create(TmdbService::class.java)
    }
}
