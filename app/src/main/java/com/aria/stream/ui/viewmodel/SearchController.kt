package com.aria.stream.ui.viewmodel

import com.aria.stream.extensions.ExtensionHost
import com.aria.stream.extensions.ExtensionSearchItem
import com.aria.stream.extensions.ExtensionSearchResult
import com.aria.stream.mal.MalAnime
import com.aria.stream.mal.MalClient
import com.aria.stream.utils.userMessageFor
import com.aria.stream.data.remote.*
import com.aria.stream.data.remote.moviebox.models.*
import com.aria.stream.data.remote.moviebox.repository.MovieBoxRepository
import com.aria.stream.data.repository.MovieRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

/**
 * Search state and logic (TMDB search, MovieBox search v2, autocomplete suggestions,
 * popular searches). Owned by [MovieViewModel].
 */
class SearchController(
    private val repository: MovieRepository,
    private val movieBoxRepository: MovieBoxRepository,
    private val scope: CoroutineScope,
    private val currentLang: () -> String,
    private val onSaveHistory: (String, String) -> Unit,
    /** What was in the box when the app last closed, so a killed process does
     *  not put the empty search screen back. */
    initialQuery: String = "",
    /** "tmdb", "moviebox" or "ext:<provider>": the entry that was chosen. */
    initialMode: String = "tmdb",
    /** One extension's own search, by provider name. Each extension is
     *  searched alone; there is no combined search and no fallback. */
    private val extensionSearch: suspend (
        providerName: String, query: String, page: Int
    ) -> Result<ExtensionSearchResult> = { _, _, _ ->
        Result.failure(IllegalStateException("extension search not wired"))
    }
) {

    // Search query and results State
    private val _searchQuery = MutableStateFlow(initialQuery)
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _searchResults = MutableStateFlow<RequestState<List<TmdbMediaItem>>>(RequestState.Idle)
    val searchResults: StateFlow<RequestState<List<TmdbMediaItem>>> = _searchResults.asStateFlow()

    // MovieBox feature state. Declared before `init` so the coroutines started
    // from the init block always observe fully-initialized backing fields.
    private val _isMovieBoxSearchMode = MutableStateFlow(initialMode == "moviebox")
    val isMovieBoxSearchMode: StateFlow<Boolean> = _isMovieBoxSearchMode.asStateFlow()

    /** "tmdb" | "moviebox" | "ext:<provider>": the search picker entries. */
    private val _searchMode = MutableStateFlow(safeMode(initialMode))
    val searchMode: StateFlow<String> = _searchMode.asStateFlow()

    private val _extensionSearchResults =
        MutableStateFlow<RequestState<List<ExtensionSearchItem>>>(RequestState.Idle)
    val extensionSearchResults: StateFlow<RequestState<List<ExtensionSearchItem>>> =
        _extensionSearchResults.asStateFlow()

    /** MAL is the anime catalog: one entry, episodes from its own
     *  detail page, sources from the installed anime extensions. */
    private val _malSearchResults =
        MutableStateFlow<RequestState<List<MalAnime>>>(RequestState.Idle)
    val malSearchResults: StateFlow<RequestState<List<MalAnime>>> =
        _malSearchResults.asStateFlow()

    val isMalSearchMode: Boolean get() = _searchMode.value == "mal"

    // Pagination for the two catalogs that support it: an extension
    // answers hasNext per page, MAL pages by offset (a full page of 20
    // means there may be more).
    private val _searchHasNext = MutableStateFlow(false)
    val searchHasNext: StateFlow<Boolean> = _searchHasNext.asStateFlow()
    /** True while existing results refresh in place or a next page loads;
     *  the overlay draws its light refresh bar from this. */
    private val _searchLoadingMore = MutableStateFlow(false)
    val searchLoadingMore: StateFlow<Boolean> = _searchLoadingMore.asStateFlow()
    /** Why the next page failed, shown above the «more» button. A
     *  failed page is never a silent return to the same button. */
    private val _searchLoadMoreError = MutableStateFlow<String?>(null)
    val searchLoadMoreError: StateFlow<String?> = _searchLoadMoreError.asStateFlow()
    private var extensionSearchPage = 1
    private var malSearchOffset = 0

    private val _movieBoxSearchResults = MutableStateFlow<RequestState<List<com.aria.stream.data.remote.moviebox.models.SearchResult>>>(RequestState.Idle)
    val movieBoxSearchResults: StateFlow<RequestState<List<com.aria.stream.data.remote.moviebox.models.SearchResult>>> = _movieBoxSearchResults.asStateFlow()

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

    private var activeSearchJob: Job? = null
    private var loadMoreJob: Job? = null
    private var suggestionsJob: Job? = null
    /** Bumped by every new search and every clear, so a slow answer for an
     *  older query/mode can never publish over the current one. */
    private var searchGeneration = 0
    /** Query+mode of the last executed search, so the typing debounce does
     *  not re-run a search a mode switch or a submit already ran. */
    private var lastExecutedSearch: Pair<String, String>? = null
    // Set when the user submits a suggestion/popular term so the debounce does
    // not immediately re-open the suggestion chips for that same text.
    private var suppressSuggestionQuery: String? = null

    fun updateSearchMode(isMovieBox: Boolean) =
        updateSearchMode(if (isMovieBox) "moviebox" else "tmdb")

    /** Switches the search entry: "tmdb", "moviebox" or one extension. */
    fun updateSearchMode(mode: String) {
        // A recent search (or any caller) can name an extension that
        // was deleted after it was saved; resolveSearchMode falls back
        // to TMDB instead of searching a provider that is gone.
        val safe = resolveSearchMode(
            mode,
            ExtensionHost.loadFinished.value,
            ExtensionHost.providers.value.map { it.providerName },
        )
        _searchMode.value = safe
        _isMovieBoxSearchMode.value = safe == "moviebox"
        _searchV2Tabs.value = emptyList()
        _searchV2Groups.value = emptyList()
        _selectedSearchTab.value = "all"
        val q = _searchQuery.value.trim()
        // A mode change behind a closed search box (the saved
        // extension was deleted, say) only records the entry; the
        // restored query searches when search actually opens.
        if (_isSearchActive.value && safe == "moviebox" && q.length >= 2) {
            fetchSuggestions(q)
        } else {
            suggestionsJob?.cancel()
            _searchSuggestions.value = emptyList()
        }
        if (_isSearchActive.value && q.length >= 2) {
            performSearch(q, saveToHistory = false)
        } else {
            // Nothing to search in the new entry yet; an answer still in
            // flight for the old entry must not land in it.
            cancelActiveSearch()
        }
    }

    fun setSearchQueryOnly(query: String) {
        _searchQuery.value = query
        if (query.trim() != suppressSuggestionQuery) {
            suppressSuggestionQuery = null
        }
        if (query.trim().length < 2) {
            cancelActiveSearch()
            suggestionsJob?.cancel()
            _searchResults.value = RequestState.Idle
            _movieBoxSearchResults.value = RequestState.Idle
            _extensionSearchResults.value = RequestState.Idle
            _malSearchResults.value = RequestState.Idle
            _searchHasNext.value = false
            _searchSuggestions.value = emptyList()
            _searchV2Tabs.value = emptyList()
            _searchV2Groups.value = emptyList()
            _selectedSearchTab.value = "all"
        } else if (query.trim() to _searchMode.value != lastExecutedSearch) {
            // The text moved past the executed search, but the debounced
            // run has not fired yet: the screen must not keep claiming
            // the old query's empty/error answer for the new text, nor
            // offer load-more into the old list. Previous results stay
            // under the refresh bar; anything else becomes Loading.
            loadMoreJob?.cancel()
            loadMoreJob = null
            _searchHasNext.value = false
            _searchLoadMoreError.value = null
            // Typing back to the executed text must re-run it, not sit
            // on the Loading this branch just published.
            lastExecutedSearch = null
            val keepingPrevious = when (_searchMode.value) {
                "mal" -> (_malSearchResults.value as? RequestState.Success)
                    ?.data?.isNotEmpty() == true
                "moviebox" -> (_movieBoxSearchResults.value
                    as? RequestState.Success)?.data?.isNotEmpty() == true
                "tmdb" -> (_searchResults.value as? RequestState.Success)
                    ?.data?.isNotEmpty() == true
                else -> (_extensionSearchResults.value
                    as? RequestState.Success)?.data?.isNotEmpty() == true
            }
            if (keepingPrevious) {
                _searchLoadingMore.value = true
            } else {
                _searchLoadingMore.value = false
                when (_searchMode.value) {
                    "mal" -> _malSearchResults.value = RequestState.Loading
                    "moviebox" -> _movieBoxSearchResults.value =
                        RequestState.Loading
                    "tmdb" -> _searchResults.value = RequestState.Loading
                    else -> _extensionSearchResults.value =
                        RequestState.Loading
                }
            }
        }
    }

    fun onSearchQueryChange(query: String) = setSearchQueryOnly(query)

    /** Cancels the in-flight search/page and invalidates its answer. */
    private fun cancelActiveSearch() {
        searchGeneration++
        activeSearchJob?.cancel()
        activeSearchJob = null
        loadMoreJob?.cancel()
        loadMoreJob = null
        _searchLoadingMore.value = false
        _searchLoadMoreError.value = null
        lastExecutedSearch = null
    }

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
        scope.launch {
            _popularSearches.value = RequestState.Loading
            movieBoxRepository.popularSearches(limit = 12)
                .onSuccess { _popularSearches.value = RequestState.Success(it) }
                .onFailure {
                    if (_popularSearches.value !is RequestState.Success) {
                        _popularSearches.value = RequestState.Error(
                            userMessageFor(it, "تعذر تحميل عمليات البحث الشائعة")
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
        suggestionsJob = scope.launch {
            val response = movieBoxRepository.suggest(query, limit = 8)
            if (_searchQuery.value.trim() != query ||
                _searchMode.value != "moviebox"
            ) return@launch
            response
                .onSuccess { _searchSuggestions.value = it }
                // A failed fetch must not leave the previous query's
                // chips tappable under the new text.
                .onFailure { _searchSuggestions.value = emptyList() }
        }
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
            cancelActiveSearch()
            _searchResults.value = RequestState.Idle
            _movieBoxSearchResults.value = RequestState.Idle
            _extensionSearchResults.value = RequestState.Idle
            _malSearchResults.value = RequestState.Idle
            _searchHasNext.value = false
            _searchSuggestions.value = emptyList()
            _searchV2Groups.value = emptyList()
            return
        }
        if (saveToHistory) {
            // The mode rides with the query, so a recent search
            // reopens in the entry it was made in.
            onSaveHistory(q, _searchMode.value)
        }
        if (!preserveTab) {
            _selectedSearchTab.value = "all"
        }
        // Captured once: every publish below re-checks these against the
        // live query/mode/tab (and the generation), so an answer that
        // arrives after the user typed on or switched entry is dropped
        // even when its request could not be cancelled.
        val mode = _searchMode.value
        val tab = _selectedSearchTab.value
        _searchLoadMoreError.value = null
        val generation = ++searchGeneration
        lastExecutedSearch = q to mode
        activeSearchJob?.cancel()
        loadMoreJob?.cancel()
        loadMoreJob = null
        _searchHasNext.value = false
        extensionSearchPage = 1
        malSearchOffset = 0
        // Results already on screen stay while the new answer loads (the
        // overlay shows a light refresh bar); only a first search with
        // nothing to keep falls back to the skeleton.
        val keepingPrevious = when (mode) {
            "mal" -> (_malSearchResults.value as? RequestState.Success)
                ?.data?.isNotEmpty() == true
            "moviebox" -> (_movieBoxSearchResults.value
                as? RequestState.Success)?.data?.isNotEmpty() == true
            "tmdb" -> (_searchResults.value as? RequestState.Success)
                ?.data?.isNotEmpty() == true
            else -> (_extensionSearchResults.value
                as? RequestState.Success)?.data?.isNotEmpty() == true
        }
        _searchLoadingMore.value = keepingPrevious
        activeSearchJob = scope.launch {
            fun isCurrent() = isCurrentSearch(
                capturedQuery = q,
                capturedMode = mode,
                capturedTab = tab,
                currentQuery = _searchQuery.value.trim(),
                currentMode = _searchMode.value,
                currentTab = _selectedSearchTab.value,
                capturedGeneration = generation,
                currentGeneration = searchGeneration
            )
            try {
                if (!keepingPrevious) {
                    when (mode) {
                        "mal" -> _malSearchResults.value = RequestState.Loading
                        "moviebox" -> {
                            _movieBoxSearchResults.value = RequestState.Loading
                            _searchV2Groups.value = emptyList()
                        }
                        "tmdb" -> _searchResults.value = RequestState.Loading
                        else -> _extensionSearchResults.value =
                            RequestState.Loading
                    }
                }
                val extensionProvider = ExtensionHost.providerFromMode(mode)
                if (mode == "mal") {
                    val result = MalClient.search(q)
                    result.onFailure { error ->
                        if (error is kotlinx.coroutines.CancellationException) {
                            throw error
                        }
                    }
                    if (!isCurrent()) return@launch
                    result
                        .onSuccess { items ->
                            _malSearchResults.value = RequestState.Success(items)
                            _searchHasNext.value = items.size >= 20
                        }
                        .onFailure { error ->
                            _malSearchResults.value =
                                RequestState.Error(MalClient.errorMessage(error))
                        }
                } else if (extensionProvider != null) {
                    // This extension alone answers; a failure is shown as
                    // its failure, never covered by another source.
                    val result = extensionSearch(extensionProvider, q, 1)
                    result.onFailure { error ->
                        if (error is kotlinx.coroutines.CancellationException) {
                            throw error
                        }
                    }
                    if (!isCurrent()) return@launch
                    result
                        .onSuccess { page ->
                            _extensionSearchResults.value =
                                RequestState.Success(page.items)
                            _searchHasNext.value = page.hasNext
                        }
                        .onFailure { error ->
                            _extensionSearchResults.value = RequestState.Error(
                                ExtensionHost.errorMessage(error)
                            )
                        }
                } else if (mode == "moviebox") {
                    try {
                        if (tab == "all") {
                            // The classic /search endpoint ranks the real titles first.
                            // search_v2's "all" tab returns only a few "main" hits and
                            // pads the rest with unrelated video groups, which made
                            // searches like "game of thrones" look broken.
                            val response = movieBoxRepository.search(q, limit = 15)
                            if (!isCurrent()) return@launch
                            _searchV2Groups.value = emptyList()
                            if (response.isSuccess) {
                                _movieBoxSearchResults.value = RequestState.Success(
                                    response.getOrNull().orEmpty()
                                )
                            } else {
                                _movieBoxSearchResults.value = RequestState.Error(
                                    userMessageFor(response.exceptionOrNull())
                                )
                            }
                            // The tab row comes from search_v2; fetch it once (it is static).
                            if (_searchV2Tabs.value.isEmpty()) {
                                val tabsResult = movieBoxRepository.searchV2(q)
                                if (!isCurrent()) return@launch
                                tabsResult.onSuccess { data ->
                                    if (data.tabs.isNotEmpty()) {
                                        _searchV2Tabs.value = data.tabs
                                    }
                                }
                            }
                        } else {
                            val response = movieBoxRepository.searchV2(
                                query = q,
                                tab = tab
                            )
                            if (!isCurrent()) return@launch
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
                                    userMessageFor(response.exceptionOrNull())
                                )
                            }
                        }
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException &&
                            e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                        if (e !is kotlinx.coroutines.CancellationException &&
                            isCurrent()
                        ) {
                            _searchV2Groups.value = emptyList()
                            _movieBoxSearchResults.value =
                                RequestState.Error(userMessageFor(e))
                        }
                    }
                } else {
                    try {
                        val response = repository.searchMulti(
                            q, language = currentLang()
                        )
                        if (!isCurrent()) return@launch
                        val filtered = response.results?.filter {
                            (it.mediaType == "movie" || it.mediaType == "tv") &&
                            !(it.title.isNullOrEmpty() && it.name.isNullOrEmpty())
                        } ?: emptyList()
                        _searchResults.value = RequestState.Success(filtered)
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException &&
                            e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                        if (e !is kotlinx.coroutines.CancellationException &&
                            isCurrent()
                        ) {
                            _searchResults.value = RequestState.Error(
                                userMessageFor(e, "فشل البحث، حاول مرة أخرى")
                            )
                        }
                    }
                }
            } finally {
                if (generation == searchGeneration &&
                    loadMoreJob?.isActive != true
                ) {
                    _searchLoadingMore.value = false
                }
            }
        }
    }

    /** Next page of MAL/extension results, appended to what is shown. */
    fun loadMoreSearchResults() {
        if (_searchLoadingMore.value || !_searchHasNext.value) return
        val q = _searchQuery.value.trim()
        if (q.length < 2) return
        val mode = _searchMode.value
        val tab = _selectedSearchTab.value
        val generation = searchGeneration
        val extensionProvider = ExtensionHost.providerFromMode(mode)
        if (mode != "mal" && extensionProvider == null) return
        _searchLoadMoreError.value = null
        _searchLoadingMore.value = true
        loadMoreJob = scope.launch {
            fun isCurrent() = isCurrentSearch(
                capturedQuery = q,
                capturedMode = mode,
                capturedTab = tab,
                currentQuery = _searchQuery.value.trim(),
                currentMode = _searchMode.value,
                currentTab = _selectedSearchTab.value,
                capturedGeneration = generation,
                currentGeneration = searchGeneration
            )
            try {
                if (mode == "mal") {
                    val current = (_malSearchResults.value
                        as? RequestState.Success)?.data.orEmpty()
                    // Committed only when the page lands for the still-
                    // current search, so a stale page cannot move the
                    // offset of the search that replaced it.
                    val nextOffset = malSearchOffset + 20
                    val result = MalClient.search(q, nextOffset)
                    result.onFailure { error ->
                        if (error is kotlinx.coroutines.CancellationException) {
                            throw error
                        }
                    }
                    if (!isCurrent()) return@launch
                    result.onSuccess { items ->
                        malSearchOffset = nextOffset
                        val merged = (current + items)
                            .distinctBy { it.malId }
                        _malSearchResults.value = RequestState.Success(merged)
                        _searchHasNext.value = items.size >= 20
                        _searchLoadMoreError.value = null
                    }.onFailure { error ->
                        // The results already shown stay, the button
                        // stays, and the failure is said out loud
                        // above it instead of vanishing.
                        _searchLoadMoreError.value =
                            "تعذّر تحميل المزيد من النتائج. " +
                                MalClient.errorMessage(error)
                    }
                } else if (extensionProvider != null) {
                    val current = (_extensionSearchResults.value
                        as? RequestState.Success)?.data.orEmpty()
                    val nextPage = extensionSearchPage + 1
                    val result = extensionSearch(extensionProvider, q, nextPage)
                    result.onFailure { error ->
                        if (error is kotlinx.coroutines.CancellationException) {
                            throw error
                        }
                    }
                    if (!isCurrent()) return@launch
                    result.onSuccess { page ->
                        extensionSearchPage = nextPage
                        val merged = (current + page.items)
                            .distinctBy { it.url }
                        _extensionSearchResults.value =
                            RequestState.Success(merged)
                        _searchHasNext.value = page.hasNext
                        _searchLoadMoreError.value = null
                    }.onFailure { error ->
                        _searchLoadMoreError.value =
                            "تعذّر تحميل المزيد من النتائج. " +
                                ExtensionHost.errorMessage(error)
                    }
                }
            } finally {
                if (generation == searchGeneration &&
                    activeSearchJob?.isActive != true
                ) {
                    _searchLoadingMore.value = false
                }
            }
        }
    }

    /** Starts the debounced auto-search and the fast autocomplete collectors. */
    fun startDebouncedSearch() {
        // The chosen extension was deleted or disabled: the picker falls
        // back to TMDB instead of searching a provider that is gone.
        // Before the startup load settles nothing is judged, so a saved
        // choice survives the process being killed.
        scope.launch {
            combine(
                ExtensionHost.providers,
                ExtensionHost.loadFinished
            ) { providers, loadFinished -> providers to loadFinished }
                .collect { (providers, loadFinished) ->
                    val provider = ExtensionHost.providerFromMode(_searchMode.value)
                    if (loadFinished && provider != null &&
                        providers.none { it.providerName == provider }
                    ) {
                        updateSearchMode("tmdb")
                    }
                }
        }
        // Instant search while typing, in every entry: a short pause
        // after the last keystroke (longer for extensions, whose sites
        // answer slower), cancelling the pending run on each new one.
        // A mode switch or submit runs at once and records itself in
        // lastExecutedSearch, so this collector never repeats it.
        scope.launch {
            var pendingSearch: Job? = null
            // The saved query is restored into the box, but it only
            // searches once search is actually open: at startup the
            // box is closed and nothing runs behind the home page.
            // Opening search re-emits and the restored query runs then.
            combine(_searchQuery, _searchMode, _isSearchActive) { query, mode, active ->
                Triple(query.trim(), mode, active)
            }
                .distinctUntilChanged()
                .collect { (query, mode, active) ->
                    pendingSearch?.cancel()
                    if (!active || query.length < 2) return@collect
                    pendingSearch = scope.launch {
                        delay(searchDebounceMillis(mode))
                        if (lastExecutedSearch != query to mode &&
                            _isSearchActive.value &&
                            _searchQuery.value.trim() == query &&
                            _searchMode.value == mode
                        ) {
                            performSearch(query, saveToHistory = false)
                        }
                    }
                }
        }

        // Fast autocomplete for MovieBox: 250ms debounce, min 2 chars.
        // It rides alongside the instant MB search, unchanged.
        scope.launch {
            combine(_searchQuery, _isSearchActive) { query, active ->
                query.trim() to active
            }
                .debounce(250)
                .distinctUntilChanged()
                .collect { (query, active) ->
                    if (active && query.length >= 2 &&
                        _isMovieBoxSearchMode.value
                    ) {
                        fetchSuggestions(query)
                    } else {
                        _searchSuggestions.value = emptyList()
                    }
                }
        }
    }
}

/** Typing pause before the instant search fires, per entry. */
internal fun searchDebounceMillis(mode: String): Long =
    if (ExtensionHost.isExtensionMode(mode)) 500L else 300L

/**
 * Whether an answer may still publish: same query, same entry (and, for
 * MovieBox, same tab) as when it was asked, and no newer search or clear
 * since. Cancellation alone is not trusted, because some providers wrap
 * it in a Result instead of throwing.
 */
internal fun isCurrentSearch(
    capturedQuery: String,
    capturedMode: String,
    capturedTab: String,
    currentQuery: String,
    currentMode: String,
    currentTab: String,
    capturedGeneration: Int,
    currentGeneration: Int
): Boolean =
    capturedGeneration == currentGeneration &&
        capturedQuery == currentQuery &&
        capturedMode == currentMode &&
        (capturedMode != "moviebox" || capturedTab == currentTab)

/**
 * A picked mode resolved against the loaded providers: an extension
 * mode whose provider is gone (deleted/disabled after it was saved)
 * falls back to TMDB, but only once the startup load has settled —
 * before that nothing is judged, so a saved choice survives.
 */
internal fun resolveSearchMode(
    mode: String,
    loadFinished: Boolean,
    providerNames: List<String>,
): String {
    val safe = safeMode(mode)
    val picked = ExtensionHost.providerFromMode(safe) ?: return safe
    return if (loadFinished && picked !in providerNames) "tmdb" else safe
}

/** A stored or picked mode, kept only when it names a real entry. */
private fun safeMode(mode: String): String = when {
    mode == "moviebox" || mode == "tmdb" || mode == "mal" -> mode
    ExtensionHost.isExtensionMode(mode) -> mode
    else -> "tmdb"
}
