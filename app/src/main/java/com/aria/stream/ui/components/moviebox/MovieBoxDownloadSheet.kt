package com.aria.stream.ui.components.moviebox

import com.aria.stream.ui.components.AriaMenu
import com.aria.stream.ui.components.AriaMenuRow

import com.aria.stream.ui.components.rememberAriaHaptics

import com.aria.stream.ui.components.AriaHaptic

import com.aria.stream.ui.components.AriaSheet

import com.aria.stream.utils.PrefsKeys

import androidx.lifecycle.compose.collectAsStateWithLifecycle

import com.aria.stream.utils.formatBytes

import com.aria.stream.ui.components.AriaIcons
import com.aria.stream.data.remote.moviebox.crypto.MovieBoxSigner
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.height
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Error
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aria.stream.data.remote.moviebox.models.MovieBoxSeason
import com.aria.stream.data.remote.moviebox.models.VideoFile
import com.aria.stream.data.remote.moviebox.viewmodel.MovieBoxState
import com.aria.stream.data.remote.moviebox.viewmodel.MovieBoxViewModel
import com.aria.stream.ui.components.CircularSelectionIndicator
import com.aria.stream.ui.components.SkeletonItem
import com.aria.stream.ui.components.rememberDelayedSkeleton
import com.aria.stream.ui.theme.JetBrainsMonoFontFamily
import com.aria.stream.ui.theme.PaletteSuccess
import com.aria.stream.utils.itemsByKey
import com.aria.stream.ui.components.AriaButton
import com.aria.stream.ui.components.AriaCheckbox
import com.aria.stream.ui.components.AriaOutlinedButton
import com.aria.stream.ui.components.pressClickable

/**
 * One ticked episode. The season is part of the key because episode numbers
 * repeat in every season: a tick for episode 3 means nothing on its own.
 */
private data class EpisodeKey(val season: Int, val episode: Int)

/**
 * Which episodes "select all" may tick. A sheet opened from one episode's
 * download button shows that episode alone, so select-all must stay inside
 * what is shown: it used to tick the whole loaded chunk (ten episodes the
 * user never saw) and the batch button then downloaded all of them.
 * [qualityEligibleIds] are the episodes that have the chosen quality and are
 * not already downloaded; this only narrows them to the shown ones.
 */
internal fun downloadSheetEligibleIds(
    episodeIds: List<Int>,
    episodeInfo: Int?,
    qualityEligibleIds: List<Int>
): List<Int> {
    val shownIds = if (episodeInfo != null && episodeInfo > 0) {
        setOf(episodeInfo)
    } else {
        episodeIds.toSet()
    }
    return qualityEligibleIds.filter { it in shownIds }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MovieBoxDownloadSheet(
    movieTitle: String,
    movieYear: Int?,
    mediaType: String,
    seasonInfo: Int? = null,
    episodeInfo: Int? = null,
    viewModel: MovieBoxViewModel,
    onDismissRequest: () -> Unit,
    onTryOtherMethod: () -> Unit,
    onDownloadClick: (String, String, Int, Int, String, Map<String, String>?, Long) -> Unit,
    episodeStillPaths: Map<Pair<Int, Int>, String> = emptyMap(),
    alreadyDownloaded: (Int, Int, String) -> Boolean = { _, _, _ -> false },
    initialSubjectId: String? = null,
    initialLinks: List<VideoFile>? = null,
    overrideSubjectId: String? = null,
    onRequestOverride: () -> Unit = {}
) {
    val context = LocalContext.current
    val isTv = mediaType == "tv"
    val initialPage = if (isTv && episodeInfo != null && episodeInfo > 0) ((episodeInfo - 1) / 10) + 1 else 1

    var minLoadedPage by remember { mutableIntStateOf(initialPage) }
    var maxLoadedPage by remember { mutableIntStateOf(initialPage) }
    // Which subject/season/chunk the loader below has actually asked for.
    // The link state is shared, so until this is set any Success in it is a
    // leftover from an earlier sheet and must not be shown as this one's.
    var linksLoadKey by remember { mutableStateOf<String?>(null) }
    var hasMorePages by remember { mutableStateOf(true) }
    var isLoadingMore by remember { mutableStateOf(false) }
    var isLoadingPrevious by remember { mutableStateOf(false) }

    val canUseDirectLinks = !initialLinks.isNullOrEmpty() && (!isTv || episodeInfo == null || episodeInfo <= 10)
    val hasDirectLinks = canUseDirectLinks

    val searchState by viewModel.searchResults.collectAsStateWithLifecycle()
    val rawDownloadLinksState by viewModel.downloadLinks.collectAsStateWithLifecycle()
    val downloadLinksState = remember(hasDirectLinks, initialLinks, rawDownloadLinksState) {
        if (hasDirectLinks && rawDownloadLinksState !is MovieBoxState.Success) {
            MovieBoxState.Success(initialLinks!!)
        } else {
            rawDownloadLinksState
        }
    }

    LaunchedEffect(hasDirectLinks, initialLinks) {
        if (hasDirectLinks && initialLinks != null && rawDownloadLinksState !is MovieBoxState.Success) {
            viewModel.setDownloadLinks(initialLinks)
        }
    }

    val qualityPrefs = context.getSharedPreferences(PrefsKeys.FILE_QUALITY, Context.MODE_PRIVATE)

    // Quality + batch-selection state hoisted to the sheet level so the header quality
    // dropdown and the episodes list share it (and selection can be cleared on change).
    val standardQualities = listOf(1080, 720, 480, 360)
    // This title's own last quality wins; before it has one, the MovieBox
    // default quality from Settings (1.4.3) applies, and 1080p when the
    // user never chose one there either.
    val savedQuality = if (qualityPrefs.contains(PrefsKeys.quality(movieTitle))) {
        qualityPrefs.getInt(PrefsKeys.quality(movieTitle), 1080)
    } else {
        com.aria.stream.utils.PlaybackSettings.chosenQuality(context, "moviebox") ?: 1080
    }
    var selectedQuality by remember { mutableIntStateOf(if (savedQuality in standardQualities) savedQuality else 1080) }
    val haptics = rememberAriaHaptics()
    var qualityMenuExpanded by remember { mutableStateOf(false) }
    // A tick belongs to a season: episode numbers repeat in every season, so the
    // selection is stored as season/episode pairs. Saved as "season:episode"
    // strings, which the saved-state bundle can carry, and only ever read back
    // for the season it was made in.
    var selectedEpisodes by rememberSaveable(
        movieTitle, seasonInfo, episodeInfo,
        stateSaver = listSaver<Set<EpisodeKey>, String>(
            save = { keys -> keys.map { "${it.season}:${it.episode}" } },
            restore = { saved ->
                saved.mapNotNull { text ->
                    val parts = text.split(":")
                    val season = parts.getOrNull(0)?.toIntOrNull()
                    val episode = parts.getOrNull(1)?.toIntOrNull()
                    if (season != null && episode != null) EpisodeKey(season, episode) else null
                }.toSet()
            }
        )
    ) {
        mutableStateOf(
            if (episodeInfo != null && episodeInfo > 0 && seasonInfo != null && seasonInfo > 0) {
                setOf(EpisodeKey(seasonInfo, episodeInfo))
            } else {
                emptySet()
            }
        )
    }
    // True once he has ticked or cleared something: from then on the auto-select
    // below stops putting the opened episode back, because an empty selection is
    // then a choice, not an untouched sheet.
    var selectionTouched by rememberSaveable(movieTitle, seasonInfo, episodeInfo) { mutableStateOf(false) }

    fun selectedInSeason(season: Int): Set<Int> =
        selectedEpisodes.filter { it.season == season }.map { it.episode }.toSet()

    fun setSelectedInSeason(season: Int, episodes: Set<Int>) {
        selectedEpisodes = selectedEpisodes.filter { it.season != season }.toSet() +
            episodes.map { EpisodeKey(season, it) }
    }

    LaunchedEffect(selectedQuality) {
        qualityPrefs.edit().putInt(PrefsKeys.quality(movieTitle), selectedQuality).apply()
    }

    var subjectId by remember { mutableStateOf<String?>(initialSubjectId) }
    // Full season list for this title (item_details with include_seasons=true).
    var allSeasons by remember { mutableStateOf<List<MovieBoxSeason>>(emptyList()) }
    // Episodes per season, so coming back to a season is instant.
    val seasonLinkCache = remember { androidx.compose.runtime.mutableStateMapOf<Int, List<VideoFile>>() }
    // Season state lives outside the state-driven branches: a Loading state while a season
    // loads used to rebuild those branches and silently reset the choice back to season 1.
    var seasonNumbers by remember { mutableStateOf<List<Int>>(emptyList()) }
    // Saved too: the ticks belong to this season, so it has to come back with them.
    var selectedSeason by rememberSaveable(movieTitle, seasonInfo, episodeInfo) {
        mutableStateOf(seasonInfo?.takeIf { it > 0 } ?: 1)
    }
    // The ticks that count right now: the ones made in the season on screen.
    val selectedEpisodeIds: Set<Int> = selectedInSeason(selectedSeason)
    LaunchedEffect(allSeasons) {
        val fromApi = allSeasons.map { it.number }.sorted()
        if (fromApi.isNotEmpty()) seasonNumbers = fromApi
    }
    LaunchedEffect(seasonNumbers) {
        if (seasonNumbers.isNotEmpty() && selectedSeason !in seasonNumbers) {
            selectedSeason = seasonNumbers.first()
        }
    }
    // The one place that loads download links. It used to always load page 1
    // while the search/open effects loaded the requested episode's page, so
    // the two requests raced: an episode past 10 appeared for a moment, then
    // the page-1 response landed on top of it and the sheet said the episode
    // was not there until its chunk was loaded by hand. Now this effect loads
    // the requested episode's own chunk straight away, and nothing else loads.
    LaunchedEffect(selectedSeason, subjectId, initialSubjectId, overrideSubjectId) {
        val id = subjectId?.takeIf { it.isNotBlank() }
            ?: initialSubjectId?.takeIf { it.isNotBlank() }
            ?: overrideSubjectId?.takeIf { it.isNotBlank() }
            ?: return@LaunchedEffect
        val isTargetSeason = isTv && seasonInfo != null && seasonInfo > 0 && selectedSeason == seasonInfo
        val page = if (isTargetSeason) initialPage else 1
        linksLoadKey = "$id/$selectedSeason/$page"
        seasonLinkCache[selectedSeason]?.let { cached ->
            // A cached chunk that does not hold the requested episode is no
            // use here: fall through and load that episode's chunk instead.
            val holdsTarget = !isTargetSeason || episodeInfo == null || episodeInfo <= 0 ||
                cached.any { it.episode == episodeInfo }
            if (cached.isNotEmpty() && holdsTarget) {
                val cachedEpisodes = cached.map { it.episode }.filter { it > 0 }
                if (cachedEpisodes.isNotEmpty()) {
                    minLoadedPage = ((cachedEpisodes.minOrNull() ?: 1) - 1) / 10 + 1
                    maxLoadedPage = ((cachedEpisodes.maxOrNull() ?: 10) - 1) / 10 + 1
                }
                hasMorePages = true
                viewModel.setDownloadLinks(cached)
                return@LaunchedEffect
            }
        }
        minLoadedPage = page
        maxLoadedPage = page
        hasMorePages = true
        viewModel.getDownloadLinks(
            subjectId = id,
            season = if (isTv) selectedSeason else null,
            page = if (isTv) page else null,
            limit = if (isTv) 10 else null
        )
    }
    LaunchedEffect(subjectId, initialSubjectId, overrideSubjectId) {
        val id = subjectId?.takeIf { it.isNotBlank() }
            ?: initialSubjectId?.takeIf { it.isNotBlank() }
            ?: overrideSubjectId?.takeIf { it.isNotBlank() }
        if (id != null) {
            val loaded = viewModel.seasonsFor(id)
            if (loaded.isNotEmpty()) allSeasons = loaded
        }
    }
    var searchInitiated by remember { mutableStateOf(false) }

    // A manual MovieBox match skips the name search completely.
    val effectiveSubjectId = initialSubjectId?.takeIf { it.isNotBlank() }
        ?: overrideSubjectId?.takeIf { it.isNotBlank() }

    // The MovieBox state is shared, so the failure check only starts once this
    // sheet's own request has had time to replace whatever was there before.
    var failureArmed by remember { mutableStateOf(false) }

    LaunchedEffect(movieTitle, effectiveSubjectId, hasDirectLinks) {
        if (!hasDirectLinks && !searchInitiated) {
            searchInitiated = true
            // With a known subject the loader effect above fetches the links;
            // loading here as well is what raced it. Only search when needed.
            if (effectiveSubjectId.isNullOrEmpty()) {
                viewModel.search(movieTitle)
            }
            delay(1200)
            failureArmed = true
        }
    }

    // Dead end (no match or no links): let the user pick the right MovieBox title.
    val overrideFailure = failureArmed && remember(searchState, downloadLinksState, hasDirectLinks, effectiveSubjectId) {
        val links = downloadLinksState
        (!hasDirectLinks && effectiveSubjectId.isNullOrEmpty() && searchState is MovieBoxState.Error) ||
            links is MovieBoxState.Error ||
            (links is MovieBoxState.Success && links.data.isEmpty())
    }
    LaunchedEffect(overrideFailure) {
        if (overrideFailure) onRequestOverride()
    }

    LaunchedEffect(searchState) {
        if (!hasDirectLinks && effectiveSubjectId.isNullOrEmpty() && searchState is MovieBoxState.Success) {
            val results = (searchState as MovieBoxState.Success).data
            // Never fall back to the first hit: a remake or sequel with a
            // similar name would download the wrong work silently. An
            // exact title (year-checked when known) downloads; anything
            // else goes to the manual pick.
            val exactTitle = results.filter {
                it.title.equals(movieTitle, ignoreCase = true)
            }
            val matchedResult = exactTitle.firstOrNull {
                movieYear == null || it.year == movieYear.toString()
            } ?: exactTitle.singleOrNull()

            if (matchedResult != null) {
                // Setting the subject is enough: the loader effect fetches the
                // requested episode's chunk for it.
                subjectId = matchedResult.subjectId
            } else if (results.isNotEmpty()) {
                onRequestOverride()
            } else {
                Toast.makeText(context, "لم يتم العثور على نتائج في MovieBox", Toast.LENGTH_SHORT).show()
                onTryOtherMethod()
            }
        }
    }

    // Sizes come from the links MovieBox already returned, so showing them costs
    // no extra request. A quality without a size simply shows nothing.
    val allLinksForSizes: List<VideoFile> = (downloadLinksState as? MovieBoxState.Success)?.data.orEmpty()
    val seasonLinksForSizes = remember(allLinksForSizes, selectedSeason, isTv) {
        if (isTv && selectedSeason > 0) allLinksForSizes.filter { it.season == selectedSeason } else allLinksForSizes
    }
    val qualitySizes: Map<Int, Long> = remember(seasonLinksForSizes) {
        val perQuality = mutableMapOf<Int, Long>()
        for (quality in listOf(1080, 720, 480, 360)) {
            val files = seasonLinksForSizes.filter { it.resolution == quality }
            if (files.isEmpty()) continue
            val sizes = files.map { getDisplaySize(it, seasonLinksForSizes) }.filter { it > 0L }
            if (sizes.isEmpty()) continue
            // The dropdown chooses the quality of one episode, so this is one
            // episode's size, not the whole season.
            perQuality[quality] = sizes.average().toLong()
        }
        perQuality
    }


    AriaSheet(
        modifier = Modifier,
        onDismissRequest = onDismissRequest,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.75f)
                .navigationBarsPadding()
                .padding(bottom = 16.dp, start = 16.dp, end = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Header: title (right) + quality dropdown (left, TV only)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = if (mediaType == "tv") "تنزيل الحلقات" else "تنزيل الفيلم",
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.End
                )
                if (mediaType == "tv") {
                    Box {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .pressClickable { qualityMenuExpanded = true }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "${selectedQuality}p",
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.primary,
                                fontFamily = JetBrainsMonoFontFamily
                            )
                            Icon(
                                imageVector = Icons.Default.ArrowDropDown,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        AriaMenu(
                            expanded = qualityMenuExpanded,
                            onDismiss = { qualityMenuExpanded = false }
                            ) {
                            standardQualities.forEach { q ->
                                val qualitySize = qualitySizes[q] ?: 0L
                                AriaMenuRow(
                                    label = if (qualitySize > 0L) "${q}p  ·  ${formatBytes(qualitySize)}" else "${q}p",
                                    labelFontFamily = JetBrainsMonoFontFamily,
                                    selected = q == selectedQuality,
                                    onClick = {
                                        haptics(AriaHaptic.QualitySelect)
                                        selectedQuality = q
                                        qualityMenuExpanded = false
                                        selectedEpisodes = emptySet()
                                        selectionTouched = true
                                    }
                                )
                            }
                        }
                    }
                }
            }

            when {
                !hasDirectLinks && (searchState is MovieBoxState.Loading || (searchState is MovieBoxState.Success && (downloadLinksState is MovieBoxState.Loading || downloadLinksState is MovieBoxState.Idle))) -> {
                    DownloadLinksSkeleton(message = "جارٍ البحث عن الروابط...")
                }
                !hasDirectLinks && effectiveSubjectId.isNullOrEmpty() && searchState is MovieBoxState.Idle -> {
                    DownloadLinksSkeleton(message = "جارٍ البحث...")
                }
                !hasDirectLinks && !effectiveSubjectId.isNullOrEmpty() && (downloadLinksState is MovieBoxState.Loading || downloadLinksState is MovieBoxState.Idle) -> {
                    DownloadLinksSkeleton(message = "جارٍ جلب روابط التنزيل...")
                }
                !hasDirectLinks && linksLoadKey == null && searchState !is MovieBoxState.Error -> {
                    // Nothing asked for yet in this sheet: whatever links are
                    // in the shared state belong to an earlier one.
                    DownloadLinksSkeleton(message = "جارٍ جلب روابط التنزيل...")
                }
                !hasDirectLinks && effectiveSubjectId.isNullOrEmpty() && searchState is MovieBoxState.Error -> {
                    ErrorState(
                        message = (searchState as MovieBoxState.Error).message,
                        onTryOtherMethod = onTryOtherMethod
                    )
                }
                downloadLinksState is MovieBoxState.Error -> {
                    ErrorState(
                        message = (downloadLinksState as MovieBoxState.Error).message,
                        onTryOtherMethod = onTryOtherMethod
                    )
                }
                downloadLinksState is MovieBoxState.Success -> {
                    val links = (downloadLinksState as MovieBoxState.Success).data
                    
                    if (links.isEmpty()) {
                        ErrorState(
                            message = "لا توجد روابط تنزيل متاحة.",
                            onTryOtherMethod = onTryOtherMethod
                        )
                    } else {
                        if (mediaType == "tv") {
                            // Remember what arrived for the season on screen.
                            LaunchedEffect(links, selectedSeason) {
                                val forSeason = links.filter { it.season == selectedSeason }
                                if (forSeason.isNotEmpty()) seasonLinkCache[selectedSeason] = forSeason
                            }
                            val availableSeasons = seasonNumbers
                            val seasonLinks = links.filter { it.season == selectedSeason }

                            Column(modifier = Modifier.fillMaxWidth()) {
                                // Season selector
                                if (availableSeasons.size > 1) {
                                    LazyRow(
                                        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        contentPadding = PaddingValues(horizontal = 4.dp)
                                    ) {
                                        itemsByKey(availableSeasons, id = { it }) { s ->
                                            val isSelected = s == selectedSeason
                                            Box(
                                                modifier = Modifier
                                                    .height(38.dp)
                                                    .clip(RoundedCornerShape(19.dp))
                                                    .background(if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                                                    .border(
                                                        width = if (isSelected) 0.dp else 1.dp,
                                                        color = MaterialTheme.colorScheme.surfaceVariant,
                                                        shape = RoundedCornerShape(19.dp)
                                                    )
                                                    .pressClickable {
                                                        if (selectedSeason != s) {
                                                            // The loader effect fetches this
                                                            // season (the requested episode's
                                                            // chunk when coming back to it).
                                                            selectedSeason = s
                                                            setSelectedInSeason(s, emptySet())
                                                        }
                                                    }
                                                    .padding(horizontal = 16.dp, vertical = 9.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = "الموسم $s",
                                                    color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                    fontSize = 13.sp
                                                )
                                            }
                                        }
                                    }
                                }

                                // Episodes list with batch selection
                                val episodesMap = seasonLinks.groupBy { it.episode }.toSortedMap(compareBy { it })
                                val episodeIds = episodesMap.keys.toList()
                                val qualityEligibleIds = episodeIds.filter { epId ->
                                    val files = episodesMap[epId] ?: return@filter false
                                    val exact = files.any { it.resolution == selectedQuality }
                                    val downloaded = alreadyDownloaded(selectedSeason, epId, "${selectedQuality}p")
                                    exact && !downloaded
                                }
                                // Single-episode mode shows one episode; select-all
                                // and auto-select stay inside it (see
                                // downloadSheetEligibleIds).
                                val eligibleIds = downloadSheetEligibleIds(
                                    episodeIds, episodeInfo, qualityEligibleIds
                                )

                                // Toggle helpers reuse the hoisted selection set
                                fun toggleEpisode(id: Int) {
                                    selectionTouched = true
                                    setSelectedInSeason(
                                        selectedSeason,
                                        if (id in selectedEpisodeIds) selectedEpisodeIds - id
                                        else selectedEpisodeIds + id
                                    )
                                }

                                // Select All / Deselect All — only eligible (not already downloaded, exact quality)
                                val allSelected = eligibleIds.isNotEmpty() && selectedEpisodeIds.size == eligibleIds.size
                                fun toggleSelectAll() {
                                    selectionTouched = true
                                    setSelectedInSeason(
                                        selectedSeason,
                                        if (allSelected) emptySet() else eligibleIds.toSet()
                                    )
                                }
                                
                                // Auto-select requested episode if present in eligibleIds
                                LaunchedEffect(eligibleIds, episodeInfo, selectionTouched) {
                                    if (!selectionTouched && episodeInfo != null && episodeInfo > 0 &&
                                        episodeInfo in eligibleIds && selectedEpisodeIds.isEmpty()
                                    ) {
                                        setSelectedInSeason(selectedSeason, setOf(episodeInfo))
                                    }
                                }

                                // Warning banner if requested episode is not available in loaded episodes
                                if (episodeInfo != null && episodeInfo > 0 && episodeInfo !in episodeIds) {
                                    Card(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(bottom = 8.dp),
                                        shape = RoundedCornerShape(12.dp),
                                        colors = CardDefaults.cardColors(
                                            containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.5f)
                                        )
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Error,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.error,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Text(
                                                text = "الحلقة $episodeInfo غير متوفرة حاليًا في هذا الموسم على الخادم",
                                                color = MaterialTheme.colorScheme.onErrorContainer,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Medium
                                            )
                                        }
                                    }
                                }

                                // The batch button counts and downloads only what
                                // the sheet shows, never a hidden chunk.
                                val shownEpisodeIds = if (episodeInfo != null && episodeInfo > 0) {
                                    listOf(episodeInfo)
                                } else {
                                    episodeIds
                                }
                                val validSelectedIds = selectedEpisodeIds
                                    .filter { it in shownEpisodeIds }.toSet()

                                // Batch download button (shown when items selected) — animated
                                AnimatedVisibility(
                                    visible = validSelectedIds.isNotEmpty(),
                                    enter = fadeIn(tween(200)) + expandVertically(expandFrom = Alignment.Top, animationSpec = tween(200)),
                                    exit = fadeOut(tween(150)) + shrinkVertically(shrinkTowards = Alignment.Top, animationSpec = tween(150))
                                ) {
                                    val selectedTotalBytes = validSelectedIds.sumOf { epId ->
                                        val file = seasonLinks.find { it.episode == epId && it.resolution == selectedQuality }
                                            ?: seasonLinks.filter { it.episode == epId }.minByOrNull { Math.abs(it.resolution - selectedQuality) }
                                        file?.let { getDisplaySize(it, seasonLinks) } ?: 0L
                                    }
                                    Column(modifier = Modifier.fillMaxWidth()) {
                                        AriaButton(
                                            onClick = {
                                                validSelectedIds.forEach { epId ->
                                                    val file = seasonLinks.find { it.episode == epId && it.resolution == selectedQuality }
                                                        ?: seasonLinks.filter { it.episode == epId }.minByOrNull { Math.abs(it.resolution - selectedQuality) }
                                                    if (file != null) {
                                                        val still = episodeStillPaths[selectedSeason to epId] ?: ""
                                                        onDownloadClick(file.url, "${file.resolution}p", selectedSeason, epId, still, file.headers, file.size)
                                                    }
                                                }
                                            },
                                            modifier = Modifier.fillMaxWidth(),
                                            shape = RoundedCornerShape(12.dp),
                                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary)
                                        ) {
                                            Icon(AriaIcons.Download, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                                            Text("تنزيل المحدد (${validSelectedIds.size} / ${shownEpisodeIds.size})")
                                        }
                                        if (selectedTotalBytes > 0L) {
                                            Text(
                                                text = "الحجم الكلي: ${formatBytes(selectedTotalBytes)}",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                                                textAlign = TextAlign.Center,
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(top = 6.dp, bottom = 12.dp)
                                            )
                                        } else {
                                            Spacer(modifier = Modifier.height(12.dp))
                                        }
                                    }
                                }
                                
                                // Select / Deselect All row
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    AriaCheckbox(checked = allSelected, onCheckedChange = { toggleSelectAll() })
                                    Text(
                                        text = if (allSelected) "إلغاء تحديد الكل" else "تحديد الكل",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }

                                LazyColumn(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    // Load Previous Episodes Button (when started from page > 1)
                                    if (minLoadedPage > 1) {
                                        item(key = "load_prev_button") {
                                            AriaOutlinedButton(
                                                onClick = {
                                                    val currentSubId = subjectId ?: initialSubjectId ?: overrideSubjectId ?: return@AriaOutlinedButton
                                                    if (!isLoadingPrevious) {
                                                        isLoadingPrevious = true
                                                        val prevPage = minLoadedPage - 1
                                                        viewModel.prependDownloadLinks(
                                                            subjectId = currentSubId,
                                                            season = selectedSeason,
                                                            page = prevPage,
                                                            limit = 10
                                                        ) { success ->
                                                            isLoadingPrevious = false
                                                            if (success) {
                                                                minLoadedPage = prevPage
                                                            }
                                                        }
                                                    }
                                                },
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(vertical = 4.dp),
                                                shape = RoundedCornerShape(12.dp),
                                                enabled = !isLoadingPrevious,
                                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
                                            ) {
                                                if (isLoadingPrevious) {
                                                    CircularProgressIndicator(
                                                        modifier = Modifier.size(16.dp),
                                                        strokeWidth = 2.dp,
                                                        color = MaterialTheme.colorScheme.primary
                                                    )
                                                    Spacer(modifier = Modifier.width(8.dp))
                                                    Text("جارٍ تنزيل الحلقات السابقة...", fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)
                                                } else {
                                                    val startEp = (minLoadedPage - 2) * 10 + 1
                                                    val endEp = (minLoadedPage - 1) * 10
                                                    Text("تنزيل الحلقات السابقة ($startEp - $endEp)", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                                                }
                                            }
                                        }
                                    }

                                    // A download started from one episode's button shows
                                    // that episode alone; the rest of the chunk is noise.
                                    val shownEpisodes = if (episodeInfo != null && episodeInfo > 0) {
                                        episodesMap.filterKeys { it == episodeInfo }
                                    } else {
                                        episodesMap
                                    }
                                    shownEpisodes.forEach { (episodeId, files) ->
                                        item(key = "ep_$episodeId") {
                                            val exactFile = files.find { it.resolution == selectedQuality }
                                            val nearestFile = files.minByOrNull { Math.abs(it.resolution - selectedQuality) }
                                            val isExact = exactFile != null
                                            val isSelected = episodeId in selectedEpisodeIds
                                            val alpha = if (isExact) 1f else 0.5f
                                            
                                            Column(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(
                                                        if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.3f)
                                                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f * alpha)
                                                    )
                                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                                                    .graphicsLayer(alpha = alpha)
                                            ) {
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    val isDownloadedHere = alreadyDownloaded(selectedSeason, episodeId, "${selectedQuality}p")
                                                    // Number badge on the right (start side).
                                                    Box(
                                                        modifier = Modifier
                                                            .size(32.dp)
                                                            .clip(RoundedCornerShape(10.dp))
                                                            .background(MaterialTheme.colorScheme.surface),
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        Text(
                                                            text = "$episodeId",
                                                            fontWeight = FontWeight.Bold,
                                                            fontSize = 13.sp,
                                                            color = MaterialTheme.colorScheme.primary,
                                                            fontFamily = JetBrainsMonoFontFamily
                                                        )
                                                    }
                                                    Spacer(modifier = Modifier.width(10.dp))
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(
                                                            text = "الحلقة $episodeId",
                                                            fontWeight = FontWeight.Bold,
                                                            color = MaterialTheme.colorScheme.onSurface,
                                                            fontSize = 14.sp,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                        val displaySize = if (isExact) getDisplaySize(exactFile, files) else 0L
                                                        Text(
                                                            text = if (isExact && displaySize > 0L) {
                                                                "${formatBytes(displaySize)} · ${exactFile.resolution}p"
                                                            } else if (isExact) {
                                                                "${exactFile.resolution}p"
                                                            } else {
                                                                "غير متوفر بـ ${selectedQuality}p"
                                                            },
                                                            fontSize = 11.sp,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                                        )
                                                    }
                                                    // Fixed-width status slot: the row never resizes when the state changes.
                                                    Box(
                                                        modifier = Modifier.width(56.dp),
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        if (isDownloadedHere) {
                                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                                Icon(
                                                                    AriaIcons.CheckmarkCircle,
                                                                    "تم التنزيل",
                                                                    tint = PaletteSuccess,
                                                                    modifier = Modifier.size(18.dp)
                                                                )
                                                            }
                                                        } else if (isExact) {
                                                            Box(
                                                                modifier = Modifier
                                                                    .size(36.dp)
                                                                    .clip(RoundedCornerShape(10.dp))
                                                                    .background(MaterialTheme.colorScheme.primary)
                                                                    .pressClickable {
                                                                        val still = episodeStillPaths[selectedSeason to episodeId] ?: ""
                                                                        onDownloadClick(exactFile.url, "${exactFile.resolution}p", selectedSeason, episodeId, still, exactFile.headers, exactFile.size)
                                                                    },
                                                                contentAlignment = Alignment.Center
                                                            ) {
                                                                Icon(
                                                                    AriaIcons.Download,
                                                                    "تنزيل",
                                                                    tint = MaterialTheme.colorScheme.onPrimary,
                                                                    modifier = Modifier.size(18.dp)
                                                                )
                                                            }
                                                        } else {
                                                            Text(
                                                                text = "—",
                                                                fontSize = 13.sp,
                                                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                                                            )
                                                        }
                                                    }
                                                    if (isExact && !isDownloadedHere) {
                                                        CircularSelectionIndicator(
                                                            isSelected = isSelected,
                                                            onClick = { toggleEpisode(episodeId) },
                                                            modifier = Modifier.padding(start = 6.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    // Load More Episodes Button
                                    // Honest range: use the real episode count for this season
                                    // when the API told us, otherwise fall back to the pages loaded.
                                    val seasonTotalEps = allSeasons.firstOrNull { it.number == selectedSeason }?.episodeCount ?: 0
                                    val distinctEpsInMaxPage = episodeIds.count { it in (maxLoadedPage - 1) * 10 + 1 .. maxLoadedPage * 10 }
                                    // Keyed to the highest chunk loaded, not how many
                                    // episodes are loaded: opening on episode 25
                                    // loads chunk 3 alone, so "more" is 31+, and
                                    // there is none once chunk 3 is the last chunk.
                                    val canHaveMore = episodeIds.isNotEmpty() && if (seasonTotalEps > 0) {
                                        maxLoadedPage * 10 < seasonTotalEps
                                    } else {
                                        hasMorePages && (distinctEpsInMaxPage >= 10)
                                    }
                                    val loadMoreStart = maxLoadedPage * 10 + 1
                                    val loadMoreEnd = if (seasonTotalEps > 0) {
                                        minOf(loadMoreStart + 9, seasonTotalEps)
                                    } else {
                                        loadMoreStart + 9
                                    }
                                    if (canHaveMore) {
                                        item(key = "load_more_button") {
                                            AriaButton(
                                                onClick = {
                                                    val currentSubId = subjectId ?: initialSubjectId ?: overrideSubjectId ?: return@AriaButton
                                                    if (!isLoadingMore) {
                                                        isLoadingMore = true
                                                        val nextPage = maxLoadedPage + 1
                                                        viewModel.appendDownloadLinks(
                                                            subjectId = currentSubId,
                                                            season = selectedSeason,
                                                            page = nextPage,
                                                            limit = 10
                                                        ) { success ->
                                                            isLoadingMore = false
                                                            val allCurrentLinks = (viewModel.downloadLinks.value as? MovieBoxState.Success)?.data ?: emptyList()
                                                            val loadedSeasonEps = allCurrentLinks.filter { it.season == selectedSeason }.map { it.episode }.distinct()
                                                            val newlyLoadedInPage = loadedSeasonEps.filter { it in (nextPage - 1) * 10 + 1 .. nextPage * 10 }
                                                            if (success && newlyLoadedInPage.isNotEmpty()) {
                                                                maxLoadedPage = nextPage
                                                                if (newlyLoadedInPage.size < 10) {
                                                                    hasMorePages = false
                                                                }
                                                            } else {
                                                                hasMorePages = false
                                                            }
                                                        }
                                                    }
                                                },
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(vertical = 6.dp),
                                                shape = RoundedCornerShape(14.dp),
                                                enabled = !isLoadingMore,
                                                colors = ButtonDefaults.buttonColors(
                                                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                                    contentColor = MaterialTheme.colorScheme.primary
                                                )
                                            ) {
                                                if (isLoadingMore) {
                                                    CircularProgressIndicator(
                                                        modifier = Modifier.size(16.dp),
                                                        strokeWidth = 2.dp,
                                                        color = MaterialTheme.colorScheme.primary
                                                    )
                                                    Spacer(modifier = Modifier.width(8.dp))
                                                    Text("جارٍ تحميل المزيد...", fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)
                                                } else {
                                                    Text("عرض المزيد من الحلقات (من $loadMoreStart إلى $loadMoreEnd)", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        } else {
                            // Movie: Show qualities
                            val availableQualities = links.distinctBy { it.resolution }.sortedByDescending { it.resolution }
                            
                            LazyColumn(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                items(availableQualities) { videoFile ->
                                    QualityItem(
                                        videoFile = videoFile,
                                        allFiles = availableQualities,
                                        onClick = {
                                            onDownloadClick(videoFile.url, "${videoFile.resolution}p", 0, 0, "", videoFile.headers, videoFile.size)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(32.dp))
        }
    }
}

@Composable
private fun ErrorState(message: String, onTryOtherMethod: () -> Unit) {
    val context = LocalContext.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(
            imageVector = Icons.Default.Error,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(48.dp)
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = message,
            color = MaterialTheme.colorScheme.error,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(16.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            AriaButton(onClick = onTryOtherMethod) {
                Text("إغلاق")
            }
            AriaButton(
                onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    val clip = android.content.ClipData.newPlainText("Error message", message)
                    clipboard.setPrimaryClip(clip)
                    Toast.makeText(context, "تم نسخ الخطأ", Toast.LENGTH_SHORT).show()
                },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary)
            ) {
                Text("نسخ الخطأ")
            }
        }
    }
}

@Composable
private fun QualityItem(
    videoFile: VideoFile,
    allFiles: List<VideoFile> = emptyList(),
    onClick: () -> Unit
) {
    val resolutionName = when (videoFile.resolution) {
        1080 -> "FHD (دقة فائقة الوضوح)"
        720 -> "HD (دقة عالية الوضوح)"
        480 -> "SD (دقة قياسية توفيرية)"
        360 -> "Low (توفير أقصى)"
        else -> "${videoFile.resolution}p"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            .padding(16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "تنزيل بدقة ${videoFile.resolution}p",
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                color = MaterialTheme.colorScheme.onSurface
            )
            val displaySize = getDisplaySize(videoFile, allFiles)
            if (displaySize > 0L) Text(
                text = formatBytes(displaySize),
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontFamily = JetBrainsMonoFontFamily
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        AriaButton(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(8.dp)
        ) {
            Icon(AriaIcons.Download, contentDescription = "تنزيل", modifier = Modifier.padding(end = 8.dp))
            Text("تنزيل الفيلم")
        }
    }
}

/**
 * The size to show, or 0 for "unknown" (callers hide it). When the API
 * repeats one size for every quality that size cannot be trusted for
 * any of them, so nothing is shown instead of invented percentages.
 */
private fun getDisplaySize(file: VideoFile, allFiles: List<VideoFile>): Long {
    if (file.size <= 0L) return 0L
    val distinctSizes = allFiles.map { it.size }.filter { it > 0L }.distinct()
    if (distinctSizes.size == 1 &&
        allFiles.map { it.resolution }.distinct().size > 1
    ) {
        return 0L
    }
    return file.size
}




@Composable
private fun QualityBadge(resolution: Int, isAvailable: Boolean, onClick: () -> Unit) {
    val resName = when (resolution) {
        1080 -> "FHD"
        720 -> "HD"
        480 -> "SD"
        else -> "${resolution}p"
    }
    
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(
                if (isAvailable) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.1f)
            )
            .pressClickable(enabled = isAvailable, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
             Text(
                text = resName,
                color = if (isAvailable) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f),
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp
             )
             if (!isAvailable) {
                 Text("غير متوفرة", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f))
             }
        }
    }
}

/**
 * Episode-shaped placeholders while the links load, so the sheet keeps its
 * height from the first frame instead of jumping when the rows arrive.
 */
@Composable
private fun DownloadLinksSkeleton(message: String) {
    val showShimmer = rememberDelayedSkeleton(true)
    Column(modifier = Modifier.fillMaxWidth()) {
        repeat(5) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .height(42.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SkeletonItem(
                    width = 32.dp,
                    height = 32.dp,
                    cornerRadius = 10.dp,
                    showShimmer = showShimmer
                )
                Spacer(modifier = Modifier.width(10.dp))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    SkeletonItem(
                        width = 96.dp,
                        height = 12.dp,
                        cornerRadius = 6.dp,
                        showShimmer = showShimmer
                    )
                    SkeletonItem(
                        width = 132.dp,
                        height = 9.dp,
                        cornerRadius = 5.dp,
                        showShimmer = showShimmer
                    )
                }
                SkeletonItem(
                    width = 36.dp,
                    height = 36.dp,
                    cornerRadius = 10.dp,
                    showShimmer = showShimmer
                )
            }
        }
        Text(
            text = message,
            modifier = Modifier.padding(top = 8.dp, start = 4.dp),
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
