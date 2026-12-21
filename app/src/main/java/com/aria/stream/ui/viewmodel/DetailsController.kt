package com.aria.stream.ui.viewmodel

import com.aria.stream.utils.userMessageFor
import com.aria.stream.data.remote.*
import com.aria.stream.data.repository.MovieRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** TMDB movie/TV/season details, ratings, similar and recommendations (cached per id). Owned by [MovieViewModel]. */
class DetailsController(
    private val repository: MovieRepository,
    private val scope: CoroutineScope,
    private val currentLang: () -> String
) {

    private companion object {
        /** How many ids each per-id cache keeps before the oldest fall off. */
        const val CACHE_LIMIT = 30
    }

    /**
     * Every one of these caches is keyed by a TMDB id and lives for the whole
     * session. Without a ceiling, browsing all evening kept every poster row,
     * cast list and season of every title that had been opened. The oldest
     * entries fall off instead.
     */
    private fun <K, V> Map<K, V>.capped(limit: Int = CACHE_LIMIT): Map<K, V> =
        if (size <= limit) this else entries.toList().takeLast(limit).associate { it.key to it.value }

    // Cache details states to prevent redundant network calls when reloading
    private val _movieDetails = MutableStateFlow<Map<Int, RequestState<TmdbMovieDetails>>>(emptyMap())
    val movieDetails: StateFlow<Map<Int, RequestState<TmdbMovieDetails>>> = _movieDetails.asStateFlow()

    private val _tvDetails = MutableStateFlow<Map<Int, RequestState<TmdbTvDetails>>>(emptyMap())
    val tvDetails: StateFlow<Map<Int, RequestState<TmdbTvDetails>>> = _tvDetails.asStateFlow()

    private val _seasonDetails = MutableStateFlow<Map<String, RequestState<TmdbSeasonDetails>>>(emptyMap())
    val seasonDetails: StateFlow<Map<String, RequestState<TmdbSeasonDetails>>> = _seasonDetails.asStateFlow()

    private val _movieCertifications = MutableStateFlow<Map<Int, RequestState<String>>>(emptyMap())
    val movieCertifications: StateFlow<Map<Int, RequestState<String>>> = _movieCertifications.asStateFlow()

    private val _tvContentRatings = MutableStateFlow<Map<Int, RequestState<String>>>(emptyMap())
    val tvContentRatings: StateFlow<Map<Int, RequestState<String>>> = _tvContentRatings.asStateFlow()

    private val _movieSimilar = MutableStateFlow<Map<Int, RequestState<List<TmdbMediaItem>>>>(emptyMap())
    val movieSimilar: StateFlow<Map<Int, RequestState<List<TmdbMediaItem>>>> = _movieSimilar.asStateFlow()

    private val _movieRecommendations = MutableStateFlow<Map<Int, RequestState<List<TmdbMediaItem>>>>(emptyMap())
    val movieRecommendations: StateFlow<Map<Int, RequestState<List<TmdbMediaItem>>>> = _movieRecommendations.asStateFlow()

    private val _tvSimilar = MutableStateFlow<Map<Int, RequestState<List<TmdbMediaItem>>>>(emptyMap())
    val tvSimilar: StateFlow<Map<Int, RequestState<List<TmdbMediaItem>>>> = _tvSimilar.asStateFlow()

    private val _tvRecommendations = MutableStateFlow<Map<Int, RequestState<List<TmdbMediaItem>>>>(emptyMap())
    val tvRecommendations: StateFlow<Map<Int, RequestState<List<TmdbMediaItem>>>> = _tvRecommendations.asStateFlow()

    fun fetchMovieDetails(movieId: Int) {
        if (_movieDetails.value.containsKey(movieId) && _movieDetails.value[movieId] is RequestState.Success) return
        
        scope.launch {
            val currentMap = _movieDetails.value.toMutableMap()
            currentMap[movieId] = RequestState.Loading
            _movieDetails.value = currentMap.capped()
            markRecommendationsLoading(movieId, isTv = false)

            try {
                val details = repository.getMovieDetails(movieId, currentLang())
                val updatedMap = _movieDetails.value.toMutableMap()
                updatedMap[movieId] = RequestState.Success(details)
                _movieDetails.value = updatedMap.capped()
                publishMovieRecommendations(movieId, details)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException &&
                    e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                val updatedMap = _movieDetails.value.toMutableMap()
                updatedMap[movieId] = RequestState.Error(userMessageFor(e, "فشل تحميل تفاصيل الفيلم"))
                _movieDetails.value = updatedMap.capped()
                markRecommendationsFailed(movieId, isTv = false)
            }
        }
    }

    fun fetchTvDetails(tvId: Int) {
        if (_tvDetails.value.containsKey(tvId) && _tvDetails.value[tvId] is RequestState.Success) return

        scope.launch {
            val currentMap = _tvDetails.value.toMutableMap()
            currentMap[tvId] = RequestState.Loading
            _tvDetails.value = currentMap.capped()
            markRecommendationsLoading(tvId, isTv = true)

            try {
                val details = repository.getTvDetails(tvId, currentLang())
                val updatedMap = _tvDetails.value.toMutableMap()
                updatedMap[tvId] = RequestState.Success(details)
                _tvDetails.value = updatedMap.capped()
                publishTvRecommendations(tvId, details)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException &&
                    e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                val updatedMap = _tvDetails.value.toMutableMap()
                updatedMap[tvId] = RequestState.Error(userMessageFor(e, "فشل تحميل تفاصيل المسلسل"))
                _tvDetails.value = updatedMap.capped()
                markRecommendationsFailed(tvId, isTv = true)
            }
        }
    }

    fun fetchSeasonDetails(tvId: Int, seasonNumber: Int) {        val key = "$tvId-$seasonNumber"
        if (_seasonDetails.value.containsKey(key) && _seasonDetails.value[key] is RequestState.Success) return

        scope.launch {
            val currentMap = _seasonDetails.value.toMutableMap()
            currentMap[key] = RequestState.Loading
            _seasonDetails.value = currentMap.capped()

            try {
                val details = repository.getSeasonDetails(tvId, seasonNumber, currentLang())
                val updatedMap = _seasonDetails.value.toMutableMap()
                updatedMap[key] = RequestState.Success(details)
                _seasonDetails.value = updatedMap.capped()
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException &&
                    e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                val updatedMap = _seasonDetails.value.toMutableMap()
                updatedMap[key] = RequestState.Error(userMessageFor(e, "فشل تحميل تفاصيل الموسم"))
                _seasonDetails.value = updatedMap.capped()
            }
        }
    }

    fun fetchMovieCertification(movieId: Int) {
        if (_movieCertifications.value.containsKey(movieId) && _movieCertifications.value[movieId] is RequestState.Success) return
        scope.launch {
            val currentMap = _movieCertifications.value.toMutableMap()
            currentMap[movieId] = RequestState.Loading
            _movieCertifications.value = currentMap.capped()
            try {
                val response = repository.getMovieReleaseDates(movieId)
                val usCert = response.results
                    ?.firstOrNull { it.iso31661 == "US" }
                    ?.releaseDates
                    ?.firstOrNull { !it.certification.isNullOrEmpty() }
                    ?.certification
                val updatedMap = _movieCertifications.value.toMutableMap()
                updatedMap[movieId] = if (usCert != null) RequestState.Success(usCert)
                    else RequestState.Error("No certification")
                _movieCertifications.value = updatedMap.capped()
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException &&
                    e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                val updatedMap = _movieCertifications.value.toMutableMap()
                updatedMap[movieId] = RequestState.Error(userMessageFor(e, "فشل"))
                _movieCertifications.value = updatedMap.capped()
            }
        }
    }

    fun fetchTvContentRating(tvId: Int) {
        if (_tvContentRatings.value.containsKey(tvId) && _tvContentRatings.value[tvId] is RequestState.Success) return
        scope.launch {
            val currentMap = _tvContentRatings.value.toMutableMap()
            currentMap[tvId] = RequestState.Loading
            _tvContentRatings.value = currentMap.capped()
            try {
                val response = repository.getTvContentRatings(tvId)
                val usRating = response.results?.firstOrNull { it.iso31661 == "US" }?.rating
                val updatedMap = _tvContentRatings.value.toMutableMap()
                updatedMap[tvId] = if (usRating != null) RequestState.Success(usRating)
                    else RequestState.Error("No rating")
                _tvContentRatings.value = updatedMap.capped()
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException &&
                    e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                val updatedMap = _tvContentRatings.value.toMutableMap()
                updatedMap[tvId] = RequestState.Error(userMessageFor(e, "فشل"))
                _tvContentRatings.value = updatedMap.capped()
            }
        }
    }

    fun fetchMovieSimilar(movieId: Int) {
        if (_movieSimilar.value.containsKey(movieId) && _movieSimilar.value[movieId] is RequestState.Success) return
        scope.launch {
            val currentMap = _movieSimilar.value.toMutableMap()
            currentMap[movieId] = RequestState.Loading
            _movieSimilar.value = currentMap.capped()
            try {
                val response = repository.getMovieSimilar(movieId, language = currentLang())
                val list = response.results?.filter { !it.posterPath.isNullOrEmpty() } ?: emptyList()
                val updatedMap = _movieSimilar.value.toMutableMap()
                updatedMap[movieId] = if (list.isNotEmpty()) RequestState.Success(list)
                    else RequestState.Error("No similar")
                _movieSimilar.value = updatedMap.capped()
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException &&
                    e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                val updatedMap = _movieSimilar.value.toMutableMap()
                updatedMap[movieId] = RequestState.Error(userMessageFor(e, "فشل"))
                _movieSimilar.value = updatedMap.capped()
            }
        }
    }

    fun fetchMovieRecommendations(movieId: Int) {
        if (_movieRecommendations.value.containsKey(movieId) && _movieRecommendations.value[movieId] is RequestState.Success) return
        scope.launch {
            val currentMap = _movieRecommendations.value.toMutableMap()
            currentMap[movieId] = RequestState.Loading
            _movieRecommendations.value = currentMap.capped()
            try {
                val response = repository.getMovieRecommendations(movieId, language = currentLang())
                val list = response.results?.filter { !it.posterPath.isNullOrEmpty() } ?: emptyList()
                val updatedMap = _movieRecommendations.value.toMutableMap()
                updatedMap[movieId] = if (list.isNotEmpty()) RequestState.Success(list)
                    else RequestState.Error("No recommendations")
                _movieRecommendations.value = updatedMap.capped()
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException &&
                    e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                val updatedMap = _movieRecommendations.value.toMutableMap()
                updatedMap[movieId] = RequestState.Error(userMessageFor(e, "فشل"))
                _movieRecommendations.value = updatedMap.capped()
            }
        }
    }

    fun fetchTvSimilar(tvId: Int) {
        if (_tvSimilar.value.containsKey(tvId) && _tvSimilar.value[tvId] is RequestState.Success) return
        scope.launch {
            val currentMap = _tvSimilar.value.toMutableMap()
            currentMap[tvId] = RequestState.Loading
            _tvSimilar.value = currentMap.capped()
            try {
                val response = repository.getTvSimilar(tvId, language = currentLang())
                val list = response.results?.filter { !it.posterPath.isNullOrEmpty() } ?: emptyList()
                val updatedMap = _tvSimilar.value.toMutableMap()
                updatedMap[tvId] = if (list.isNotEmpty()) RequestState.Success(list)
                    else RequestState.Error("No similar")
                _tvSimilar.value = updatedMap.capped()
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException &&
                    e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                val updatedMap = _tvSimilar.value.toMutableMap()
                updatedMap[tvId] = RequestState.Error(userMessageFor(e, "فشل"))
                _tvSimilar.value = updatedMap.capped()
            }
        }
    }

    fun fetchTvRecommendations(tvId: Int) {
        if (_tvRecommendations.value.containsKey(tvId) && _tvRecommendations.value[tvId] is RequestState.Success) return
        scope.launch {
            val currentMap = _tvRecommendations.value.toMutableMap()
            currentMap[tvId] = RequestState.Loading
            _tvRecommendations.value = currentMap.capped()
            try {
                val response = repository.getTvRecommendations(tvId, language = currentLang())
                val list = response.results?.filter { !it.posterPath.isNullOrEmpty() } ?: emptyList()
                val updatedMap = _tvRecommendations.value.toMutableMap()
                updatedMap[tvId] = if (list.isNotEmpty()) RequestState.Success(list)
                    else RequestState.Error("No recommendations")
                _tvRecommendations.value = updatedMap.capped()
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException &&
                    e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                val updatedMap = _tvRecommendations.value.toMutableMap()
                updatedMap[tvId] = RequestState.Error(userMessageFor(e, "فشل"))
                _tvRecommendations.value = updatedMap.capped()
            }
        }
    }

    /**
     * The recommendations ride along with the details request, so opening the
     * recommendations page only needs a fetch when the details were never loaded.
     */
    /**
     * One more page of recommendations, for the "show more" button. The first page
     * arrives with the details call; every page after that is a separate request,
     * and TMDB serves them one page at a time.
     */
    suspend fun fetchRecommendationsPage(mediaId: Int, isTv: Boolean, page: Int): List<TmdbMediaItem> {
        return try {
            val response = if (isTv) {
                repository.getTvRecommendations(mediaId, language = currentLang(), page = page)
            } else {
                repository.getMovieRecommendations(mediaId, language = currentLang(), page = page)
            }
            response.results?.filter { !it.posterPath.isNullOrEmpty() } ?: emptyList()
        } catch (caught: Exception) {
            if (caught is kotlinx.coroutines.CancellationException &&
                caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
            emptyList()
        }
    }

    fun ensureRecommendations(mediaId: Int, isTv: Boolean) {
        if (isTv) {
            if (_tvRecommendations.value[mediaId] is RequestState.Success) return
            val details = _tvDetails.value[mediaId]
            if (details is RequestState.Success) {
                publishTvRecommendations(mediaId, details.data)
            } else {
                fetchTvDetails(mediaId)
            }
        } else {
            if (_movieRecommendations.value[mediaId] is RequestState.Success) return
            val details = _movieDetails.value[mediaId]
            if (details is RequestState.Success) {
                publishMovieRecommendations(mediaId, details.data)
            } else {
                fetchMovieDetails(mediaId)
            }
        }
    }

    private fun publishMovieRecommendations(movieId: Int, details: TmdbMovieDetails) {
        val list = details.recommendations?.results?.filter { !it.posterPath.isNullOrEmpty() } ?: emptyList()
        val map = _movieRecommendations.value.toMutableMap()
        map[movieId] = if (list.isNotEmpty()) RequestState.Success(list)
            else RequestState.Error("No recommendations")
        _movieRecommendations.value = map.capped()
    }

    private fun publishTvRecommendations(tvId: Int, details: TmdbTvDetails) {
        val list = details.recommendations?.results?.filter { !it.posterPath.isNullOrEmpty() } ?: emptyList()
        val map = _tvRecommendations.value.toMutableMap()
        map[tvId] = if (list.isNotEmpty()) RequestState.Success(list)
            else RequestState.Error("No recommendations")
        _tvRecommendations.value = map.capped()
    }

    private fun markRecommendationsLoading(mediaId: Int, isTv: Boolean) {
        if (isTv) {
            val map = _tvRecommendations.value.toMutableMap()
            map[mediaId] = RequestState.Loading
            _tvRecommendations.value = map.capped()
        } else {
            val map = _movieRecommendations.value.toMutableMap()
            map[mediaId] = RequestState.Loading
            _movieRecommendations.value = map.capped()
        }
    }

    private fun markRecommendationsFailed(mediaId: Int, isTv: Boolean) {
        if (isTv) {
            val map = _tvRecommendations.value.toMutableMap()
            map[mediaId] = RequestState.Error("فشل تحميل التوصيات")
            _tvRecommendations.value = map.capped()
        } else {
            val map = _movieRecommendations.value.toMutableMap()
            map[mediaId] = RequestState.Error("فشل تحميل التوصيات")
            _movieRecommendations.value = map.capped()
        }
    }

    /** Drops the language-dependent caches so they reload (used when the poster language changes). */
    fun clearLanguageCaches() {
        _movieDetails.value = emptyMap()
        _tvDetails.value = emptyMap()
        _seasonDetails.value = emptyMap()
        _movieSimilar.value = emptyMap()
        _movieRecommendations.value = emptyMap()
        _tvSimilar.value = emptyMap()
        _tvRecommendations.value = emptyMap()
    }
}
