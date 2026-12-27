package com.aria.stream.data.remote.moviebox.viewmodel

import com.aria.stream.utils.userMessageFor
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aria.stream.data.remote.moviebox.models.*
import com.aria.stream.data.remote.moviebox.repository.MovieBoxRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

import kotlinx.coroutines.withTimeout

sealed class MovieBoxState<out T> {
    object Idle : MovieBoxState<Nothing>()
    object Loading : MovieBoxState<Nothing>()
    data class Success<T>(val data: T) : MovieBoxState<T>()
    data class Error(val message: String) : MovieBoxState<Nothing>()
}

class MovieBoxViewModel(private val repository: MovieBoxRepository) : ViewModel() {

    private val _searchResults = MutableStateFlow<MovieBoxState<List<SearchResult>>>(MovieBoxState.Idle)
    val searchResults: StateFlow<MovieBoxState<List<SearchResult>>> = _searchResults

    private val _downloadLinks = MutableStateFlow<MovieBoxState<List<VideoFile>>>(MovieBoxState.Idle)
    val downloadLinks: StateFlow<MovieBoxState<List<VideoFile>>> = _downloadLinks

    // The in-flight links request. A new one cancels the old, so a slow
    // earlier response can never land on top of a newer request's links
    // (that is how a requested episode used to appear, then vanish).
    private var downloadLinksJob: Job? = null
    private var downloadLinksGeneration = 0

    private val _browseResults = MutableStateFlow<MovieBoxState<List<SearchResult>>>(MovieBoxState.Idle)
    val browseResults: StateFlow<MovieBoxState<List<SearchResult>>> = _browseResults

    private val _trendingResults = MutableStateFlow<MovieBoxState<List<SearchResult>>>(MovieBoxState.Idle)
    val trendingResults: StateFlow<MovieBoxState<List<SearchResult>>> = _trendingResults

    private val _randomResults = MutableStateFlow<MovieBoxState<List<SearchResult>>>(MovieBoxState.Idle)
    val randomResults: StateFlow<MovieBoxState<List<SearchResult>>> = _randomResults

    private val _itemDetails = MutableStateFlow<MovieBoxState<ItemDetailResult>>(MovieBoxState.Idle)
    val itemDetails: StateFlow<MovieBoxState<ItemDetailResult>> = _itemDetails

    fun search(keyword: String, language: String? = null) {
        viewModelScope.launch {
            _searchResults.value = MovieBoxState.Loading
            try {
                val result = withTimeout(30_000L) {
                    repository.search(keyword, language)
                }
                result
                    .onSuccess { _searchResults.value = MovieBoxState.Success(it) }
                    .onFailure { _searchResults.value = MovieBoxState.Error(userMessageFor(it)) }
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                _searchResults.value = MovieBoxState.Error("انتهت مهلة البحث. تحقق من شبكتك.")
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException &&
                    e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                _searchResults.value = MovieBoxState.Error(userMessageFor(e, "حدث خطأ غير معروف"))
            }
        }
    }

    fun getDownloadLinks(
        subjectId: String,
        resolution: Int? = null,
        season: Int? = null,
        episode: Int? = null,
        page: Int? = null,
        limit: Int? = null,
        forceRefresh: Boolean = false
    ) {
        downloadLinksJob?.cancel()
        val generation = ++downloadLinksGeneration
        _downloadLinks.value = MovieBoxState.Loading
        downloadLinksJob = viewModelScope.launch {
            try {
                val result = withTimeout(30_000L) {
                    repository.getDownloadLinks(subjectId, resolution, season, episode, page, limit, forceRefresh)
                }
                // A superseded request may still finish (the HTTP call is
                // blocking); its result must not replace the newer one.
                if (generation != downloadLinksGeneration) return@launch
                result
                    .onSuccess { _downloadLinks.value = MovieBoxState.Success(it) }
                    .onFailure { _downloadLinks.value = MovieBoxState.Error(userMessageFor(it)) }
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                if (generation == downloadLinksGeneration) {
                    _downloadLinks.value = MovieBoxState.Error("انتهت مهلة تحميل الروابط. تحقق من شبكتك.")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException &&
                    e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                if (generation == downloadLinksGeneration) {
                    _downloadLinks.value = MovieBoxState.Error(userMessageFor(e, "حدث خطأ غير معروف"))
                }
            }
        }
    }

    fun setDownloadLinks(links: List<VideoFile>) {
        downloadLinksJob?.cancel()
        downloadLinksGeneration++
        _downloadLinks.value = MovieBoxState.Success(links)
    }

    fun appendDownloadLinks(
        subjectId: String,
        resolution: Int? = null,
        season: Int? = null,
        page: Int? = null,
        limit: Int? = 10,
        onComplete: ((Boolean) -> Unit)? = null
    ) {
        // A season switch or a reopened sheet bumps the generation via
        // getDownloadLinks/setDownloadLinks; a slow page from before
        // that must not merge its links into the new state.
        val generation = downloadLinksGeneration
        viewModelScope.launch {
            try {
                val result = withTimeout(25_000L) {
                    repository.getDownloadLinks(subjectId, resolution, season, null, page, limit, forceRefresh = false)
                }
                if (generation != downloadLinksGeneration) return@launch
                result.onSuccess { newLinks ->
                    if (newLinks.isNotEmpty()) {
                        val current = (_downloadLinks.value as? MovieBoxState.Success)?.data ?: emptyList()
                        val merged = (current + newLinks).distinctBy { "${it.season}_${it.episode}_${it.resolution}" }
                        _downloadLinks.value = MovieBoxState.Success(merged)
                        onComplete?.invoke(true)
                    } else {
                        onComplete?.invoke(false)
                    }
                }.onFailure {
                    onComplete?.invoke(false)
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException &&
                    e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                onComplete?.invoke(false)
            }
        }
    }

    fun prependDownloadLinks(
        subjectId: String,
        resolution: Int? = null,
        season: Int? = null,
        page: Int? = null,
        limit: Int? = 10,
        onComplete: ((Boolean) -> Unit)? = null
    ) {
        // A season switch or a reopened sheet bumps the generation via
        // getDownloadLinks/setDownloadLinks; a slow page from before
        // that must not merge its links into the new state.
        val generation = downloadLinksGeneration
        viewModelScope.launch {
            try {
                val result = withTimeout(25_000L) {
                    repository.getDownloadLinks(subjectId, resolution, season, null, page, limit, forceRefresh = false)
                }
                if (generation != downloadLinksGeneration) return@launch
                result.onSuccess { newLinks ->
                    if (newLinks.isNotEmpty()) {
                        val current = (_downloadLinks.value as? MovieBoxState.Success)?.data ?: emptyList()
                        val merged = (newLinks + current).distinctBy { "${it.season}_${it.episode}_${it.resolution}" }
                        _downloadLinks.value = MovieBoxState.Success(merged)
                        onComplete?.invoke(true)
                    } else {
                        onComplete?.invoke(false)
                    }
                }.onFailure {
                    onComplete?.invoke(false)
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException &&
                    e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                onComplete?.invoke(false)
            }
        }
    }

    fun browse(genre: String? = null, type: String? = null, sort: String? = null, safeMode: Boolean? = null, limit: Int = 20) {
        viewModelScope.launch {
            _browseResults.value = MovieBoxState.Loading
            try {
                val result = withTimeout(30_000L) {
                    repository.browse(genre, type, sort, safeMode, limit)
                }
                result
                    .onSuccess { _browseResults.value = MovieBoxState.Success(it) }
                    .onFailure { _browseResults.value = MovieBoxState.Error(userMessageFor(it)) }
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                _browseResults.value = MovieBoxState.Error("انتهت مهلة التصفح. تحقق من شبكتك.")
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException &&
                    e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                _browseResults.value = MovieBoxState.Error(userMessageFor(e, "حدث خطأ غير معروف"))
            }
        }
    }

    fun trending(tab: String = "all", page: Int = 1, safeMode: Boolean = true, limit: Int = 12) {
        viewModelScope.launch {
            _trendingResults.value = MovieBoxState.Loading
            try {
                val result = withTimeout(30_000L) {
                    repository.trending(tab, page, safeMode, limit)
                }
                result
                    .onSuccess { _trendingResults.value = MovieBoxState.Success(it) }
                    .onFailure { _trendingResults.value = MovieBoxState.Error(userMessageFor(it)) }
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                _trendingResults.value = MovieBoxState.Error("انتهت مهلة تحميل الرائج. تحقق من شبكتك.")
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException &&
                    e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                _trendingResults.value = MovieBoxState.Error(userMessageFor(e, "حدث خطأ غير معروف"))
            }
        }
    }

    /** Season list for the download sheet: item_details with include_seasons=true. */
    suspend fun seasonsFor(subjectId: String): List<MovieBoxSeason> {
        return try {
            withTimeout(20_000L) { repository.itemDetails(subjectId, includeSeasons = true) }
                .getOrNull()
                ?.seasons
                ?.sortedBy { it.number }
                ?: emptyList()
        } catch (caught: Exception) {
            if (caught is kotlinx.coroutines.CancellationException &&
                caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
            emptyList()
        }
    }

    fun fetchItemDetails(subjectId: String) {
        viewModelScope.launch {
            _itemDetails.value = MovieBoxState.Loading
            try {
                val result = withTimeout(30_000L) {
                    repository.itemDetails(subjectId)
                }
                result
                    .onSuccess { _itemDetails.value = MovieBoxState.Success(it) }
                    .onFailure { _itemDetails.value = MovieBoxState.Error(userMessageFor(it)) }
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                _itemDetails.value = MovieBoxState.Error("انتهت مهلة تحميل التفاصيل. تحقق من شبكتك.")
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException &&
                    e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                _itemDetails.value = MovieBoxState.Error(userMessageFor(e, "حدث خطأ غير معروف"))
            }
        }
    }

    fun randomContent(type: String? = null, safeMode: Boolean? = null, limit: Int = 1) {
        viewModelScope.launch {
            _randomResults.value = MovieBoxState.Loading
            try {
                val result = withTimeout(30_000L) {
                    repository.randomContent(type, safeMode, limit)
                }
                result
                    .onSuccess { _randomResults.value = MovieBoxState.Success(it) }
                    .onFailure { _randomResults.value = MovieBoxState.Error(userMessageFor(it)) }
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                _randomResults.value = MovieBoxState.Error("انتهت مهلة تحميل العشوائي. تحقق من شبكتك.")
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException &&
                    e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                _randomResults.value = MovieBoxState.Error(userMessageFor(e, "حدث خطأ غير معروف"))
            }
        }
    }
}
