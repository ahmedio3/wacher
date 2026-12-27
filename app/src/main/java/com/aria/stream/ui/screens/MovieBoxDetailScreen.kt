package com.aria.stream.ui.screens

import com.aria.stream.ui.components.AriaSheet
import com.aria.stream.ui.components.detail.DetailBackButton
import com.aria.stream.ui.components.detail.DetailHeader
import com.aria.stream.ui.components.detail.DetailOverviewSection
import com.aria.stream.ui.components.detail.DetailPrimaryActionButton

import androidx.lifecycle.compose.collectAsStateWithLifecycle


import com.aria.stream.ui.components.EpisodeRowBase
import com.aria.stream.ui.components.EpisodeThumb

import androidx.compose.foundation.clickable

import androidx.activity.compose.BackHandler

import com.aria.stream.utils.userMessageFor
import com.aria.stream.ui.components.AriaIcons
import com.aria.stream.ui.components.AppMenuItem
import com.aria.stream.ui.components.MenuDismissLayer
import com.aria.stream.ui.components.ShowShareSheet
import com.aria.stream.ui.components.shareShow
import android.widget.Toast
import androidx.compose.foundation.*
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.outlined.Landscape
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.aria.stream.data.local.RecentViewedItem
import com.aria.stream.data.remote.moviebox.models.*
import com.aria.stream.data.remote.moviebox.viewmodel.MovieBoxViewModel
import com.aria.stream.ui.components.home.MovieBoxSimilarRail
import com.aria.stream.ui.components.moviebox.MovieBoxDownloadSheet
import com.aria.stream.ui.theme.JetBrainsMonoFontFamily
import com.aria.stream.utils.isLatinText
import com.aria.stream.ui.components.detail.*
import com.aria.stream.ui.viewmodel.MovieViewModel
import com.aria.stream.ui.viewmodel.ViewModelFactory
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.lifecycle.viewmodel.compose.viewModel
import com.aria.stream.utils.itemsByKey
import kotlinx.coroutines.launch
import com.aria.stream.ui.components.AriaButton
import com.aria.stream.ui.components.AriaIconButton
import com.aria.stream.ui.components.pressClickable
import com.aria.stream.ui.components.PressTier
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun MovieBoxDetailScreen(
    subjectId: String,
    mediaType: String,
    titleParams: String = "",
    posterParams: String = "",
    viewModel: MovieViewModel,
    onBackClick: () -> Unit,
    onPlayClick: (String, String, Int, Int) -> Unit,
    onNavigateToMovieBoxDetails: (String, String, String, String) -> Unit = { _, _, _, _ -> },
    onGenreClick: (String) -> Unit = {},
    onViewImage: (String, String, String) -> Unit = { _, _, _ -> }
) {
    val appContext = LocalContext.current.applicationContext as android.app.Application
    val movieBoxViewModel: MovieBoxViewModel = viewModel(factory = ViewModelFactory(appContext))

    val decodedTitle = remember(titleParams) { titleParams.replace("+", " ") }
    val decodedPoster = remember(posterParams) { posterParams.replace("+", " ") }

    var isLoading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var retryTrigger by remember { mutableIntStateOf(0) }
    var itemDetail by remember(subjectId) { mutableStateOf<ItemDetailResult?>(null) }
    var similarItems by remember(subjectId) { mutableStateOf<List<SearchResult>>(emptyList()) }
    val mbWatchlistId = "mb_$subjectId"

    // Season selection is shared by the top "watch now" button and the episode
    // list, so both always refer to the same season. Seasons and episode
    // numbers come from item_details (include_seasons) alone: listing must not
    // wait on resolving a stream link per episode, which is how a season once
    // shrank to episode 1 when the upstream throttled the batch.
    val availableSeasons = remember(itemDetail) {
        itemDetail?.seasons?.map { it.number }?.sorted().orEmpty()
    }
    var selectedSeason by remember(subjectId) { mutableIntStateOf(0) }
    LaunchedEffect(availableSeasons) {
        if (availableSeasons.isNotEmpty() && selectedSeason !in availableSeasons) {
            selectedSeason = availableSeasons.first()
        }
    }

    val subtitleScope = androidx.compose.runtime.rememberCoroutineScope()
    var showSubtitleSheet by remember { mutableStateOf(false) }
    var subtitleFiles by remember { mutableStateOf<List<Subtitle>>(emptyList()) }
    // Which episode the subtitle sheet belongs to, so a pick saves
    // under that episode instead of merely showing its raw link.
    var subtitleSeason by remember { mutableIntStateOf(0) }
    var subtitleEpisode by remember { mutableIntStateOf(0) }
    var subtitleDownloading by remember { mutableStateOf(false) }

    val isFavorited by viewModel.isItemInWatchlist(mbWatchlistId, mediaType).collectAsStateWithLifecycle(initialValue = false)
    val watchlistItems by viewModel.watchlist.collectAsStateWithLifecycle()
    var pendingSimilarShare by remember { mutableStateOf<PendingShare?>(null) }
    val subtitleDownloads by viewModel.subtitleDownloads.collectAsStateWithLifecycle(initialValue = emptyList())
    val scrollState = rememberScrollState()

    var showMovieBoxSheet by remember { mutableStateOf(false) }
    var showPosterMenu by remember { mutableStateOf(false) }
    var menuExpanded by remember { mutableStateOf(false) }
    BackHandler(enabled = menuExpanded) { menuExpanded = false }
    var showShareSheet by remember { mutableStateOf(false) }
    val shareContext = LocalContext.current
    var pendingDownloadSeason by remember { mutableIntStateOf(0) }
    var pendingDownloadEpisode by remember { mutableIntStateOf(0) }

    LaunchedEffect(subjectId, retryTrigger) {
        isLoading = true
        errorMessage = null
        try {
            val detailsRes = kotlinx.coroutines.withTimeout(15_000L) {
                viewModel.movieBoxRepository.itemDetails(subjectId, includeSeasons = true)
            }
            detailsRes.onSuccess { itemDetail = it }
                .onFailure { errorMessage = userMessageFor(it) }

            if (itemDetail == null && errorMessage == null) {
                errorMessage = "لم يتم العثور على بيانات لهذا المحتوى."
            }
        } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
            errorMessage = "انتهت مهلة الاتصال."
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException &&
                e !is kotlinx.coroutines.TimeoutCancellationException) throw e
            errorMessage = userMessageFor(e)
        } finally {
            isLoading = false
        }
    }

    // "More like this" is optional: a failure must never block the detail page.
    LaunchedEffect(subjectId) {
        similarItems = emptyList()
        val result = kotlinx.coroutines.withTimeoutOrNull(15_000L) {
            viewModel.movieBoxRepository.recommend(subjectId, limit = 12)
        }
        result?.onSuccess { items ->
            similarItems = items
                .filterNot { it.subjectId == subjectId }
                .distinctBy { it.subjectId }
        }
    }

    val displayTitle = itemDetail?.title?.takeIf { it.isNotBlank() } ?: decodedTitle
    val displayPoster = itemDetail?.posterUrl?.takeIf { it.isNotBlank() } ?: decodedPoster
    val isTv = mediaType == "tv" || itemDetail?.type == "series"

    // MovieBox ids are not TMDB ids, so the player can only get this artwork
    // from here. Registered before any play button can be pressed.
    LaunchedEffect(subjectId, displayTitle, displayPoster) {
        if (displayTitle.isNotBlank()) {
            viewModel.rememberPlaybackSource(
                parentId = subjectId,
                title = displayTitle,
                posterPath = displayPoster,
                isMovieBox = true
            )
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            topBar = { },
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
            ) {
                // Floating back button over the backdrop, shared with the other detail page.
                DetailBackButton(
                    onClick = onBackClick,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .zIndex(1f)
                        .statusBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                )

                // Floating action capsule, shared with every detail page:
                // share, my list (long press picks the watch status),
                // poster/backdrop in the dots menu.
                DetailActionCapsule(
                    expanded = menuExpanded,
                    onExpandedChange = { menuExpanded = it },
                    viewModel = viewModel,
                    isInMyList = isFavorited,
                    onToggleMyList = {
                        viewModel.toggleWatchlist(
                            id = mbWatchlistId,
                            title = displayTitle,
                            posterPath = displayPoster,
                            mediaType = if (isTv) "tv" else "movie",
                            rating = itemDetail?.rating ?: 0.0
                        )
                    },
                    onSaveWithStatus = { status ->
                        viewModel.saveToWatchlistWithStatus(
                            mbWatchlistId, displayTitle, displayPoster,
                            if (isTv) "tv" else "movie",
                            itemDetail?.rating ?: 0.0, status
                        )
                    },
                    onShare = { showShareSheet = true },
                    posterUrl = displayPoster.takeIf { it.isNotBlank() }
                        ?.let { com.aria.stream.utils.fullQualityImageUrl(it) },
                    backdropUrl = displayPoster.takeIf { it.isNotBlank() }
                        ?.let { com.aria.stream.utils.fullQualityImageUrl(it) },
                    imageTitle = displayTitle,
                    onViewImage = onViewImage,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .zIndex(1f)
                        .statusBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                )

                pendingSimilarShare?.let { shareItem ->
                    ShowShareSheet(
                        visible = true,
                        title = shareItem.title,
                        id = shareItem.id,
                        mediaType = shareItem.mediaType,
                        onDismiss = { pendingSimilarShare = null },
                        onNativeShare = { url ->
                            com.aria.stream.ui.components.shareShowUrl(shareContext, shareItem.title, url)
                            pendingSimilarShare = null
                        }
                    )
                }

                // Same share sheet the TMDB detail page uses.
                ShowShareSheet(
                    visible = showShareSheet,
                    title = displayTitle,
                    id = subjectId,
                    mediaType = if (isTv) "tv" else "movie",
                    onDismiss = { showShareSheet = false },
                    onNativeShare = {
                        shareShow(shareContext, displayTitle, subjectId, if (isTv) "tv" else "movie")
                        showShareSheet = false
                    }
                )

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scrollState)
                        .padding(bottom = 44.dp)
                ) {
                    if (isLoading) {
                        DetailSkeleton()
                    } else if (errorMessage != null && itemDetail == null) {
                        ErrorContent(errorMessage!!, onRetry = {
                            com.aria.stream.utils.NetworkMonitor.requestRetry()
                            retryTrigger++
                        })
                    } else {
                        DetailHeader(
                            backdropUrl = com.aria.stream.utils.fullQualityImageUrl(displayPoster),
                            title = displayTitle,
                            year = itemDetail?.year?.takeIf { it.isNotBlank() },
                            rating = itemDetail?.rating ?: 0.0,
                            metaText = if (isTv) {
                                com.aria.stream.utils.ArabicPlural.seasons(
                                    itemDetail?.seasonsCount?.takeIf { it > 0 }
                                        ?: availableSeasons.size
                                )
                            } else {
                                com.aria.stream.utils.ArabicPlural.minutes(
                                    (itemDetail?.durationSeconds ?: 0) / 60
                                )
                            },
                            genres = itemDetail?.genre ?: emptyList(),
                            onGenreClick = onGenreClick,
                            backdropHeight = 264.dp,
                            centerPosterUrl = com.aria.stream.utils.fullQualityImageUrl(displayPoster),
                            genresCentered = false
                        ) {
                            if (isTv) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    DetailPrimaryActionButton(
                                        text = "مشاهدة الآن",
                                        icon = AriaIcons.PlayCircle,
                                        onClick = {
                                            val firstEpisode = itemDetail?.seasons
                                                ?.firstOrNull { it.number == selectedSeason }
                                                ?.episodeNumbers()?.firstOrNull()
                                            if (firstEpisode != null) {
                                                onPlayClick(
                                                    subjectId,
                                                    displayTitle,
                                                    selectedSeason,
                                                    firstEpisode
                                                )
                                            } else {
                                                Toast.makeText(
                                                    appContext,
                                                    "MovieBox: لا توجد حلقات متاحة للمشاهدة",
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            }
                                        },
                                        modifier = Modifier.weight(1.5f)
                                    )

                                    AriaIconButton(
                                        onClick = {
                                            pendingDownloadSeason = 0
                                            pendingDownloadEpisode = 0
                                            showMovieBoxSheet = true
                                        },
                                        modifier = Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                                    ) {
                                        Icon(
                                            imageVector = AriaIcons.Download,
                                            contentDescription = "تنزيل المسلسل كاملًا",
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }

                                    DetailLikeAction(
                                        workId = mbWatchlistId,
                                        mediaType = "tv",
                                        title = displayTitle,
                                        posterPath = displayPoster,
                                        viewModel = viewModel
                                    )

                                }
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    DetailPrimaryActionButton(
                                        text = "مشاهدة الآن",
                                        icon = AriaIcons.PlayCircle,
                                        onClick = {
                                            // The player resolves the stream itself.
                                            // Gating on a links list this screen never
                                            // fetched for movies blocked every movie
                                            // with "no watch links" while downloads,
                                            // which fetch their own links, worked.
                                            onPlayClick(subjectId, displayTitle, 0, 0)
                                        },
                                        modifier = Modifier.weight(1.5f)
                                    )


                                    AriaIconButton(
                                        onClick = {
                                            pendingDownloadSeason = 0
                                            pendingDownloadEpisode = 0
                                            showMovieBoxSheet = true
                                        },
                                        modifier = Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                                    ) {
                                        Icon(imageVector = AriaIcons.ArrowDownCircle, contentDescription = "التنزيل للمشاهدة دون اتصال", tint = MaterialTheme.colorScheme.primary)
                                    }
                                    DetailLikeAction(
                                        workId = mbWatchlistId,
                                        mediaType = "movie",
                                        title = displayTitle,
                                        posterPath = displayPoster,
                                        viewModel = viewModel
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(24.dp))

                            val desc = itemDetail?.description?.takeIf { it.isNotBlank() }
                            if (desc != null) {
                                DetailOverviewSection(
                                    title = if (isTv) "قصة المسلسل" else "قصة الفيلم",
                                    overview = desc,
                                    emptyText = desc
                                )
                                Spacer(modifier = Modifier.height(24.dp))
                            }

                            if (isTv && availableSeasons.isNotEmpty()) {
                                Text(
                                    text = "الحلقات والمواسم",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    textAlign = TextAlign.Right,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(modifier = Modifier.height(8.dp))

                                if (availableSeasons.size > 1) {
                                    LazyRow(
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End)
                                    ) {
                                        itemsByKey(availableSeasons, id = { it }) { s ->
                                            val sel = s == selectedSeason
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                                                    .pressClickable { selectedSeason = s }
                                                    .padding(horizontal = 14.dp, vertical = 8.dp)
                                            ) {
                                                Text(
                                                    text = "الموسم $s",
                                                    color = if (sel) Color.White else MaterialTheme.colorScheme.onBackground,
                                                    fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium,
                                                    fontSize = 13.sp
                                                )
                                            }
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(14.dp))
                                }

                                // Episode numbers come from the season data itself,
                                // so the full season lists at once; a stream link is
                                // resolved only for the episode actually played.
                                val episodes = remember(itemDetail, selectedSeason) {
                                    itemDetail?.seasons
                                        ?.firstOrNull { it.number == selectedSeason }
                                        ?.episodeNumbers()
                                        .orEmpty()
                                }
                                // Ten at a time, appended on demand (weak connections).
                                var visibleEpisodeCount by remember(selectedSeason) { mutableIntStateOf(10) }

                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    episodes.take(visibleEpisodeCount).forEach { episodeNum ->
                                        val epHasSubtitle = remember(episodeNum, subtitleDownloads) {
                                            subtitleDownloads.any { sub ->
                                                sub.tmdbId == subjectId && sub.season == selectedSeason && sub.episode == episodeNum
                                            }
                                        }
                                        MovieBoxEpisodeRowCard(
                                            episodeNumber = episodeNum,
                                            hasSubtitle = epHasSubtitle,
                                            onPlay = {
                                                onPlayClick(
                                                    subjectId,
                                                    "$displayTitle - S${selectedSeason}E$episodeNum",
                                                    selectedSeason,
                                                    episodeNum
                                                )
                                            },
                                            onDownload = {
                                                pendingDownloadSeason = selectedSeason
                                                pendingDownloadEpisode = episodeNum
                                                showMovieBoxSheet = true
                                            },
                                            onDownloadSubtitle = {
                                                subtitleSeason = selectedSeason
                                                subtitleEpisode = episodeNum
                                                subtitleScope.launch {
                                                    val result = viewModel.movieBoxRepository
                                                        .getDownloadLinks(
                                                            subjectId = subjectId,
                                                            season = selectedSeason,
                                                            episode = episodeNum
                                                        )
                                                    val allSubs = result.getOrNull().orEmpty()
                                                        .flatMap { it.allSubtitles }
                                                        .distinctBy { it.languageCode }
                                                    when {
                                                        allSubs.isNotEmpty() -> {
                                                            subtitleFiles = allSubs
                                                            showSubtitleSheet = true
                                                        }
                                                        result.isFailure ->
                                                            Toast.makeText(appContext, "تعذّر جلب الترجمات، تحقق من الاتصال وحاول مجددًا", Toast.LENGTH_LONG).show()
                                                        else ->
                                                            Toast.makeText(appContext, "لا توجد ترجمات متوفرة", Toast.LENGTH_SHORT).show()
                                                    }
                                                }
                                            }
                                        )
                                    }
                                }

                                if (episodes.size > visibleEpisodeCount) {
                                    Spacer(modifier = Modifier.height(12.dp))
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant)
                                            .pressClickable(tier = PressTier.Large) { visibleEpisodeCount += 10 }
                                            .padding(vertical = 12.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "عرض المزيد من الحلقات (${visibleEpisodeCount + 1} - ${minOf(visibleEpisodeCount + 10, episodes.size)})",
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 13.sp
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(24.dp))
                            } else if (isTv && !isLoading) {
                                // Details loaded but carried no seasons: say so and
                                // offer the retry instead of a silent empty page.
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(32.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        text = "MovieBox: تعذر تحميل حلقات هذا المسلسل.",
                                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                                        textAlign = TextAlign.Center
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    AriaButton(onClick = { retryTrigger++ }) {
                                        Text(text = "إعادة المحاولة")
                                    }
                                }
                            }

                            if (similarItems.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(32.dp))
                                MovieBoxSimilarRail(
                                    items = similarItems,
                                    onItemClick = { item ->
                                        val targetType = if (item.type == "series") "tv" else "movie"
                                        viewModel.recordRecentView(
                                            RecentViewedItem(
                                                id = item.subjectId,
                                                title = item.title,
                                                posterPath = item.posterUrl,
                                                mediaType = targetType,
                                                year = item.year,
                                                rating = item.rating,
                                                isMovieBox = true
                                            )
                                        )
                                        onNavigateToMovieBoxDetails(
                                            item.subjectId,
                                            targetType,
                                            item.title,
                                            item.posterUrl
                                        )
                                    },
                                    isInMyList = { item ->
                                        watchlistItems.any { it.id == "mb_${item.subjectId}" }
                                    },
                                    onToggleMyList = { item ->
                                        viewModel.toggleWatchlist(
                                            "mb_${item.subjectId}",
                                            item.title,
                                            item.posterUrl,
                                            if (item.type == "series") "tv" else "movie",
                                            item.rating
                                        )
                                    },
                                    onShare = { item ->
                                        pendingSimilarShare = PendingShare(
                                            item.title,
                                            item.subjectId,
                                            if (item.type == "series") "tv" else "movie"
                                        )
                                    }
                                )
                            }

                            Spacer(modifier = Modifier.height(48.dp))
                        }
                    }
                }

                // Transparent tap-catcher: it paints nothing at all. It sits above the
                // page and below the capsule (zIndex 0.5 against the capsule's 1), so a
                // tap outside the open menu closes it, and a drag is swallowed instead of
                // scrolling the page behind it.
                if (menuExpanded) {
                    MenuDismissLayer(
                        onDismiss = { menuExpanded = false },
                        modifier = Modifier.zIndex(0.5f)
                    )
                }
            }
        }

        if (showMovieBoxSheet) {
            MovieBoxDownloadSheet(
                movieTitle = displayTitle,
                movieYear = itemDetail?.year?.toIntOrNull(),
                mediaType = if (isTv) "tv" else "movie",
                seasonInfo = if (pendingDownloadSeason > 0) pendingDownloadSeason else null,
                episodeInfo = if (pendingDownloadEpisode > 0) pendingDownloadEpisode else null,
                viewModel = movieBoxViewModel,
                onDismissRequest = { showMovieBoxSheet = false },
                onTryOtherMethod = { showMovieBoxSheet = false },
                initialSubjectId = subjectId,
                initialLinks = null,
                onDownloadClick = { url, quality, s, ep, still, headers, expectedSize ->
                    viewModel.requestDownload(
                        mediaId = subjectId,
                        title = displayTitle,
                        posterPath = displayPoster,
                        stillPath = still,
                        mediaType = if (isTv) "tv" else "movie",
                        season = if (isTv) s else 0,
                        episode = if (isTv) ep else 0,
                        quality = quality,
                        customUrl = url,
                        customHeaders = headers,
                        expectedSizeBytes = expectedSize
                    )
                    showMovieBoxSheet = false
                }
            )
        }

        if (showSubtitleSheet && subtitleFiles.isNotEmpty()) {
            AriaSheet(
                onDismissRequest = { showSubtitleSheet = false },
                containerColor = MaterialTheme.colorScheme.surface
            ) {
                Column(Modifier.fillMaxWidth().padding(24.dp)) {
                    Text("الترجمات المتوفرة", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Spacer(Modifier.height(16.dp))
                    subtitleFiles.forEach { sub ->
                        Row(
                            modifier = Modifier.fillMaxWidth().pressClickable(tier = PressTier.Large) {
                                if (subtitleDownloading) return@pressClickable
                                subtitleDownloading = true
                                val mediaId =
                                    "$subjectId-s$subtitleSeason-e$subtitleEpisode"
                                subtitleScope.launch {
                                    val file = com.aria.stream.ui.viewmodel
                                        .SubtitleDownloader
                                        .downloadAndExtractSubtitle(
                                            appContext, sub.url, mediaId
                                        )
                                    if (file != null && file.exists()) {
                                        com.aria.stream.ui.viewmodel
                                            .SubtitleDownloader
                                            .registerDownloadedSubtitle(
                                                context = appContext,
                                                file = file,
                                                tmdbId = subjectId,
                                                mediaId = mediaId,
                                                title = displayTitle,
                                                mediaType = "tv",
                                                season = subtitleSeason,
                                                episode = subtitleEpisode,
                                                language = sub.languageName,
                                                languageCode = sub.languageCode,
                                                source = "MovieBox",
                                                fileName = file.name,
                                                releaseName = sub.languageName,
                                                originalUrl = sub.url,
                                                batchId = "mb_$mediaId",
                                                posterPath = displayPoster
                                            )
                                        showSubtitleSheet = false
                                        Toast.makeText(appContext, "✓ تم تنزيل الترجمة", Toast.LENGTH_SHORT).show()
                                    } else {
                                        Toast.makeText(appContext, "تعذّر تنزيل الترجمة", Toast.LENGTH_LONG).show()
                                    }
                                    subtitleDownloading = false
                                }
                            }.padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(sub.languageName, fontWeight = FontWeight.Medium)
                            Text(sub.languageCode, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        HorizontalDivider()
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }
        }
    }
}

@Composable
private fun MovieBoxEpisodeRowCard(
    episodeNumber: Int,
    hasSubtitle: Boolean = false,
    onPlay: () -> Unit,
    onDownload: () -> Unit,
    onDownloadSubtitle: () -> Unit
) {
    // Same behaviour as the TMDB episode row (1.4.1): tapping the row plays,
    // the one button downloads, a long press opens the menu. It used to be
    // the reverse here — row opened the download sheet, with separate play
    // and download buttons doing overlapping jobs.
    var showEpisodeMenu by remember { mutableStateOf(false) }
    Box {
        EpisodeRowBase(
            onClick = onPlay,
            onLongClick = { showEpisodeMenu = true },
            modifier = Modifier.padding(vertical = 6.dp, horizontal = 4.dp)
        ) {
            EpisodeThumb(
                raw = "",
                placeholder = {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = episodeNumber.toString(),
                            style = MaterialTheme.typography.titleLarge.copy(
                                fontWeight = FontWeight.Bold,
                                fontFamily = JetBrainsMonoFontFamily
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                        )
                    }
                }
            )
            Text(
                text = "الحلقة $episodeNumber",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f)
            )
            if (hasSubtitle) {
                Icon(
                    imageVector = Icons.Default.ClosedCaption,
                    contentDescription = "ترجمة",
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
            }
            AriaButton(
                onClick = onDownload,
                modifier = Modifier.height(48.dp).width(72.dp),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(0.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onBackground
                )
            ) {
                Icon(
                    imageVector = AriaIcons.Download,
                    contentDescription = "تنزيل الحلقة للمشاهدة دون اتصال",
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        AppActionsMenu(
            expanded = showEpisodeMenu,
            onDismiss = { showEpisodeMenu = false },
            actions = listOf(
                AppMenuAction("ترجمات الحلقة", AriaIcons.ClosedCaptions, onDownloadSubtitle)
            )
        )
    }
}
