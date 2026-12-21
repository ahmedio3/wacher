package com.aria.stream.ui.components.moviebox

import com.aria.stream.ui.components.IosIcons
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

/**
 * One ticked episode. The season is part of the key because episode numbers
 * repeat in every season: a tick for episode 3 means nothing on its own.
 */
private data class EpisodeKey(val season: Int, val episode: Int)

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
    onDownloadClick: (String, String, Int, Int, String, Map<String, String>?) -> Unit,
    episodeStillPaths: Map<Pair<Int, Int>, String> = emptyMap(),
    alreadyDownloaded: (Int, Int, String) -> Boolean = { _, _, _ -> false },
    initialSubjectId: String? = null,
    initialLinks: List<VideoFile>? = null,
    overrideSubjectId: String? = null,
    onRequestOverride: () -> Unit = {},
    // For the automatic fallback when MovieBox gives no links: the TMDB
    // id when the caller has one, and whether this is anime when known.
    tmdbId: Int? = null,
    isAnime: Boolean? = null
) {
    val context = LocalContext.current
    val isTv = mediaType == "tv"
    val initialPage = if (isTv && episodeInfo != null && episodeInfo > 0) ((episodeInfo - 1) / 10) + 1 else 1

    var minLoadedPage by remember { mutableIntStateOf(initialPage) }
    var maxLoadedPage by remember { mutableIntStateOf(initialPage) }
    var hasMorePages by remember { mutableStateOf(true) }
    var isLoadingMore by remember { mutableStateOf(false) }
    var isLoadingPrevious by remember { mutableStateOf(false) }

    val canUseDirectLinks = !initialLinks.isNullOrEmpty() && (!isTv || episodeInfo == null || episodeInfo <= 10)
    val hasDirectLinks = canUseDirectLinks

    val searchState by viewModel.searchResults.collectAsState()
    val rawDownloadLinksState by viewModel.downloadLinks.collectAsState()
    // Links from an alternative source after MovieBox failed, with the
    // season they belong to so a season change does not show stale rows.
    var fallbackLinks by remember { mutableStateOf<List<VideoFile>>(emptyList()) }
    var fallbackSeason by remember { mutableIntStateOf(0) }
    var fallbackOrigin by remember { mutableStateOf("") }
    var fallbackLoading by remember { mutableStateOf(false) }
    var fallbackDoneKey by remember { mutableStateOf<String?>(null) }
    var fallbackNote by remember { mutableStateOf<String?>(null) }
    val downloadLinksState = remember(
        hasDirectLinks, initialLinks, rawDownloadLinksState,
        fallbackLinks, fallbackSeason
    ) {
        if (fallbackLinks.isNotEmpty()) {
            MovieBoxState.Success(fallbackLinks)
        } else if (hasDirectLinks && rawDownloadLinksState !is MovieBoxState.Success) {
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

    val qualityPrefs = context.getSharedPreferences("quality_prefs", Context.MODE_PRIVATE)

    // Quality + batch-selection state hoisted to the sheet level so the header quality
    // dropdown and the episodes list share it (and selection can be cleared on change).
    val standardQualities = listOf(1080, 720, 480, 360)
    val savedQuality = qualityPrefs.getInt("q_${movieTitle.replace(" ", "_")}", 1080)
    var selectedQuality by remember { mutableIntStateOf(if (savedQuality in standardQualities) savedQuality else 1080) }
    var qualityMenuExpanded by remember { mutableStateOf(false) }
    // A tick belongs to a season: episode numbers repeat in every season, so the
    // selection is stored as season/episode pairs. Saved as "season:episode"
    // strings, which the saved-state bundle can carry, and only ever read back
    // for the season it was made in.
    var selectedEpisodes by rememberSaveable(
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
    var selectionTouched by rememberSaveable { mutableStateOf(false) }

    fun selectedInSeason(season: Int): Set<Int> =
        selectedEpisodes.filter { it.season == season }.map { it.episode }.toSet()

    fun setSelectedInSeason(season: Int, episodes: Set<Int>) {
        selectedEpisodes = selectedEpisodes.filter { it.season != season }.toSet() +
            episodes.map { EpisodeKey(season, it) }
    }

    LaunchedEffect(selectedQuality) {
        qualityPrefs.edit().putInt("q_${movieTitle.replace(" ", "_")}", selectedQuality).apply()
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
    var selectedSeason by rememberSaveable {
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
    LaunchedEffect(selectedSeason, subjectId, initialSubjectId) {
        val id = subjectId?.takeIf { it.isNotBlank() }
            ?: initialSubjectId?.takeIf { it.isNotBlank() }
            ?: return@LaunchedEffect
        seasonLinkCache[selectedSeason]?.let { cached ->
            viewModel.setDownloadLinks(cached)
            return@LaunchedEffect
        }
        minLoadedPage = 1
        maxLoadedPage = 1
        hasMorePages = true
        viewModel.getDownloadLinks(
            subjectId = id,
            season = selectedSeason,
            page = 1,
            limit = 10
        )
    }
    LaunchedEffect(subjectId, initialSubjectId) {
        val id = subjectId?.takeIf { it.isNotBlank() } ?: initialSubjectId?.takeIf { it.isNotBlank() }
        if (id != null) {
            val loaded = viewModel.seasonsFor(id)
            if (loaded.isNotEmpty()) allSeasons = loaded
        }
    }
    var searchInitiated by remember { mutableStateOf(false) }

    // A manual MovieBox match skips the name search completely.
    val effectiveSubjectId = initialSubjectId?.takeIf { it.isNotBlank() }
        ?: overrideSubjectId?.takeIf { it.isNotBlank() }

    val targetSeason = if (seasonInfo != null && seasonInfo > 0) seasonInfo else null
    val targetPage = if (isTv) initialPage else null
    val targetLimit = if (isTv) 10 else null

    // The MovieBox state is shared, so the failure check only starts once this
    // sheet's own request has had time to replace whatever was there before.
    var failureArmed by remember { mutableStateOf(false) }

    LaunchedEffect(movieTitle, effectiveSubjectId, hasDirectLinks) {
        if (!hasDirectLinks && !searchInitiated) {
            searchInitiated = true
            if (!effectiveSubjectId.isNullOrEmpty()) {
                viewModel.getDownloadLinks(
                    subjectId = effectiveSubjectId,
                    season = targetSeason,
                    page = targetPage,
                    limit = targetLimit
                )
            } else {
                viewModel.search(movieTitle)
            }
            delay(1200)
            failureArmed = true
        }
    }

    // MovieBox failed (no match or no links). That used to be a dead
    // end; now the alternatives run first automatically, and only a
    // failure that a manual match could actually fix opens that sheet.
    val mbFailure = failureArmed && remember(searchState, rawDownloadLinksState, hasDirectLinks, effectiveSubjectId) {
        val links = rawDownloadLinksState
        (!hasDirectLinks && effectiveSubjectId.isNullOrEmpty() && searchState is MovieBoxState.Error) ||
            links is MovieBoxState.Error ||
            (links is MovieBoxState.Success && links.data.isEmpty())
    }
    val mbFailureMessage = (rawDownloadLinksState as? MovieBoxState.Error)?.message
    val fallbackKey = "$selectedSeason:${episodeInfo ?: 0}"
    LaunchedEffect(mbFailure, fallbackKey) {
        if (!mbFailure || fallbackDoneKey == fallbackKey || fallbackLoading) {
            return@LaunchedEffect
        }
        if (fallbackLinks.isNotEmpty() && fallbackSeason == selectedSeason) {
            return@LaunchedEffect
        }
        fallbackLoading = true
        val resolved = try {
            if (!isTv) {
                com.aria.stream.data.remote.FallbackStreams.resolve(
                    context = context,
                    title = movieTitle,
                    tmdbId = tmdbId,
                    isAnime = isAnime,
                    isTv = false,
                    season = 0,
                    episode = 0
                )
            } else if (episodeInfo != null && episodeInfo > 0) {
                com.aria.stream.data.remote.FallbackStreams.resolve(
                    context = context,
                    title = movieTitle,
                    tmdbId = tmdbId,
                    isAnime = isAnime,
                    isTv = true,
                    season = selectedSeason,
                    episode = episodeInfo
                )
            } else {
                com.aria.stream.data.remote.FallbackStreams.resolveEpisodes(
                    context = context,
                    title = movieTitle,
                    tmdbId = tmdbId,
                    isAnime = isAnime,
                    season = selectedSeason,
                    episodes = (1..10).toList()
                )
            }
        } catch (e: Exception) {
            com.aria.stream.data.remote.FallbackStreams.Resolved(
                "", emptyList(), "المصادر البديلة مردّتش"
            )
        }
        // HLS playlists are not downloadable files.
        val downloadable = resolved.files.filter { it.streamType != "hls" }
        fallbackDoneKey = fallbackKey
        fallbackLoading = false
        if (downloadable.isNotEmpty()) {
            fallbackLinks = downloadable
            fallbackSeason = selectedSeason
            fallbackOrigin = resolved.origin
            fallbackNote = null
            Toast.makeText(
                context,
                "MovieBox واقعة مؤقتًا، الروابط من " +
                    com.aria.stream.data.SourcePreference.label(resolved.origin),
                Toast.LENGTH_SHORT
            ).show()
        } else {
            fallbackNote = resolved.note
        }
    }
    LaunchedEffect(selectedSeason) {
        if (fallbackLinks.isNotEmpty() && fallbackSeason != selectedSeason) {
            fallbackLinks = emptyList()
        }
    }
    // The batch list keys on an exact quality; land on one that exists.
    LaunchedEffect(fallbackLinks) {
        if (fallbackLinks.isNotEmpty() &&
            fallbackLinks.none { it.resolution == selectedQuality }
        ) {
            val best = fallbackLinks.map { it.resolution }
                .filter { it in standardQualities }
                .maxOrNull()
            if (best != null) selectedQuality = best
        }
    }
    LaunchedEffect(mbFailure, fallbackDoneKey, fallbackLinks) {
        val outage = mbFailureMessage?.contains("واقعة مؤقتًا") == true
        if (mbFailure && fallbackDoneKey == fallbackKey &&
            fallbackLinks.isEmpty() && !outage
        ) {
            onRequestOverride()
        }
    }

    LaunchedEffect(searchState) {
        if (!hasDirectLinks && effectiveSubjectId.isNullOrEmpty() && searchState is MovieBoxState.Success) {
            val results = (searchState as MovieBoxState.Success).data
            val matchedResult = results.firstOrNull { 
                it.title.equals(movieTitle, ignoreCase = true) && 
                (movieYear == null || it.year == movieYear.toString())
            } ?: results.firstOrNull() // Fallback to first

            if (matchedResult != null) {
                subjectId = matchedResult.subjectId
                viewModel.getDownloadLinks(
                    subjectId = matchedResult.subjectId,
                    season = targetSeason,
                    page = targetPage,
                    limit = targetLimit
                )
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

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)

    ModalBottomSheet(
        modifier = Modifier,
        sheetState = sheetState,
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
                    text = if (mediaType == "tv") "تنزيل الحلقات" else "تحميل الفيلم",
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
                                .clickable { qualityMenuExpanded = true }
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
                        DropdownMenu(
                            expanded = qualityMenuExpanded,
                            onDismissRequest = { qualityMenuExpanded = false },
                            containerColor = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)),
                            shadowElevation = 8.dp,
                            tonalElevation = 0.dp
                        ) {
                            standardQualities.forEach { q ->
                                val qualitySize = qualitySizes[q] ?: 0L
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = if (qualitySize > 0L) "${q}p  ·  ${formatSize(qualitySize)}" else "${q}p",
                                            fontFamily = JetBrainsMonoFontFamily
                                        )
                                    },
                                    onClick = {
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
                    DownloadLinksSkeleton(message = "جاري البحث عن الروابط...")
                }
                !hasDirectLinks && effectiveSubjectId.isNullOrEmpty() && searchState is MovieBoxState.Idle -> {
                    DownloadLinksSkeleton(message = "جاري البحث...")
                }
                !hasDirectLinks && !effectiveSubjectId.isNullOrEmpty() && (downloadLinksState is MovieBoxState.Loading || downloadLinksState is MovieBoxState.Idle) -> {
                    DownloadLinksSkeleton(message = "جاري جلب روابط التحميل...")
                }
                fallbackLoading -> {
                    DownloadLinksSkeleton(
                        message = "MovieBox مش بتدّي روابط، بجرب مصدر تاني..."
                    )
                }
                !hasDirectLinks && searchState is MovieBoxState.Error -> {
                    ErrorState(
                        message = fallbackNote
                            ?: (searchState as MovieBoxState.Error).message,
                        onTryOtherMethod = onTryOtherMethod
                    )
                }
                downloadLinksState is MovieBoxState.Error -> {
                    ErrorState(
                        message = (downloadLinksState as MovieBoxState.Error).message +
                            (fallbackNote?.let { "\n$it" } ?: ""),
                        onTryOtherMethod = onTryOtherMethod
                    )
                }
                downloadLinksState is MovieBoxState.Success -> {
                    val links = (downloadLinksState as MovieBoxState.Success).data
                    
                    if (links.isEmpty()) {
                        ErrorState(
                            message = fallbackNote
                                ?: "لا توجد روابط تحميل متاحة.",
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
                                                    .clickable {
                                                        if (selectedSeason != s) {
                                                            selectedSeason = s
                                                            setSelectedInSeason(s, emptySet())
                                                            minLoadedPage = 1
                                                            maxLoadedPage = 1
                                                            hasMorePages = true
                                                            val currentSubId = subjectId ?: initialSubjectId
                                                            if (!currentSubId.isNullOrEmpty()) {
                                                                viewModel.getDownloadLinks(
                                                                    subjectId = currentSubId,
                                                                    season = s,
                                                                    page = 1,
                                                                    limit = 10
                                                                )
                                                            }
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
                                val eligibleIds = episodeIds.filter { epId ->
                                    val files = episodesMap[epId] ?: return@filter false
                                    val exact = files.any { it.resolution == selectedQuality }
                                    val downloaded = alreadyDownloaded(selectedSeason, epId, "${selectedQuality}p")
                                    exact && !downloaded
                                }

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
                                                text = "الحلقة $episodeInfo غير متوفرة حالياً في هذا الموسم على السيرفر",
                                                color = MaterialTheme.colorScheme.onErrorContainer,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Medium
                                            )
                                        }
                                    }
                                }

                                val validSelectedIds = selectedEpisodeIds.filter { it in episodeIds }.toSet()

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
                                        Button(
                                            onClick = {
                                                validSelectedIds.forEach { epId ->
                                                    val file = seasonLinks.find { it.episode == epId && it.resolution == selectedQuality }
                                                        ?: seasonLinks.filter { it.episode == epId }.minByOrNull { Math.abs(it.resolution - selectedQuality) }
                                                    if (file != null) {
                                                        val still = episodeStillPaths[selectedSeason to epId] ?: ""
                                                        onDownloadClick(file.url, "${file.resolution}p", selectedSeason, epId, still, file.headers)
                                                    }
                                                }
                                            },
                                            modifier = Modifier.fillMaxWidth(),
                                            shape = RoundedCornerShape(12.dp),
                                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary)
                                        ) {
                                            Icon(IosIcons.Download, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
                                            Text("تحميل المحدد (${validSelectedIds.size} / ${episodeIds.size})")
                                        }
                                        if (selectedTotalBytes > 0L) {
                                            Text(
                                                text = "الحجم الكلي: ${formatSize(selectedTotalBytes)}",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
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
                                    Checkbox(checked = allSelected, onCheckedChange = { toggleSelectAll() })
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
                                            OutlinedButton(
                                                onClick = {
                                                    val currentSubId = subjectId ?: initialSubjectId ?: return@OutlinedButton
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
                                                    Text("جاري تحميل الحلقات السابقة...", fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)
                                                } else {
                                                    val startEp = (minLoadedPage - 2) * 10 + 1
                                                    val endEp = (minLoadedPage - 1) * 10
                                                    Text("تحميل الحلقات السابقة ($startEp - $endEp)", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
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
                                                            text = if (isExact) {
                                                                "${formatSize(displaySize)} · ${exactFile.resolution}p"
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
                                                                    IosIcons.CheckmarkCircle,
                                                                    "تم التحميل",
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
                                                                    .clickable {
                                                                        val still = episodeStillPaths[selectedSeason to episodeId] ?: ""
                                                                        onDownloadClick(exactFile.url, "${exactFile.resolution}p", selectedSeason, episodeId, still, exactFile.headers)
                                                                    },
                                                                contentAlignment = Alignment.Center
                                                            ) {
                                                                Icon(
                                                                    IosIcons.Download,
                                                                    "تحميل",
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
                                    val loadedEps = episodeIds.size
                                    val distinctEpsInMaxPage = episodeIds.count { it in (maxLoadedPage - 1) * 10 + 1 .. maxLoadedPage * 10 }
                                    val canHaveMore = episodeIds.isNotEmpty() && if (seasonTotalEps > 0) {
                                        loadedEps < seasonTotalEps
                                    } else {
                                        hasMorePages && (distinctEpsInMaxPage >= 10)
                                    }
                                    val loadMoreStart = loadedEps + 1
                                    val loadMoreEnd = if (seasonTotalEps > 0) {
                                        minOf(loadedEps + 10, seasonTotalEps)
                                    } else {
                                        loadedEps + 10
                                    }
                                    if (canHaveMore) {
                                        item(key = "load_more_button") {
                                            Button(
                                                onClick = {
                                                    val currentSubId = subjectId ?: initialSubjectId ?: return@Button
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
                                                    Text("جاري تحميل المزيد...", fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)
                                                } else {
                                                    Text("تحميل المزيد من الحلقات (من $loadMoreStart إلى $loadMoreEnd)", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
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
                                            onDownloadClick(videoFile.url, "${videoFile.resolution}p", 0, 0, "", videoFile.headers)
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
            Button(onClick = onTryOtherMethod) {
                Text("جرب الطريقة الأخرى")
            }
            Button(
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
                text = "تحميل بدقة ${videoFile.resolution}p",
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                color = MaterialTheme.colorScheme.onSurface
            )
            val displaySize = getDisplaySize(videoFile, allFiles)
            Text(
                text = formatSize(displaySize),
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontFamily = JetBrainsMonoFontFamily
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        Button(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(8.dp)
        ) {
            Icon(IosIcons.Download, contentDescription = "تحميل", modifier = Modifier.padding(end = 8.dp))
            Text("تحميل الفيلم")
        }
    }
}

private fun getDisplaySize(file: VideoFile, allFiles: List<VideoFile>): Long {
    if (file.size <= 0L) return 0L
    val distinctSizes = allFiles.map { it.size }.filter { it > 0L }.distinct()
    if (distinctSizes.size == 1 && allFiles.map { it.resolution }.distinct().size > 1) {
        val baseSize = distinctSizes.first()
        return when (file.resolution) {
            1080 -> baseSize
            720 -> (baseSize * 0.54).toLong()
            480 -> (baseSize * 0.28).toLong()
            360 -> (baseSize * 0.16).toLong()
            else -> baseSize
        }
    }
    return file.size
}

private fun formatSize(size: Long): String {
    if (size <= 0) return "0 B"
    return if (size >= 1_000_000_000) {
        String.format("%.1fGB", size / 1_000_000_000.0)
    } else {
        String.format("%dMB", size / 1_000_000)
    }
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
            .clickable(enabled = isAvailable, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
             Text(
                text = resName,
                color = if (isAvailable) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f),
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp
             )
             if (!isAvailable) {
                 Text("غير متوفرة", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f))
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
