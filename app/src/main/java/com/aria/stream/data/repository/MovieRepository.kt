package com.aria.stream.data.repository

import com.aria.stream.data.local.DownloadEntity
import com.aria.stream.data.local.EpisodeWatchStatusEntity
import com.aria.stream.data.local.MovieDao
import com.aria.stream.data.local.SeasonMetaEntity
import com.aria.stream.data.local.SubtitleDownloadEntity
import com.aria.stream.data.local.WatchlistEntity
import com.aria.stream.BuildConfig
import com.aria.stream.data.remote.*
import kotlinx.coroutines.flow.Flow

class MovieRepository(private val movieDao: MovieDao) {

    private val tmdbService = RetrofitClient.tmdbService

    // ---- WATCHLIST ----
    val watchlist: Flow<List<WatchlistEntity>> = movieDao.getWatchlist()

    suspend fun addToWatchlist(item: WatchlistEntity) {
        movieDao.insertWatchlist(item)
    }

    suspend fun softDeleteWatchlist(id: String, now: Long = System.currentTimeMillis()) {
        movieDao.softDeleteWatchlistById(id, now)
    }

    /** Removes the row outright; only for retiring a legacy bare-id row. */
    suspend fun hardDeleteWatchlist(id: String) {
        movieDao.deleteWatchlistById(id)
    }

    fun isItemInWatchlistFlow(id: String): Flow<WatchlistEntity?> {
        return movieDao.getWatchlistByIdFlow(id)
    }

    suspend fun isItemInWatchlist(id: String): Boolean {
        return movieDao.getWatchlistById(id)?.let { !it.isDeleted } ?: false
    }

    suspend fun getWatchlistById(id: String): WatchlistEntity? {
        return movieDao.getWatchlistById(id)
    }

    suspend fun getAllWatchlistItems(): List<WatchlistEntity> {
        return movieDao.getAllWatchlistItems()
    }

    // ---- DOWNLOADS ----
    val downloads: Flow<List<DownloadEntity>> = movieDao.getDownloads()

    suspend fun addDownload(item: DownloadEntity) {
        movieDao.insertDownload(item)
    }

    suspend fun removeDownload(id: String) {
        movieDao.deleteDownloadById(id)
    }

    suspend fun getDownload(id: String): DownloadEntity? {
        return movieDao.getDownloadById(id)
    }

    // ---- SUBTITLE DOWNLOADS ----
    val subtitleDownloads: Flow<List<SubtitleDownloadEntity>> = movieDao.getSubtitleDownloads()

    suspend fun addSubtitleDownload(item: SubtitleDownloadEntity) {
        movieDao.insertSubtitleDownload(item)
    }

    /** Inserts a row and, when requested, makes it the only selected subtitle for the episode. */
    suspend fun saveSubtitleDownload(item: SubtitleDownloadEntity) {
        movieDao.saveSelectedSubtitle(item)
    }

    suspend fun selectSubtitleDownload(id: String) {
        movieDao.selectSubtitleById(id)
    }

    /**
     * Room-first resolver: the explicit selection wins, then the newest row for
     * the same media/episode (covers downloads made before selection existed).
     */
    suspend fun getPlayableSubtitle(
        mediaId: String,
        tmdbId: String,
        season: Int,
        episode: Int
    ): SubtitleDownloadEntity? {
        if (mediaId.isNotBlank()) {
            movieDao.getSelectedSubtitleForMedia(mediaId)?.let { return it }
            movieDao.getLatestSubtitleForMedia(mediaId)?.let { return it }
        }
        if (tmdbId.isBlank()) return null
        movieDao.getSelectedSubtitleForEpisode(tmdbId, season, episode)?.let { return it }
        return movieDao.getLatestSubtitleForEpisode(tmdbId, season, episode)
    }

    suspend fun backfillSubtitleMediaId(id: String, mediaId: String) {
        movieDao.backfillSubtitleMediaId(id, mediaId)
    }

    suspend fun getSubtitleDownload(id: String): SubtitleDownloadEntity? {
        return movieDao.getSubtitleDownloadById(id)
    }

    suspend fun countSubtitlesForMedia(mediaId: String): Int {
        return movieDao.countSubtitlesForMedia(mediaId)
    }

    suspend fun countSubtitleRowsByPath(path: String): Int {
        return movieDao.countSubtitleRowsByPath(path)
    }

    suspend fun removeSubtitleDownload(id: String) {
        movieDao.deleteSubtitleDownload(id)
    }

    // ---- EPISODE WATCH STATUS ----
    suspend fun upsertEpisodeWatchStatus(item: EpisodeWatchStatusEntity) {
        movieDao.upsertEpisodeWatchStatus(item)
    }

    fun getEpisodeWatchStatusForSeason(tmdbId: String, season: Int): Flow<List<EpisodeWatchStatusEntity>> {
        return movieDao.getEpisodeWatchStatusForSeason(tmdbId, season)
    }

    suspend fun getEpisodeWatchStatus(tmdbId: String, season: Int, episode: Int): EpisodeWatchStatusEntity? {
        return movieDao.getEpisodeWatchStatus(tmdbId, season, episode)
    }

    fun getWatchedCountForTvShow(tmdbId: String): Flow<Int> {
        return movieDao.getWatchedCountForTvShow(tmdbId)
    }

    suspend fun getAllEpisodeWatchStatus(): List<EpisodeWatchStatusEntity> {
        return movieDao.getAllEpisodeWatchStatus()
    }

    suspend fun upsertEpisodeWatchStatusBatch(items: List<EpisodeWatchStatusEntity>) {
        movieDao.upsertEpisodeWatchStatusBatch(items)
    }

    // ---- REMOTE TMDB APIS ----
    suspend fun getPopularMovies(language: String = "en", page: Int = 1): TmdbSearchResponse {
        return tmdbService.getPopularMovies(apiKey = BuildConfig.TMDB_API_KEY, language = language, page = page)
    }

    suspend fun getPopularTvShows(language: String = "en", page: Int = 1): TmdbSearchResponse {
        return tmdbService.getPopularTv(apiKey = BuildConfig.TMDB_API_KEY, language = language, page = page)
    }

    suspend fun searchMulti(query: String, language: String = "en", page: Int = 1): TmdbSearchResponse {
        return tmdbService.searchMulti(apiKey = BuildConfig.TMDB_API_KEY, query = query, language = language, page = page)
    }

    suspend fun getMovieDetails(movieId: Int, language: String = "en"): TmdbMovieDetails {
        return tmdbService.getMovieDetails(movieId = movieId, apiKey = BuildConfig.TMDB_API_KEY, language = language)
    }

    suspend fun getTvDetails(tvId: Int, language: String = "en"): TmdbTvDetails {
        val details = tmdbService.getTvDetails(tvId = tvId, apiKey = BuildConfig.TMDB_API_KEY, language = language)
        // Cache season totals locally so the sheet works offline
        val now = System.currentTimeMillis()
        val metas = details.seasons
            ?.filter { it.seasonNumber > 0 }
            ?.map { s ->
                SeasonMetaEntity(
                    tmdbId = tvId,
                    seasonNumber = s.seasonNumber,
                    episodeCount = s.episodeCount ?: 0,
                    name = s.name ?: "الموسم ${s.seasonNumber}",
                    lastFetchedAt = now
                )
            }.orEmpty()
        if (metas.isNotEmpty()) movieDao.upsertSeasonMeta(metas)
        return details
    }

    suspend fun getSeasonDetails(tvId: Int, seasonNumber: Int, language: String = "en"): TmdbSeasonDetails {
        val details = tmdbService.getSeasonDetails(tvId = tvId, seasonNumber = seasonNumber, apiKey = BuildConfig.TMDB_API_KEY, language = language)
        movieDao.upsertSeasonMeta(
            listOf(
                SeasonMetaEntity(
                    tmdbId = tvId,
                    seasonNumber = seasonNumber,
                    episodeCount = details.episodes?.size ?: 0,
                    name = "الموسم $seasonNumber",
                    lastFetchedAt = System.currentTimeMillis()
                )
            )
        )
        return details
    }

    suspend fun getSeasonMeta(tvId: Int): List<SeasonMetaEntity> {
        return movieDao.getSeasonMeta(tvId)
    }

    suspend fun getMovieSimilar(movieId: Int, language: String = "en", page: Int = 1): TmdbSearchResponse {
        return tmdbService.getMovieSimilar(movieId, apiKey = BuildConfig.TMDB_API_KEY, language = language, page = page)
    }

    suspend fun getMovieRecommendations(movieId: Int, language: String = "en", page: Int = 1): TmdbSearchResponse {
        return tmdbService.getMovieRecommendations(movieId, apiKey = BuildConfig.TMDB_API_KEY, language = language, page = page)
    }

    suspend fun getTvSimilar(tvId: Int, language: String = "en", page: Int = 1): TmdbSearchResponse {
        return tmdbService.getTvSimilar(tvId, apiKey = BuildConfig.TMDB_API_KEY, language = language, page = page)
    }

    suspend fun getTvRecommendations(tvId: Int, language: String = "en", page: Int = 1): TmdbSearchResponse {
        return tmdbService.getTvRecommendations(tvId, apiKey = BuildConfig.TMDB_API_KEY, language = language, page = page)
    }

    suspend fun getMovieReleaseDates(movieId: Int): TmdbCertificationResponse {
        return tmdbService.getMovieReleaseDates(movieId, apiKey = BuildConfig.TMDB_API_KEY)
    }

    suspend fun getTvContentRatings(tvId: Int): TmdbContentRatingsResponse {
        return tmdbService.getTvContentRatings(tvId, apiKey = BuildConfig.TMDB_API_KEY)
    }

    suspend fun getTrendingMovies(language: String = "en", page: Int = 1): TmdbSearchResponse {
        return tmdbService.getTrendingMovies(apiKey = BuildConfig.TMDB_API_KEY, language = language, page = page)
    }

    suspend fun getTrendingTv(language: String = "en", page: Int = 1): TmdbSearchResponse {
        return tmdbService.getTrendingTv(apiKey = BuildConfig.TMDB_API_KEY, language = language, page = page)
    }

    suspend fun getTopRatedMovies(language: String = "en", page: Int = 1): TmdbSearchResponse {
        return tmdbService.getTopRatedMovies(apiKey = BuildConfig.TMDB_API_KEY, language = language, page = page)
    }

    suspend fun getTopRatedTv(language: String = "en", page: Int = 1): TmdbSearchResponse {
        return tmdbService.getTopRatedTv(apiKey = BuildConfig.TMDB_API_KEY, language = language, page = page)
    }

    suspend fun getNowPlayingMovies(language: String = "en", page: Int = 1): TmdbSearchResponse {
        return tmdbService.getNowPlayingMovies(apiKey = BuildConfig.TMDB_API_KEY, language = language, page = page)
    }

    suspend fun getOnTheAirTv(language: String = "en", page: Int = 1): TmdbSearchResponse {
        return tmdbService.getOnTheAirTv(apiKey = BuildConfig.TMDB_API_KEY, language = language, page = page)
    }
}
