package com.aria.stream.ui.viewmodel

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
    private val appContext: android.content.Context,
    private val repository: MovieRepository,
    private val movieBoxRepository: MovieBoxRepository,
    private val scope: CoroutineScope,
    private val currentLang: () -> String,
    private val onSaveHistory: (String) -> Unit,
    /** What was in the box when the app last closed, so a killed process does
     *  not put the empty search screen back. */
    initialQuery: String = "",
    /** "tmdb", "moviebox", or "rules:<sourceId>": the entry that was chosen. */
    initialMode: String = "tmdb"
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

    /** "tmdb" | "moviebox" | "rules:<sourceId>": entries of the search picker. */
    private val _searchMode = MutableStateFlow(sanitizeSearchMode(initialMode))
    val searchMode: StateFlow<String> = _searchMode.asStateFlow()

    private val _movieBoxSearchResults = MutableStateFlow<RequestState<List<com.aria.stream.data.remote.moviebox.models.SearchResult>>>(RequestState.Idle)
    val movieBoxSearchResults: StateFlow<RequestState<List<com.aria.stream.data.remote.moviebox.models.SearchResult>>> = _movieBoxSearchResults.asStateFlow()

    private val _ruleSearchResults = MutableStateFlow<RequestState<List<com.aria.stream.data.remote.rules.RuleItem>>>(RequestState.Idle)
    val ruleSearchResults: StateFlow<RequestState<List<com.aria.stream.data.remote.rules.RuleItem>>> = _ruleSearchResults.asStateFlow()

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

    /** Switches the search entry: "tmdb", "moviebox", or "rules:<sourceId>". */
    fun updateSearchMode(mode: String) {
        // The picker only ever offers catalog entries, so a rules mode is
        // the user's explicit choice and must stick even while the catalog
        // is still loading or refreshing; validating it against the
        // in-memory catalog here silently bounced the picker back to TMDB
        // whenever the catalog had not landed yet. performSearch loads
        // the catalog and reports clearly if the source is truly gone.
        val safe = sanitizeSearchMode(mode)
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
            _ruleSearchResults.value = RequestState.Idle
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
            _ruleSearchResults.value = RequestState.Idle
            _searchSuggestions.value = emptyList()
            _searchV2Groups.value = emptyList()
            return
        }
        if (saveToHistory) {
            onSaveHistory(q)
        }
        if (!preserveTab) {
            _selectedSearchTab.value = "all"
        }
        activeSearchJob?.cancel()
        activeSearchJob = scope.launch {
            _searchResults.value = RequestState.Loading
            _movieBoxSearchResults.value = RequestState.Loading
            _ruleSearchResults.value = RequestState.Loading
            _searchV2Groups.value = emptyList()
            val ruleSourceId = _searchMode.value.removePrefix("rules:")
                .takeIf { _searchMode.value.startsWith("rules:") }
            if (ruleSourceId != null) {
                // Each rule source searches its own catalog on the phone;
                // results open that source's own detail page.
                com.aria.stream.data.remote.rules.RulesCatalog.load(appContext)
                val source = com.aria.stream.data.remote.rules.RulesCatalog
                    .source(ruleSourceId)
                if (source == null) {
                    _ruleSearchResults.value =
                        RequestState.Error("المصدر غير متاح حاليًا")
                } else {
                    com.aria.stream.data.remote.rules.RulesEngine
                        .search(appContext, source, q)
                        .onSuccess { _ruleSearchResults.value = RequestState.Success(it) }
                        .onFailure {
                            _ruleSearchResults.value = RequestState.Error(
                                userMessageFor(it, "فشل البحث في ${'$'}{source.name}")
                            )
                        }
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

    /** Starts the debounced auto-search and the fast autocomplete collectors. */
    fun startDebouncedSearch() {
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

/**
 * A search-picker entry the user chose: "tmdb", "moviebox", or
 * "rules:<sourceId>" with a catalog-shaped id. Anything else is not a
 * picker entry and falls back to TMDB. A well-formed rules entry is
 * kept as-is even if the catalog has not loaded yet, so the picker
 * never bounces back on its own.
 */
internal fun sanitizeSearchMode(mode: String): String = when {
    mode == "moviebox" -> mode
    mode.startsWith("rules:") &&
        Regex("[a-z0-9][a-z0-9_-]{1,40}").matches(mode.removePrefix("rules:")) -> mode
    else -> "tmdb"
}
