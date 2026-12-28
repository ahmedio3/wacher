package com.aria.stream.ui.viewmodel

import com.aria.stream.utils.PrefsKeys

import com.aria.stream.utils.userMessageFor
import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.aria.stream.data.local.ContinueWatchingItem
import com.aria.stream.data.local.DownloadEntity
import com.aria.stream.data.local.EpisodeWatchStatusEntity
import com.aria.stream.data.local.LocalDataMigration
import com.aria.stream.data.local.MovieDatabase
import com.aria.stream.data.local.PlaybackPositionStore
import com.aria.stream.data.local.RecentViewedItem
import com.aria.stream.data.local.SubtitleDownloadEntity
import com.aria.stream.data.local.WatchlistEntity
import com.aria.stream.data.local.WatchStats
import com.aria.stream.data.local.WatchStatsStore
import com.aria.stream.data.remote.*
import com.aria.stream.data.repository.MovieRepository
import com.aria.stream.data.remote.moviebox.models.*
import com.aria.stream.data.remote.moviebox.repository.MovieBoxRepository
import com.aria.stream.data.social.LikedShowDoc
import com.aria.stream.data.social.SocialRepository
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URI

data class SubtitleBatchGroup(
    val batchId: String,
    val title: String,
    val fileName: String,
    val tmdbId: String,
    val mediaType: String,
    val count: Int,
    val items: List<SubtitleDownloadEntity>
)

/**
 * The downloads with the per-tick fields zeroed. A running download
 * rewrites progress/bytes/speed about once a second, and every
 * collector of the raw list recomposes on each write; the player
 * only reads identity, status and paths, so it collects this
 * stripped copy and stays still between real changes. Rows that
 * show live progress keep collecting the raw list.
 */
internal fun stripVolatileDownloadFields(
    downloads: List<DownloadEntity>
): List<DownloadEntity> = downloads.map {
    it.copy(
        progress = 0,
        downloadedBytes = 0L,
        totalBytes = 0L,
        downloadSpeed = ""
    )
}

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
    private val sharedPrefs = com.aria.stream.utils.AriaPrefs.get(application)

    /** Room access for the phase D stores, captured where application is in scope. */
    private val localDataDao = MovieDatabase.getDatabase(application).localDataDao

    // Default watch status (used by tap in DetailScreen)
    private val _defaultWatchStatus = MutableStateFlow(sharedPrefs.getString(PrefsKeys.DEFAULT_WATCH_STATUS, "PLAN_TO_WATCH") ?: "PLAN_TO_WATCH")
    val defaultWatchStatus: StateFlow<String> = _defaultWatchStatus.asStateFlow()

    fun setDefaultWatchStatus(status: String) {
        sharedPrefs.edit().putString(PrefsKeys.DEFAULT_WATCH_STATUS, status).apply()
        _defaultWatchStatus.value = status
    }

    // Which shelves the home screen shows
    private val _showContinueWatching = MutableStateFlow(sharedPrefs.getBoolean(PrefsKeys.HOME_SHOW_CONTINUE, true))
    val showContinueWatching: StateFlow<Boolean> = _showContinueWatching.asStateFlow()

    fun setShowContinueWatching(enabled: Boolean) {
        sharedPrefs.edit().putBoolean(PrefsKeys.HOME_SHOW_CONTINUE, enabled).apply()
        _showContinueWatching.value = enabled
    }

    private val _showMyList = MutableStateFlow(sharedPrefs.getBoolean(PrefsKeys.HOME_SHOW_MY_LIST, true))
    val showMyList: StateFlow<Boolean> = _showMyList.asStateFlow()

    fun setShowMyList(enabled: Boolean) {
        sharedPrefs.edit().putBoolean(PrefsKeys.HOME_SHOW_MY_LIST, enabled).apply()
        _showMyList.value = enabled
    }

    // Dark mode toggle
    private val _isDarkMode = MutableStateFlow(sharedPrefs.getBoolean(PrefsKeys.DARK_MODE, false))
    val isDarkMode: StateFlow<Boolean> = _isDarkMode.asStateFlow()

    fun setDarkMode(enabled: Boolean) {
        sharedPrefs.edit().putBoolean(PrefsKeys.DARK_MODE, enabled).apply()
        _isDarkMode.value = enabled
    }

    // Catalogue titles, descriptions and posters are always English; the
    // app interface itself remains formal Arabic.
    private val currentLang: String = "en"

    // Reactively observe local database Watchlist and Downloads
    val watchlist: StateFlow<List<WatchlistEntity>>
    /**
     * False until Room's first watchlist emission lands. The flow
     * starts as an empty list, so without this the home screen
     * flashes its empty/offline state at every cold start for
     * viewers whose list simply has not loaded yet.
     */
    private val _watchlistSettled = MutableStateFlow(false)
    val watchlistSettled: StateFlow<Boolean> = _watchlistSettled.asStateFlow()
    val downloads: StateFlow<List<DownloadEntity>>
    /** [downloads] minus the per-tick fields; see [stripVolatileDownloadFields]. */
    val playerDownloads: StateFlow<List<DownloadEntity>>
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

    /**
     * MAL is the anime-default search entry. It replaces only the old
     * factory default (TMDB) and only once: a deliberate later choice
     * of TMDB, MB or an extension is the viewer's and stays.
     */
    private fun initialSearchMode(): String {
        val saved = sharedPrefs.getString(PrefsKeys.SEARCH_MODE, null)
        if (!sharedPrefs.getBoolean(PrefsKeys.MAL_SEARCH_DEFAULT_APPLIED, false)) {
            sharedPrefs.edit()
                .putBoolean(PrefsKeys.MAL_SEARCH_DEFAULT_APPLIED, true)
                .apply()
            if (saved == null || saved == "tmdb") return "mal"
        }
        return saved ?: "mal"
    }

    // Search state and logic (owned by SearchController, created before init so init can start it)
    private val search: SearchController by lazy {
        SearchController(
            repository,
            movieBoxRepository,
            viewModelScope,
            { currentLang },
            { query, mode -> addRecentSearch(query, mode) },
            initialQuery = sharedPrefs.getString(PrefsKeys.SEARCH_QUERY, "") ?: "",
            initialMode = initialSearchMode(),
            extensionSearch = { providerName, query, page ->
                com.aria.stream.extensions.ExtensionHost
                    .manager(getApplication<Application>())
                    .search(providerName, query, page)
            }
        )
    }

    val searchQuery: StateFlow<String>
        get() = search.searchQuery

    val searchResults: StateFlow<RequestState<List<TmdbMediaItem>>>
        get() = search.searchResults

    val isMovieBoxSearchMode: StateFlow<Boolean>
        get() = search.isMovieBoxSearchMode

    /** "tmdb" | "moviebox" | "ext:<provider>" — the search entry picker. */
    val searchMode: StateFlow<String>
        get() = search.searchMode

    val extensionSearchResults:
        StateFlow<RequestState<List<com.aria.stream.extensions.ExtensionSearchItem>>>
        get() = search.extensionSearchResults

    val malSearchResults:
        StateFlow<RequestState<List<com.aria.stream.mal.MalAnime>>>
        get() = search.malSearchResults

    val searchHasNext: StateFlow<Boolean>
        get() = search.searchHasNext

    val searchLoadingMore: StateFlow<Boolean>
        get() = search.searchLoadingMore

    val searchLoadMoreError: StateFlow<String?>
        get() = search.searchLoadMoreError

    fun loadMoreSearchResults() = search.loadMoreSearchResults()


    val movieBoxSearchResults: StateFlow<RequestState<List<com.aria.stream.data.remote.moviebox.models.SearchResult>>>
        get() = search.movieBoxSearchResults

    val searchSuggestions: StateFlow<List<SearchSuggestion>>
        get() = search.searchSuggestions

    val searchV2Tabs: StateFlow<List<SearchV2Tab>>
        get() = search.searchV2Tabs

    val selectedSearchTab: StateFlow<String>
        get() = search.selectedSearchTab

    val searchV2Groups: StateFlow<List<SearchV2Group>>
        get() = search.searchV2Groups

    val popularSearches: StateFlow<RequestState<PopularSearches>>
        get() = search.popularSearches

    val isSearchActive: StateFlow<Boolean>
        get() = search.isSearchActive

    // Cached details states (owned by DetailsController)
    val movieDetails: StateFlow<Map<Int, RequestState<TmdbMovieDetails>>>
        get() = details.movieDetails

    val tvDetails: StateFlow<Map<Int, RequestState<TmdbTvDetails>>>
        get() = details.tvDetails

    val seasonDetails: StateFlow<Map<String, RequestState<TmdbSeasonDetails>>>
        get() = details.seasonDetails

    val movieCertifications: StateFlow<Map<Int, RequestState<String>>>
        get() = details.movieCertifications

    val tvContentRatings: StateFlow<Map<Int, RequestState<String>>>
        get() = details.tvContentRatings

    val movieSimilar: StateFlow<Map<Int, RequestState<List<TmdbMediaItem>>>>
        get() = details.movieSimilar

    val movieRecommendations: StateFlow<Map<Int, RequestState<List<TmdbMediaItem>>>>
        get() = details.movieRecommendations

    val tvSimilar: StateFlow<Map<Int, RequestState<List<TmdbMediaItem>>>>
        get() = details.tvSimilar

    val tvRecommendations: StateFlow<Map<Int, RequestState<List<TmdbMediaItem>>>>
        get() = details.tvRecommendations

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
            downloadController.triggerNetworkDownload(queueItem.downloadId, queueItem.quality, customUrl, queueItem.headers)
        }
    }

    fun failedBackgroundScrape(queueItem: BackgroundQueueItem, reason: String) {
        viewModelScope.launch {
            _backgroundScrapeQueue.value = null
            val dbg = """
                [تفاصيل تشخيص فشل التنزيل المسبق للرابط للبث المباشر - من الخارج]
                * رقم التنزيل (ID): ${queueItem.downloadId}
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

    // Curated MovieBox homepage rails (dedicated screen, loaded on demand)
    private val _homeSections = MutableStateFlow<RequestState<List<HomeSection>>>(RequestState.Idle)
    val homeSections: StateFlow<RequestState<List<HomeSection>>> = _homeSections.asStateFlow()

    private val _isRefreshingHome = MutableStateFlow(false)
    val isRefreshingHome: StateFlow<Boolean> = _isRefreshingHome.asStateFlow()

    /** Filler classification per absolute episode, asked for once per show. */
    // Keyed by id and title: the downloads page can ask before it knows the show's
    // real name, and that answer must not stand in for the proper one.
    private val fillerCache = com.aria.stream.utils.BoundedCache<String, Map<Int, String>>(32)
    /** The dao, captured where the constructor's application is in scope. */
    private val appDao by lazy { MovieDatabase.getDatabase(application).movieDao }

    private val animeFiller by lazy {
        com.aria.stream.data.remote.AnimeFillerSource(
            application,
            MovieDatabase.getDatabase(application).movieDao
        )
    }

    /**
     * Skip segments for one episode: on the device first, then the
     * network. A work with a MAL id asks AniSkip first — its timings are
     * submitted per MAL entry — and TheIntroDB only when AniSkip has
     * nothing for the episode.
     */
    suspend fun skipSegmentsFor(
        tmdbId: Int,
        isTv: Boolean,
        season: Int,
        episode: Int,
        durationMs: Long,
        malId: Int = 0
    ): IntroDbResponse? = try {
        // AniSkip timings are per episode of a series; a MAL film is
        // not episode 1 and must never be asked as one.
        val aniSkip = if (isTv && malId > 0 && episode > 0) {
            SkipSegments.loadAniSkip(
                malId = malId,
                episode = episode,
                durationMs = durationMs,
                dao = appDao
            )
        } else {
            null
        }
        aniSkip ?: SkipSegments.load(
            tmdbId = tmdbId,
            isTv = isTv,
            season = season,
            episode = episode,
            durationMs = durationMs,
            dao = appDao
        )
    } catch (caught: Exception) {
        if (caught is kotlinx.coroutines.CancellationException &&
            caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
        null
    }

    suspend fun fillerFor(tmdbId: Int, title: String): Map<Int, String> {
        val key = "$tmdbId|${title.trim().lowercase()}"
        fillerCache[key]?.let { return it }
        val map = try {
            animeFiller.fillerMap(tmdbId, title)
        } catch (caught: Exception) {
            if (caught is kotlinx.coroutines.CancellationException &&
                caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
            emptyMap()
        }
        fillerCache[key] = map
        return map
    }

    init {
        val database = MovieDatabase.getDatabase(application)
        repository = MovieRepository(database.movieDao)
        
        watchlist = repository.watchlist
            .onEach { _watchlistSettled.value = true }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

        downloads = repository.downloads
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

        playerDownloads = downloads
            .map { stripVolatileDownloadFields(it) }
            .distinctUntilChanged()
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

        search.startDebouncedSearch()
    }

    // Recent search queries and recently viewed shows (stored in RecentHistoryStore)
    private val recentHistory = RecentHistoryStore(sharedPrefs, localDataDao, viewModelScope)

    val recentSearches: StateFlow<List<RecentSearch>> = recentHistory.recentSearches

    fun addRecentSearch(query: String, mode: String = "") =
        recentHistory.addRecentSearch(query, mode)

    fun removeRecentSearch(query: String) = recentHistory.removeRecentSearch(query)

    fun clearRecentSearches() = recentHistory.clearRecentSearches()

    val recentViewedShows: StateFlow<List<RecentViewedItem>> = recentHistory.recentViewedShows

    fun recordRecentView(item: RecentViewedItem) = recentHistory.recordRecentView(item)

    fun clearRecentViewedShows() = recentHistory.clearRecentViewedShows()

    // Continue watching (stored in ContinueWatchingStore)
    private val continueWatchingStore = ContinueWatchingStore(sharedPrefs, localDataDao, viewModelScope)

    private val likedShowsStore = LikedShowsStore(sharedPrefs, localDataDao, viewModelScope)
    val likedShows: StateFlow<List<LikedShow>> = likedShowsStore.liked

    // Runs after the stores above are built, so it can read the local cache.
    init {
        startLikesSync()
        startContinueWatchingSync()
        // The search word and its mode are kept on disk, so the system killing
        // the process does not put an empty box back. Typing waits 400 ms before
        // it becomes a write.
        viewModelScope.launch {
            search.searchQuery.debounce(400).collect { query ->
                sharedPrefs.edit().putString(PrefsKeys.SEARCH_QUERY, query).apply()
            }
        }
        viewModelScope.launch {
            search.searchMode.collect { mode ->
                sharedPrefs.edit().putString(PrefsKeys.SEARCH_MODE, mode).apply()
            }
        }
    }

    fun recordLike(mediaKey: String, tmdbId: String, mediaType: String, title: String, posterPath: String?) {
        likedShowsStore.put(
            LikedShow(
                mediaKey = mediaKey,
                tmdbId = tmdbId,
                mediaType = mediaType,
                title = title,
                posterPath = posterPath.orEmpty(),
                likedAt = System.currentTimeMillis()
            )
        )
    }

    fun forgetLike(mediaKey: String) = likedShowsStore.remove(mediaKey)

    /**
     * Keeps "أعجبني" in step with the account's cloud mirror: the local list is
     * only a cache, the mirror under users/{uid}/likedShows is the truth. The
     * pre-mirror likes of this device are pushed up once, and the local copy is
     * only replaced after the upload succeeds.
     */
    private fun startLikesSync() {
        viewModelScope.launch {
            authUidFlow().collectLatest { uid ->
                if (uid == null) return@collectLatest
                try {
                    if (!likedShowsStore.hasMigrated(uid)) {
                        val local = likedShowsStore.all()
                        if (local.isNotEmpty()) {
                            SocialRepository.migrateLikes(
                                accountUid = uid,
                                rows = local.map {
                                    LikedShowDoc(
                                        mediaKey = it.mediaKey,
                                        tmdbId = it.tmdbId,
                                        mediaType = it.mediaType,
                                        title = it.title,
                                        posterPath = it.posterPath,
                                        likedAt = it.likedAt
                                    )
                                }
                            )
                        }
                        likedShowsStore.markMigrated(uid)
                    }
                } catch (caught: Exception) {
                    if (caught is kotlinx.coroutines.CancellationException &&
                        caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
                    // Offline: keep the local copy and try again next launch.
                }
                try {
                    SocialRepository.observeLikedShows(uid).collect { rows ->
                        likedShowsStore.replaceAll(
                            rows.map {
                                LikedShow(
                                    mediaKey = it.mediaKey,
                                    tmdbId = it.tmdbId,
                                    mediaType = it.mediaType,
                                    title = it.title,
                                    posterPath = it.posterPath,
                                    likedAt = it.likedAt
                                )
                            }
                        )
                    }
                } catch (caught: Exception) {
                    if (caught is kotlinx.coroutines.CancellationException &&
                        caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
                    // The listener ends when the account signs out; the cache stays.
                }
            }
        }
    }

    /**
     * Keeps the continue-watching shelf on the account: on sign-in the
     * account copy merges with this device's (union, newest wins,
     * deletions stay deleted) and the merged shelf is pushed back; after
     * that, local changes push debounced and account changes merge in
     * live. Signed out, the shelf is local exactly as before.
     */
    private fun startContinueWatchingSync() {
        viewModelScope.launch {
            authUidFlow().collectLatest { uid ->
                if (uid == null) return@collectLatest
                var lastPushed: String? = null
                try {
                    val remote = SocialRepository.pullContinueWatching()
                    val merged = remote?.let { continueWatchingStore.mergeCloud(it) }
                    val snapshot = merged ?: continueWatchingStore.cloudSnapshotJson()
                    if (SocialRepository.pushContinueWatching(snapshot)) {
                        lastPushed = snapshot
                    }
                } catch (caught: Exception) {
                    if (caught is kotlinx.coroutines.CancellationException &&
                        caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
                    // Offline: the local shelf stands, next launch retries.
                }
                launch {
                    try {
                        SocialRepository.observeContinueWatching(uid).collect { json ->
                            if (json == null || json == lastPushed) return@collect
                            val merged = continueWatchingStore.mergeCloud(json)
                                ?: return@collect
                            if (merged != json &&
                                SocialRepository.pushContinueWatching(merged)
                            ) {
                                lastPushed = merged
                            }
                        }
                    } catch (caught: Exception) {
                        if (caught is kotlinx.coroutines.CancellationException &&
                            caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
                    }
                }
                // Local changes (progress, removal, a finished film) push
                // after a short quiet window, so playback is not a write
                // every few seconds but a deletion lands promptly.
                continueWatchingStore.continueWatching.collectLatest {
                    delay(3_000L)
                    val snapshot = continueWatchingStore.cloudSnapshotJson()
                    if (snapshot != lastPushed &&
                        SocialRepository.pushContinueWatching(snapshot)
                    ) {
                        lastPushed = snapshot
                    }
                }
            }
        }
    }

    private fun authUidFlow(): Flow<String?> = callbackFlow {
        val auth = FirebaseAuth.getInstance()
        trySend(auth.currentUser?.uid)
        val listener = FirebaseAuth.AuthStateListener { trySend(it.currentUser?.uid) }
        auth.addAuthStateListener(listener)
        awaitClose { auth.removeAuthStateListener(listener) }
    }
    val continueWatching: StateFlow<List<ContinueWatchingItem>> = continueWatchingStore.continueWatching

    // ------------------------------------------------------------- watch stats

    private val watchStatsStore = WatchStatsStore(sharedPrefs, localDataDao, viewModelScope)
    val watchStats: StateFlow<WatchStats> = watchStatsStore.stats
    private var statsSyncJob: Job? = null
    private var statsRestoreAttempted = false

    /** The stats page reads this; it never waits on the network. */
    fun refreshWatchStats() = watchStatsStore.refresh()

    /**
     * Deletes works from the statistics for good: their title rows and
     * every watch-log session go locally, and the pruned blob is pushed
     * to the account at once so the cloud copy loses them too.
     */
    fun deleteWatchStatsTitles(mediaKeys: Set<String>) {
        if (mediaKeys.isEmpty()) return
        viewModelScope.launch {
            watchStatsStore.awaitLoaded()
            watchStatsStore.deleteTitles(mediaKeys)
            // Serializing the blob is background work, not Main's.
            val snapshot = withContext(Dispatchers.Default) {
                watchStatsStore.snapshotJson()
            }
            SocialRepository.pushWatchStats(snapshot)
        }
    }

    /**
     * Fills the store from the account once per launch, and only when this device
     * has nothing of its own, so a reinstall gets its history back without ever
     * overwriting fresher local numbers.
     */
    fun ensureWatchStatsRestored() {
        if (statsRestoreAttempted) return
        statsRestoreAttempted = true
        viewModelScope.launch {
            // The stored blob parses in the background now; asking
            // hasAnything before it lands would mistake a full
            // history for an empty device and restore over it.
            watchStatsStore.awaitLoaded()
            if (watchStatsStore.stats.value.hasAnything) return@launch
            val remote = SocialRepository.pullWatchStats() ?: return@launch
            watchStatsStore.restoreFrom(remote)
        }
    }

    /**
     * Pushes the blob to the account at most once every 20 seconds while the
     * player keeps reporting, so a long episode is one write, not hundreds.
     */
    private fun scheduleStatsSync() {
        if (statsSyncJob?.isActive == true) return
        statsSyncJob = viewModelScope.launch {
            delay(20_000L)
            val snapshot = withContext(Dispatchers.Default) {
                watchStatsStore.snapshotJson()
            }
            SocialRepository.pushWatchStats(snapshot)
        }
    }

    /**
     * Poster/title of the page the user pressed play from, keyed by parent id.
     * MovieBox ids are not TMDB ids, so their artwork can only come from here.
     */
    private data class PlaybackSource(
        val title: String,
        val posterPath: String,
        val isMovieBox: Boolean
    )

    private val playbackSources = mutableMapOf<String, PlaybackSource>()

    /** Registers the artwork of a details page before playback starts. */
    fun rememberPlaybackSource(
        parentId: String,
        title: String,
        posterPath: String,
        isMovieBox: Boolean
    ) {
        if (parentId.isBlank() || title.isBlank()) return
        playbackSources[parentId] = PlaybackSource(title, posterPath, isMovieBox)
        if (playbackSources.size > 60) {
            playbackSources.remove(playbackSources.keys.first())
        }
    }

    /** Removes one show from the continue-watching shelf (long-press menu). */
    fun removeFromContinueWatching(mediaId: String) {
        continueWatchingStore.remove(mediaId)
    }

    // Manual MovieBox matches, keyed by the TMDB id of the title.
    private val movieBoxOverrideStore = MovieBoxOverrideStore(sharedPrefs, localDataDao, viewModelScope)
    val movieBoxOverrides: StateFlow<Map<String, MovieBoxOverride>> =
        movieBoxOverrideStore.overrides

    fun movieBoxOverrideFor(parentId: String, isTv: Boolean? = null): MovieBoxOverride? =
        movieBoxOverrideStore.get(parentId, isTv)

    fun setMovieBoxOverride(parentId: String, override: MovieBoxOverride) {
        if (parentId.isBlank() || override.subjectId.isBlank()) return
        movieBoxOverrideStore.put(parentId, override)
    }

    fun clearMovieBoxOverride(parentId: String, isTv: Boolean? = null) {
        movieBoxOverrideStore.remove(parentId, isTv)
    }

    // Phase D: migrate the JSON stores to Room, least risky first and the
    // watch statistics last (cloud mirror). Each store dual-reads behind
    // its flag and dual-writes its JSON mirror this release, so this runs
    // quietly in the background and a failure only retries next launch.
    init {
        viewModelScope.launch(Dispatchers.IO) {
            LocalDataMigration.runAll(
                recentHistory = recentHistory,
                movieBoxOverrides = movieBoxOverrideStore,
                likedShows = likedShowsStore,
                continueWatching = continueWatchingStore,
                watchStats = watchStatsStore,
                watchlist = repository
            )
        }
    }

    /** How this playback started, for the watch log's session entry. */
    fun notePlayback(source: String, quality: String, ttffMs: Long) =
        watchStatsStore.notePlayback(source, quality, ttffMs)

    /** The stream that failed, for the watch log's session entry. */
    fun notePlaybackFailure(url: String, host: String, reason: String) =
        watchStatsStore.notePlaybackFailure(url, host, reason)

    // MovieBox season lists the player loaded, by parent id. The
    // progress path below needs them to know what follows a finished
    // episode; fetching inside it would race the periodic writes.
    private val movieBoxSeasonsByParent =
        mutableMapOf<String, List<MovieBoxSeason>>()

    /** The player hands over a MovieBox series' seasons once loaded. */
    fun noteMovieBoxSeasons(parentId: String, seasons: List<MovieBoxSeason>) {
        if (seasons.isNotEmpty()) movieBoxSeasonsByParent[parentId] = seasons
    }

    /**
     * What follows this episode, from every catalog already in hand:
     * the extension session, the MovieBox seasons the player loaded,
     * fetched TMDB seasons, and downloaded episodes. Nothing is
     * fetched here; a catalog that never loaded yields Unknown and
     * the shelf keeps its old forward pointer.
     */
    private fun nextEpisodeFor(
        parentId: String,
        season: Int,
        episode: Int
    ): NextEpisode {
        val catalogs = mutableListOf<List<SeasonEpisodes>>()
        var endKnown = false

        val session = com.aria.stream.extensions.ExtensionHost.playbackSession
            ?.takeIf { it.parentId == parentId && it.episodes.isNotEmpty() }
        if (session != null) {
            catalogs += extensionEpisodeCatalog(session.episodes)
            endKnown = true
        }

        movieBoxSeasonsByParent[parentId]?.let { seasons ->
            catalogs += movieBoxEpisodeCatalog(seasons)
            endKnown = true
        }

        val parentInt = parentId.toIntOrNull()
        val tvState = parentInt?.let { details.tvDetails.value[it] }
        if (parentInt != null && tvState is RequestState.Success) {
            val seasons = tvState.data.seasons.orEmpty()
                .map { it.seasonNumber }.filter { it > 0 }
            val fetched = seasons.mapNotNull { number ->
                val state = details.seasonDetails.value["$parentId-$number"]
                (state as? RequestState.Success)?.data?.let { number to it }
            }.toMap()
            if (fetched.isNotEmpty()) {
                val today = java.time.LocalDate.now().toString()
                catalogs += tmdbEpisodeCatalog(fetched, today)
            }
            // TMDB only proves the end when no later season exists
            // and the current season's real list is in hand; a later
            // season that has not aired yet is not the end.
            if (seasons.none { it > season } && season in fetched) {
                endKnown = true
            }
        }

        val downloaded = downloads.value
            .filter { it.mediaId == parentId && it.status == "completed" }
            .map { it.season to it.episode }
        if (downloaded.isNotEmpty()) {
            catalogs += downloadedEpisodeCatalog(downloaded)
        }

        return resolveNextEpisode(
            season, episode, mergeEpisodeCatalogs(catalogs), endKnown
        )
    }

    /**
     * Called periodically by the player. Keeps one entry per series (latest episode)
     * and one per movie, and drops entries that are effectively finished.
     */
    fun updatePlaybackProgress(
        rawMediaId: String,
        playbackTitle: String,
        positionMs: Long,
        durationMs: Long
    ) {
        // Continue watching and positions use the source-less
        // identity; only the download row keeps its "-ext" suffix.
        val mediaId = SubtitleHelper.canonicalMediaId(rawMediaId)
        // Opening an episode records it at once, even before five
        // seconds play or the stream reports a duration: the old
        // guards here are why a just-opened episode often never
        // reached the shelf at all.
        if (mediaId.isBlank() || positionMs < 0L) return

        val tvInfo = SubtitleHelper.parseTvMediaId(mediaId)
        val isTv = tvInfo != null
        val parentId = tvInfo?.parentId ?: mediaId
        // TMDB ids are numeric; MovieBox subject ids are too long for Int and
        // must still be recorded, so only the TMDB lookups need the number.
        val parentInt = parentId.toIntOrNull()
        val season = tvInfo?.season ?: 0
        val episode = tvInfo?.episode ?: 0

        val progress = if (durationMs > 0L) {
            positionMs.toFloat() / durationMs.toFloat()
        } else {
            0f
        }
        val current = continueWatchingStore.continueWatching.value
        val existing = current.firstOrNull { it.id == mediaId }
        val seriesEntry = if (isTv) {
            current.firstOrNull { it.mediaType == "tv" && it.parentId == parentId }
        } else {
            existing
        }
        val download = downloads.value.firstOrNull {
            it.status == "completed" &&
                (it.id == mediaId || it.id == "$mediaId-ext" || it.id == "$mediaId-afy") &&
                completedDownloadFileExists(it)
        }

        // Statistics are recorded before the shelf cleanup below, because a
        // finished episode is still a watched one. Time is added as it plays, so
        // a session that crosses 06:00 lands on both days by itself.
        watchStatsStore.recordProgress(
            mediaId = mediaId,
            title = seriesEntry?.title?.takeIf { it.isNotBlank() }
                ?: playbackSources[parentId]?.title?.takeIf { it.isNotBlank() }
                ?: playbackTitle,
            mediaType = if (isTv) "tv" else "movie",
            parentKey = parentId,
            posterPath = seriesEntry?.posterPath?.takeIf { it.isNotBlank() }
                ?: playbackSources[parentId]?.posterPath.orEmpty(),
            positionMs = positionMs,
            durationMs = durationMs,
            season = season,
            episode = episode
        )
        scheduleStatsSync()

        // The one pos/dur source of truth: the shelf, the player resume and
        // the download rows all read the position written here.
        PlaybackPositionStore.put(mediaId, positionMs, durationMs)

        // Finished or almost finished. A film leaves the shelf; a
        // series stays, pointing at the next episode unstarted —
        // deleting the whole series here, then refusing to record
        // the next episode until it had played five seconds with
        // a known duration, is what made works vanish.
        val finished = durationMs > 0L && progress >= 0.80f
        if (finished) {
            val rest = current.filterNot {
                if (isTv) it.mediaType == "tv" && it.parentId == parentId
                else it.id == mediaId
            }
            val base = seriesEntry ?: ContinueWatchingItem(
                id = mediaId,
                parentId = parentId,
                title = playbackSources[parentId]?.title
                    ?.takeIf { it.isNotBlank() }
                    ?: playbackTitle.substringBefore(" - ").trim()
                        .ifBlank { playbackTitle.trim() },
                episodeTitle = "",
                posterPath = playbackSources[parentId]?.posterPath
                    .orEmpty(),
                imagePath = "",
                mediaType = if (isTv) "tv" else "movie",
                season = season,
                episode = episode,
                positionMs = positionMs,
                durationMs = durationMs,
                updatedAt = System.currentTimeMillis(),
                localFilePath = "",
                isMovieBox = playbackSources[parentId]?.isMovieBox
                    ?: false
            )
            // A series finale leaves nothing: the entry is removed
            // with a tombstone like a finished film, so the deletion
            // syncs instead of a phantom next episode propagating.
            val nextEntry = if (isTv) {
                nextEpisodeEntry(
                    base.copy(
                        id = mediaId,
                        season = season,
                        episode = episode
                    ),
                    System.currentTimeMillis(),
                    nextEpisodeFor(parentId, season, episode)
                )
            } else {
                null
            }
            val updated = listOfNotNull(nextEntry) + rest
            continueWatchingStore.replace(
                shapeContinueWatching(updated),
                tombstoneKeys = when {
                    !isTv -> setOf("movie:$mediaId")
                    nextEntry == null -> setOf("tv:$parentId")
                    else -> emptySet()
                }
            )
            return
        }

        var resolvedTitle = seriesEntry?.title.orEmpty()
        var poster = seriesEntry?.posterPath.orEmpty()
        // Never carry an episode still or resume file from a different episode.
        var image = if (existing?.id == mediaId) existing.imagePath else ""
        var episodeTitle = if (existing?.id == mediaId) existing.episodeTitle else ""

        if (isTv) {
            val tvState = parentInt?.let { details.tvDetails.value[it] }
            if (tvState is RequestState.Success) {
                val tv = tvState.data
                if (!tv.name.isNullOrBlank()) resolvedTitle = tv.name
                if (!tv.posterPath.isNullOrBlank()) poster = tv.posterPath
                if (!tv.backdropPath.isNullOrBlank()) image = tv.backdropPath
            }

            // Season details are also fetched by the player, so use them even when
            // the user opened the episode directly from Downloads.
            val seasonState = details.seasonDetails.value["$parentId-$season"]
            if (seasonState is RequestState.Success) {
                val ep = seasonState.data.episodes?.firstOrNull { it.episodeNumber == episode }
                if (ep != null) {
                    if (!ep.name.isNullOrBlank()) episodeTitle = ep.name
                    if (!ep.stillPath.isNullOrBlank()) image = ep.stillPath
                }
            }
        } else {
            val movieState = parentInt?.let { details.movieDetails.value[it] }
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
        val source = playbackSources[parentId]
        val fromMovieBox = source?.isMovieBox == true ||
            existing?.isMovieBox == true ||
            seriesEntry?.isMovieBox == true

        if (poster.isBlank()) {
            poster = source?.posterPath
                ?: download?.posterPath
                ?: recentHistory.recentViewedShows.value.firstOrNull { it.id == parentId }?.posterPath
                ?: ""
        }
        if (image.isBlank()) {
            image = if (isTv && !download?.stillPath.isNullOrBlank()) {
                download?.stillPath.orEmpty()
            } else {
                download?.posterPath ?: poster
            }
        }
        if (resolvedTitle.isBlank() && source != null) {
            resolvedTitle = source.title
        }
        if (resolvedTitle.isBlank()) resolvedTitle = parentId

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
            // An existing entry for this same episode may keep its
            // file only while that file is still on disk.
            localFilePath = download?.localFilePath
                ?: existing?.localFilePath?.takeIf {
                    it.isNotBlank() && File(it).exists()
                } ?: "",
            isMovieBox = fromMovieBox
        )

        val updated = buildList {
            add(item)
            addAll(
                current.filterNot {
                    if (isTv) it.mediaType == "tv" && it.parentId == parentId
                    else it.id == mediaId
                }
            )
        }

        continueWatchingStore.replace(shapeContinueWatching(updated))
    }

    fun openSearch() = search.openSearch()

    fun closeSearch() = search.closeSearch()

    fun updateSearchMode(isMovieBox: Boolean) = search.updateSearchMode(isMovieBox)

    fun updateSearchMode(mode: String) = search.updateSearchMode(mode)

    fun setSearchQueryOnly(query: String) = search.setSearchQueryOnly(query)

    fun onSearchQueryChange(query: String) = search.setSearchQueryOnly(query)

    /** Called when the user taps an autocomplete chip. */
    fun applySearchSuggestion(text: String) = search.applySearchSuggestion(text)

    /** Called when the user switches between `/search_v2` tabs. */
    fun selectSearchTab(tabKey: String) = search.selectSearchTab(tabKey)

    fun fetchPopularSearches(force: Boolean = false) = search.fetchPopularSearches(force)

    fun triggerSearch() = search.triggerSearch()

    fun performSearch(
        query: String,
        saveToHistory: Boolean = false,
        preserveTab: Boolean = false
    ) = search.performSearch(query, saveToHistory, preserveTab)


    fun logActivity(action: String, title: String) {
        android.util.Log.d("MovieViewModel", "Activity: $action - $title")
    }

    /** True while a home fetch is in flight. Tapped retries used to stack a new
     *  pair of requests on top of the running ones, which on a slow link made the
     *  wait longer instead of shorter. Touched from the main thread only. */
    private var homeFetchRunning = false

    fun fetchHomeContent() {
        if (homeFetchRunning) return
        homeFetchRunning = true
        viewModelScope.launch {
            try {
                // Join both children: the guard used to reset the
                // moment they were launched, so every retry tap
                // started another fetch over the running one.
                kotlinx.coroutines.coroutineScope {
                    launch { fetchTrendingMovies() }
                    launch { fetchTrendingTv() }
                }
            } finally {
                homeFetchRunning = false
            }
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
                            userMessageFor(it, "تعذر تحميل أقسام MovieBox")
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
        // Keep loaded rails on screen while a retry runs; only a
        // first load shows the skeleton.
        if (_trendingMovies.value !is RequestState.Success) {
            _trendingMovies.value = RequestState.Loading
        }
        try {
            val response = repository.getTrendingMovies(language = currentLang)
            val list = response.results?.map { it.copy(mediaType = "movie") } ?: emptyList()
            _trendingMovies.value = RequestState.Success(list)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException &&
                e !is kotlinx.coroutines.TimeoutCancellationException) throw e
            if (_trendingMovies.value !is RequestState.Success) {
                _trendingMovies.value = RequestState.Error(userMessageFor(e, "خطأ"))
            }
        }
    }

    private suspend fun fetchTrendingTv() {
        if (_trendingTv.value !is RequestState.Success) {
            _trendingTv.value = RequestState.Loading
        }
        try {
            val response = repository.getTrendingTv(language = currentLang)
            val list = response.results?.map { it.copy(mediaType = "tv") } ?: emptyList()
            _trendingTv.value = RequestState.Success(list)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException &&
                e !is kotlinx.coroutines.TimeoutCancellationException) throw e
            if (_trendingTv.value !is RequestState.Success) {
                _trendingTv.value = RequestState.Error(userMessageFor(e, "خطأ"))
            }
        }
    }

    // TMDB details (logic lives in DetailsController)
    private val details: DetailsController by lazy {
        DetailsController(repository, viewModelScope) { currentLang }
    }

    fun fetchMovieDetails(movieId: Int) = details.fetchMovieDetails(movieId)

    fun fetchTvDetails(tvId: Int) = details.fetchTvDetails(tvId)

    fun fetchSeasonDetails(tvId: Int, seasonNumber: Int) = details.fetchSeasonDetails(tvId, seasonNumber)

    fun fetchMovieCertification(movieId: Int) = details.fetchMovieCertification(movieId)

    fun fetchTvContentRating(tvId: Int) = details.fetchTvContentRating(tvId)

    fun fetchMovieSimilar(movieId: Int) = details.fetchMovieSimilar(movieId)

    fun fetchMovieRecommendations(movieId: Int) = details.fetchMovieRecommendations(movieId)

    /** Recommendations for the "عروض مشابهة" page; no request when the details already carry them. */
    fun ensureRecommendations(mediaId: Int, mediaType: String) =
        details.ensureRecommendations(mediaId, isTv = mediaType != "movie")

    suspend fun fetchRecommendationsPage(mediaId: Int, mediaType: String, page: Int) =
        details.fetchRecommendationsPage(mediaId, isTv = mediaType != "movie", page = page)

    fun fetchTvSimilar(tvId: Int) = details.fetchTvSimilar(tvId)

    fun fetchTvRecommendations(tvId: Int) = details.fetchTvRecommendations(tvId)

    // Offline fallback: locally cached season totals
    suspend fun getSeasonMeta(tvId: Int): List<com.aria.stream.data.local.SeasonMetaEntity> {
        return repository.getSeasonMeta(tvId)
    }

    // WATCHLIST OPERATIONS
    // Watchlist + episode watched status (logic lives in WatchlistController)
    private val watchlistController: WatchlistController by lazy {
        WatchlistController(repository, viewModelScope, { _defaultWatchStatus.value }, { currentLang })
    }

    fun toggleWatchlist(id: String, title: String, posterPath: String, mediaType: String, rating: Double) {
        rememberWorkRef(id, title, posterPath, mediaType)
        watchlistController.toggleWatchlist(id, title, posterPath, mediaType, rating)
    }

    /**
     * Keeps a work's description when it is saved to the list, so the
     * list can reopen it later whatever its origin. The merge in the
     * store preserves provider/detail url written by its detail page.
     */
    private fun rememberWorkRef(id: String, title: String, posterPath: String, mediaType: String) {
        if (id.isBlank()) return
        val parentId = com.aria.stream.utils.WorkKeys.keyFor(
            SubtitleHelper.parentMediaId(id), mediaType
        )
        com.aria.stream.data.local.WorkRefStore.putAsync(
            getApplication(),
            com.aria.stream.data.local.WorkRefEntity(
                parentId = parentId,
                kind = com.aria.stream.utils.WorkRouting.kindNameFor(parentId),
                malId = parentId.removePrefix("ext_mal").toIntOrNull() ?: 0,
                title = title,
                posterUrl = posterPath,
                mediaType = mediaType
            )
        )
    }

    fun saveToWatchlistWithStatus(id: String, title: String, posterPath: String, mediaType: String, rating: Double, status: String) {
        rememberWorkRef(id, title, posterPath, mediaType)
        watchlistController.saveToWatchlistWithStatus(id, title, posterPath, mediaType, rating, status)
    }

    fun deleteFromWatchlist(id: String) = watchlistController.deleteFromWatchlist(id)

    fun restoreToWatchlist(item: com.aria.stream.data.local.WatchlistEntity) =
        watchlistController.restoreToWatchlist(item)

    fun isItemInWatchlist(id: String, mediaType: String = ""): Flow<Boolean> =
        watchlistController.isItemInWatchlist(id, mediaType)

    fun toggleEpisodeWatchStatus(tmdbId: String, season: Int, episode: Int) =
        watchlistController.toggleEpisodeWatchStatus(tmdbId, season, episode)

    fun markAllEpisodesAsWatched(tmdbId: String, season: Int) =
        watchlistController.markAllEpisodesAsWatched(tmdbId, season)

    fun markAllEpisodesAsUnwatched(tmdbId: String, season: Int) =
        watchlistController.markAllEpisodesAsUnwatched(tmdbId, season)

    // Downloads (queue logic lives in DownloadController, which outlives the screen)
    private val downloadController: DownloadController by lazy {
        DownloadController.shared(getApplication<Application>(), repository, movieBoxRepository)
    }

    // The first download asks for the notification permission the foreground
    // service needs; MainActivity listens and shows the system dialog.
    private val _notificationPermissionRequests = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val notificationPermissionRequests: SharedFlow<Unit> = _notificationPermissionRequests.asSharedFlow()

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(
            getApplication<Application>(),
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) _notificationPermissionRequests.tryEmit(Unit)
    }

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
        customHeaders: Map<String, String>? = null,
        source: String = "",
        expectedSizeBytes: Long = 0L
    ) {
        requestNotificationPermissionIfNeeded()
        downloadController.requestDownload(mediaId, title, posterPath, stillPath, mediaType, season, episode, quality, customUrl, customHeaders, source, expectedSizeBytes)
    }

    fun pauseDownload(downloadId: String, reason: String = "unknown") =
        downloadController.pauseDownload(downloadId, reason)

    fun resumeDownload(downloadId: String) = downloadController.resumeDownload(downloadId)

    fun deleteDownload(downloadId: String) = downloadController.deleteDownload(downloadId)

    // Resume any pending downloads on startup
    fun resumePendingDownloads() = downloadController.resumePendingDownloads()

    /** Re-checks completed downloads against the disk when the screen opens. */
    fun verifyCompletedFiles() = downloadController.verifyCompletedFiles()

    // Saved subtitles (logic lives in SubtitleDownloadStore)
    private val subtitleStore: SubtitleDownloadStore by lazy {
        SubtitleDownloadStore(getApplication<Application>(), repository, viewModelScope)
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
    ) = subtitleStore.saveSubtitleDownload(tmdbId, title, posterPath, language, languageCode, source, localFilePath, mediaType, season, episode, fileName, batchId, mediaId, releaseName, format, fps, isSelected)

    /** Marks a downloaded subtitle as the active one for its media/episode. */
    fun selectSubtitleDownload(id: String) = subtitleStore.selectSubtitleDownload(id)

    /** Room-first subtitle lookup used by the player. */
    suspend fun resolvePlayableSubtitle(mediaId: String, tmdbId: String, season: Int, episode: Int): SubtitleDownloadEntity? =
        subtitleStore.resolvePlayableSubtitle(mediaId, tmdbId, season, episode)

    fun deleteSubtitleDownload(id: String) = subtitleStore.deleteSubtitleDownload(id)



}

class ViewModelFactory(private val application: Application) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        val api = com.aria.stream.data.remote.moviebox.api.MovieBoxApiImpl()
        val repository = com.aria.stream.data.remote.moviebox.repository.MovieBoxRepositoryImpl(api)

        if (modelClass.isAssignableFrom(MovieViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return MovieViewModel(application, repository) as T
        }
        if (modelClass.isAssignableFrom(com.aria.stream.data.remote.moviebox.viewmodel.MovieBoxViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return com.aria.stream.data.remote.moviebox.viewmodel.MovieBoxViewModel(repository) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
