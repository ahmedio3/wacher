package com.aria.stream.ui.screens

import androidx.lifecycle.compose.collectAsStateWithLifecycle

import com.aria.stream.utils.formatRating

import com.aria.stream.ui.components.EpisodeRowBase
import com.aria.stream.ui.components.EpisodeThumb

import androidx.compose.foundation.clickable

import androidx.activity.compose.BackHandler

import com.aria.stream.utils.userMessageFor
import com.aria.stream.ui.components.AriaIcons
import com.aria.stream.ui.components.AppMenuItem
import com.aria.stream.ui.components.AppMenuCapsule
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
    onViewImage: (String, String, String) -> Unit = { _, _, _ -> }
) {
    val appContext = LocalContext.current.applicationContext as android.app.Application
    val clipboardManager = LocalClipboardManager.current
    val movieBoxViewModel: MovieBoxViewModel = viewModel(factory = ViewModelFactory(appContext))

    val decodedTitle = remember(titleParams) { titleParams.replace("+", " ") }
    val decodedPoster = remember(posterParams) { posterParams.replace("+", " ") }

    var isLoading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var retryTrigger by remember { mutableIntStateOf(0) }
    var itemDetail by remember { mutableStateOf<ItemDetailResult?>(null) }
    var videoLinks by remember { mutableStateOf<List<VideoFile>>(emptyList()) }
    // Episodes per season, so switching back is instant and never shows an empty list.
    val seasonLinkCache = remember(subjectId) { androidx.compose.runtime.mutableStateMapOf<Int, List<VideoFile>>() }
    var seasonLinksLoading by remember { mutableStateOf(false) }
    // A failed page used to look like the end of the season: the loop stopped and
    // the short result was cached as "this season has no links". The failure has
    // its own state now, is never cached, and the list says why it is empty.
    var seasonLinksError by remember(subjectId) { mutableStateOf<String?>(null) }
    var seasonRetryTick by remember(subjectId) { mutableIntStateOf(0) }
    var similarItems by remember(subjectId) { mutableStateOf<List<SearchResult>>(emptyList()) }
    val mbWatchlistId = "mb_$subjectId"

    // Season selection is shared by the top "watch now" button and the episode
    // list, so both always refer to the same season.
    // The season list comes from the API (item_details with include_seasons); the links
    // are only a fallback, because a single page of links can cover one season only.
    val availableSeasons = remember(videoLinks, itemDetail) {
        val fromApi = itemDetail?.seasons?.map { it.number }?.sorted().orEmpty()
        if (fromApi.isNotEmpty()) fromApi else videoLinks.map { it.season }.distinct().sorted()
    }
    var selectedSeason by remember { mutableIntStateOf(0) }
    LaunchedEffect(availableSeasons) {
        if (availableSeasons.isNotEmpty() && selectedSeason !in availableSeasons) {
            selectedSeason = availableSeasons.first()
        }
    }

    var showSubtitleSheet by remember { mutableStateOf(false) }
    var subtitleFiles by remember { mutableStateOf<List<Subtitle>>(emptyList()) }

    val isFavorited by viewModel.isItemInWatchlist(mbWatchlistId).collectAsStateWithLifecycle(initialValue = false)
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

            if (videoLinks.isEmpty() && itemDetail == null) {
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

    // Links are fetched for the selected season only: the API does not page reliably
    // across seasons, which left other seasons empty.
    LaunchedEffect(subjectId, selectedSeason, seasonRetryTick) {
        if (selectedSeason <= 0) return@LaunchedEffect
        seasonLinkCache[selectedSeason]?.let { cached ->
            videoLinks = cached
            seasonLinksError = null
            return@LaunchedEffect
        }
        seasonLinksLoading = true
        seasonLinksError = null
        try {
            val collected = mutableListOf<com.aria.stream.data.remote.moviebox.models.VideoFile>()
            var page = 1
            while (page <= 8) {
                val res = kotlinx.coroutines.withTimeout(45_000L) {
                    viewModel.movieBoxRepository.getDownloadLinks(
                        subjectId = subjectId,
                        resolution = null,
                        season = selectedSeason,
                        episode = null,
                        page = page,
                        limit = 50
                    )
                }
                // A failed page is not an empty page: throwing here lands in the
                // catch below instead of ending the season early.
                val links = res.getOrElse { failure -> throw failure }
                collected += links
                if (links.size < 50) break
                page += 1
            }
            val forSeason = collected
                .filter { it.season == selectedSeason }
                .distinctBy { "${'$'}{it.season}_${'$'}{it.episode}_${'$'}{it.resolution}" }
            seasonLinkCache[selectedSeason] = forSeason
            videoLinks = forSeason
        } catch (caught: Exception) {
            if (caught is kotlinx.coroutines.CancellationException &&
                caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
            // Nothing is cached and the previous season's links are cleared, so the
            // screen cannot show another season's episodes under this one.
            videoLinks = emptyList()
            seasonLinksError = "MovieBox: " + userMessageFor(caught)
            com.aria.stream.utils.CrashReporter.nonFatal(
                caught,
                note = "MovieBoxDetailScreen season links failed: subject=$subjectId season=$selectedSeason"
            )
        } finally {
            seasonLinksLoading = false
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
                // Floating back button — same placement and border as the TMDB detail header.
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .zIndex(1f)
                        .statusBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    IconButton(
                        onClick = onBackClick,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surface)
                            .border(
                                width = 1.dp,
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                shape = CircleShape
                            )
                    ) {
                        Icon(
                            imageVector = AriaIcons.ChevronRight,
                            contentDescription = "رجوع",
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }

                // Floating action capsule top-left (like TMDB): watchlist + three-dots image menu.
                AppMenuCapsule(
                    expanded = menuExpanded,
                    onExpandedChange = { menuExpanded = it },
                    items = listOf(
                        AppMenuItem(
                            label = "عرض البوستر",
                            icon = Icons.Outlined.Image,
                            onClick = {
                                if (displayPoster.isNotBlank()) {
                                    onViewImage(
                                        com.aria.stream.utils.fullQualityImageUrl(displayPoster),
                                        displayTitle,
                                        "poster"
                                    )
                                } else {
                                    Toast.makeText(appContext, "لا توجد صورة متاحة", Toast.LENGTH_SHORT).show()
                                }
                            }
                        ),
                        AppMenuItem(
                            label = "عرض الغلاف",
                            icon = Icons.Outlined.Landscape,
                            onClick = {
                                if (displayPoster.isNotBlank()) {
                                    onViewImage(
                                        com.aria.stream.utils.fullQualityImageUrl(displayPoster),
                                        displayTitle,
                                        "backdrop"
                                    )
                                } else {
                                    Toast.makeText(appContext, "لا توجد صورة متاحة", Toast.LENGTH_SHORT).show()
                                }
                            }
                        )
                    ),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .zIndex(1f)
                        .statusBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    DetailCapsuleAction(
                        icon = AriaIcons.Share,
                        contentDescription = "مشاركة العرض",
                        tint = MaterialTheme.colorScheme.onBackground,
                        onClick = { showShareSheet = true }
                    )
                    DetailCapsuleAction(
                        icon = if (isFavorited) AriaIcons.BookmarkFilled else AriaIcons.Bookmark,
                        contentDescription = "قائمتي",
                        tint = if (isFavorited) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground,
                        onClick = {
                            viewModel.toggleWatchlist(
                                id = mbWatchlistId,
                                title = displayTitle,
                                posterPath = displayPoster,
                                mediaType = if (isTv) "tv" else "movie",
                                rating = itemDetail?.rating ?: 0.0
                            )
                        }
                    )
                }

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
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(264.dp)
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                        ) {
                            AsyncImage(
                                model = com.aria.stream.utils.fullQualityImageUrl(displayPoster),
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            colors = listOf(Color.Transparent, MaterialTheme.colorScheme.background)
                                        )
                                    )
                            )
                            AsyncImage(
                                model = com.aria.stream.utils.fullQualityImageUrl(displayPoster),
                                contentDescription = displayTitle,
                                modifier = Modifier
                                    .width(110.dp)
                                    .height(160.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .border(2.dp, Color.White, RoundedCornerShape(16.dp))
                                    .align(Alignment.BottomCenter),
                                contentScale = ContentScale.Crop
                            )
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = displayTitle,
                                modifier = Modifier.combinedClickable(
                                    onClick = {},
                                    onLongClick = {
                                        clipboardManager.setText(AnnotatedString(displayTitle))
                                        Toast.makeText(appContext, "تم نسخ الاسم", Toast.LENGTH_SHORT).show()
                                    }
                                ),
                                style = MaterialTheme.typography.displaySmall.copy(
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = if (isLatinText(displayTitle)) JetBrainsMonoFontFamily else null,
                                    textDirection = if (isLatinText(displayTitle)) TextDirection.Ltr else TextDirection.Unspecified
                                ),
                                color = MaterialTheme.colorScheme.onBackground,
                                textAlign = TextAlign.Center
                            )

                            Spacer(modifier = Modifier.height(6.dp))

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                val year = itemDetail?.year?.takeIf { it.isNotBlank() }
                                Text(
                                    text = year ?: "مجهول",
                                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontFamily = if (isLatinText(year ?: "")) JetBrainsMonoFontFamily else null,
                                        textDirection = if (isLatinText(year ?: "")) TextDirection.Ltr else TextDirection.Unspecified
                                    )
                                )
                                Text(
                                    text = "•",
                                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = AriaIcons.Star,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.tertiary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = formatRating(itemDetail?.rating ?: 0.0),
                                        color = MaterialTheme.colorScheme.onBackground,
                                        fontWeight = FontWeight.Bold,
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontFamily = JetBrainsMonoFontFamily,
                                            textDirection = TextDirection.Ltr
                                        )
                                    )
                                }
                                Text(
                                    text = "•",
                                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                                )
                                if (isTv) {
                                    val s = itemDetail?.seasonsCount?.takeIf { it > 0 } ?: videoLinks.map { it.season }.distinct().size
                                    Text(
                                        text = com.aria.stream.utils.ArabicPlural.seasons(s),
                                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                } else {
                                    val seconds = itemDetail?.durationSeconds ?: 0
                                    Text(
                                        text = com.aria.stream.utils.ArabicPlural.minutes(seconds / 60),
                                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(16.dp))

                            val genres = itemDetail?.genre ?: emptyList()
                            if (genres.isNotEmpty()) {
                                LazyRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End)
                                ) {
                                    items(genres) { genre ->
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f), RoundedCornerShape(8.dp))
                                                .background(MaterialTheme.colorScheme.surface)
                                                .padding(horizontal = 10.dp, vertical = 4.dp)
                                        ) {
                                            Text(
                                                text = genre,
                                                color = MaterialTheme.colorScheme.primary,
                                                style = MaterialTheme.typography.bodySmall.copy(
                                                    fontWeight = FontWeight.Medium,
                                                    fontFamily = if (isLatinText(genre)) JetBrainsMonoFontFamily else null,
                                                    textDirection = if (isLatinText(genre)) TextDirection.Ltr else TextDirection.Unspecified
                                                )
                                            )
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(20.dp))
                            }

                            if (isTv) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Button(
                                        onClick = {
                                            val firstEpisode = videoLinks
                                                .filter { it.season == selectedSeason }
                                                .minByOrNull { it.episode }?.episode
                                                ?: videoLinks.minByOrNull { it.episode }?.episode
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
                                                    seasonLinksError ?: "MovieBox: مفيش حلقات متاحة للمشاهدة",
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            }
                                        },
                                        modifier = Modifier.weight(1.5f).height(52.dp),
                                        shape = RoundedCornerShape(14.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(imageVector = AriaIcons.PlayCircle, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary)
                                            Text("مشاهدة الآن", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                        }
                                    }

                                    IconButton(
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

                                    Box(
                                        modifier = Modifier
                                            .size(52.dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(if (isFavorited) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                                            .combinedClickable(
                                                onClick = {
                                                    viewModel.toggleWatchlist(
                                                        id = mbWatchlistId, title = displayTitle,
                                                        posterPath = displayPoster,
                                                        mediaType = "tv",
                                                        rating = itemDetail?.rating ?: 0.0
                                                    )
                                                },
                                                onLongClick = {}
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = if (isFavorited) AriaIcons.BookmarkFilled else AriaIcons.Bookmark,
                                            contentDescription = "قائمتي",
                                            tint = if (isFavorited) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onBackground
                                        )
                                    }
                                }
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Button(
                                        onClick = {
                                            if (videoLinks.isNotEmpty()) onPlayClick(subjectId, displayTitle, 0, 0)
                                            else Toast.makeText(appContext, "لا توجد روابط للمشاهدة", Toast.LENGTH_SHORT).show()
                                        },
                                        modifier = Modifier.weight(1.5f).height(52.dp),
                                        shape = RoundedCornerShape(14.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(imageVector = AriaIcons.PlayCircle, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary)
                                            Text("مشاهدة الآن", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                        }
                                    }

                                    Box(
                                        modifier = Modifier
                                            .size(52.dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant)
                                            .combinedClickable(
                                                onClick = {
                                                    viewModel.toggleWatchlist(
                                                        id = mbWatchlistId, title = displayTitle,
                                                        posterPath = displayPoster,
                                                        mediaType = "movie",
                                                        rating = itemDetail?.rating ?: 0.0
                                                    )
                                                },
                                                onLongClick = {}
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = if (isFavorited) AriaIcons.BookmarkFilled else AriaIcons.Bookmark,
                                            contentDescription = "قائمتي",
                                            tint = if (isFavorited) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground
                                        )
                                    }

                                    IconButton(
                                        onClick = {
                                            pendingDownloadSeason = 0
                                            pendingDownloadEpisode = 0
                                            showMovieBoxSheet = true
                                        },
                                        modifier = Modifier.size(52.dp).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceVariant)
                                    ) {
                                        Icon(imageVector = AriaIcons.ArrowDownCircle, contentDescription = "تنزيل المشاهدة أوفلاين", tint = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(24.dp))

                            val desc = itemDetail?.description?.takeIf { it.isNotBlank() }
                            if (desc != null) {
                                Text(
                                    text = if (isTv) "قصة المسلسل" else "قصة الفيلم",
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    textAlign = TextAlign.Right,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = desc,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        lineHeight = 22.sp,
                                        fontFamily = if (isLatinText(desc)) JetBrainsMonoFontFamily else null,
                                        textDirection = if (isLatinText(desc)) TextDirection.Ltr else TextDirection.Unspecified
                                    ),
                                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.8f),
                                    textAlign = if (isLatinText(desc)) TextAlign.Left else TextAlign.Right,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(modifier = Modifier.height(24.dp))
                            }

                            if (isTv && videoLinks.isNotEmpty()) {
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
                                                    .clickable { selectedSeason = s }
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

                                if (seasonLinksLoading) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 18.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(22.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                                val seasonErrorNow = seasonLinksError
                                if (!seasonLinksLoading && seasonErrorNow != null) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = seasonErrorNow,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                                            modifier = Modifier.weight(1f)
                                        )
                                        androidx.compose.material3.TextButton(onClick = { seasonRetryTick++ }) {
                                            Text(text = "إعادة المحاولة", style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                }
                                val seasonLinks = seasonLinkCache[selectedSeason]
                                    ?: videoLinks.filter { it.season == selectedSeason }
                                val episodes = remember(seasonLinks) {
                                    seasonLinks.groupBy { it.episode }.toSortedMap()
                                }
                                // Ten at a time, appended on demand (weak connections).
                                var visibleEpisodeCount by remember(selectedSeason) { mutableIntStateOf(10) }

                                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    episodes.entries.take(visibleEpisodeCount).forEach { (episodeNum, files) ->
                                        val file = files.firstOrNull() ?: return@forEach
                                        val epHasSubtitle = remember(episodeNum, subtitleDownloads) {
                                            subtitleDownloads.any { sub ->
                                                sub.tmdbId == subjectId && sub.season == selectedSeason && sub.episode == episodeNum
                                            }
                                        }
                                        MovieBoxEpisodeRowCard(
                                            episodeNumber = episodeNum,
                                            hasSubtitle = epHasSubtitle,
                                            onClick = {
                                                pendingDownloadSeason = selectedSeason
                                                pendingDownloadEpisode = episodeNum
                                                showMovieBoxSheet = true
                                            },
                                            onPlayClick = {
                                                onPlayClick(
                                                    subjectId,
                                                    "$displayTitle - S${selectedSeason}E$episodeNum",
                                                    selectedSeason,
                                                    episodeNum
                                                )
                                            },
                                            onLongClick = {
                                                val allSubs = videoLinks.flatMap { it.allSubtitles }.distinctBy { it.languageCode }
                                                if (allSubs.isNotEmpty()) {
                                                    subtitleFiles = allSubs
                                                    showSubtitleSheet = true
                                                } else {
                                                    Toast.makeText(appContext, "لا توجد ترجمات متوفرة", Toast.LENGTH_SHORT).show()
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
                                            .clickable { visibleEpisodeCount += 10 }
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
                            } else if (videoLinks.isEmpty() && !isLoading) {
                                Text(
                                    text = seasonLinksError ?: "MovieBox: مفيش روابط تنزيل متاحة.",
                                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth().padding(32.dp)
                                )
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
                                            "mb_${item.subjectId}",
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
                initialLinks = if (isTv && pendingDownloadEpisode > 10) null else videoLinks.takeIf { it.isNotEmpty() },
                onDownloadClick = { url, quality, s, ep, still, headers ->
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
                        customHeaders = headers
                    )
                    showMovieBoxSheet = false
                }
            )
        }

        if (showSubtitleSheet && subtitleFiles.isNotEmpty()) {
            ModalBottomSheet(
                onDismissRequest = { showSubtitleSheet = false },
                containerColor = MaterialTheme.colorScheme.surface
            ) {
                Column(Modifier.fillMaxWidth().padding(24.dp)) {
                    Text("الترجمات المتوفرة", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Spacer(Modifier.height(16.dp))
                    subtitleFiles.forEach { sub ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable {
                                Toast.makeText(appContext, "رابط الترجمة: ${sub.url}", Toast.LENGTH_LONG).show()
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
    onClick: () -> Unit,
    onPlayClick: (() -> Unit)? = null,
    onLongClick: () -> Unit
) {
    EpisodeRowBase(
        onClick = onClick,
        onLongClick = onLongClick,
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
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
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
        if (onPlayClick != null) {
            Button(
                onClick = onPlayClick,
                modifier = Modifier.height(48.dp).width(56.dp),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(0.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                )
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = "تشغيل الحلقة",
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
        }
        Button(
            onClick = onClick,
            modifier = Modifier.height(48.dp).width(56.dp),
            shape = RoundedCornerShape(12.dp),
            contentPadding = PaddingValues(0.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                contentColor = MaterialTheme.colorScheme.primary
            )
        ) {
            Icon(imageVector = AriaIcons.ArrowDownCircle, contentDescription = "تنزيل حلقة", modifier = Modifier.size(18.dp))
        }
    }
}

