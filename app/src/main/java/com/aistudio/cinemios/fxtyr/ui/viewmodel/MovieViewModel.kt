package com.aistudio.cinemios.fxtyr.ui.viewmodel

import android.app.Application
import android.widget.Toast
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.aistudio.cinemios.fxtyr.data.local.ContinueWatchingItem
import com.aistudio.cinemios.fxtyr.data.local.DownloadEntity
import com.aistudio.cinemios.fxtyr.data.local.EpisodeWatchStatusEntity
import com.aistudio.cinemios.fxtyr.data.local.MovieDatabase
import com.aistudio.cinemios.fxtyr.data.local.RecentViewedItem
import com.aistudio.cinemios.fxtyr.data.local.SubtitleDownloadEntity
import com.aistudio.cinemios.fxtyr.data.local.WatchlistEntity
import com.aistudio.cinemios.fxtyr.data.remote.*
import com.aistudio.cinemios.fxtyr.data.repository.MovieRepository
import com.aistudio.cinemios.fxtyr.data.remote.moviebox.models.*
import com.aistudio.cinemios.fxtyr.data.remote.moviebox.repository.MovieBoxRepository
import com.aistudio.cinemios.fxtyr.subscription.PremiumFeature
import com.aistudio.cinemios.fxtyr.subscription.PremiumFeatureAccess
import com.aistudio.cinemios.fxtyr.subscription.SubscriptionManager
import com.aistudio.cinemios.fxtyr.subscription.SubscriptionPlan
import com.aistudio.cinemios.fxtyr.subscription.SubscriptionState
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URI
import java.util.concurrent.ConcurrentHashMap

data class SubtitleBatchGroup(
    val batchId: String,
    val title: String,
    val fileName: String,
    val tmdbId: String,
    val mediaType: String,
    val count: Int,
    val items: List<SubtitleDownloadEntity>
)

sealed interface RequestState<out T> {
    object Idle : RequestState<Nothing>
    object Loading : RequestState<Nothing>
    data class Success<out T>(val data: T) : RequestState<T>
    data class Error(val message: String) : RequestState<Nothing>
}

class MovieViewModel(
    application: Application,
    val movieBoxRepository: MovieBoxRepository
) : AndroidViewModel(application) {

    private val repository: MovieRepository

    // Settings Configuration
    private val sharedPrefs = application.getSharedPreferences("watchera_prefs", android.content.Context.MODE_PRIVATE)

    // seePlus subscription (persisted locally per signed-in user, simulated payment)
    private val subscriptionManager = SubscriptionManager(sharedPrefs) {
        FirebaseAuth.getInstance().currentUser?.uid
    }
    val subscriptionState: StateFlow<SubscriptionState> = subscriptionManager.state

    private val subscriptionAuthListener = FirebaseAuth.AuthStateListener {
        subscriptionManager.refresh()
    }

    // Arabic vs English posters
    private val _isArabicPosters = MutableStateFlow(sharedPrefs.getBoolean("arabic_posters", false))
    val isArabicPosters: StateFlow<Boolean> = _isArabicPosters.asStateFlow()

    // Default watch status (used by tap in DetailScreen)
    private val _defaultWatchStatus = MutableStateFlow(sharedPrefs.getString("default_watch_status", "PLAN_TO_WATCH") ?: "PLAN_TO_WATCH")
    val defaultWatchStatus: StateFlow<String> = _defaultWatchStatus.asStateFlow()

    fun setDefaultWatchStatus(status: String) {
        sharedPrefs.edit().putString("default_watch_status", status).apply()
        _defaultWatchStatus.value = status
    }

    // Dark mode toggle
    private val _isDarkMode = MutableStateFlow(sharedPrefs.getBoolean("dark_mode", false))
    val isDarkMode: StateFlow<Boolean> = _isDarkMode.asStateFlow()

    fun setDarkMode(enabled: Boolean) {
        sharedPrefs.edit().putBoolean("dark_mode", enabled).apply()
        _isDarkMode.value = enabled
    }

    fun refreshSubscription() {
        subscriptionManager.refresh()
    }

    fun activateSubscription(plan: SubscriptionPlan, pin: String): Boolean =
        subscriptionManager.activate(plan, pin)

    fun cancelSubscription() {
        subscriptionManager.cancel()
    }

    fun setSubscriptionAutoRenew(enabled: Boolean) {
        subscriptionManager.setAutoRenew(enabled)
    }

    /**
     * Future seePlus gating entry point.
     * Premium-only features also require a signed-in account.
     * Every PremiumFeature.requiresPremium flag is currently false, so all
     * existing features stay available to everyone.
     */
    fun isPremiumFeatureUnlocked(feature: PremiumFeature): Boolean {
        if (feature.requiresPremium && FirebaseAuth.getInstance().currentUser == null) {
            return false
        }
        return PremiumFeatureAccess.isUnlocked(feature, subscriptionManager.state.value)
    }

    fun setArabicPosters(enabled: Boolean) {
        sharedPrefs.edit().putBoolean("arabic_posters", enabled).apply()
        _isArabicPosters.value = enabled
        // Clear detail caches so they refresh with new language
        _movieDetails.value = emptyMap()
        _tvDetails.value = emptyMap()
        _seasonDetails.value = emptyMap()
        _movieSimilar.value = emptyMap()
        _movieRecommendations.value = emptyMap()
        _tvSimilar.value = emptyMap()
        _tvRecommendations.value = emptyMap()
        if (_searchQuery.value.isNotBlank()) performSearch(_searchQuery.value, saveToHistory = false)
        // The curated MovieBox rails are language-dependent; invalidate them so
        // the dedicated screen reloads with the new language on its next visit.
        _homeSections.value = RequestState.Idle
        fetchHomeContent()
    }

    private val currentLang: String get() = if (_isArabicPosters.value) "ar" else "en"

    // Reactively observe local database Watchlist and Downloads
    val watchlist: StateFlow<List<WatchlistEntity>>
    val downloads: StateFlow<List<DownloadEntity>>
    val subtitleDownloads: StateFlow<List<SubtitleDownloadEntity>>
    val subtitleBatchGroups: StateFlow<List<SubtitleBatchGroup>>

    // Episode watch tracking — MUST cache to prevent infinite recomposition loop
    private val episodeStatusMap = mutableMapOf<String, StateFlow<List<EpisodeWatchStatusEntity>>>()
    fun getEpisodeWatchStatusForSeason(tmdbId: String, season: Int): StateFlow<List<EpisodeWatchStatusEntity>> {
        val key = "$tmdbId-$season"
        return episodeStatusMap.getOrPut(key) {
            repository.getEpisodeWatchStatusForSeason(tmdbId, season)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
        }
    }

    val watchedCountMap = mutableMapOf<String, StateFlow<Int>>()
    fun getWatchedCountForTvShow(tmdbId: String): StateFlow<Int> {
        return watchedCountMap.getOrPut(tmdbId) {
            repository.getWatchedCountForTvShow(tmdbId)
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)
        }
    }

    // Search query and results State
    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _searchResults = MutableStateFlow<RequestState<List<TmdbMediaItem>>>(RequestState.Idle)
    val searchResults: StateFlow<RequestState<List<TmdbMediaItem>>> = _searchResults.asStateFlow()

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

    private val _trendingMovies = MutableStateFlow<RequestState<List<TmdbMediaItem>>>(RequestState.Idle)
    val trendingMovies: StateFlow<RequestState<List<TmdbMediaItem>>> = _trendingMovies.asStateFlow()

    private val _trendingTv = MutableStateFlow<RequestState<List<TmdbMediaItem>>>(RequestState.Idle)
    val trendingTv: StateFlow<RequestState<List<TmdbMediaItem>>> = _trendingTv.asStateFlow()

    private val _downloadErrorDetails = MutableStateFlow<String?>(null)
    val downloadErrorDetails: StateFlow<String?> = _downloadErrorDetails.asStateFlow()

    private val _showDownloadErrorDialog = MutableStateFlow(false)
    val showDownloadErrorDialog: StateFlow<Boolean> = _showDownloadErrorDialog.asStateFlow()

    data class BackgroundQueueItem(
        val downloadId: String,
        val mediaId: String,
        val videoUrl: String,
        val headers: Map<String, String>?,
        val quality: String
    )

    private val _backgroundScrapeQueue = MutableStateFlow<BackgroundQueueItem?>(null)
    val backgroundScrapeQueue: StateFlow<BackgroundQueueItem?> = _backgroundScrapeQueue.asStateFlow()

    fun completeBackgroundScrape(queueItem: BackgroundQueueItem, customUrl: String) {
        viewModelScope.launch {
            _backgroundScrapeQueue.value = null
            triggerNetworkDownload(queueItem.downloadId, queueItem.quality, customUrl, queueItem.headers)
        }
    }

    fun failedBackgroundScrape(queueItem: BackgroundQueueItem, reason: String) {
        viewModelScope.launch {
            _backgroundScrapeQueue.value = null
            val dbg = """
                [تفاصيل تشخيص فشل التحميل المسبق للرابط للبث المباشر - من الخارج]
                * رقم التحميل (ID): ${queueItem.downloadId}
                * السبب: $reason
                * الرجاء التأكد من الاتصال أو المحاولة باختيار مصدر آخر.
            """.trimIndent()
            _downloadErrorDetails.value = dbg
            _showDownloadErrorDialog.value = true
        }
    }

    fun dismissDownloadErrorDialog() {
        _showDownloadErrorDialog.value = false
    }

    // MovieBox feature state. Declared before `init` so the coroutines started
    // from the init block always observe fully-initialized backing fields.
    private val _isMovieBoxSearchMode = MutableStateFlow(false)
    val isMovieBoxSearchMode: StateFlow<Boolean> = _isMovieBoxSearchMode.asStateFlow()

    private val _movieBoxSearchResults = MutableStateFlow<RequestState<List<com.aistudio.cinemios.fxtyr.data.remote.moviebox.models.SearchResult>>>(RequestState.Idle)
    val movieBoxSearchResults: StateFlow<RequestState<List<com.aistudio.cinemios.fxtyr.data.remote.moviebox.models.SearchResult>>> = _movieBoxSearchResults.asStateFlow()

    // Autocomplete suggestions from MovieBox `/suggest`
    private val _searchSuggestions = MutableStateFlow<List<SearchSuggestion>>(emptyList())
    val searchSuggestions: StateFlow<List<SearchSuggestion>> = _searchSuggestions.asStateFlow()

    // Tabs and selected tab for the advanced MovieBox search (`/search_v2`)
    private val _searchV2Tabs = MutableStateFlow<List<SearchV2Tab>>(emptyList())
    val searchV2Tabs: StateFlow<List<SearchV2Tab>> = _searchV2Tabs.asStateFlow()

    private val _selectedSearchTab = MutableStateFlow("all")
    val selectedSearchTab: StateFlow<String> = _selectedSearchTab.asStateFlow()

    private val _searchV2Groups = MutableStateFlow<List<SearchV2Group>>(emptyList())
    val searchV2Groups: StateFlow<List<SearchV2Group>> = _searchV2Groups.asStateFlow()

    // Popular searches + hot rails shown on the empty search screen
    private val _popularSearches = MutableStateFlow<RequestState<PopularSearches>>(RequestState.Idle)
    val popularSearches: StateFlow<RequestState<PopularSearches>> = _popularSearches.asStateFlow()

    // Curated MovieBox homepage rails (dedicated screen, loaded on demand)
    private val _homeSections = MutableStateFlow<RequestState<List<HomeSection>>>(RequestState.Idle)
    val homeSections: StateFlow<RequestState<List<HomeSection>>> = _homeSections.asStateFlow()

    private val _isRefreshingHome = MutableStateFlow(false)
    val isRefreshingHome: StateFlow<Boolean> = _isRefreshingHome.asStateFlow()

    init {
        val database = MovieDatabase.getDatabase(application)
        repository = MovieRepository(database.movieDao)
        
        watchlist = repository.watchlist
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

        downloads = repository.downloads
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

        subtitleDownloads = repository.subtitleDownloads
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

        subtitleBatchGroups = repository.subtitleDownloads
            .map { list ->
                list.groupBy { it.batchId }.map { (batchId, items) ->
                    SubtitleBatchGroup(
                        batchId = batchId,
                        title = items.first().title,
                        fileName = items.first().fileName,
                        tmdbId = items.first().tmdbId,
                        mediaType = items.first().mediaType,
                        count = items.size,
                        items = items.sortedBy { it.episode }
                    )
                }.sortedByDescending { group -> group.items.maxOf { it.downloadedAt } }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

        // Fetch Home content on startup
        fetchHomeContent()

        FirebaseAuth.getInstance().addAuthStateListener(subscriptionAuthListener)

        // Debounced auto-search: waits 750ms of inactivity, min 2 chars, cancels previous queries
        viewModelScope.launch {
            _searchQuery
                .debounce(750)
                .filter { it.trim().length >= 2 }
                .distinctUntilChanged()
                .collect { query ->
                    performSearch(query.trim(), saveToHistory = false)
                }
        }

        // Fast autocomplete for MovieBox: 250ms debounce, min 2 chars
        viewModelScope.launch {
            _searchQuery
                .debounce(250)
                .map { it.trim() }
                .distinctUntilChanged()
                .collect { query ->
                    if (query.length >= 2 && _isMovieBoxSearchMode.value) {
                        fetchSuggestions(query)
                    } else if (query.length < 2) {
                        _searchSuggestions.value = emptyList()
                    }
                }
        }
    }

    override fun onCleared() {
        FirebaseAuth.getInstance().removeAuthStateListener(subscriptionAuthListener)
        super.onCleared()
    }

    // Floating search active state
    private val _isSearchActive = MutableStateFlow(false)
    val isSearchActive: StateFlow<Boolean> = _isSearchActive.asStateFlow()

    fun openSearch() {
        _isSearchActive.value = true
        // No-op when already loaded; retries automatically after an error.
        fetchPopularSearches()
    }

    fun closeSearch() {
        _isSearchActive.value = false
        setSearchQueryOnly("")
    }

    // Recent search queries
    private val _recentSearches = MutableStateFlow<List<String>>(loadRecentSearches())
    val recentSearches: StateFlow<List<String>> = _recentSearches.asStateFlow()

    private fun loadRecentSearches(): List<String> {
        val json = sharedPrefs.getString("recent_search_queries", "[]") ?: "[]"
        return try {
            val arr = org.json.JSONArray(json)
            val list = mutableListOf<String>()
            for (i in 0 until arr.length()) {
                val q = arr.getString(i).trim()
                if (q.isNotEmpty() && !list.contains(q)) list.add(q)
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun addRecentSearch(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        val current = _recentSearches.value.toMutableList()
        current.remove(q)
        current.add(0, q)
        val limited = current.take(12)
        _recentSearches.value = limited
        try {
            val arr = org.json.JSONArray(limited)
            sharedPrefs.edit().putString("recent_search_queries", arr.toString()).apply()
        } catch (_: Exception) {}
    }

    fun removeRecentSearch(query: String) {
        val current = _recentSearches.value.toMutableList()
        current.remove(query)
        _recentSearches.value = current
        try {
            val arr = org.json.JSONArray(current)
            sharedPrefs.edit().putString("recent_search_queries", arr.toString()).apply()
        } catch (_: Exception) {}
    }

    fun clearRecentSearches() {
        _recentSearches.value = emptyList()
        sharedPrefs.edit().remove("recent_search_queries").apply()
    }

    // Recently viewed shows
    private val _recentViewedShows = MutableStateFlow<List<RecentViewedItem>>(loadRecentViewedShows())
    val recentViewedShows: StateFlow<List<RecentViewedItem>> = _recentViewedShows.asStateFlow()

    private fun loadRecentViewedShows(): List<RecentViewedItem> {
        val json = sharedPrefs.getString("recent_viewed_shows", "[]") ?: "[]"
        return try {
            val arr = org.json.JSONArray(json)
            val list = mutableListOf<RecentViewedItem>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list.add(
                    RecentViewedItem(
                        id = obj.optString("id", ""),
                        title = obj.optString("title", ""),
                        posterPath = obj.optString("posterPath", ""),
                        mediaType = obj.optString("mediaType", "movie"),
                        year = obj.optString("year", ""),
                        rating = obj.optDouble("rating", 0.0),
                        isMovieBox = obj.optBoolean("isMovieBox", false),
                        viewedAt = obj.optLong("viewedAt", 0L)
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun recordRecentView(item: RecentViewedItem) {
        if (item.id.isEmpty() || item.title.isEmpty()) return
        val current = _recentViewedShows.value.toMutableList()
        current.removeAll { it.id == item.id }
        current.add(0, item)
        val limited = current.take(15)
        _recentViewedShows.value = limited
        try {
            val arr = org.json.JSONArray()
            for (it in limited) {
                val obj = org.json.JSONObject()
                obj.put("id", it.id)
                obj.put("title", it.title)
                obj.put("posterPath", it.posterPath)
                obj.put("mediaType", it.mediaType)
                obj.put("year", it.year)
                obj.put("rating", it.rating)
                obj.put("isMovieBox", it.isMovieBox)
                obj.put("viewedAt", it.viewedAt)
                arr.put(obj)
            }
            sharedPrefs.edit().putString("recent_viewed_shows", arr.toString()).apply()
        } catch (_: Exception) {}
    }

    fun clearRecentViewedShows() {
        _recentViewedShows.value = emptyList()
        sharedPrefs.edit().remove("recent_viewed_shows").apply()
    }

    // Continue watching (local, persisted as JSON)
    private val _continueWatching = MutableStateFlow<List<ContinueWatchingItem>>(loadContinueWatching())
    val continueWatching: StateFlow<List<ContinueWatchingItem>> = _continueWatching.asStateFlow()

    private fun loadContinueWatching(): List<ContinueWatchingItem> {
        val json = sharedPrefs.getString("continue_watching_v1", "[]") ?: "[]"
        return try {
            val arr = org.json.JSONArray(json)
            val list = mutableListOf<ContinueWatchingItem>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id", "")
                val parentId = obj.optString("parentId", "")
                if (id.isEmpty() || parentId.isEmpty()) continue
                list.add(
                    ContinueWatchingItem(
                        id = id,
                        parentId = parentId,
                        title = obj.optString("title", ""),
                        episodeTitle = obj.optString("episodeTitle", ""),
                        posterPath = obj.optString("posterPath", ""),
                        imagePath = obj.optString("imagePath", ""),
                        mediaType = obj.optString("mediaType", "movie"),
                        season = obj.optInt("season", 0),
                        episode = obj.optInt("episode", 0),
                        positionMs = obj.optLong("positionMs", 0L),
                        durationMs = obj.optLong("durationMs", 0L),
                        updatedAt = obj.optLong("updatedAt", 0L),
                        localFilePath = obj.optString("localFilePath", "")
                    )
                )
            }
            list.filter {
                val progress = if (it.durationMs > 0L) {
                    it.positionMs.toFloat() / it.durationMs.toFloat()
                } else 0f
                it.durationMs > 0L &&
                    it.positionMs >= 5_000L &&
                    it.positionMs <= it.durationMs &&
                    progress < 0.97f &&
                    !(it.durationMs - it.positionMs <= 20_000L && progress >= 0.90f)
            }
                .sortedByDescending { it.updatedAt }
                .distinctBy { if (it.mediaType == "tv") "tv:${it.parentId}" else "movie:${it.id}" }
                .take(12)
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun persistContinueWatching(items: List<ContinueWatchingItem>) {
        try {
            val arr = org.json.JSONArray()
            for (item in items) {
                val obj = org.json.JSONObject()
                obj.put("id", item.id)
                obj.put("parentId", item.parentId)
                obj.put("title", item.title)
                obj.put("episodeTitle", item.episodeTitle)
                obj.put("posterPath", item.posterPath)
                obj.put("imagePath", item.imagePath)
                obj.put("mediaType", item.mediaType)
                obj.put("season", item.season)
                obj.put("episode", item.episode)
                obj.put("positionMs", item.positionMs)
                obj.put("durationMs", item.durationMs)
                obj.put("updatedAt", item.updatedAt)
                obj.put("localFilePath", item.localFilePath)
                arr.put(obj)
            }
            sharedPrefs.edit().putString("continue_watching_v1", arr.toString()).apply()
        } catch (_: Exception) {
        }
    }

    /**
     * Called periodically by the player. Keeps one entry per series (latest episode)
     * and one per movie, and drops entries that are effectively finished.
     */
    fun updatePlaybackProgress(
        mediaId: String,
        playbackTitle: String,
        positionMs: Long,
        durationMs: Long
    ) {
        if (mediaId.isBlank() || positionMs <= 0L || durationMs <= 0L) return
        if (positionMs < 5_000L) return

        val tvInfo = SubtitleHelper.parseTvMediaId(mediaId)
        val isTv = tvInfo != null
        val parentId = tvInfo?.parentId ?: mediaId
        val parentInt = parentId.toIntOrNull() ?: return
        val season = tvInfo?.season ?: 0
        val episode = tvInfo?.episode ?: 0

        val progress = positionMs.toFloat() / durationMs.toFloat()
        val current = _continueWatching.value
        val existing = current.firstOrNull { it.id == mediaId }
        val seriesEntry = if (isTv) {
            current.firstOrNull { it.mediaType == "tv" && it.parentId == parentId }
        } else {
            existing
        }
        val download = downloads.value.firstOrNull { it.id == mediaId && it.status == "completed" }

        // Finished or almost finished: remove it from the shelf
        val finished = progress >= 0.97f ||
            (durationMs - positionMs <= 20_000L && progress >= 0.90f)
        if (finished) {
            val cleaned = current.filterNot {
                if (isTv) it.mediaType == "tv" && it.parentId == parentId
                else it.id == mediaId
            }
            if (cleaned.size != current.size) {
                _continueWatching.value = cleaned
                persistContinueWatching(cleaned)
            }
            return
        }

        var resolvedTitle = seriesEntry?.title.orEmpty()
        var poster = seriesEntry?.posterPath.orEmpty()
        // Never carry an episode still or resume file from a different episode.
        var image = if (existing?.id == mediaId) existing.imagePath else ""
        var episodeTitle = if (existing?.id == mediaId) existing.episodeTitle else ""

        if (isTv) {
            val tvState = _tvDetails.value[parentInt]
            if (tvState is RequestState.Success) {
                val tv = tvState.data
                if (!tv.name.isNullOrBlank()) resolvedTitle = tv.name
                if (!tv.posterPath.isNullOrBlank()) poster = tv.posterPath
                if (!tv.backdropPath.isNullOrBlank()) image = tv.backdropPath
            }

            // Season details are also fetched by the player, so use them even when
            // the user opened the episode directly from Downloads.
            val seasonState = _seasonDetails.value["$parentId-$season"]
            if (seasonState is RequestState.Success) {
                val ep = seasonState.data.episodes?.firstOrNull { it.episodeNumber == episode }
                if (ep != null) {
                    if (!ep.name.isNullOrBlank()) episodeTitle = ep.name
                    if (!ep.stillPath.isNullOrBlank()) image = ep.stillPath
                }
            }
        } else {
            val movieState = _movieDetails.value[parentInt]
            if (movieState is RequestState.Success) {
                val movie = movieState.data
                if (!movie.title.isNullOrBlank()) resolvedTitle = movie.title
                if (!movie.posterPath.isNullOrBlank()) poster = movie.posterPath
                if (!movie.backdropPath.isNullOrBlank()) image = movie.backdropPath
            }
        }

        if (resolvedTitle.isBlank()) {
            resolvedTitle = if (isTv) {
                playbackTitle.substringBefore(" - ").trim().ifBlank { playbackTitle.trim() }
            } else {
                playbackTitle.trim()
            }
        }
        if (poster.isBlank()) {
            poster = download?.posterPath
                ?: _recentViewedShows.value.firstOrNull { it.id == parentId }?.posterPath
                ?: ""
        }
        if (image.isBlank()) {
            image = if (isTv && !download?.stillPath.isNullOrBlank()) {
                download?.stillPath.orEmpty()
            } else {
                download?.posterPath ?: poster
            }
        }
        if (resolvedTitle.isBlank()) return

        val item = ContinueWatchingItem(
            id = mediaId,
            parentId = parentId,
            title = resolvedTitle,
            episodeTitle = if (isTv) episodeTitle else "",
            posterPath = poster,
            imagePath = image,
            mediaType = if (isTv) "tv" else "movie",
            season = season,
            episode = episode,
            positionMs = positionMs,
            durationMs = durationMs,
            updatedAt = System.currentTimeMillis(),
            localFilePath = download?.localFilePath ?: existing?.localFilePath ?: ""
        )

        val updated = buildList {
            add(item)
            addAll(
                current.filterNot {
                    if (isTv) it.mediaType == "tv" && it.parentId == parentId
                    else it.id == mediaId
                }
            )
        }.sortedByDescending { it.updatedAt }.take(12)

        _continueWatching.value = updated
        persistContinueWatching(updated)
    }

    private var activeSearchJob: Job? = null
    private var suggestionsJob: Job? = null
    // Set when the user submits a suggestion/popular term so the debounce does
    // not immediately re-open the suggestion chips for that same text.
    private var suppressSuggestionQuery: String? = null

    fun updateSearchMode(isMovieBox: Boolean) {
        _isMovieBoxSearchMode.value = isMovieBox
        _searchV2Tabs.value = emptyList()
        _searchV2Groups.value = emptyList()
        _selectedSearchTab.value = "all"
        val q = _searchQuery.value.trim()
        if (isMovieBox && q.length >= 2) {
            fetchSuggestions(q)
        } else {
            _searchSuggestions.value = emptyList()
        }
        if (q.length >= 2) {
            performSearch(q, saveToHistory = false)
        }
    }

    fun setSearchQueryOnly(query: String) {
        _searchQuery.value = query
        if (query.trim() != suppressSuggestionQuery) {
            suppressSuggestionQuery = null
        }
        if (query.trim().isEmpty()) {
            activeSearchJob?.cancel()
            suggestionsJob?.cancel()
            _searchResults.value = RequestState.Idle
            _movieBoxSearchResults.value = RequestState.Idle
            _searchSuggestions.value = emptyList()
            _searchV2Tabs.value = emptyList()
            _searchV2Groups.value = emptyList()
            _selectedSearchTab.value = "all"
        }
    }

    fun onSearchQueryChange(query: String) = setSearchQueryOnly(query)

    /** Called when the user taps an autocomplete chip. */
    fun applySearchSuggestion(text: String) {
        val suggestion = text.trim()
        if (suggestion.isEmpty()) return
        suppressSuggestionQuery = suggestion
        _searchQuery.value = suggestion
        _searchSuggestions.value = emptyList()
        performSearch(suggestion, saveToHistory = true)
    }

    /** Called when the user switches between `/search_v2` tabs. */
    fun selectSearchTab(tabKey: String) {
        if (_selectedSearchTab.value == tabKey) return
        _selectedSearchTab.value = tabKey
        val q = _searchQuery.value.trim()
        if (q.length >= 2) {
            performSearch(q, saveToHistory = false, preserveTab = true)
        }
    }

    fun fetchPopularSearches(force: Boolean = false) {
        if (!force && _popularSearches.value is RequestState.Success) return
        viewModelScope.launch {
            _popularSearches.value = RequestState.Loading
            movieBoxRepository.popularSearches(limit = 12)
                .onSuccess { _popularSearches.value = RequestState.Success(it) }
                .onFailure {
                    if (_popularSearches.value !is RequestState.Success) {
                        _popularSearches.value = RequestState.Error(
                            it.localizedMessage ?: "تعذر تحميل عمليات البحث الشائعة"
                        )
                    }
                }
        }
    }

    private fun fetchSuggestions(query: String) {
        if (query == suppressSuggestionQuery) {
            _searchSuggestions.value = emptyList()
            return
        }
        suggestionsJob?.cancel()
        suggestionsJob = viewModelScope.launch {
            val response = movieBoxRepository.suggest(query, limit = 8)
            if (_searchQuery.value.trim() != query) return@launch
            response.onSuccess { _searchSuggestions.value = it }
        }
    }

    fun logActivity(action: String, title: String) {
        android.util.Log.d("MovieViewModel", "Activity: $action - $title")
    }

    fun triggerSearch() {
        val query = _searchQuery.value.trim()
        if (query.isEmpty()) return
        suppressSuggestionQuery = query
        _searchSuggestions.value = emptyList()
        performSearch(query, saveToHistory = true)
    }

    fun performSearch(
        query: String,
        saveToHistory: Boolean = false,
        preserveTab: Boolean = false
    ) {
        val q = query.trim()
        if (q.length < 2) {
            activeSearchJob?.cancel()
            _searchResults.value = RequestState.Idle
            _movieBoxSearchResults.value = RequestState.Idle
            _searchSuggestions.value = emptyList()
            _searchV2Groups.value = emptyList()
            return
        }
        if (saveToHistory) {
            addRecentSearch(q)
        }
        if (!preserveTab) {
            _selectedSearchTab.value = "all"
        }
        activeSearchJob?.cancel()
        activeSearchJob = viewModelScope.launch {
            _searchResults.value = RequestState.Loading
            _movieBoxSearchResults.value = RequestState.Loading
            _searchV2Groups.value = emptyList()
            if (_isMovieBoxSearchMode.value) {
                try {
                    val response = movieBoxRepository.searchV2(
                        query = q,
                        tab = _selectedSearchTab.value
                    )
                    if (response.isSuccess) {
                        val data = response.getOrNull()
                        if (data != null && data.tabs.isNotEmpty()) {
                            _searchV2Tabs.value = data.tabs
                        }
                        _searchV2Groups.value = data?.groups ?: emptyList()
                        _movieBoxSearchResults.value =
                            RequestState.Success(data?.results ?: emptyList())
                    } else {
                        _searchV2Groups.value = emptyList()
                        _movieBoxSearchResults.value = RequestState.Error(
                            response.exceptionOrNull()?.message ?: "Unknown error"
                        )
                    }
                } catch (e: Exception) {
                    if (e !is kotlinx.coroutines.CancellationException) {
                        _searchV2Groups.value = emptyList()
                        _movieBoxSearchResults.value =
                            RequestState.Error(e.localizedMessage ?: "Unknown error")
                    }
                }
            } else {
                try {
                    val response = repository.searchMulti(q, language = currentLang)
                    val filtered = response.results?.filter {
                        (it.mediaType == "movie" || it.mediaType == "tv") &&
                        !(it.title.isNullOrEmpty() && it.name.isNullOrEmpty())
                    } ?: emptyList()
                    _searchResults.value = RequestState.Success(filtered)
                } catch (e: Exception) {
                    if (e !is kotlinx.coroutines.CancellationException) {
                        _searchResults.value = RequestState.Error(e.localizedMessage ?: "فشل البحث، حاول مرة أخرى")
                    }
                }
            }
        }
    }

    fun fetchHomeContent() {
        viewModelScope.launch {
            launch { fetchTrendingMovies() }
            launch { fetchTrendingTv() }
        }
    }

    /**
     * The curated MovieBox rails live on their own screen, so they are only
     * requested when that screen is opened (never during app startup).
     */
    fun ensureMovieBoxHomeLoaded() {
        if (_homeSections.value is RequestState.Success) return
        refreshMovieBoxHome()
    }

    fun refreshMovieBoxHome() {
        viewModelScope.launch { loadMovieBoxHome() }
    }

    private suspend fun loadMovieBoxHome() {
        if (_isRefreshingHome.value) return
        _isRefreshingHome.value = true
        // Keep already-loaded rails visible while a manual refresh runs.
        if (_homeSections.value !is RequestState.Success) {
            _homeSections.value = RequestState.Loading
        }
        try {
            movieBoxRepository.home(page = 1, limitPerSection = 16)
                .onSuccess { _homeSections.value = RequestState.Success(it) }
                .onFailure {
                    if (_homeSections.value !is RequestState.Success) {
                        _homeSections.value = RequestState.Error(
                            it.localizedMessage ?: "تعذر تحميل أقسام MovieBox"
                        )
                    }
                }
        } finally {
            _isRefreshingHome.value = false
        }
    }

    suspend fun searchDirect(query: String) = repository.searchMulti(query, language = currentLang)

    private fun searchMedia(query: String) = performSearch(query)

    private suspend fun fetchTrendingMovies() {
        _trendingMovies.value = RequestState.Loading
        try {
            val response = repository.getTrendingMovies(language = currentLang)
            val list = response.results?.map { it.copy(mediaType = "movie") } ?: emptyList()
            _trendingMovies.value = RequestState.Success(list)
        } catch (e: Exception) {
            _trendingMovies.value = RequestState.Error(e.localizedMessage ?: "خطأ")
        }
    }

    private suspend fun fetchTrendingTv() {
        _trendingTv.value = RequestState.Loading
        try {
            val response = repository.getTrendingTv(language = currentLang)
            val list = response.results?.map { it.copy(mediaType = "tv") } ?: emptyList()
            _trendingTv.value = RequestState.Success(list)
        } catch (e: Exception) {
            _trendingTv.value = RequestState.Error(e.localizedMessage ?: "خطأ")
        }
    }

    fun fetchMovieDetails(movieId: Int) {
        if (_movieDetails.value.containsKey(movieId) && _movieDetails.value[movieId] is RequestState.Success) return
        
        viewModelScope.launch {
            val currentMap = _movieDetails.value.toMutableMap()
            currentMap[movieId] = RequestState.Loading
            _movieDetails.value = currentMap
            
            try {
                val details = repository.getMovieDetails(movieId, currentLang)
                val updatedMap = _movieDetails.value.toMutableMap()
                updatedMap[movieId] = RequestState.Success(details)
                _movieDetails.value = updatedMap
            } catch (e: Exception) {
                val updatedMap = _movieDetails.value.toMutableMap()
                updatedMap[movieId] = RequestState.Error(e.localizedMessage ?: "فشل تحميل تفاصيل الفيلم")
                _movieDetails.value = updatedMap
            }
        }
    }

    fun fetchTvDetails(tvId: Int) {
        if (_tvDetails.value.containsKey(tvId) && _tvDetails.value[tvId] is RequestState.Success) return

        viewModelScope.launch {
            val currentMap = _tvDetails.value.toMutableMap()
            currentMap[tvId] = RequestState.Loading
            _tvDetails.value = currentMap

            try {
                val details = repository.getTvDetails(tvId, currentLang)
                val updatedMap = _tvDetails.value.toMutableMap()
                updatedMap[tvId] = RequestState.Success(details)
                _tvDetails.value = updatedMap
            } catch (e: Exception) {
                val updatedMap = _tvDetails.value.toMutableMap()
                updatedMap[tvId] = RequestState.Error(e.localizedMessage ?: "فشل تحميل تفاصيل المسلسل")
                _tvDetails.value = updatedMap
            }
        }
    }

    fun fetchSeasonDetails(tvId: Int, seasonNumber: Int) {        val key = "$tvId-$seasonNumber"
        if (_seasonDetails.value.containsKey(key) && _seasonDetails.value[key] is RequestState.Success) return

        viewModelScope.launch {
            val currentMap = _seasonDetails.value.toMutableMap()
            currentMap[key] = RequestState.Loading
            _seasonDetails.value = currentMap

            try {
                val details = repository.getSeasonDetails(tvId, seasonNumber, currentLang)
                val updatedMap = _seasonDetails.value.toMutableMap()
                updatedMap[key] = RequestState.Success(details)
                _seasonDetails.value = updatedMap
            } catch (e: Exception) {
                val updatedMap = _seasonDetails.value.toMutableMap()
                updatedMap[key] = RequestState.Error(e.localizedMessage ?: "فشل تحميل تفاصيل الموسم")
                _seasonDetails.value = updatedMap
            }
        }
    }

    fun fetchMovieCertification(movieId: Int) {
        if (_movieCertifications.value.containsKey(movieId) && _movieCertifications.value[movieId] is RequestState.Success) return
        viewModelScope.launch {
            val currentMap = _movieCertifications.value.toMutableMap()
            currentMap[movieId] = RequestState.Loading
            _movieCertifications.value = currentMap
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
                _movieCertifications.value = updatedMap
            } catch (e: Exception) {
                val updatedMap = _movieCertifications.value.toMutableMap()
                updatedMap[movieId] = RequestState.Error(e.localizedMessage ?: "فشل")
                _movieCertifications.value = updatedMap
            }
        }
    }

    fun fetchTvContentRating(tvId: Int) {
        if (_tvContentRatings.value.containsKey(tvId) && _tvContentRatings.value[tvId] is RequestState.Success) return
        viewModelScope.launch {
            val currentMap = _tvContentRatings.value.toMutableMap()
            currentMap[tvId] = RequestState.Loading
            _tvContentRatings.value = currentMap
            try {
                val response = repository.getTvContentRatings(tvId)
                val usRating = response.results?.firstOrNull { it.iso31661 == "US" }?.rating
                val updatedMap = _tvContentRatings.value.toMutableMap()
                updatedMap[tvId] = if (usRating != null) RequestState.Success(usRating)
                    else RequestState.Error("No rating")
                _tvContentRatings.value = updatedMap
            } catch (e: Exception) {
                val updatedMap = _tvContentRatings.value.toMutableMap()
                updatedMap[tvId] = RequestState.Error(e.localizedMessage ?: "فشل")
                _tvContentRatings.value = updatedMap
            }
        }
    }

    fun fetchMovieSimilar(movieId: Int) {
        if (_movieSimilar.value.containsKey(movieId) && _movieSimilar.value[movieId] is RequestState.Success) return
        viewModelScope.launch {
            val currentMap = _movieSimilar.value.toMutableMap()
            currentMap[movieId] = RequestState.Loading
            _movieSimilar.value = currentMap
            try {
                val response = repository.getMovieSimilar(movieId, language = currentLang)
                val list = response.results?.filter { !it.posterPath.isNullOrEmpty() } ?: emptyList()
                val updatedMap = _movieSimilar.value.toMutableMap()
                updatedMap[movieId] = if (list.isNotEmpty()) RequestState.Success(list)
                    else RequestState.Error("No similar")
                _movieSimilar.value = updatedMap
            } catch (e: Exception) {
                val updatedMap = _movieSimilar.value.toMutableMap()
                updatedMap[movieId] = RequestState.Error(e.localizedMessage ?: "فشل")
                _movieSimilar.value = updatedMap
            }
        }
    }

    fun fetchMovieRecommendations(movieId: Int) {
        if (_movieRecommendations.value.containsKey(movieId) && _movieRecommendations.value[movieId] is RequestState.Success) return
        viewModelScope.launch {
            val currentMap = _movieRecommendations.value.toMutableMap()
            currentMap[movieId] = RequestState.Loading
            _movieRecommendations.value = currentMap
            try {
                val response = repository.getMovieRecommendations(movieId, language = currentLang)
                val list = response.results?.filter { !it.posterPath.isNullOrEmpty() } ?: emptyList()
                val updatedMap = _movieRecommendations.value.toMutableMap()
                updatedMap[movieId] = if (list.isNotEmpty()) RequestState.Success(list)
                    else RequestState.Error("No recommendations")
                _movieRecommendations.value = updatedMap
            } catch (e: Exception) {
                val updatedMap = _movieRecommendations.value.toMutableMap()
                updatedMap[movieId] = RequestState.Error(e.localizedMessage ?: "فشل")
                _movieRecommendations.value = updatedMap
            }
        }
    }

    fun fetchTvSimilar(tvId: Int) {
        if (_tvSimilar.value.containsKey(tvId) && _tvSimilar.value[tvId] is RequestState.Success) return
        viewModelScope.launch {
            val currentMap = _tvSimilar.value.toMutableMap()
            currentMap[tvId] = RequestState.Loading
            _tvSimilar.value = currentMap
            try {
                val response = repository.getTvSimilar(tvId, language = currentLang)
                val list = response.results?.filter { !it.posterPath.isNullOrEmpty() } ?: emptyList()
                val updatedMap = _tvSimilar.value.toMutableMap()
                updatedMap[tvId] = if (list.isNotEmpty()) RequestState.Success(list)
                    else RequestState.Error("No similar")
                _tvSimilar.value = updatedMap
            } catch (e: Exception) {
                val updatedMap = _tvSimilar.value.toMutableMap()
                updatedMap[tvId] = RequestState.Error(e.localizedMessage ?: "فشل")
                _tvSimilar.value = updatedMap
            }
        }
    }

    fun fetchTvRecommendations(tvId: Int) {
        if (_tvRecommendations.value.containsKey(tvId) && _tvRecommendations.value[tvId] is RequestState.Success) return
        viewModelScope.launch {
            val currentMap = _tvRecommendations.value.toMutableMap()
            currentMap[tvId] = RequestState.Loading
            _tvRecommendations.value = currentMap
            try {
                val response = repository.getTvRecommendations(tvId, language = currentLang)
                val list = response.results?.filter { !it.posterPath.isNullOrEmpty() } ?: emptyList()
                val updatedMap = _tvRecommendations.value.toMutableMap()
                updatedMap[tvId] = if (list.isNotEmpty()) RequestState.Success(list)
                    else RequestState.Error("No recommendations")
                _tvRecommendations.value = updatedMap
            } catch (e: Exception) {
                val updatedMap = _tvRecommendations.value.toMutableMap()
                updatedMap[tvId] = RequestState.Error(e.localizedMessage ?: "فشل")
                _tvRecommendations.value = updatedMap
            }
        }
    }

    // Offline fallback: locally cached season totals
    suspend fun getSeasonMeta(tvId: Int): List<com.aistudio.cinemios.fxtyr.data.local.SeasonMetaEntity> {
        return repository.getSeasonMeta(tvId)
    }

    // WATCHLIST OPERATIONS
    fun toggleWatchlist(id: String, title: String, posterPath: String, mediaType: String, rating: Double) {
        viewModelScope.launch {
            val existing = repository.getWatchlistById(id)
            val now = System.currentTimeMillis()
            val isVisible = existing?.let { !it.isDeleted } ?: false
            if (existing != null && isVisible) {
                // ضغطة ثانية = soft-delete
                repository.softDeleteWatchlist(id, now)
            } else {
                // upsert (جديد أو معاد تفعيله بعد حذف)
                repository.addToWatchlist(
                    WatchlistEntity(
                        id = id, title = title, posterPath = posterPath,
                        mediaType = mediaType, rating = rating,
                        status = _defaultWatchStatus.value,
                        isDeleted = false,
                        addedAt = existing?.addedAt ?: now,
                        updatedAt = now
                    )
                )
            }
        }
    }

    fun saveToWatchlistWithStatus(id: String, title: String, posterPath: String, mediaType: String, rating: Double, status: String) {
        viewModelScope.launch {
            val existing = repository.getWatchlistById(id)
            val now = System.currentTimeMillis()
            repository.addToWatchlist(
                WatchlistEntity(
                    id = id, title = title, posterPath = posterPath,
                    mediaType = mediaType, rating = rating,
                    status = status,
                    isDeleted = false,
                    addedAt = existing?.addedAt ?: now,
                    updatedAt = now
                )
            )
            // Auto-mark all episodes as watched when TV show set to COMPLETED
            if (status == "COMPLETED" && mediaType == "tv") {
                try {
                    val tvId = id.toIntOrNull()
                    if (tvId != null) {
                        markAllTvEpisodesWatched(tvId, currentLang)
                    }
                } catch (_: Exception) {
                    // Silent fail — user still gets COMPLETED status even if auto-mark fails
                }
            }
        }
    }

    private suspend fun markAllTvEpisodesWatched(tvId: Int, lang: String) {
        // 1. Get TV details for seasons list
        val tvDetails = repository.getTvDetails(tvId, lang)
        val seasons = tvDetails.seasons?.map { it.seasonNumber }?.filter { it > 0 } ?: return
        val now = System.currentTimeMillis()
        val allItems = mutableListOf<EpisodeWatchStatusEntity>()
        // 2. For each season, get episodes and create watched entries
        for (s in seasons) {
            try {
                val seasonDetails = repository.getSeasonDetails(tvId, s, lang)
                val episodes = seasonDetails.episodes ?: continue
                for (ep in episodes) {
                    allItems.add(
                        EpisodeWatchStatusEntity(
                            tmdbId = tvId.toString(),
                            season = s,
                            episode = ep.episodeNumber,
                            watched = true,
                            updatedAt = now
                        )
                    )
                }
            } catch (_: Exception) {
                // Skip seasons that fail to load
            }
        }
        if (allItems.isNotEmpty()) {
            repository.upsertEpisodeWatchStatusBatch(allItems)
        }
    }

    fun deleteFromWatchlist(id: String) {
        viewModelScope.launch {
            repository.softDeleteWatchlist(id, System.currentTimeMillis())
        }
    }

    fun isItemInWatchlist(id: String): Flow<Boolean> {
        return repository.isItemInWatchlistFlow(id).map { it != null && !it.isDeleted }
    }

    // EPISODE WATCH STATUS
    fun toggleEpisodeWatchStatus(tmdbId: String, season: Int, episode: Int) {
        viewModelScope.launch {
            val current = repository.getEpisodeWatchStatus(tmdbId, season, episode)
            val now = System.currentTimeMillis()
            repository.upsertEpisodeWatchStatus(
                EpisodeWatchStatusEntity(
                    tmdbId = tmdbId,
                    season = season,
                    episode = episode,
                    watched = current?.watched != true, // true → false flip
                    updatedAt = now
                )
            )
        }
    }

    fun markAllEpisodesAsWatched(tmdbId: String, season: Int) {
        viewModelScope.launch {
            val existingForSeason = withContext(Dispatchers.IO) {
                repository.getEpisodeWatchStatusForSeason(tmdbId, season).first()
            }
            if (existingForSeason.isNotEmpty()) {
                val updated = existingForSeason.map { it.copy(watched = true, updatedAt = System.currentTimeMillis()) }
                repository.upsertEpisodeWatchStatusBatch(updated)
            }
        }
    }

    fun markAllEpisodesAsUnwatched(tmdbId: String, season: Int) {
        viewModelScope.launch {
            val existingForSeason = withContext(Dispatchers.IO) {
                repository.getEpisodeWatchStatusForSeason(tmdbId, season).first()
            }
            if (existingForSeason.isNotEmpty()) {
                val updated = existingForSeason.map { it.copy(watched = false, updatedAt = System.currentTimeMillis()) }
                repository.upsertEpisodeWatchStatusBatch(updated)
            }
        }
    }

    // DOWNLOAD OPERATIONS - Single queue (one at a time, FIFO)
    private var currentDownloadId: String? = null

    fun requestDownload(
        mediaId: String,
        title: String,
        posterPath: String,
        stillPath: String = "",
        mediaType: String,
        season: Int = 0,
        episode: Int = 0,
        quality: String = "1080p",
        customUrl: String? = null,
        customHeaders: Map<String, String>? = null
    ) {
        val downloadId = if (mediaType == "tv") "$mediaId-s$season-e$episode" else mediaId
        viewModelScope.launch {
            val existing = repository.getDownload(downloadId)
            if (existing != null && existing.status == "completed") {
                Toast.makeText(getApplication(), "هذا المحتوى تم تنزيله مسبقاً", Toast.LENGTH_SHORT).show()
                return@launch
            }
            if (existing != null && (existing.status == "queued" || existing.status == "downloading")) {
                Toast.makeText(getApplication(), "هذا المحتوى موجود بالفعل في قائمة التحميل", Toast.LENGTH_SHORT).show()
                return@launch
            }

            val nameSuffix = if (mediaType == "tv") " - الموسم $season الحلقة $episode" else ""
            val fullTitle = "$title$nameSuffix"

            val storedUrl = if (!customHeaders.isNullOrEmpty()) {
                val headersJson = org.json.JSONObject(customHeaders as Map<*, *>).toString()
                "${customUrl ?: ""}|HEADERS|$headersJson"
            } else {
                customUrl ?: ""
            }

            val entity = DownloadEntity(
                id = downloadId,
                mediaId = mediaId,
                title = fullTitle,
                posterPath = posterPath,
                stillPath = stillPath,
                mediaType = mediaType,
                season = season,
                episode = episode,
                progress = 0,
                status = "queued",
                quality = quality,
                downloadedBytes = 0L,
                totalBytes = 0L,
                downloadSpeed = "في الانتظار",
                sourceUrl = storedUrl
            )
            repository.addDownload(entity)
            processQueue()
        }
    }

    fun pauseDownload(downloadId: String) {
        viewModelScope.launch {
            com.aistudio.cinemios.fxtyr.utils.MultiThreadDownloader.pauseDownload(downloadId)
            if (currentDownloadId == downloadId) {
                currentDownloadId = null
            }
            val entity = repository.getDownload(downloadId) ?: return@launch
            val updated = entity.copy(status = "paused", downloadSpeed = "متوقف مؤقتاً")
            repository.addDownload(updated)
            processQueue()
        }
    }

    fun resumeDownload(downloadId: String) {
        viewModelScope.launch {
            val entity = repository.getDownload(downloadId) ?: return@launch
            val updated = entity.copy(status = "queued", downloadSpeed = "في الانتظار")
            repository.addDownload(updated)
            processQueue()
        }
    }

    fun deleteDownload(downloadId: String) {
        viewModelScope.launch {
            com.aistudio.cinemios.fxtyr.utils.MultiThreadDownloader.pauseDownload(downloadId)
            if (currentDownloadId == downloadId) {
                currentDownloadId = null
            }
            val file = File(getApplication<Application>().filesDir, "downloads/$downloadId.mp4")
            if (file.exists()) {
                file.delete()
            }
            val dashDir = File(getApplication<Application>().filesDir, "downloads/$downloadId")
            if (dashDir.exists()) {
                dashDir.deleteRecursively()
            }
            val progressFile = File(getApplication<Application>().filesDir, "downloads/$downloadId.mp4.progress")
            if (progressFile.exists()) {
                progressFile.delete()
            }
            val vttFile = File(getApplication<Application>().filesDir, "downloads/$downloadId.vtt")
            if (vttFile.exists()) {
                vttFile.delete()
            }
            repository.removeDownload(downloadId)
            processQueue()
        }
    }

    fun saveSubtitleDownload(
        tmdbId: String,
        title: String,
        posterPath: String,
        language: String,
        languageCode: String,
        source: String,
        localFilePath: String,
        mediaType: String = "movie",
        season: Int = 0,
        episode: Int = 0,
        fileName: String = "",
        batchId: String = "",
        mediaId: String = "",
        releaseName: String = "",
        format: String = "",
        fps: Double? = null,
        isSelected: Boolean = true
    ) {
        viewModelScope.launch {
            val resolvedMediaId = mediaId.ifBlank {
                if (mediaType == "tv") "${tmdbId}-s${season}-e${episode}" else tmdbId
            }
            // Stable id: re-downloading the same release replaces its row instead
            // of piling up duplicates on every tap.
            val baseId = if (mediaType == "tv") "${tmdbId}_s${season}e${episode}_$languageCode" else "${tmdbId}_$languageCode"
            val signature = "${languageCode}_${source}_${fileName}"
                .lowercase()
                .hashCode()
                .toUInt()
                .toString(16)
            val entity = SubtitleDownloadEntity(
                id = "${baseId}_$signature",
                tmdbId = tmdbId,
                title = title,
                mediaType = mediaType,
                posterPath = posterPath,
                language = language,
                languageCode = languageCode,
                source = source,
                localFilePath = localFilePath,
                season = season,
                episode = episode,
                fileName = fileName,
                batchId = batchId,
                downloadedAt = System.currentTimeMillis(),
                mediaId = resolvedMediaId,
                format = format.ifBlank { localFilePath.substringAfterLast('.', "").lowercase() },
                releaseName = releaseName.ifBlank { fileName },
                fps = fps,
                isSelected = isSelected
            )
            repository.saveSubtitleDownload(entity)
            // Toast removed: unified batch toast is shown via onBatchComplete
        }
    }

    /** Marks a downloaded subtitle as the active one for its media/episode. */
    fun selectSubtitleDownload(id: String) {
        viewModelScope.launch {
            repository.selectSubtitleDownload(id)
        }
    }

    /** Room-first subtitle lookup used by the player. */
    suspend fun resolvePlayableSubtitle(
        mediaId: String,
        tmdbId: String,
        season: Int,
        episode: Int
    ): SubtitleDownloadEntity? {
        val row = repository.getPlayableSubtitle(mediaId, tmdbId, season, episode) ?: return null
        if (row.mediaId.isBlank() && mediaId.isNotBlank()) {
            repository.backfillSubtitleMediaId(row.id, mediaId)
        }
        return row
    }

    fun deleteSubtitleDownload(id: String) {
        viewModelScope.launch {
            val row = repository.getSubtitleDownload(id) ?: return@launch
            repository.removeSubtitleDownload(id)

            // Delete the row's own file when no other row references it. Only
            // app-private storage is touched, so a legacy/bad path can never
            // remove user files outside the app sandbox.
            if (row.localFilePath.isNotBlank() &&
                repository.countSubtitleRowsByPath(row.localFilePath) == 0
            ) {
                deleteAppPrivateFile(row.localFilePath)
            }

            val mediaId = row.mediaId.ifBlank {
                if (row.mediaType == "tv") "${row.tmdbId}-s${row.season}-e${row.episode}" else row.tmdbId
            }
            val remainingForMedia =
                if (mediaId.isBlank()) 0 else repository.countSubtitlesForMedia(mediaId)

            if (remainingForMedia == 0) {
                // No rows left: also remove the canonical copy, otherwise the
                // player's legacy file scan would keep showing a deleted subtitle.
                withContext(Dispatchers.IO) {
                    SubtitleDownloader.deleteCanonicalPlayerSubtitles(getApplication<Application>(), mediaId)
                }
            } else if (row.isSelected) {
                // Promote the newest remaining row and refresh the canonical copy
                // the player reads, so deleting the active subtitle switches cleanly.
                val replacement =
                    repository.getPlayableSubtitle(mediaId, row.tmdbId, row.season, row.episode)
                if (replacement != null) {
                    repository.selectSubtitleDownload(replacement.id)
                    val replacementFile = File(replacement.localFilePath)
                    if (replacementFile.isFile) {
                        SubtitleDownloader.copyToCanonicalPlayerPath(
                            getApplication<Application>(),
                            replacementFile,
                            mediaId
                        )
                    }
                }
            }
        }
    }

    /** Removes a file only when it lives inside the app's private files directory. */
    private fun deleteAppPrivateFile(path: String) {
        try {
            val root = getApplication<Application>().filesDir.canonicalFile
            val file = File(path).canonicalFile
            if (file.path.startsWith(root.path + File.separator) && file.isFile) {
                file.delete()
            }
        } catch (_: Exception) { }
    }

    // Process the queue: start the oldest queued download if nothing is running
    private fun processQueue() {
        viewModelScope.launch {
            // If something is already downloading, return
            if (currentDownloadId != null) {
                val cur = currentDownloadId?.let { repository.getDownload(it) }
                if (cur != null && cur.status == "downloading") {
                    return@launch
                }
                // Current download might have finished/failed, clear it
                currentDownloadId = null
            }

            // Find the oldest queued item
            val all = repository.downloads.first()
            val next = all
                .filter { it.status == "queued" }
                .minByOrNull { it.addedAt }

            if (next != null) {
                val updated = next.copy(status = "downloading", downloadSpeed = "0 KB/s")
                repository.addDownload(updated)
                currentDownloadId = next.id
                var (rawUrl, headers) = unpackSourceUrl(next.sourceUrl)
                val isDash = rawUrl.contains(".mpd") || rawUrl.contains("/dash/")
                val isStale = (System.currentTimeMillis() - next.addedAt) > 15 * 60 * 1000L
                if (isDash && (headers == null || !headers.containsKey("Cookie") || isStale)) {
                    val refreshed = refreshDownloadHeaders(next.id, forceRefresh = isStale)
                    if (refreshed != null) {
                        rawUrl = refreshed.first
                        headers = refreshed.second
                    }
                }
                triggerNetworkDownload(next.id, next.quality, rawUrl.takeIf { it.isNotEmpty() }, headers)
            }
        }
    }

    private suspend fun refreshDownloadHeaders(downloadId: String, forceRefresh: Boolean = true): Pair<String, Map<String, String>?>? {
        return withContext(Dispatchers.IO) {
            try {
                val entity = repository.getDownload(downloadId) ?: return@withContext null
                val rawSource = entity.sourceUrl.substringBefore("|HEADERS|")

                // Extract MovieBox subjectId from sourceUrl (e.g. /dash/6391474290696802080_... or /stream/...)
                // or fallback to entity.mediaId if numeric and long enough
                val subjectIdFromUrl = Regex("""/(?:dash|stream)/(\d+)""").find(rawSource)?.groupValues?.get(1)
                val subjectId = subjectIdFromUrl
                    ?: if (entity.mediaId.length >= 10 && entity.mediaId.all { it.isDigit() }) entity.mediaId else null

                if (subjectId == null) return@withContext null

                val res = kotlinx.coroutines.withTimeoutOrNull(25_000L) {
                    movieBoxRepository.getDownloadLinks(
                        subjectId = subjectId,
                        season = if (entity.mediaType == "tv") entity.season else null,
                        episode = if (entity.mediaType == "tv") entity.episode else null,
                        forceRefresh = forceRefresh
                    )
                } ?: return@withContext null

                val links = res.getOrNull() ?: return@withContext null
                val targetQualityInt = Regex("""(\d+)""").find(entity.quality)?.groupValues?.get(1)?.toIntOrNull() ?: 1080

                val matched = if (entity.mediaType == "tv") {
                    links.find { it.season == entity.season && it.episode == entity.episode && it.resolution == targetQualityInt }
                        ?: links.filter { it.season == entity.season && it.episode == entity.episode }.minByOrNull { Math.abs(it.resolution - targetQualityInt) }
                } else {
                    links.find { it.resolution == targetQualityInt }
                        ?: links.minByOrNull { Math.abs(it.resolution - targetQualityInt) }
                } ?: links.firstOrNull() ?: return@withContext null

                val freshHeaders = matched.headers
                val freshUrl = if (matched.url.isNotEmpty()) matched.url else rawSource

                if (!freshHeaders.isNullOrEmpty()) {
                    val headersJson = org.json.JSONObject(freshHeaders as Map<*, *>).toString()
                    val newSourceUrl = "$freshUrl|HEADERS|$headersJson"
                    repository.addDownload(entity.copy(sourceUrl = newSourceUrl))
                }

                Pair(freshUrl, freshHeaders)
            } catch (_: Exception) {
                null
            }
        }
    }

    private fun unpackSourceUrl(sourceUrl: String): Pair<String, Map<String, String>?> {
        if (sourceUrl.contains("|HEADERS|")) {
            val parts = sourceUrl.split("|HEADERS|", limit = 2)
            val url = parts[0]
            val headersMap = mutableMapOf<String, String>()
            try {
                val json = org.json.JSONObject(parts[1])
                val keys = json.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = json.optString(k)
                    if (v.isNotEmpty()) headersMap[k] = v
                }
            } catch (_: Exception) {}
            return Pair(url, if (headersMap.isNotEmpty()) headersMap else null)
        }
        return Pair(sourceUrl, null)
    }

    private fun triggerNetworkDownload(
        downloadId: String,
        quality: String,
        customUrl: String? = null,
        customHeaders: Map<String, String>? = null
    ) {
        val finalUrl = customUrl ?: return
        val isDash = finalUrl.contains(".mpd") || finalUrl.contains("/dash/")
        
        val file = if (isDash) {
            File(getApplication<Application>().filesDir, "downloads/$downloadId/index.mpd")
        } else {
            File(getApplication<Application>().filesDir, "downloads/$downloadId.mp4")
        }
        if (!file.parentFile!!.exists()) {
            file.parentFile!!.mkdirs()
        }

        com.aistudio.cinemios.fxtyr.utils.MultiThreadDownloader.startDownload(
            downloadId = downloadId,
            url = finalUrl,
            outputFile = file,
            scope = viewModelScope,
            headers = customHeaders,
            targetQuality = quality,
            onRefreshHeaders = {
                refreshDownloadHeaders(downloadId)
            },
            onProgress = { progress, downloaded, total, speedStr ->
                viewModelScope.launch(Dispatchers.Main) {
                    val current = repository.getDownload(downloadId)
                    if (current != null && current.status != "paused") {
                         repository.addDownload(current.copy(
                             progress = progress,
                             downloadedBytes = downloaded,
                             totalBytes = total,
                             status = "downloading",
                             downloadSpeed = speedStr
                         ))
                    }
                }
            },
            onComplete = { success ->
                viewModelScope.launch(Dispatchers.Main) {
                    if (currentDownloadId == downloadId) {
                        currentDownloadId = null
                    }
                    val current = repository.getDownload(downloadId)
                    if (current != null) {
                          if (success) {
                              repository.addDownload(current.copy(
                                  progress = 100,
                                  status = "completed",
                                  localFilePath = file.absolutePath,
                                  downloadSpeed = "مكتمل"
                              ))
                              // Log the completed download to the activity history
                              logActivity("DOWNLOADED", current.title)
                         } else if (current.status != "paused") {
                             repository.addDownload(current.copy(
                                 status = "error",
                                 downloadSpeed = "خطأ في التحميل"
                             ))
                         }
                    }
                    // Process next item in queue
                    processQueue()
                }
            }
        )
    }

    // Resume any pending downloads on startup
    fun resumePendingDownloads() {
        viewModelScope.launch {
            val all = repository.downloads.first()
            val hasRunning = all.any { it.status == "downloading" }
            // Reset any stuck "downloading" items back to "queued"
            all.filter { it.status == "downloading" }.forEach {
                repository.addDownload(it.copy(status = "queued", downloadSpeed = "في الانتظار"))
            }
            currentDownloadId = null
            processQueue()
        }
    }
}

class ViewModelFactory(private val application: Application) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        val api = com.aistudio.cinemios.fxtyr.data.remote.moviebox.api.MovieBoxApiImpl()
        val repository = com.aistudio.cinemios.fxtyr.data.remote.moviebox.repository.MovieBoxRepositoryImpl(application, api)

        if (modelClass.isAssignableFrom(MovieViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return MovieViewModel(application, repository) as T
        }
        if (modelClass.isAssignableFrom(com.aistudio.cinemios.fxtyr.data.remote.moviebox.viewmodel.MovieBoxViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return com.aistudio.cinemios.fxtyr.data.remote.moviebox.viewmodel.MovieBoxViewModel(repository) as T
        }
        if (modelClass.isAssignableFrom(ExploreViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return ExploreViewModel(repository) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
