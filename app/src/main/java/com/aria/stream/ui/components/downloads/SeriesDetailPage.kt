package com.aria.stream.ui.components.downloads

import com.aria.stream.ui.components.AriaMenu
import com.aria.stream.ui.components.AriaMenuRow

import com.aria.stream.ui.components.rememberAriaHaptics

import com.aria.stream.ui.components.AriaHaptic

import com.aria.stream.ui.components.AriaChip

import com.aria.stream.utils.PrefsKeys

import androidx.lifecycle.compose.collectAsStateWithLifecycle

import com.aria.stream.utils.formatBytes

import android.content.Context
import android.net.Uri
import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aria.stream.data.local.DownloadEntity
import com.aria.stream.data.local.SeasonMetaEntity
import com.aria.stream.data.remote.TmdbSeason
import com.aria.stream.ui.components.DownloadedSubtitleBrowser
import com.aria.stream.ui.components.SubtitleBatchSheet
import com.aria.stream.ui.components.SubtitleSourceSheet
import com.aria.stream.ui.theme.PaletteMutedRed
import com.aria.stream.ui.viewmodel.MovieViewModel
import com.aria.stream.ui.viewmodel.RequestState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.aria.stream.utils.itemsByKey
import com.aria.stream.ui.components.episode.fillerEpisodesBefore
import com.aria.stream.ui.components.AriaButton
import com.aria.stream.ui.components.AriaTextButton
import com.aria.stream.ui.components.pressClickable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import com.aria.stream.ui.components.detail.ResumeDirection
import com.aria.stream.ui.components.detail.ResumeEpisodeButton
import com.aria.stream.ui.components.detail.resumePlacement

// FULL PAGE: per-series downloaded-episodes viewer + season switcher (replaces ModalBottomSheet)
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun SeriesDetailPage(
    seriesId: String,
    viewModel: MovieViewModel,
    onNavigateToPlayer: (String, String, String) -> Unit,
    onBack: () -> Unit,
    onPillClick: (title: String, poster: String) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val downloads by viewModel.downloads.collectAsStateWithLifecycle(initialValue = emptyList())
    // One index for every episode row in the list.
    val subtitleDownloads by viewModel.subtitleDownloads.collectAsStateWithLifecycle(initialValue = emptyList())
    val subtitleIndex = remember(subtitleDownloads) { subtitleIndexOf(subtitleDownloads) }
    val downloadedEpisodes = remember(downloads, seriesId) {
        downloads.filter { it.mediaType == "tv" && it.mediaId == seriesId }
    }
    val seriesTitle = downloadedEpisodes.firstOrNull()?.title?.substringBefore(" - ") ?: "مسلسل"
    // The episode this series was last left on, so the list can point at it.
    val continueWatching by viewModel.continueWatching.collectAsStateWithLifecycle()
    val lastWatchedEpisodeId = remember(continueWatching, seriesId) {
        continueWatching.firstOrNull { it.parentId == seriesId }?.id
    }
    // One scroll state per season, so the resume button moves the list the
    // season is actually showing. Saveable as (season, index, offset)
    // triples, so returning from the player lands on the same row of the
    // same season instead of the top of the list.
    val seasonListStates = rememberSaveable(
        saver = Saver<MutableMap<Int, LazyListState>, IntArray>(
            save = { states ->
                states.entries.flatMap { (season, state) ->
                    listOf(season, state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset)
                }.toIntArray()
            },
            restore = { saved ->
                saved.toList().chunked(3).associate { (season, index, offset) ->
                    season to LazyListState(index, offset)
                }.toMutableMap()
            }
        )
    ) { mutableMapOf() }
    var resumeLoading by remember { mutableStateOf(false) }
    var resumeWasOnScreen by remember { mutableStateOf(false) }
    val resumeHighlight = remember {
        androidx.compose.animation.core.Animatable(0f)
    }
    val resumeScope = rememberCoroutineScope()
    val posterPath = downloadedEpisodes.firstOrNull { it.posterPath.isNotBlank() }?.posterPath ?: ""
    // Total combined file size of all the series' downloaded episodes (for the header subtitle)
    val totalDownloadedBytes = downloadedEpisodes.sumOf { it.totalBytes }
    val totalSizeText = formatBytes(totalDownloadedBytes)

    // Per-session caches so switching seasons back and forth doesn't re-read file metadata from disk
    val durationCache = remember { mutableMapOf<String, Long>() }
    val sizeCache = remember { mutableMapOf<String, String>() }

    val seasonPrefs = context.getSharedPreferences(PrefsKeys.FILE_SERIES_SEASON, Context.MODE_PRIVATE)
    var selectedSeasonNumber by remember { mutableIntStateOf(seasonPrefs.getInt(PrefsKeys.season(seriesId), 1)) }

    val mainPrefs = com.aria.stream.utils.AriaPrefs.get(context)
    var hasFetchedSubtitleOnce by remember { mutableStateOf(mainPrefs.getBoolean(PrefsKeys.HAS_FETCHED_SUBTITLE_ONCE, false)) }

    var showDownloadNewSheet by remember { mutableStateOf(false) }
    var selectedForContextMenu by remember { mutableStateOf<String?>(null) }
    // The row that was most recently the context-menu target. On close it is held at full opacity
    // (snap, no dip) so the shared dimAlpha can safely tween back to 1 on BOTH open and close
    // without flashing the just-deselected row.
    var lastContextMenuTarget by remember { mutableStateOf<String?>(null) }
    // Saveable: a selection made before opening an episode is still there
    // when he comes back from the player.
    var selectionMode by rememberSaveable { mutableStateOf(false) }
    var selectedIds by rememberSaveable(
        stateSaver = Saver<Set<String>, ArrayList<String>>(
            save = { ArrayList(it) },
            restore = { it.toSet() }
        )
    ) { mutableStateOf(setOf<String>()) }
    var showBatchDeleteConfirm by remember { mutableStateOf(false) }
    var seasonMenuSeason by remember { mutableStateOf<Int?>(null) }
    var showSeasonDeleteConfirm by remember { mutableStateOf<Int?>(null) }

    // Shared dimming alpha: header title, season chips and download button fade together during context-menu mode.
    // Tween on BOTH open and close for a smooth feel; the just-deselected (last-target) row is held at full
    // opacity via its own independent branch (see CompactEpisodeRow), eliminating the dip/flash on close.
    val dimAlpha by animateFloatAsState(
        targetValue = if (selectedForContextMenu != null) 0.35f else 1f,
        animationSpec = if (selectedForContextMenu != null) tween(250) else tween(180)
    )

    // Filler flags for the offline page: same source and same numbering as the
    // series screen and the player.
    var fillerByAbsolute by remember(seriesId) { mutableStateOf<Map<Int, String>>(emptyMap()) }
    LaunchedEffect(seriesId, seriesTitle) {
        val id = seriesId.toIntOrNull() ?: 0
        // This page opens before the download list has loaded, and the title is a
        // placeholder then. Asking with it used to record "no filler" for the show
        // and hide the tags on every screen afterwards, so it waits for the real one.
        val title = seriesTitle.trim()
        if (id > 0 && title.length >= 3 && title != "مسلسل") {
            fillerByAbsolute = viewModel.fillerFor(id, title)
        }
    }

    // Offline season-metadata fallback (cached from prior successful network fetches)
    var seasonMetaList by remember { mutableStateOf<List<SeasonMetaEntity>>(emptyList()) }
    LaunchedEffect(seriesId) {
        val parsedId = seriesId.toIntOrNull() ?: 0
        if (parsedId > 0) {
            runCatching { seasonMetaList = viewModel.getSeasonMeta(parsedId) }
        }
    }

    // Load TMDB Series Details to fetch seasons list and correct total episodes count from server
    LaunchedEffect(seriesId) {
        val parsedId = seriesId.toIntOrNull() ?: 0
        if (parsedId > 0) {
            viewModel.fetchTvDetails(parsedId)
        }
    }

    val tvDetailsMap by viewModel.tvDetails.collectAsStateWithLifecycle()
    val parsedSeriesIntId = seriesId.toIntOrNull() ?: 0
    val tvDetailsState = tvDetailsMap[parsedSeriesIntId]

    // Extracted seasons list: network authoritative; else Room season_meta fallback; else downloaded-only
    val seasons = remember(tvDetailsState, seasonMetaList, downloadedEpisodes) {
        if (tvDetailsState is RequestState.Success) {
            tvDetailsState.data.seasons?.filter { it.seasonNumber > 0 } ?: emptyList()
        } else if (seasonMetaList.isNotEmpty()) {
            seasonMetaList
                .filter { it.tmdbId == parsedSeriesIntId }
                .map { meta ->
                    com.aria.stream.data.remote.TmdbSeason(
                        id = meta.seasonNumber,
                        seasonNumber = meta.seasonNumber,
                        episodeCount = meta.episodeCount,
                        name = meta.name,
                        posterPath = null
                    )
                }
        } else {
            // Fallback using downloaded episodes content
            val downloadedSeasons = downloadedEpisodes.map { it.season }.distinct().sorted()
            downloadedSeasons.map { sNo ->
                com.aria.stream.data.remote.TmdbSeason(
                    id = sNo,
                    seasonNumber = sNo,
                    episodeCount = downloadedEpisodes.filter { it.season == sNo }.size,
                    name = "الموسم $sNo",
                    posterPath = null
                )
            }
        }
    }

    // Keep selected season number constrained
    LaunchedEffect(seasons) {
        if (seasons.isNotEmpty() && seasons.none { it.seasonNumber == selectedSeasonNumber }) {
            selectedSeasonNumber = seasons.first().seasonNumber
        }
    }

    // Auto-exit selection mode when the last selected item is deselected
    LaunchedEffect(selectedIds) {
        if (selectionMode && selectedIds.isEmpty()) {
            selectionMode = false
        }
    }

    // Run season loader from TMDB to dynamically retrieve remaining episodes checklist
    LaunchedEffect(seriesId, selectedSeasonNumber) {
        val tvId = seriesId.toIntOrNull() ?: 0
        if (tvId > 0) {
            viewModel.fetchSeasonDetails(tvId, selectedSeasonNumber)
        }
    }

    val seasonDetailsStateMap by viewModel.seasonDetails.collectAsStateWithLifecycle()
    val seasonDetailState = seasonDetailsStateMap["$seriesId-$selectedSeasonNumber"]

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .background(MaterialTheme.colorScheme.background)
    ) {
        PillHeader(
            title = seriesTitle,
            subtitle = totalSizeText,
            onBack = onBack,
            onPillClick = { onPillClick(seriesTitle, posterPath) },
            modifier = Modifier.alpha(dimAlpha)
        )

        // Active Tab bar seasons list with statistics: e.g. "الموسم 1 (1/7)"
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .alpha(dimAlpha)
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(seasons, key = { it.seasonNumber }) { s ->
                val isSelected = selectedSeasonNumber == s.seasonNumber
                val downloadedCount = downloadedEpisodes.count { it.season == s.seasonNumber }

                // Total count mapping
                var totalCountText = s.episodeCount?.toString() ?: "0"
                if (isSelected && seasonDetailState is RequestState.Success) {
                    totalCountText = (seasonDetailState.data.episodes?.size ?: s.episodeCount ?: 0).toString()
                }

                Box {
                    val haptics = rememberAriaHaptics()
                    AriaChip(
                        shape = RoundedCornerShape(20.dp),
                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        onClick = {
                            if (!isSelected) haptics(AriaHaptic.SeasonSwitch)
                            selectedSeasonNumber = s.seasonNumber
                            seasonPrefs.edit().putInt(PrefsKeys.season(seriesId), s.seasonNumber).apply()
                        },
                        onLongClick = { seasonMenuSeason = s.seasonNumber }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "الموسم ${s.seasonNumber}",
                                color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onBackground,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 12.sp
                            )
                            Text(
                                text = "($downloadedCount/$totalCountText)",
                                color = if (isSelected) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.8f) else MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 10.sp
                            )
                        }
                    }

                    AriaMenu(
                        expanded = seasonMenuSeason == s.seasonNumber,
                        onDismiss = { seasonMenuSeason = null }
                        ) {
                        AriaMenuRow(
                            label = "تحديد متعدد",
                            icon = Icons.Default.CheckCircle,
                            selected = true,
                            onClick = {
                                seasonMenuSeason = null
                                selectionMode = true
                                selectedIds = downloadedEpisodes.filter { it.season == s.seasonNumber }.map { it.id }.toSet()
                            }
                        )
                        AriaMenuRow(
                            label = "حذف جميع حلقات الموسم",
                            icon = Icons.Default.Delete,
                            destructive = true,
                            onClick = {
                                seasonMenuSeason = null
                                showSeasonDeleteConfirm = s.seasonNumber
                            }
                        )
                    }
                }
            }
        }

        // Listing current downloaded or downloading episodes in season — slide+fade between seasons
        val isRtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
        AnimatedContent(
            targetState = selectedSeasonNumber,
            modifier = Modifier
                .fillMaxSize(),
            transitionSpec = {
                val forward = targetState > initialState
                val enterOffset: (Int) -> Int = { full ->
                    if (forward) { if (isRtl) -full else full } else { if (isRtl) full else -full }
                }
                val exitOffset: (Int) -> Int = { full ->
                    if (forward) { if (isRtl) full else -full } else { if (isRtl) -full else full }
                }
                slideInHorizontally(animationSpec = tween(250), initialOffsetX = enterOffset) + fadeIn(animationSpec = tween(250)) togetherWith
                    slideOutHorizontally(animationSpec = tween(250), targetOffsetX = exitOffset) + fadeOut(animationSpec = tween(250))
            },
            label = "seasonList"
        ) { season ->
            val listForSeason = remember(downloadedEpisodes, season) {
                downloadedEpisodes
                    .filter { it.season == season }
                    .sortedBy { it.episode }
            }
            val settledEmpty = com.aria.stream.ui.components
                .rememberSettledEmpty(listForSeason.isEmpty())
            if (listForSeason.isEmpty() && settledEmpty) {
                Box(
                    modifier = Modifier
                        .fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(imageVector = Icons.Default.CloudQueue, contentDescription = null, tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f), modifier = Modifier.size(48.dp))
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(text = "لا توجد حلقات منزّلة في هذا الموسم حاليًا", color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f), fontSize = 13.sp)
                    }
                }
            } else {
                LazyColumn(
                    state = seasonListStates.getOrPut(season) { LazyListState() },
                    modifier = Modifier
                        .fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    if (!hasFetchedSubtitleOnce) {
                        item {
                            Text(
                                text = "اضغط مطوّلًا على الحلقة ثم اختر تنزيل الترجمة. تُنزَّل الترجمة تلقائيًا عند فتح الحلقة، لكن ذلك يتطلب اتصالًا بالإنترنت، لذا فإن تنزيل الترجمة مسبقًا أكثر ضمانًا.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                                modifier = Modifier.padding(bottom = 8.dp, start = 4.dp, end = 4.dp)
                            )
                        }
                    }
                    val episodesBeforeSeason = fillerEpisodesBefore(seasons, season)
                    itemsByKey(listForSeason, id = { it.id }) { rawItem ->
                        Box(
                            modifier = if (rawItem.id == lastWatchedEpisodeId) {
                                Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(
                                        MaterialTheme.colorScheme.primary.copy(
                                            alpha = resumeHighlight.value * 0.22f
                                        )
                                    )
                            } else {
                                Modifier
                            }
                        ) {
                        val tmdbStill = (seasonDetailState as? RequestState.Success)
                            ?.data?.episodes?.firstOrNull { it.episodeNumber == rawItem.episode }
                            ?.stillPath ?: ""
                        val item = rawItem.copy(
                            posterPath = rawItem.posterPath.ifBlank { posterPath },
                            stillPath = rawItem.stillPath.ifBlank { tmdbStill }
                        )
                        CompactEpisodeRow(
                            fillerKind = fillerByAbsolute[episodesBeforeSeason + item.episode],
                            isLastWatched = item.id == lastWatchedEpisodeId,
                            item = item,
                            viewModel = viewModel,
                            subtitleIndex = subtitleIndex,
                            onPlayClick = { path ->
                                if (path != null) {
                                    onNavigateToPlayer(item.id, item.title, path)
                                }
                            },
                            isSelected = item.id in selectedIds,
                            isSelectionMode = selectionMode,
                            dimAlpha = dimAlpha,
                            isContextMenuTarget = selectedForContextMenu == item.id,
                            menuOpen = selectedForContextMenu != null,
                            lastTargetId = lastContextMenuTarget,
                            onSubtitleFetched = { hasFetchedSubtitleOnce = true },
                            durationCache = durationCache,
                            sizeCache = sizeCache,
                            onLongClick = {
                                selectedForContextMenu = item.id
                                lastContextMenuTarget = item.id
                            },
                            onCheckedChange = { checked ->
                                selectedIds = if (checked) selectedIds + item.id else selectedIds - item.id
                            },
                            onDismissContextMenu = { selectedForContextMenu = null },
                            onEnterMultiSelect = {
                                selectedForContextMenu = null
                                selectionMode = true
                                selectedIds = setOf(item.id)
                            }
                        )
                        }
                    }
                }
            }
        }

            // Out of sight is exactly when it is useful: one tap moves the list
            // to the episode he stopped on, switching season first if needed.
            // It hides while that episode is on screen, and its arrow faces
            // the episode — up or down in this season, sideways (right for
            // an earlier season, left for a later one) in another.
            val lastWatched = downloadedEpisodes
                .firstOrNull { it.id == lastWatchedEpisodeId }
            if (lastWatched != null) {
                val placement = if (lastWatched.season != selectedSeasonNumber) {
                    resumePlacement(
                        resumeSeason = lastWatched.season,
                        selectedSeason = selectedSeasonNumber,
                        rowTop = null,
                        rowHeight = 0f,
                        viewportTop = 0f,
                        viewportBottom = 0f
                    )
                } else {
                    val info = seasonListStates[selectedSeasonNumber]?.layoutInfo
                    val seasonEpisodes = downloadedEpisodes
                        .filter { it.season == selectedSeasonNumber }
                        .sortedBy { it.episode }
                    // The subtitle hint, when shown, is one extra row on top.
                    val headerRows = if (!hasFetchedSubtitleOnce) 1 else 0
                    val targetIndex = seasonEpisodes
                        .indexOfFirst { it.id == lastWatched.id } + headerRows
                    val visibleRow = info?.visibleItemsInfo
                        ?.firstOrNull { it.key == lastWatched.id }
                    when {
                        info == null || info.visibleItemsInfo.isEmpty() -> null
                        visibleRow != null -> resumePlacement(
                            resumeSeason = lastWatched.season,
                            selectedSeason = selectedSeasonNumber,
                            rowTop = visibleRow.offset.toFloat(),
                            rowHeight = visibleRow.size.toFloat(),
                            viewportTop = info.viewportStartOffset.toFloat(),
                            viewportBottom = info.viewportEndOffset.toFloat(),
                            wasOnScreen = resumeWasOnScreen
                        )
                        else -> resumePlacement(
                            resumeSeason = lastWatched.season,
                            selectedSeason = selectedSeasonNumber,
                            rowTop = null,
                            rowHeight = 0f,
                            viewportTop = 0f,
                            viewportBottom = 0f,
                            beyondWindow = if (
                                targetIndex < info.visibleItemsInfo.first().index
                            ) {
                                ResumeDirection.Up
                            } else {
                                ResumeDirection.Down
                            }
                        )
                    }
                }
                SideEffect {
                    resumeWasOnScreen = placement?.rowOnScreen ?: false
                }
                ResumeEpisodeButton(
                    visible = placement?.rowOnScreen != true || resumeLoading,
                    direction = placement?.direction ?: ResumeDirection.Down,
                    loading = resumeLoading,
                    onClick = {
                        resumeLoading = true
                        resumeScope.launch {
                            try {
                                if (selectedSeasonNumber != lastWatched.season) {
                                    selectedSeasonNumber = lastWatched.season
                                    seasonPrefs.edit()
                                        .putInt(PrefsKeys.season(seriesId), lastWatched.season)
                                        .apply()
                                    kotlinx.coroutines.delay(360)
                                }
                                val seasonEpisodes = downloadedEpisodes
                                    .filter { it.season == lastWatched.season }
                                    .sortedBy { it.episode }
                                val headerRows = if (!hasFetchedSubtitleOnce) 1 else 0
                                val index = seasonEpisodes
                                    .indexOfFirst { it.id == lastWatched.id }
                                if (index >= 0) {
                                    seasonListStates
                                        .getOrPut(lastWatched.season) { LazyListState() }
                                        .animateScrollToItem(index + headerRows)
                                }
                            } finally {
                                resumeLoading = false
                            }
                            // Mark the row he landed on, then let it settle.
                            resumeHighlight.snapTo(1f)
                            resumeHighlight.animateTo(
                                0f,
                                animationSpec = tween(durationMillis = 1400)
                            )
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 18.dp)
                )
            }
        }

        // Batch action bar for multi-select mode
        AnimatedVisibility(
            visible = selectionMode,
            enter = fadeIn(animationSpec = tween(200)) + slideInVertically(initialOffsetY = { it / 2 }),
            exit = fadeOut(animationSpec = tween(200)) + slideOutVertically(targetOffsetY = { it / 2 })
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                tonalElevation = 2.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "${selectedIds.size} مختارة",
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        AriaTextButton(onClick = {
                            selectionMode = false
                            selectedIds = emptySet()
                        }) {
                            Text("إلغاء التحديد", fontSize = 12.sp)
                        }
                        AriaButton(
                            onClick = { showBatchDeleteConfirm = true },
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                            enabled = selectedIds.isNotEmpty(),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("حذف", fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        // Button to trigger download new episodes sheet at the bottom block
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .alpha(dimAlpha)
                .padding(20.dp)
        ) {
            AriaButton(
                onClick = { showDownloadNewSheet = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary
                )
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(imageVector = Icons.Default.Add, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary)
                    Text(
                        text = "تنزيل بقية حلقات المسلسل",
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = Color.White
                    )
                }
            }
        }

        // Secondary bottom sheet (70% Height)
        if (showDownloadNewSheet) {
            val appContext = context.applicationContext as android.app.Application
            val movieBoxViewModel: com.aria.stream.data.remote.moviebox.viewmodel.MovieBoxViewModel =
                androidx.lifecycle.viewmodel.compose.viewModel(factory = com.aria.stream.ui.viewmodel.ViewModelFactory(appContext))

            val episodeStillPaths = remember(downloads) {
                downloads.filter { !it.stillPath.isNullOrEmpty() }
                    .associate { (it.season to it.episode) to it.stillPath!! }
            }

            val movieBoxSubjectId = remember(downloadedEpisodes) {
                downloadedEpisodes.firstNotNullOfOrNull { dl ->
                    Regex("""/(?:dash|stream)/(\d+)""").find(dl.sourceUrl)?.groupValues?.get(1)
                        ?: if (dl.mediaId.length >= 10 && dl.mediaId.all { it.isDigit() }) dl.mediaId else null
                }
            }

            com.aria.stream.ui.components.moviebox.MovieBoxDownloadSheet(
                movieTitle = seriesTitle,
                movieYear = null,
                mediaType = "tv",
                viewModel = movieBoxViewModel,
                initialSubjectId = movieBoxSubjectId,
                onDismissRequest = { showDownloadNewSheet = false },
                onTryOtherMethod = { showDownloadNewSheet = false },
                episodeStillPaths = episodeStillPaths,
                alreadyDownloaded = { season, episode, quality ->
                    downloads.any {
                        it.mediaId == seriesId && it.mediaType == "tv" &&
                            it.season == season && it.episode == episode &&
                            it.quality == quality && it.status == "completed" &&
                            com.aria.stream.ui.viewmodel
                                .completedDownloadFileExists(it)
                    }
                },
                onDownloadClick = { url, quality, s, ep, still, headers, expectedSize ->
                    viewModel.requestDownload(
                        mediaId = seriesId,
                        title = seriesTitle,
                        posterPath = posterPath,
                        stillPath = still,
                        mediaType = "tv",
                        season = s,
                        episode = ep,
                        quality = quality,
                        customUrl = url,
                        customHeaders = headers,
                        expectedSizeBytes = expectedSize
                    )
                    showDownloadNewSheet = false
                }
            )
        }

        val deleteHaptics = rememberAriaHaptics()
        // Batch delete confirmation dialog
        if (showBatchDeleteConfirm) {
            AlertDialog(
                onDismissRequest = { showBatchDeleteConfirm = false },
                title = { Text("حذف ${selectedIds.size} عنصر؟") },
                text = { Text("سيتم حذف الحلقات المختارة بشكل دائم من التخزين.") },
                confirmButton = {
                    AriaTextButton(
                        onClick = {
                            deleteHaptics(AriaHaptic.Delete)
                            selectedIds.forEach { id -> viewModel.deleteDownload(id) }
                            showBatchDeleteConfirm = false
                            selectionMode = false
                            selectedIds = emptySet()
                        },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                    ) { Text("حذف الكل") }
                },
                dismissButton = {
                    AriaTextButton(onClick = { showBatchDeleteConfirm = false }) { Text("إلغاء") }
                }
            )
        }

        // Season delete confirmation dialog (long-press season pill → "حذف جميع حلقات الموسم")
        if (showSeasonDeleteConfirm != null) {
            val seasonNo = showSeasonDeleteConfirm!!
            val count = downloadedEpisodes.count { it.season == seasonNo }
            AlertDialog(
                onDismissRequest = { showSeasonDeleteConfirm = null },
                title = { Text("حذف جميع حلقات الموسم $seasonNo؟") },
                text = { Text("سيتم حذف ${com.aria.stream.utils.ArabicPlural.episodes(count)} بشكل دائم من التخزين.") },
                confirmButton = {
                    AriaTextButton(
                        onClick = {
                            deleteHaptics(AriaHaptic.Delete)
                            downloadedEpisodes.filter { it.season == seasonNo }.forEach { viewModel.deleteDownload(it.id) }
                            showSeasonDeleteConfirm = null
                        },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                    ) { Text("حذف الكل") }
                },
                dismissButton = {
                    AriaTextButton(onClick = { showSeasonDeleteConfirm = null }) { Text("إلغاء") }
                }
            )
        }
    }
}
