package com.aistudio.cinemios.fxtyr.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.aistudio.cinemios.fxtyr.data.remote.moviebox.models.SearchResult
import com.aistudio.cinemios.fxtyr.data.remote.moviebox.repository.MovieBoxRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class ExploreTab(val key: String, val label: String) {
    ALL("all", "الكل"),
    MOVIES("movie", "أفلام"),
    SERIES("tv", "مسلسلات"),
    ANIME("anime", "أنمي")
}

data class TrendingUiState(
    val tab: ExploreTab = ExploreTab.ALL,
    val items: List<SearchResult> = emptyList(),
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val hasMore: Boolean = true,
    val error: String? = null
)

class ExploreViewModel(
    private val repository: MovieBoxRepository
) : ViewModel() {

    private val _trendingState = MutableStateFlow(TrendingUiState())
    val trendingState: StateFlow<TrendingUiState> = _trendingState.asStateFlow()

    private var trendingPage = 0
    private var trendingRequestId = 0

    // ── Trending ─────────────────────────────────────────────────────────────

    fun ensureTrendingLoaded() {
        if (_trendingState.value.items.isEmpty() && !_trendingState.value.isLoading) {
            startTrending(reset = true)
        }
    }

    fun selectTrendingTab(tab: ExploreTab) {
        if (_trendingState.value.tab == tab) return
        _trendingState.value = TrendingUiState(tab = tab)
        startTrending(reset = true)
    }

    fun refreshTrending() {
        startTrending(reset = true, forceRefresh = true)
    }

    fun loadMoreTrending() {
        startTrending(reset = false)
    }

    private fun startTrending(reset: Boolean, forceRefresh: Boolean = false) {
        val snapshot = _trendingState.value
        if (!reset && (snapshot.isLoading || snapshot.isLoadingMore || !snapshot.hasMore)) return

        val tab = snapshot.tab
        val page = if (reset) 1 else trendingPage + 1
        val requestId = ++trendingRequestId

        _trendingState.update {
            if (reset) {
                it.copy(
                    items = emptyList(),
                    isLoading = true,
                    isLoadingMore = false,
                    hasMore = true,
                    error = null
                )
            } else {
                it.copy(isLoadingMore = true, error = null)
            }
        }

        viewModelScope.launch {
            val result = repository.trending(
                tab = tab.key,
                page = page,
                safeMode = true,
                limit = TRENDING_PAGE_SIZE,
                forceRefresh = forceRefresh
            )

            if (requestId != trendingRequestId || _trendingState.value.tab != tab) return@launch

            result.onSuccess { fetched ->
                val distinct = fetched
                    .distinctBy { it.subjectId }
                    .filter { it.subjectId.isNotBlank() }
                val existingIds = _trendingState.value.items.map { it.subjectId }.toSet()
                val added = distinct.filter { it.subjectId !in existingIds }
                val merged = _trendingState.value.items + added

                trendingPage = page
                _trendingState.update {
                    it.copy(
                        items = merged,
                        isLoading = false,
                        isLoadingMore = false,
                        hasMore = distinct.isNotEmpty() && added.isNotEmpty(),
                        error = null
                    )
                }
            }.onFailure { error ->
                _trendingState.update {
                    it.copy(
                        isLoading = false,
                        isLoadingMore = false,
                        error = friendlyError(error)
                    )
                }
            }
        }
    }

    private fun friendlyError(error: Throwable): String {
        val raw = error.message.orEmpty()
        return when {
            raw.contains("429") -> "طلبات كثيرة الآن. انتظر لحظة ثم حاول مجدداً."
            raw.contains("timeout", ignoreCase = true) -> "انتهت مهلة الاتصال. حاول مرة أخرى."
            else -> "تعذر تحميل المحتوى. تحقق من اتصالك بالإنترنت."
        }
    }

    companion object {
        private const val TRENDING_PAGE_SIZE = 30
    }
}
