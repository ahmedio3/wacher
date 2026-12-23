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
    private val _searchLoadingMore = MutableStateFlow(false)
    val searchLoadingMore: StateFlow<Boolean> = _searchLoadingMore.asStateFlow()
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
    private var suggestionsJob: Job? = null
    // Set when the user submits a suggestion/popular term so the debounce does
    // not immediately re-open the suggestion chips for that same text.
    private var suppressSuggestionQuery: String? = null

    fun updateSearchMode(isMovieBox: Boolean) =
        updateSearchMode(if (isMovieBox) "moviebox" else "tmdb")

    /** Switches the search entry: "tmdb", "moviebox" or one extension. */
    fun updateSearchMode(mode: String) {
        val safe = safeMode(mode)
        _searchMode.value = safe
        _isMovieBoxSearchMode.value = safe == "moviebox"
        _searchV2Tabs.value = emptyList()
        _searchV2Groups.value = emptyList()
        _selectedSearchTab.value = "all"
        val q = _searchQuery.value.trim()
        if (safe == "moviebox" && q.length >= 2) {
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
            _extensionSearchResults.value = RequestState.Idle
            _malSearchResults.value = RequestState.Idle
            _searchHasNext.value = false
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
            if (_searchQuery.value.trim() != query) return@launch
            response.onSuccess { _searchSuggestions.value = it }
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
            activeSearchJob?.cancel()
            _searchResults.value = RequestState.Idle
            _movieBoxSearchResults.value = RequestState.Idle
            _extensionSearchResults.value = RequestState.Idle
            _malSearchResults.value = RequestState.Idle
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
        activeSearchJob?.cancel()
        _searchHasNext.value = false
        extensionSearchPage = 1
        malSearchOffset = 0
        activeSearchJob = scope.launch {
            _searchResults.value = RequestState.Loading
            _movieBoxSearchResults.value = RequestState.Loading
            _extensionSearchResults.value = RequestState.Loading
            _malSearchResults.value = RequestState.Loading
            _searchV2Groups.value = emptyList()
            val extensionProvider = ExtensionHost.providerFromMode(_searchMode.value)
            if (_searchMode.value == "mal") {
                MalClient.search(q)
                    .onSuccess { items ->
                        _malSearchResults.value = RequestState.Success(items)
                        _searchHasNext.value = items.size >= 20
                    }
                    .onFailure { error ->
                        if (error is kotlinx.coroutines.CancellationException) throw error
                        _malSearchResults.value =
                            RequestState.Error(MalClient.errorMessage(error))
                    }
            } else if (extensionProvider != null) {
                // This extension alone answers; a failure is shown as
                // its failure, never covered by another source.
                extensionSearch(extensionProvider, q, 1)
                    .onSuccess { result ->
                        _extensionSearchResults.value =
                            RequestState.Success(result.items)
                        _searchHasNext.value = result.hasNext
                    }
                    .onFailure { error ->
                        if (error is kotlinx.coroutines.CancellationException) throw error
                        _extensionSearchResults.value =
                            RequestState.Error(ExtensionHost.errorMessage(error))
                    }
            } else if (_isMovieBoxSearchMode.value) {
                try {
                    if (_selectedSearchTab.value == "all") {
                        // The classic /search endpoint ranks the real titles first.
                        // search_v2's "all" tab returns only a few "main" hits and
                        // pads the rest with unrelated video groups, which made
                        // searches like "game of thrones" look broken.
                        val response = movieBoxRepository.search(q, limit = 15)
                        _searchV2Groups.value = emptyList()
                        if (response.isSuccess) {
                            _movieBoxSearchResults.value =
                                RequestState.Success(response.getOrNull().orEmpty())
                        } else {
                            _movieBoxSearchResults.value = RequestState.Error(
                                userMessageFor(response.exceptionOrNull())
                            )
                        }
                        // The tab row comes from search_v2; fetch it once (it is static).
                        if (_searchV2Tabs.value.isEmpty()) {
                            movieBoxRepository.searchV2(q).onSuccess { data ->
                                if (data.tabs.isNotEmpty()) {
                                    _searchV2Tabs.value = data.tabs
                                }
                            }
                        }
                    } else {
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
                                userMessageFor(response.exceptionOrNull())
                            )
                        }
                    }
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException &&
                        e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                    if (e !is kotlinx.coroutines.CancellationException) {
                        _searchV2Groups.value = emptyList()
                        _movieBoxSearchResults.value =
                            RequestState.Error(userMessageFor(e))
                    }
                }
            } else {
                try {
                    val response = repository.searchMulti(q, language = currentLang())
                    val filtered = response.results?.filter {
                        (it.mediaType == "movie" || it.mediaType == "tv") &&
                        !(it.title.isNullOrEmpty() && it.name.isNullOrEmpty())
                    } ?: emptyList()
                    _searchResults.value = RequestState.Success(filtered)
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException &&
                        e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                    if (e !is kotlinx.coroutines.CancellationException) {
                        _searchResults.value = RequestState.Error(userMessageFor(e, "فشل البحث، حاول مرة أخرى"))
                    }
                }
            }
        }
    }

    /** Next page of MAL/extension results, appended to what is shown. */
    fun loadMoreSearchResults() {
        if (_searchLoadingMore.value || !_searchHasNext.value) return
        val q = _searchQuery.value.trim()
        if (q.length < 2) return
        val extensionProvider = ExtensionHost.providerFromMode(_searchMode.value)
        _searchLoadingMore.value = true
        scope.launch {
            try {
                if (_searchMode.value == "mal") {
                    val current = (_malSearchResults.value
                        as? RequestState.Success)?.data.orEmpty()
                    malSearchOffset += 20
                    MalClient.search(q, malSearchOffset)
                        .onSuccess { items ->
                            val merged = (current + items)
                                .distinctBy { it.malId }
                            _malSearchResults.value = RequestState.Success(merged)
                            _searchHasNext.value = items.size >= 20
                        }
                        .onFailure { malSearchOffset -= 20 }
                } else if (extensionProvider != null) {
                    val current = (_extensionSearchResults.value
                        as? RequestState.Success)?.data.orEmpty()
                    extensionSearchPage += 1
                    extensionSearch(extensionProvider, q, extensionSearchPage)
                        .onSuccess { result ->
                            val merged = (current + result.items)
                                .distinctBy { it.url }
                            _extensionSearchResults.value =
                                RequestState.Success(merged)
                            _searchHasNext.value = result.hasNext
                        }
                        .onFailure { extensionSearchPage -= 1 }
                }
            } finally {
                _searchLoadingMore.value = false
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
        // Debounced auto-search: waits 750ms of inactivity, min 2 chars, cancels previous queries
        scope.launch {
            _searchQuery
                .debounce(750)
                .filter { it.trim().length >= 2 }
                .distinctUntilChanged()
                .collect { query ->
                    performSearch(query.trim(), saveToHistory = false)
                }
        }

        // Fast autocomplete for MovieBox: 250ms debounce, min 2 chars
        scope.launch {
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
}

/** A stored or picked mode, kept only when it names a real entry. */
private fun safeMode(mode: String): String = when {
    mode == "moviebox" || mode == "tmdb" || mode == "mal" -> mode
    ExtensionHost.isExtensionMode(mode) -> mode
    else -> "tmdb"
}
