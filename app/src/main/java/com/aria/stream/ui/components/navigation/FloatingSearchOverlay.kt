package com.aria.stream.ui.components.navigation

import com.aria.stream.ui.components.PosterLabelBadge

import com.aria.stream.ui.components.rememberAriaHaptics

import com.aria.stream.ui.components.AriaHaptic

import com.aria.stream.ui.components.AriaChip

import androidx.lifecycle.compose.collectAsStateWithLifecycle

import com.aria.stream.ui.components.PosterCard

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
import com.aria.stream.utils.itemsByKey
import com.aria.stream.ui.components.AriaSwitch
import com.aria.stream.ui.components.AriaTextButton
import com.aria.stream.ui.components.pressClickable

@Composable
fun FloatingSearchOverlay(
    viewModel: MovieViewModel,
    onNavigateToDetails: (Int, String) -> Unit,
    onNavigateToMovieBoxDetails: (String, String, String, String) -> Unit,
    onNavigateToRuleDetails: (String, String, String, String, String) -> Unit =
        { _, _, _, _, _ -> },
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
    val recentSearches by viewModel.recentSearches.collectAsStateWithLifecycle()
    val recentViewedShows by viewModel.recentViewedShows.collectAsStateWithLifecycle()
    val watchlistItems by viewModel.watchlist.collectAsStateWithLifecycle()

    val searchResultsState by viewModel.searchResults.collectAsStateWithLifecycle()
    val movieBoxSearchResults by viewModel.movieBoxSearchResults.collectAsStateWithLifecycle()
    val ruleSearchResults by viewModel.ruleSearchResults.collectAsStateWithLifecycle()
    // Rule-driven sources join the search picker from the remote catalog.
    val ruleSources by com.aria.stream.data.remote.rules.RulesCatalog.sources
        .collectAsStateWithLifecycle()
    val activeRuleSource = ruleSources.firstOrNull { "rules:${'$'}{it.id}" == searchMode }
    // The chosen entry itself, independent of whether the catalog has
    // landed in memory yet: the header, the picker and the results must
    // follow the user's choice, never fall back to TMDB on their own.
    val ruleModeId = searchMode.removePrefix("rules:")
        .takeIf { searchMode.startsWith("rules:") && it.isNotBlank() }
    val pickerEntries = searchPickerEntries(ruleSources, searchMode)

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
    LaunchedEffect(Unit) {
        com.aria.stream.data.remote.rules.RulesCatalog.load(context)
    }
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
            // Mode header: the title follows the chosen entry, and the
            // picker is a row of always-visible chips (TMDB, MB, then the
            // rule sources). No dropdown: on the owner's phone choosing
            // A3R from the menu kept cancelling straight back to TMDB, so
            // the choice is now a chip with its own explicit handler and
            // everything on screen derives from the chosen entry itself.
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = AriaIcons.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = when {
                            searchMode == "moviebox" -> "البحث في سيرفرات MB"
                            ruleModeId != null ->
                                "البحث في ${activeRuleSource?.name ?: ruleModeId}"
                            else -> "البحث في سيرفرات TMDB"
                        },
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = textColor
                    )
                }
                SearchSourcePicker(
                    entries = pickerEntries,
                    selectedKey = searchMode,
                    chipBg = chipBg,
                    chipBorder = chipBorder,
                    textColor = textColor,
                    onSelect = { key ->
                        haptics(AriaHaptic.Selection)
                        viewModel.updateSearchMode(key)
                    }
                )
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
            if (searchQuery.isEmpty()) {
                val scrollState = rememberScrollState()
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scrollState)
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    // 0. POPULAR SEARCHES (`/popular_searches`)
                    when (val popularState = popularSearchesState) {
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
                                        text = "الأكثر بحثاً الآن",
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
                            itemsByKey(recentSearches, id = { it }) { query ->
                                AriaChip(
                                    shape = CircleShape,
                                    color = chipBg,
                                    borderColor = chipBorder,
                                    onClick = {
                                        haptics(AriaHaptic.Selection)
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
                                text = "شاهدت مؤخراً / العروض الأخيرة",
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
                                        if (item.isMovieBox) {
                                            onNavigateToMovieBoxDetails(item.id, item.mediaType, item.title, item.posterPath)
                                        } else {
                                            val numericId = item.id.toIntOrNull() ?: item.id.hashCode()
                                            onNavigateToDetails(numericId, item.mediaType)
                                        }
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
                if (ruleModeId != null) {
                    // Follow the chosen entry even if the catalog has not
                    // landed yet; never show TMDB results under a rules pick.
                    val source = activeRuleSource
                    if (source == null) {
                        ErrorSearchState(
                            message = if (!online) offlineLine
                                else "المصدر $ruleModeId غير موجود في فهرس المصادر الحالي",
                            onRetry = { viewModel.performSearch(searchQuery) }
                        )
                    } else when (val ruleState = ruleSearchResults) {
                        is RequestState.Success -> {
                            val list = ruleState.data
                            if (list.isEmpty()) {
                                EmptySearchState(
                                    message = "لم نجد نتائج في ${'$'}{source.name} للبحث: $searchQuery",
                                    textColor = textColor
                                )
                            } else {
                                LazyVerticalGrid(
                                    columns = GridCells.Fixed(3),
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(16.dp),
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    itemsByKey(list, id = { it.slug }) { item ->
                                        val mediaType =
                                            if (item.type == "Movie") "movie" else "tv"
                                        val watchlistId =
                                            com.aria.stream.data.remote.rules.RulesIdentity
                                                .parentId(source.id, item.slug)
                                        PosterCard(
                                            title = item.title,
                                            posterRaw = item.posterUrl,
                                            subtitle = item.altTitle,
                                            titleAlign = TextAlign.Center,
                                            isInMyList = watchlistItems.any {
                                                it.id == watchlistId
                                            },
                                            badges = {
                                                PosterLabelBadge(
                                                    when {
                                                        item.episodes != null ->
                                                            "${'$'}{item.episodes} حلقة"
                                                        mediaType == "movie" -> "فيلم"
                                                        else -> "مسلسل"
                                                    }
                                                )
                                            },
                                            onClick = {
                                                viewModel.recordRecentView(
                                                    RecentViewedItem(
                                                        id = watchlistId,
                                                        title = item.title,
                                                        posterPath = item.posterUrl,
                                                        mediaType = mediaType,
                                                        year = "",
                                                        rating = 0.0,
                                                        isMovieBox = false
                                                    )
                                                )
                                                onNavigateToRuleDetails(
                                                    source.id, item.slug, mediaType,
                                                    item.title, item.posterUrl
                                                )
                                            },
                                            onToggleMyList = {
                                                viewModel.toggleWatchlist(
                                                    watchlistId, item.title,
                                                    item.posterUrl, mediaType, 0.0
                                                )
                                            }
                                        )
                                    }
                                }
                            }
                        }
                        is RequestState.Loading -> SearchGridSkeleton()
                        is RequestState.Error -> {
                            ErrorSearchState(
                                message = if (!online) offlineLine else ruleState.message,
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
                                            columns = GridCells.Fixed(3),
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
                                                val inList = watchlistItems.any { it.id == watchlistId }

                                                com.aria.stream.ui.components.PosterCard(
                                                    title = item.title,
                                                    posterRaw = posterUrl,
                                                    rating = item.rating,
                                                    subtitle = item.year,
                                                    titleAlign = TextAlign.Center,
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
                                                        pendingShare = PendingShare(item.title, watchlistId, mediaType)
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
                                                                        isInMyList = watchlistItems.any {
                                                                            it.id == "mb_${groupItem.subjectId}"
                                                                        },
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
                                                                                "mb_${groupItem.subjectId}",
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
                                    columns = GridCells.Fixed(3),
                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(16.dp),
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    itemsByKey(list, id = { it.id }) { item ->
                                        val rawId = item.id.toString()
                                        val inList = watchlistItems.any { it.id == rawId }
                                        val mediaType = item.mediaType ?: "movie"

                                        SearchGridCard(
                                            item = item,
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
                                else "حدث خطأ أثناء البحث، يرجى المحاولة ثانية.",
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

/** One entry of the search-source picker: its mode key and chip label. */
internal data class SearchPickerEntry(val key: String, val label: String)

/**
 * Picker entries in display order: TMDB, MB, then the rule sources from
 * the catalog. The currently chosen rules entry is always present, even
 * before the catalog lands, so the selection is visible and tappable
 * instead of silently looking like TMDB.
 */
internal fun searchPickerEntries(
    ruleSources: List<com.aria.stream.data.remote.rules.RuleSource>,
    searchMode: String
): List<SearchPickerEntry> {
    val entries = mutableListOf(
        SearchPickerEntry("tmdb", "TMDB"),
        SearchPickerEntry("moviebox", "MB")
    )
    ruleSources.forEach { source ->
        entries.add(SearchPickerEntry("rules:${source.id}", source.shortName))
    }
    if (searchMode.startsWith("rules:") && entries.none { it.key == searchMode }) {
        val id = searchMode.removePrefix("rules:")
        entries.add(SearchPickerEntry(searchMode, id.uppercase().take(8)))
    }
    return entries
}

/**
 * The search-source picker: one always-visible chip per entry, each with
 * its own explicit click handler keyed by the entry. This replaced a
 * dropdown menu from which choosing A3R kept cancelling back to TMDB on
 * the owner's phone.
 */
@Composable
internal fun SearchSourcePicker(
    entries: List<SearchPickerEntry>,
    selectedKey: String,
    chipBg: Color,
    chipBorder: Color,
    textColor: Color,
    onSelect: (String) -> Unit
) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(entries, key = { it.key }) { entry ->
            val selected = entry.key == selectedKey
            AriaChip(
                shape = CircleShape,
                color = if (selected) MaterialTheme.colorScheme.primary else chipBg,
                borderColor = if (selected) Color.Transparent else chipBorder,
                onClick = { onSelect(entry.key) }
            ) {
                Text(
                    text = entry.label,
                    fontFamily = com.aria.stream.ui.theme.JetBrainsMonoFontFamily,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (selected) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        textColor
                    },
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }
        }
    }
}
