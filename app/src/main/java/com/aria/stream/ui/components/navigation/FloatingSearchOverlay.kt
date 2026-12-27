package com.aria.stream.ui.components.navigation

import com.aria.stream.ui.components.PosterLabelBadge

import com.aria.stream.ui.components.AriaMenu
import com.aria.stream.ui.components.AriaMenuRow

import com.aria.stream.ui.components.rememberAriaHaptics

import com.aria.stream.ui.components.AriaHaptic

import com.aria.stream.ui.components.AriaChip

import androidx.lifecycle.compose.collectAsStateWithLifecycle

import com.aria.stream.ui.components.PosterCard
import com.aria.stream.ui.components.WideListModeToggle
import com.aria.stream.ui.components.SearchResultCard
import com.aria.stream.ui.components.rememberWideListMode

import com.aria.stream.ui.components.TouchTarget
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aria.stream.data.local.RecentViewedItem
import com.aria.stream.data.remote.moviebox.models.SearchResult
import com.aria.stream.data.remote.moviebox.models.SearchV2Tab
import com.aria.stream.ui.components.AriaIcons
import com.aria.stream.ui.components.ShowShareSheet
import com.aria.stream.ui.components.explore.ExplorePosterCard
import com.aria.stream.ui.components.home.SearchGridCard
import com.aria.stream.ui.components.home.SearchGridSkeleton
import com.aria.stream.ui.components.shareShow
import com.aria.stream.ui.components.shareShowUrl
import com.aria.stream.ui.screens.PendingShare
import com.aria.stream.ui.viewmodel.MovieViewModel
import com.aria.stream.ui.viewmodel.RequestState
import com.aria.stream.utils.ArabicPlural
import com.aria.stream.utils.WorkKeys
import com.aria.stream.utils.itemsByKey
import com.aria.stream.ui.components.AriaSwitch
import com.aria.stream.ui.components.AriaTextButton
import com.aria.stream.ui.components.pressClickable

@Composable
fun FloatingSearchOverlay(
    viewModel: MovieViewModel,
    onNavigateToDetails: (Int, String) -> Unit,
    onNavigateToMovieBoxDetails: (String, String, String, String) -> Unit,
    onNavigateToExtensionDetail: (String, String, String, String) -> Unit = { _, _, _, _ -> },
    onNavigateToMalDetail: (Int, String, String) -> Unit = { _, _, _ -> },
    /** Opens any work's detail page from its parent id, whatever its origin. */
    onOpenWork: (parentId: String, mediaType: String, title: String, poster: String) -> Unit =
        { _, _, _, _ -> },
    modifier: Modifier = Modifier
) {
    val isDark = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val bgColor = MaterialTheme.colorScheme.background
    val textColor = MaterialTheme.colorScheme.onBackground
    val cardBg = MaterialTheme.colorScheme.surface
    val chipBg = if (isDark) Color(0xFF1A1D24) else Color(0xFFFFFFFF)
    val chipBorder = if (isDark) Color(0xFF2A2E39) else Color(0xFFDFD9CF)
    val haptics = rememberAriaHaptics()

    // The phone itself says there is no network: search says that, instead of a
    // generic failure, and it says it before a socket has time to die.
    val online by com.aria.stream.utils.NetworkMonitor.online.collectAsStateWithLifecycle()
    val offlineLine = com.aria.stream.utils.NetworkMonitor.OFFLINE_MESSAGE

    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val searchMode by viewModel.searchMode.collectAsStateWithLifecycle()
    val isMovieBoxSearch = searchMode == "moviebox"
    // One picker entry per loaded extension provider, labelled with the
    // extension's own name (the provider name when one extension
    // registers several). Each is searched alone.
    val extensionProviders by com.aria.stream.extensions.ExtensionHost.providers
        .collectAsStateWithLifecycle()
    val installedExtensions by com.aria.stream.extensions.ExtensionHost.installed
        .collectAsStateWithLifecycle()
    val extensionEntries = remember(extensionProviders, installedExtensions) {
        val perExtension = extensionProviders.groupBy { it.extensionInternalName }
        extensionProviders.map { provider ->
            val label = if ((perExtension[provider.extensionInternalName]?.size ?: 0) > 1) {
                provider.providerName
            } else {
                installedExtensions
                    .firstOrNull { it.internalName == provider.extensionInternalName }
                    ?.name ?: provider.providerName
            }
            com.aria.stream.extensions.ExtensionHost.searchModeFor(provider.providerName) to label
        }
    }
    val extensionProviderName =
        com.aria.stream.extensions.ExtensionHost.providerFromMode(searchMode)
    val isExtensionSearch = extensionProviderName != null
    val extensionLabel = extensionEntries.firstOrNull { it.first == searchMode }?.second
        ?: extensionProviderName.orEmpty()
    val recentSearches by viewModel.recentSearches.collectAsStateWithLifecycle()
    val recentViewedShows by viewModel.recentViewedShows.collectAsStateWithLifecycle()
    val watchlistItems by viewModel.watchlist.collectAsStateWithLifecycle()
    // One id set for every card's in-list check, instead of each
    // card scanning the whole watchlist during composition.
    val watchlistIds = remember(watchlistItems) {
        // Canonical keys, so a legacy bare TMDB row still matches
        // its typed check (and only for its own media type).
        watchlistItems.mapTo(HashSet()) { WorkKeys.keyFor(it.id, it.mediaType) }
    }

    val searchResultsState by viewModel.searchResults.collectAsStateWithLifecycle()
    val movieBoxSearchResults by viewModel.movieBoxSearchResults.collectAsStateWithLifecycle()
    val extensionSearchResults by viewModel.extensionSearchResults.collectAsStateWithLifecycle()
    val malSearchResults by viewModel.malSearchResults.collectAsStateWithLifecycle()
    val searchHasNext by viewModel.searchHasNext.collectAsStateWithLifecycle()
    val searchLoadingMore by viewModel.searchLoadingMore.collectAsStateWithLifecycle()
    val searchLoadMoreError by viewModel.searchLoadMoreError.collectAsStateWithLifecycle()
    val isMalSearch = searchMode == "mal"

    val searchSuggestions by viewModel.searchSuggestions.collectAsStateWithLifecycle()
    val searchV2Tabs by viewModel.searchV2Tabs.collectAsStateWithLifecycle()
    val selectedSearchTab by viewModel.selectedSearchTab.collectAsStateWithLifecycle()
    val searchV2Groups by viewModel.searchV2Groups.collectAsStateWithLifecycle()
    val popularSearchesState by viewModel.popularSearches.collectAsStateWithLifecycle()

    // Shared handler for every MovieBox result surface (grid, popular rails,
    // related groups): records history and opens the MovieBox detail screen.
    val openMovieBoxItem: (SearchResult) -> Unit = { item ->
        val mediaType = if (item.type == "series") "tv" else "movie"
        viewModel.recordRecentView(
            RecentViewedItem(
                id = item.subjectId,
                title = item.title,
                posterPath = item.posterUrl,
                mediaType = mediaType,
                year = item.year,
                rating = item.rating,
                isMovieBox = true
            )
        )
        onNavigateToMovieBoxDetails(item.subjectId, mediaType, item.title, item.posterUrl)
    }

    val context = LocalContext.current
    // Grid or wide rows, the one choice the extensions section shares.
    val (wide, setWide) = rememberWideListMode()
    var showShareSheet by remember { mutableStateOf(false) }
    var pendingShare by remember { mutableStateOf<PendingShare?>(null) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(bgColor)
            .statusBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = 90.dp) // Leave room for floating bottom dock
        ) {
            // Mode Header Indicator & Switch (single switch, labeled MB / TMDB)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = AriaIcons.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = when {
                            isExtensionSearch -> "البحث في $extensionLabel"
                            isMalSearch -> "البحث في MAL"
                            searchMode == "moviebox" -> "البحث في خوادم MB"
                            else -> "البحث في خوادم TMDB"
                        },
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = textColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                WideListModeToggle(wide = wide, onChange = setWide)

                Spacer(modifier = Modifier.width(8.dp))

                // Source picker for the search itself: TMDB or MB. The labels
                // are the owner's own and ride in the bundled monospace face.
                Box {
                    var modeMenuExpanded by remember { mutableStateOf(false) }
                    AriaChip(
                        shape = CircleShape,
                        color = if (!isMovieBoxSearch && !isExtensionSearch && !isMalSearch) chipBg else MaterialTheme.colorScheme.primary,
                        borderColor = if (!isMovieBoxSearch && !isExtensionSearch && !isMalSearch) chipBorder else Color.Transparent,
                        onClick = {
                            haptics(AriaHaptic.MenuOpen)
                            modeMenuExpanded = true
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = AriaIcons.MovieBox,
                                contentDescription = null,
                                tint = if (!isMovieBoxSearch && !isExtensionSearch && !isMalSearch) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = when {
                                    isExtensionSearch -> extensionLabel
                                    isMalSearch -> "MAL"
                                    searchMode == "moviebox" -> "MB"
                                    else -> "TMDB"
                                },
                                fontFamily = if (isExtensionSearch) null
                                else com.aria.stream.ui.theme.JetBrainsMonoFontFamily,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = 110.dp),
                                color = if (!isMovieBoxSearch && !isExtensionSearch && !isMalSearch) {
                                    textColor
                                } else {
                                    MaterialTheme.colorScheme.onPrimary
                                }
                            )
                        }
                    }
                    AriaMenu(
                        expanded = modeMenuExpanded,
                        onDismiss = { modeMenuExpanded = false }
                        ) {
                        listOf(
                            "mal" to "MAL",
                            "tmdb" to "TMDB",
                            "moviebox" to "MB"
                        ).forEach { (key, label) ->
                            AriaMenuRow(
                                label = label,
                                labelFontFamily = com.aria.stream.ui.theme.JetBrainsMonoFontFamily,
                                selected = key == searchMode,
                                onClick = {
                                    modeMenuExpanded = false
                                    viewModel.updateSearchMode(key)
                                }
                            )
                        }
                        extensionEntries.forEach { (key, label) ->
                            AriaMenuRow(
                                label = label,
                                selected = key == searchMode,
                                onClick = {
                                    modeMenuExpanded = false
                                    viewModel.updateSearchMode(key)
                                }
                            )
                        }
                    }
                }
            }

            val activeHasResults = when {
                isMalSearch -> (malSearchResults as? RequestState.Success)
                    ?.data?.isNotEmpty() == true
                isExtensionSearch -> (extensionSearchResults
                    as? RequestState.Success)?.data?.isNotEmpty() == true
                isMovieBoxSearch -> (movieBoxSearchResults
                    as? RequestState.Success)?.data?.isNotEmpty() == true
                else -> (searchResultsState as? RequestState.Success)
                    ?.data?.isNotEmpty() == true
            }
            // searchLoadingMore with no next page means a refresh of the
            // results already shown (pagination keeps its own button).
            val isRefreshingResults = searchLoadingMore && !searchHasNext &&
                activeHasResults && searchQuery.isNotEmpty()
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
            ) {
                if (isRefreshingResults) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = Color.Transparent
                    )
                }
            }

            // Autocomplete suggestions (`/suggest`) while typing in MB mode
            if (isMovieBoxSearch && searchQuery.isNotEmpty() && searchSuggestions.isNotEmpty()) {
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsByKey(searchSuggestions, id = { it }) { suggestion ->
                        AriaChip(
                            shape = CircleShape,
                            color = chipBg,
                            borderColor = chipBorder,
                            onClick = {
                                haptics(AriaHaptic.Selection)
                                viewModel.applySearchSuggestion(suggestion.text)
                            }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = AriaIcons.Search,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = suggestion.text,
                                    fontSize = 13.sp,
                                    color = textColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            // Content: Empty query (History & Recent shows) OR Active Results
            if (searchQuery.trim().length == 1) {
                EmptySearchState(
                    message = "اكتب حرفين على الأقل للبحث",
                    textColor = textColor
                )
            } else if (searchQuery.isEmpty()) {
                val scrollState = rememberScrollState()
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scrollState)
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    // 0. POPULAR SEARCHES (`/popular_searches`) — MovieBox's
                    // own list, so it only shows in MB mode.
                    when (val popularState = if (isMovieBoxSearch) {
                        popularSearchesState
                    } else {
                        RequestState.Idle
                    }) {
                        is RequestState.Success -> {
                            val popular = popularState.data
                            if (popular.everyoneSearch.isNotEmpty()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = AriaIcons.TrendingUp,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "الأكثر بحثًا الآن",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = textColor
                                    )
                                }

                                Spacer(modifier = Modifier.height(8.dp))

                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    contentPadding = PaddingValues(horizontal = 2.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    itemsByKey(popular.everyoneSearch, id = { it }) { query ->
                                        AriaChip(
                                            shape = CircleShape,
                                            color = chipBg,
                                            borderColor = chipBorder,
                                            onClick = {
                                                haptics(AriaHaptic.Selection)
                                                viewModel.applySearchSuggestion(query)
                                            }
                                        ) {
                                            Text(
                                                text = query,
                                                fontSize = 13.sp,
                                                color = textColor,
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(20.dp))
                            }
                        }
                        RequestState.Loading -> {
                            // The popular block simply appears once the request resolves.
                        }
                        is RequestState.Error -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = popularState.message,
                                    fontSize = 13.sp,
                                    color = textColor.copy(alpha = 0.65f),
                                    modifier = Modifier.weight(1f)
                                )
                                AriaTextButton(
                                    onClick = {
                                        viewModel.fetchPopularSearches(force = true)
                                    }
                                ) { Text(text = "إعادة المحاولة") }
                            }
                            Spacer(modifier = Modifier.height(20.dp))
                        }
                        else -> Unit
                    }

                    // 1. RECENT SEARCHES SECTION (Safe, scrollable chip list)
                    if (recentSearches.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = AriaIcons.History,
                                    contentDescription = null,
                                    tint = textColor.copy(alpha = 0.65f),
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "عمليات البحث الأخيرة",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = textColor
                                )
                            }
                            AriaTextButton(
                                onClick = {
                                    haptics(AriaHaptic.Delete)
                                    viewModel.clearRecentSearches()
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                            ) {
                                Text(
                                    text = "مسح الكل",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        // Safe Horizontal LazyRow of recent searches
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(horizontal = 2.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            itemsByKey(
                                recentSearches,
                                id = { it.query }
                            ) { recent ->
                                val query = recent.query
                                AriaChip(
                                    shape = CircleShape,
                                    color = chipBg,
                                    borderColor = chipBorder,
                                    onClick = {
                                        haptics(AriaHaptic.Selection)
                                        // Back into the entry this
                                        // search was made in, then
                                        // the same query again. The
                                        // mode switches while the box
                                        // is empty, so only the
                                        // triggered search runs.
                                        if (recent.mode.isNotBlank()) {
                                            viewModel.updateSearchMode(
                                                recent.mode
                                            )
                                        }
                                        viewModel.setSearchQueryOnly(query)
                                        viewModel.triggerSearch()
                                    }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = AriaIcons.History,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Text(
                                            text = query,
                                            fontSize = 13.sp,
                                            color = textColor
                                        )
                                        val modeLabel = when {
                                            recent.mode == "mal" -> "MAL"
                                            recent.mode == "moviebox" -> "MB"
                                            recent.mode == "tmdb" -> "TMDB"
                                            recent.mode.startsWith("ext:") ->
                                                extensionEntries
                                                    .firstOrNull {
                                                        it.first == recent.mode
                                                    }?.second
                                                    ?: recent.mode
                                                        .removePrefix("ext:")
                                            else -> ""
                                        }
                                        if (modeLabel.isNotBlank()) {
                                            Text(
                                                text = modeLabel,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = textColor
                                                    .copy(alpha = 0.65f),
                                                maxLines = 1
                                            )
                                        }
                                        Box(
                                            modifier = Modifier.size(20.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            // 28 x 48 hit area: wider would sit on the chip label and the next chip.
                                            TouchTarget(
                                                width = 28.dp,
                                                height = 48.dp,
                                                onClick = {
                                                    haptics(AriaHaptic.Delete)
                                                    viewModel.removeRecentSearch(query)
                                                }
                                            ) {
                                            Icon(
                                                imageVector = AriaIcons.Close,
                                                contentDescription = "حذف",
                                                tint = textColor.copy(alpha = 0.65f),
                                                modifier = Modifier.size(11.dp)
                                            )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(24.dp))
                    }

                    // 2. RECENTLY VIEWED SHOWS SECTION
                    if (recentViewedShows.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "شاهدت مؤخرًا / العروض الأخيرة",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = textColor
                            )
                            AriaTextButton(
                                onClick = { viewModel.clearRecentViewedShows() },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                            ) {
                                Text(
                                    text = "مسح",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            contentPadding = PaddingValues(horizontal = 2.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            itemsByKey(recentViewedShows, id = { it.id }) { item ->
                                RecentViewedCard(
                                    item = item,
                                    cardBg = cardBg,
                                    textColor = textColor,
                                    onClick = {
                                        // Recently viewed keeps the parent id
                                        // of every origin; one opener routes it.
                                        onOpenWork(
                                            if (item.isMovieBox && !item.id.startsWith("mb_")) {
                                                "mb_${item.id}"
                                            } else {
                                                item.id
                                            },
                                            item.mediaType, item.title, item.posterPath
                                        )
                                    }
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(24.dp))
                    }

                    // Helper prompt when both are empty
                    if (recentSearches.isEmpty() && recentViewedShows.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(260.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = AriaIcons.Search,
                                    contentDescription = null,
                                    tint = textColor.copy(alpha = 0.65f),
                                    modifier = Modifier.size(44.dp)
                                )
                                Text(
                                    text = "اكتب اسم أي فيلم أو مسلسل للبحث المباشر",
                                    color = textColor.copy(alpha = 0.65f),
                                    fontSize = 14.sp,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
            } else {
                // ACTIVE SEARCH RESULTS
                if (isMalSearch) {
                    when (val malState = malSearchResults) {
                        is RequestState.Success -> {
                            val list = malState.data
                            if (list.isEmpty()) {
                                EmptySearchState(
                                    message = "لم نجد نتائج في MAL للبحث: $searchQuery",
                                    textColor = textColor
                                )
                            } else {
                                LazyVerticalGrid(
                                    columns = GridCells.Fixed(if (wide) 1 else 3),
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(16.dp),
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    itemsByKey(list, id = { it.malId }) { item ->
                                        val parentId = "ext_mal${item.malId}"
                                        val mediaType = if (item.isMovie) {
                                            "movie"
                                        } else {
                                            "tv"
                                        }
                                        SearchResultCard(
                                            wide = wide,
                                            title = item.title,
                                            posterRaw = item.posterUrl.orEmpty(),
                                            rating = item.score ?: 0.0,
                                            subtitle = item.year
                                                ?.toString().orEmpty(),
                                            meta = listOf(
                                                listOfNotNull(
                                                    item.titleEnglish?.takeIf {
                                                        !it.equals(item.title, true)
                                                    },
                                                    malBadgeLabel(item.type),
                                                    item.year?.toString(),
                                                    item.season,
                                                    item.episodes?.takeIf { it > 0 }
                                                        ?.let { ArabicPlural.episodes(it) },
                                                    item.duration
                                                ).joinToString(" • "),
                                                listOfNotNull(
                                                    malStatusLabel(item.status),
                                                    item.studios.joinToString("، ")
                                                        .takeIf { it.isNotBlank() }
                                                ).joinToString(" • "),
                                                item.genres.joinToString("، ")
                                            ),
                                            description = item.synopsis.orEmpty(),
                                            isInMyList = parentId in watchlistIds,
                                            onToggleMyList = {
                                                com.aria.stream.data.local
                                                    .WorkRefStore.putAsync(
                                                        context,
                                                        com.aria.stream.data.local
                                                            .WorkRefEntity(
                                                                parentId = parentId,
                                                                kind = "mal",
                                                                malId = item.malId,
                                                                title = item.title,
                                                                posterUrl = item.posterUrl
                                                                    .orEmpty(),
                                                                mediaType = mediaType
                                                            )
                                                    )
                                                viewModel.toggleWatchlist(
                                                    parentId, item.title,
                                                    item.posterUrl.orEmpty(),
                                                    mediaType, item.score ?: 0.0
                                                )
                                            },
                                            onShare = if (item.malId > 0) {
                                                {
                                                    pendingShare = PendingShare(
                                                        item.title,
                                                        item.malId.toString(),
                                                        "mal"
                                                    )
                                                    showShareSheet = true
                                                }
                                            } else {
                                                null
                                            },
                                            badges = {
                                                malBadgeLabel(item.type)?.let {
                                                    PosterLabelBadge(it)
                                                }
                                            },
                                            onClick = {
                                                viewModel.recordRecentView(
                                                    RecentViewedItem(
                                                        id = parentId,
                                                        title = item.title,
                                                        posterPath = item.posterUrl
                                                            .orEmpty(),
                                                        mediaType = mediaType,
                                                        year = item.year
                                                            ?.toString().orEmpty(),
                                                        rating = item.score ?: 0.0,
                                                        isMovieBox = false
                                                    )
                                                )
                                                onNavigateToMalDetail(
                                                    item.malId,
                                                    item.title,
                                                    item.posterUrl.orEmpty()
                                                )
                                            }
                                        )
                                    }
                                    if (searchHasNext) {
                                        item(
                                            key = "mal-more",
                                            span = { GridItemSpan(maxLineSpan) }
                                        ) {
                                            LoadMoreSearchButton(
                                                loading = searchLoadingMore,
                                                error = searchLoadMoreError,
                                                onClick = {
                                                    viewModel.loadMoreSearchResults()
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        is RequestState.Loading -> {
                            SearchGridSkeleton()
                        }
                        is RequestState.Error -> {
                            ErrorSearchState(
                                message = if (!online) offlineLine else malState.message,
                                onRetry = { viewModel.performSearch(searchQuery) }
                            )
                        }
                        else -> {}
                    }
                } else if (isExtensionSearch) {
                    when (val extState = extensionSearchResults) {
                        is RequestState.Success -> {
                            val list = extState.data
                            if (list.isEmpty()) {
                                EmptySearchState(
                                    message = "لم نجد نتائج في $extensionLabel للبحث: $searchQuery",
                                    textColor = textColor
                                )
                            } else {
                                LazyVerticalGrid(
                                    columns = GridCells.Fixed(if (wide) 1 else 3),
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(16.dp),
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    itemsByKey(list, id = { it.url }) { item ->
                                        val itemProvider = item.apiName.ifBlank {
                                            extensionProviderName.orEmpty()
                                        }
                                        val parentId = com.aria.stream.extensions
                                            .ExtensionHost
                                            .parentIdFor(itemProvider, item.url)
                                        val mediaType = if (
                                            item.type == "Movie" ||
                                            item.type == "AnimeMovie"
                                        ) {
                                            "movie"
                                        } else {
                                            "tv"
                                        }
                                        SearchResultCard(
                                            wide = wide,
                                            title = item.name,
                                            posterRaw = item.posterUrl.orEmpty(),
                                            rating = item.score ?: 0.0,
                                            subtitle = listOfNotNull(
                                                item.year?.toString(),
                                                extensionTypeLabel(item.type)
                                            ).joinToString(" • "),
                                            meta = listOf(
                                                listOfNotNull(
                                                    extensionTypeLabel(item.type),
                                                    item.year?.toString(),
                                                    item.episodeCounts.values
                                                        .maxOrNull()
                                                        ?.takeIf { it > 0 }
                                                        ?.let { ArabicPlural.episodes(it) },
                                                    item.quality
                                                        ?.takeIf { it.isNotBlank() }
                                                ).joinToString(" • "),
                                                listOfNotNull(
                                                    extensionLabel
                                                        .takeIf { it.isNotBlank() }
                                                        ?.let { "من $it" },
                                                    item.dubStatus
                                                        .takeIf { it.isNotEmpty() }
                                                        ?.joinToString("، ")
                                                ).joinToString(" • ")
                                            ),
                                            isInMyList = parentId in watchlistIds,
                                            onToggleMyList = {
                                                com.aria.stream.data.local
                                                    .WorkRefStore.putAsync(
                                                        context,
                                                        com.aria.stream.data.local
                                                            .WorkRefEntity(
                                                                parentId = parentId,
                                                                kind = "extension",
                                                                providerName = itemProvider,
                                                                detailUrl = item.url,
                                                                title = item.name,
                                                                posterUrl = item.posterUrl
                                                                    .orEmpty(),
                                                                mediaType = mediaType,
                                                                extensionLabel = extensionLabel
                                                            )
                                                    )
                                                viewModel.toggleWatchlist(
                                                    parentId, item.name,
                                                    item.posterUrl.orEmpty(),
                                                    mediaType, item.score ?: 0.0
                                                )
                                            },
                                            onShare = {
                                                shareShowUrl(
                                                    context,
                                                    item.name,
                                                    com.aria.stream.utils.ShareLinks
                                                        .extensionUrl(
                                                            itemProvider, item.url,
                                                            item.name
                                                        ) + "\n" + item.url
                                                )
                                            },
                                            badges = {
                                                val badge = extensionBadgeLabel(item)
                                                if (badge != null) PosterLabelBadge(badge)
                                            },
                                            onClick = {
                                                viewModel.recordRecentView(
                                                    RecentViewedItem(
                                                        id = parentId,
                                                        title = item.name,
                                                        posterPath = item.posterUrl
                                                            .orEmpty(),
                                                        mediaType = mediaType,
                                                        year = item.year
                                                            ?.toString().orEmpty(),
                                                        rating = item.score ?: 0.0,
                                                        isMovieBox = false
                                                    )
                                                )
                                                onNavigateToExtensionDetail(
                                                    itemProvider,
                                                    item.url,
                                                    item.name,
                                                    item.posterUrl.orEmpty()
                                                )
                                            }
                                        )
                                    }
                                    if (searchHasNext) {
                                        item(
                                            key = "ext-more",
                                            span = { GridItemSpan(maxLineSpan) }
                                        ) {
                                            LoadMoreSearchButton(
                                                loading = searchLoadingMore,
                                                error = searchLoadMoreError,
                                                onClick = {
                                                    viewModel.loadMoreSearchResults()
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        is RequestState.Loading -> {
                            SearchGridSkeleton()
                        }
                        is RequestState.Error -> {
                            ErrorSearchState(
                                message = if (!online) offlineLine else extState.message,
                                onRetry = { viewModel.performSearch(searchQuery) }
                            )
                        }
                        else -> {}
                    }
                } else if (isMovieBoxSearch) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        if (searchV2Tabs.isNotEmpty()) {
                            SearchV2TabRow(
                                tabs = searchV2Tabs,
                                selectedTab = selectedSearchTab,
                                onSelect = { viewModel.selectSearchTab(it) }
                            )
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                        ) {
                            when (val mbState = movieBoxSearchResults) {
                                is RequestState.Success -> {
                                    val list = mbState.data
                                    if (list.isEmpty() && searchV2Groups.isEmpty()) {
                                        EmptySearchState(message = "لم نجد نتائج في MB للبحث: $searchQuery", textColor = textColor)
                                    } else {
                                        LazyVerticalGrid(
                                            columns = GridCells.Fixed(if (wide) 1 else 3),
                                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                            verticalArrangement = Arrangement.spacedBy(16.dp),
                                            modifier = Modifier.fillMaxSize()
                                        ) {
                                            itemsByKey(list, id = { it.subjectId }) { item ->
                                                val posterUrl = item.posterUrl
                                                val isTv = item.type == "series"
                                                val mediaType = if (isTv) "tv" else "movie"
                                                val watchlistId = "mb_${item.subjectId}"
                                                val inList = watchlistId in watchlistIds

                                                SearchResultCard(
                                                    wide = wide,
                                                    title = item.title,
                                                    posterRaw = posterUrl,
                                                    rating = item.rating,
                                                    subtitle = item.year,
                                                    meta = listOf(
                                                        listOfNotNull(
                                                            if (isTv) "مسلسل" else "فيلم",
                                                            item.year.takeIf {
                                                                it.isNotBlank()
                                                            },
                                                            item.seasons
                                                                .takeIf { it > 0 }
                                                                ?.let { ArabicPlural.seasons(it) },
                                                            item.durationSeconds
                                                                .takeIf { it >= 60 }
                                                                ?.let {
                                                                    ArabicPlural.minutes(it / 60)
                                                                }
                                                        ).joinToString(" • "),
                                                        listOfNotNull(
                                                            item.country.takeIf {
                                                                it.isNotBlank()
                                                            },
                                                            item.languages
                                                                .takeIf {
                                                                    it.isNotEmpty()
                                                                }
                                                                ?.joinToString("، "),
                                                            item.genre
                                                                .takeIf {
                                                                    it.isNotEmpty()
                                                                }
                                                                ?.joinToString("، ")
                                                        ).joinToString(" • ")
                                                    ),
                                                    description = item.description,
                                                    isInMyList = inList,
                                                    badges = {
                                                        PosterLabelBadge(
                                                            if (isTv) "مسلسل" else "فيلم"
                                                        )
                                                    },
                                                    onClick = {
                                                        viewModel.recordRecentView(
                                                            RecentViewedItem(
                                                                id = item.subjectId,
                                                                title = item.title,
                                                                posterPath = posterUrl,
                                                                mediaType = mediaType,
                                                                year = item.year,
                                                                rating = item.rating,
                                                                isMovieBox = true
                                                            )
                                                        )
                                                        onNavigateToMovieBoxDetails(item.subjectId, mediaType, item.title, posterUrl)
                                                    },
                                                    onToggleMyList = {
                                                        viewModel.toggleWatchlist(watchlistId, item.title, posterUrl, mediaType, item.rating)
                                                    },
                                                    onShare = {
                                                        pendingShare = PendingShare(item.title, item.subjectId, mediaType)
                                                        showShareSheet = true
                                                    }
                                                )
                                            }

                                            // Related groups from `/search_v2` (Sports, Music, ...)
                                            searchV2Groups.forEach { group ->
                                                item(
                                                    key = "group_${group.title}",
                                                    span = { GridItemSpan(maxLineSpan) }
                                                ) {
                                                    Column(modifier = Modifier.fillMaxWidth()) {
                                                        Row(
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                        ) {
                                                            Icon(
                                                                imageVector = AriaIcons.Sparkles,
                                                                contentDescription = null,
                                                                tint = MaterialTheme.colorScheme.primary,
                                                                modifier = Modifier.size(15.dp)
                                                            )
                                                            Text(
                                                                text = group.title,
                                                                fontSize = 14.sp,
                                                                fontWeight = FontWeight.Bold,
                                                                color = textColor
                                                            )
                                                        }
                                                        Spacer(modifier = Modifier.height(8.dp))
                                                        LazyRow(
                                                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                                                            modifier = Modifier.fillMaxWidth()
                                                        ) {
                                                            itemsByKey(
                                                                group.results,
                                                                id = { "${group.title}_${it.subjectId}" }
                                                            ) { groupItem ->
                                                                Box(modifier = Modifier.width(104.dp)) {
                                                                    ExplorePosterCard(
                                                                        item = groupItem,
                                                                        onClick = { openMovieBoxItem(groupItem) },
                                                                        isInMyList = "mb_${groupItem.subjectId}" in watchlistIds,
                                                                        onToggleMyList = {
                                                                            viewModel.toggleWatchlist(
                                                                                "mb_${groupItem.subjectId}",
                                                                                groupItem.title,
                                                                                groupItem.posterUrl,
                                                                                if (groupItem.type == "series") "tv" else "movie",
                                                                                groupItem.rating
                                                                            )
                                                                        },
                                                                        onShare = {
                                                                            pendingShare = PendingShare(
                                                                                groupItem.title,
                                                                                groupItem.subjectId,
                                                                                if (groupItem.type == "series") "tv" else "movie"
                                                                            )
                                                                            showShareSheet = true
                                                                        }
                                                                    )
                                                                }
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                is RequestState.Loading -> {
                                    SearchGridSkeleton()
                                }
                                is RequestState.Error -> {
                                    ErrorSearchState(
                                        message = if (!online) offlineLine
                                        else "فشل البحث في MB! تأكد من اتصالك بالإنترنت.",
                                        onRetry = { viewModel.performSearch(searchQuery, preserveTab = true) }
                                    )
                                }
                                else -> {}
                            }
                        }
                    }
                } else {
                    when (val searchState = searchResultsState) {
                        is RequestState.Success -> {
                            val list = searchState.data
                            if (list.isEmpty()) {
                                EmptySearchState(message = "لم يتم العثور على أي نتائج في TMDB لـ: $searchQuery", textColor = textColor)
                            } else {
                                LazyVerticalGrid(
                                    columns = GridCells.Fixed(if (wide) 1 else 3),
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(16.dp),
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    itemsByKey(list, id = { it.id }) { item ->
                                        val rawId = item.id.toString()
                                        val mediaType = item.mediaType ?: "movie"
                                        val inList = WorkKeys.keyFor(rawId, mediaType) in watchlistIds

                                        SearchGridCard(
                                            item = item,
                                            wide = wide,
                                            onClick = {
                                                val year = item.releaseDate?.take(4) ?: item.firstAirDate?.take(4) ?: ""
                                                viewModel.recordRecentView(
                                                    RecentViewedItem(
                                                        id = rawId,
                                                        title = item.title ?: item.name ?: "",
                                                        posterPath = item.posterPath ?: "",
                                                        mediaType = mediaType,
                                                        year = year,
                                                        rating = item.voteAverage ?: 0.0,
                                                        isMovieBox = false
                                                    )
                                                )
                                                onNavigateToDetails(item.id, mediaType)
                                            },
                                            isInMyList = inList,
                                            onToggleMyList = {
                                                viewModel.toggleWatchlist(
                                                    rawId,
                                                    item.title ?: item.name ?: "",
                                                    item.posterPath ?: "",
                                                    mediaType,
                                                    item.voteAverage ?: 0.0
                                                )
                                            },
                                            onShare = {
                                                pendingShare = PendingShare(item.title ?: item.name ?: "", rawId, mediaType)
                                                showShareSheet = true
                                            }
                                        )
                                    }
                                }
                            }
                        }
                        is RequestState.Loading -> {
                            SearchGridSkeleton()
                        }
                        is RequestState.Error -> {
                            ErrorSearchState(
                                message = if (!online) offlineLine
                                else "حدث خطأ أثناء البحث، حاول مرة أخرى.",
                                onRetry = { viewModel.performSearch(searchQuery) }
                            )
                        }
                        else -> {}
                    }
                }
            }
        }
    }

    pendingShare?.let { shareItem: PendingShare ->
        ShowShareSheet(
            visible = showShareSheet,
            title = shareItem.title,
            id = shareItem.id,
            mediaType = shareItem.mediaType,
            onDismiss = { showShareSheet = false },
            onNativeShare = { url ->
                shareShowUrl(context, shareItem.title, url)
                showShareSheet = false
            }
        )
    }
}

@Composable
private fun RecentViewedCard(
    item: RecentViewedItem,
    cardBg: Color,
    textColor: Color,
    onClick: () -> Unit
) {
    PosterCard(
        title = item.title,
        posterRaw = item.posterPath,
        rating = item.rating,
        subtitle = item.year,
        cardWidth = 108.dp,
        posterHeight = 155.dp,
        cornerRadius = 14.dp,
        titleColor = textColor,
        subtitleColor = textColor,
        onClick = onClick
    )
}


@Composable
private fun EmptySearchState(message: String, textColor: Color) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(32.dp)
        ) {
            Icon(
                imageVector = AriaIcons.Search,
                contentDescription = null,
                tint = textColor.copy(alpha = 0.65f),
                modifier = Modifier.size(48.dp)
            )
            Text(
                text = message,
                textAlign = TextAlign.Center,
                color = textColor.copy(alpha = 0.65f),
                fontSize = 14.sp
            )
        }
    }
}

@Composable
private fun ErrorSearchState(message: String, onRetry: (() -> Unit)? = null) {
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.padding(32.dp)
        ) {
            Text(
                text = message,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.75f),
                textAlign = TextAlign.Center,
                fontSize = 14.sp
            )
            if (onRetry != null) {
                androidx.compose.material3.OutlinedButton(
                    onClick = onRetry,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(50)
                ) {
                    Text(text = "إعادة المحاولة")
                }
            }
        }
    }
}

/** Maps a `/search_v2` tab id (e.g. `MovieTV`) to the API tab key (`movie_tv`). */
private fun searchV2TabKey(id: String): String = when (id) {
    "All" -> "all"
    "MovieTV" -> "movie_tv"
    "Movie" -> "movie"
    "TV" -> "tv"
    "ShortTV" -> "short_tv"
    "FightZone" -> "fightzone"
    "Sports" -> "sports"
    "Music" -> "music"
    "People" -> "people"
    "Education" -> "education"
    else -> id.lowercase()
}

/** Arabic labels for the known MovieBox search tabs. */
private fun searchV2TabLabel(tab: SearchV2Tab): String = when (tab.id) {
    "All" -> "الكل"
    "MovieTV" -> "أفلام ومسلسلات"
    "Movie" -> "أفلام"
    "TV" -> "مسلسلات"
    "ShortTV" -> "قصيرة"
    "FightZone" -> "قتال"
    "Sports" -> "رياضة"
    "Music" -> "موسيقى"
    "People" -> "أشخاص"
    "Education" -> "تعليم"
    else -> tab.name
}

/** iOS-style pill row used to switch between `/search_v2` tabs. */
@Composable
private fun SearchV2TabRow(
    tabs: List<SearchV2Tab>,
    selectedTab: String,
    onSelect: (String) -> Unit
) {
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        itemsByKey(tabs, id = { it.id }) { tab ->
            val key = searchV2TabKey(tab.id)
            val selected = key == selectedTab
            Surface(
                shape = CircleShape,
                color = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.surface
                },
                border = BorderStroke(
                    1.dp,
                    if (selected) {
                        Color.Transparent
                    } else {
                        MaterialTheme.colorScheme.outline.copy(alpha = 0.22f)
                    }
                ),
                modifier = Modifier.pressClickable { onSelect(key) }
            ) {
                Text(
                    text = searchV2TabLabel(tab),
                    fontSize = 13.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = if (selected) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                )
            }
        }
    }
}

/** Arabic label for an extension result type, when it says something. */
internal fun extensionTypeLabel(type: String?): String? = when (type) {
    "Anime" -> "أنمي"
    "AnimeMovie" -> "فيلم أنمي"
    "TvSeries" -> "مسلسل"
    "Movie" -> "فيلم"
    "Cartoon" -> "رسوم متحركة"
    "OVA" -> "OVA"
    "AsianDrama" -> "دراما آسيوية"
    "Live" -> "بث مباشر"
    "Music" -> "موسيقى"
    "Special" -> "خاص"
    else -> null
}

/** Poster badge: episode count when the extension reports one. */
internal fun extensionBadgeLabel(
    item: com.aria.stream.extensions.ExtensionSearchItem
): String? {
    val episodes = item.episodeCounts.values.maxOrNull()
    if (episodes != null && episodes > 0) return ArabicPlural.episodes(episodes)
    return extensionTypeLabel(item.type)
}


/**
 * MAL poster badge: only a type that distinguishes the entry earns one.
 * A plain series (TV) gets no tag; a film says so, OVA/ONA keep
 * their MAL names, and Special/Music are said in Arabic.
 */
internal fun malBadgeLabel(type: String?): String? =
    when (type?.trim()?.lowercase()) {
        "movie" -> "فيلم"
        "ova" -> "OVA"
        "ona" -> "ONA"
        "special" -> "خاص"
        "music" -> "موسيقى"
        else -> null
    }


@Composable
private fun LoadMoreSearchButton(
    loading: Boolean,
    error: String? = null,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // A failed next page says so here, above the button that
        // retries it, instead of silently returning to the button.
        if (error != null) {
            Text(
                text = error,
                color = MaterialTheme.colorScheme.error,
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
        com.aria.stream.ui.components.AriaOutlinedButton(
            onClick = onClick,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
        ) {
            Text(
                text = if (loading) "جارٍ التحميل…" else "عرض المزيد من النتائج",
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}


/** Arabic MAL airing status, when MAL reported one. */
internal fun malStatusLabel(status: String?): String? = when (status) {
    "Finished Airing" -> "مكتمل"
    "Currently Airing" -> "مستمر"
    "Not yet aired" -> "لم يُعرَض بعد"
    else -> null
}
