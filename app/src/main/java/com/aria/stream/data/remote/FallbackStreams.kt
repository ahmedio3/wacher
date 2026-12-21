package com.aria.stream.data.remote

import android.content.Context
import com.aria.stream.BuildConfig
import com.aria.stream.data.remote.aniapi.AniApiSource
import com.aria.stream.data.remote.moviebox.models.VideoFile
import com.aria.stream.data.remote.stremio.StremioAddon
import com.aria.stream.data.remote.stremio.StremioSources
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The automatic way out when MovieBox gives no links.
 *
 * MovieBox's upstream stopped handing resources to guest clients
 * (hasResource=false, empty streams/downloads for every title, verified
 * 2026-12-21), so a MovieBox failure is no longer a dead end: anime goes
 * Animeify -> HiAnime -> Stremio, everything else goes Stremio. The
 * player keeps its own inline copy of this chain because it also owns
 * the ambiguous-match sheet; the download sheet resolves through here.
 */
object FallbackStreams {

    /** What a title search on TMDB found, for titles that arrived via MovieBox. */
    data class TmdbLookup(
        val tmdbId: Int,
        val isAnime: Boolean,
        val titles: List<String>
    )

    data class Resolved(
        val origin: String,
        val files: List<VideoFile>,
        val note: String? = null
    )

    /**
     * MovieBox ids are not TMDB ids, and Stremio keys on TMDB. One search
     * by title (exact name of the right type first) plus one details call
     * also settles whether the title is anime, which picks the chain.
     */
    suspend fun lookupTmdb(title: String, isTv: Boolean): TmdbLookup? =
        withContext(Dispatchers.IO) {
            val clean = title.split("-").first().trim()
                .replace("\\s*\\([^)]*\\)\\s*".toRegex(), "")
            if (clean.isBlank()) return@withContext null
            val service = RetrofitClient.tmdbService
            val results = runCatching {
                service.searchMulti(
                    apiKey = BuildConfig.TMDB_API_KEY,
                    query = clean,
                    language = "en"
                ).results.orEmpty()
            }.getOrNull().orEmpty()
            val wantedType = if (isTv) "tv" else "movie"
            val typed = results.filter { it.mediaType == wantedType }
            val pick = typed.firstOrNull {
                (it.title ?: it.name)?.equals(clean, ignoreCase = true) == true
            } ?: typed.firstOrNull() ?: return@withContext null

            if (isTv) {
                val details = runCatching {
                    service.getTvDetails(
                        tvId = pick.id,
                        apiKey = BuildConfig.TMDB_API_KEY,
                        language = "en"
                    )
                }.getOrNull()
                val isAnime = details?.genres.orEmpty().any { it.id == 16 } &&
                    (details?.originalLanguage == "ja" ||
                        details?.originCountry.orEmpty().contains("JP"))
                TmdbLookup(
                    tmdbId = pick.id,
                    isAnime = isAnime,
                    titles = listOfNotNull(
                        details?.originalName, details?.name, pick.name, clean
                    ).map { it.trim() }.filter { it.isNotBlank() }.distinct()
                )
            } else {
                val details = runCatching {
                    service.getMovieDetails(
                        movieId = pick.id,
                        apiKey = BuildConfig.TMDB_API_KEY,
                        language = "en"
                    )
                }.getOrNull()
                val isAnime = details?.genres.orEmpty().any { it.id == 16 } &&
                    (details?.originalLanguage == "ja" ||
                        details?.originCountry.orEmpty().contains("JP"))
                TmdbLookup(
                    tmdbId = pick.id,
                    isAnime = isAnime,
                    titles = listOfNotNull(
                        details?.originalTitle, details?.title, pick.title, clean
                    ).map { it.trim() }.filter { it.isNotBlank() }.distinct()
                )
            }
        }

    /**
     * One movie or one episode from the first alternative that answers.
     * [isAnime] null means unknown: the TMDB lookup decides, and if even
     * that fails the anime providers get a title-only try before giving up.
     */
    suspend fun resolve(
        context: Context,
        title: String,
        tmdbId: Int?,
        isAnime: Boolean?,
        isTv: Boolean,
        season: Int,
        episode: Int
    ): Resolved {
        var effectiveTmdbId = tmdbId
        var effectiveAnime = isAnime
        var titles = listOf(title)
        if (effectiveTmdbId == null || effectiveAnime == null) {
            lookupTmdb(title, isTv)?.let { lookup ->
                if (effectiveTmdbId == null) effectiveTmdbId = lookup.tmdbId
                if (effectiveAnime == null) effectiveAnime = lookup.isAnime
                titles = (lookup.titles + title).distinct()
            }
        }

        val chain = when (effectiveAnime) {
            true -> listOf("animeify", "hianime", "stremio")
            false -> listOf("stremio")
            // Unknown and unfindable on TMDB: a title-only anime try is
            // still better than a dead end while MovieBox is down.
            null -> listOf("animeify", "hianime", "stremio")
        }

        var note: String? = null
        for (source in chain) {
            when (source) {
                "animeify", "hianime" -> {
                    val outcome = withTimeoutOrNull(70_000) {
                        runCatching {
                            AniApiSource.resolve(
                                context = context,
                                provider = source,
                                tmdbId = effectiveTmdbId,
                                titles = titles,
                                season = if (isTv) season else 0,
                                episode = if (isTv) episode else 0,
                                isTv = isTv
                            )
                        }.getOrNull()
                    }
                    when (outcome) {
                        is AniApiSource.Outcome.Files ->
                            if (outcome.files.isNotEmpty()) {
                                return Resolved(source, outcome.files)
                            }
                        is AniApiSource.Outcome.Ambiguous ->
                            note = "${AniApiSource.displayName(source)}: أكتر من نتيجة مطابقة"
                        is AniApiSource.Outcome.Failed -> note = outcome.reason
                        null -> note = "${AniApiSource.displayName(source)}: مفيش رد"
                    }
                }
                "stremio" -> {
                    val id = effectiveTmdbId
                    if (id == null) {
                        note = "Stremio: مفيش معرّف TMDB للعنصر ده"
                        continue
                    }
                    val files = resolveStremio(id, title, isTv, season, episode)
                    if (files.isNotEmpty()) return Resolved("stremio", files)
                    note = "Stremio: مفيش روابط للعنصر ده"
                }
            }
        }
        return Resolved("", emptyList(), note)
    }

    /**
     * A run of episodes for the download sheet's batch list. Stremio
     * answers per episode in parallel; the anime providers resolve one
     * episode at a time, so only the first is fetched for them.
     */
    suspend fun resolveEpisodes(
        context: Context,
        title: String,
        tmdbId: Int?,
        isAnime: Boolean?,
        season: Int,
        episodes: List<Int>
    ): Resolved {
        if (episodes.size <= 1) {
            return resolve(
                context, title, tmdbId, isAnime,
                isTv = true, season = season, episode = episodes.firstOrNull() ?: 1
            )
        }
        var effectiveTmdbId = tmdbId
        var effectiveAnime = isAnime
        if (effectiveTmdbId == null || effectiveAnime == null) {
            lookupTmdb(title, isTv = true)?.let { lookup ->
                if (effectiveTmdbId == null) effectiveTmdbId = lookup.tmdbId
                if (effectiveAnime == null) effectiveAnime = lookup.isAnime
            }
        }
        if (effectiveAnime == true || effectiveTmdbId == null) {
            return resolve(
                context, title, effectiveTmdbId, effectiveAnime,
                isTv = true, season = season, episode = episodes.first()
            )
        }
        val id = effectiveTmdbId!!
        val files = coroutineScope {
            episodes.map { episode ->
                async(Dispatchers.IO) {
                    resolveStremio(id, title, isTv = true, season, episode)
                }
            }.awaitAll().flatten()
        }
        return if (files.isNotEmpty()) {
            Resolved("stremio", files)
        } else {
            Resolved("", emptyList(), "Stremio: مفيش روابط للحلقات دي")
        }
    }

    private suspend fun resolveStremio(
        tmdbId: Int,
        title: String,
        isTv: Boolean,
        season: Int,
        episode: Int
    ): List<VideoFile> {
        val sourced = withTimeoutOrNull(15_000) {
            runCatching {
                if (isTv) {
                    StremioSources.resolve(
                        "series",
                        "tmdb:$tmdbId:$season:$episode",
                        StremioSources.FAST,
                        title = title
                    ).getOrNull()
                } else {
                    StremioSources.resolve(
                        "movie",
                        "tmdb:$tmdbId",
                        StremioSources.FAST,
                        title = title
                    ).getOrNull()
                }
            }.getOrNull()
        } ?: return emptyList()
        // Subbed original first, dubs only when nothing else exists,
        // same policy as the player.
        val subbed = sourced.streams.filter { !it.isDub }
        val offered = if (subbed.isNotEmpty()) subbed else sourced.streams
        return offered.sortedBy { if (it.isDub) 1 else 0 }.map { stream ->
            StremioAddon.toVideoFile(
                stream = stream,
                season = if (isTv) season else 0,
                episode = if (isTv) episode else 0
            ).copy(
                sizeString = if (stream.isDub) "مدبلج" else stream.addonName
            )
        }
    }
}
