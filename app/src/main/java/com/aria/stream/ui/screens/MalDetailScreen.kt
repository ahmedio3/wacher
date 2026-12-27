package com.aria.stream.ui.screens

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aria.stream.extensions.ExtensionDetailItem
import com.aria.stream.extensions.ExtensionHost
import com.aria.stream.extensions.ExtensionProviderInfo
import com.aria.stream.extensions.ExtensionSearchItem
import com.aria.stream.mal.MalAnime
import com.aria.stream.mal.MalClient
import com.aria.stream.mal.MalEpisode
import com.aria.stream.mal.MalMatchStore
import com.aria.stream.mal.MalMatching
import com.aria.stream.mal.MalOrderKind
import com.aria.stream.mal.MalProviderMatch
import com.aria.stream.mal.MalWatchOrder
import com.aria.stream.ui.components.AriaIconButton
import com.aria.stream.ui.components.AriaIcons
import com.aria.stream.ui.components.MenuDismissLayer
import com.aria.stream.ui.components.ShowShareSheet
import com.aria.stream.ui.components.shareShowUrl
import com.aria.stream.ui.components.AriaOutlinedButton
import com.aria.stream.ui.components.AriaSheet
import com.aria.stream.ui.components.EpisodeRowBase
import com.aria.stream.ui.components.EpisodeThumb
import com.aria.stream.ui.components.WatchedProgressOverlay
import com.aria.stream.ui.components.detail.DetailActionCapsule
import com.aria.stream.ui.components.detail.DetailBackButton
import com.aria.stream.ui.components.detail.DetailLikeAction
import com.aria.stream.ui.components.detail.DownloadQualitySheet
import com.aria.stream.ui.components.detail.EpisodeStateBadges
import com.aria.stream.ui.components.detail.DetailHeader
import com.aria.stream.ui.components.detail.DetailOverviewSection
import com.aria.stream.ui.components.detail.DetailPrimaryActionButton
import com.aria.stream.ui.components.detail.DetailSkeleton
import com.aria.stream.ui.components.detail.ErrorContent
import com.aria.stream.ui.components.detail.ResumeDirection
import com.aria.stream.ui.components.detail.ResumeEpisodeButton
import com.aria.stream.ui.components.detail.ResumePlacement
import com.aria.stream.ui.components.detail.resumePlacement
import com.aria.stream.ui.components.pressClickable
import com.aria.stream.ui.theme.JetBrainsMonoFontFamily
import com.aria.stream.ui.viewmodel.MovieViewModel
import com.aria.stream.utils.ArabicPlural
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch

/**
 * MAL detail page: the anime catalog entry with MAL's own episode
 * order. Entering an episode offers only the installed anime
 * extensions as sources, matched by title,
 * with a manual pick (saved) whenever the match is not confident.
 */
@Composable
fun MalDetailScreen(
    malId: Int,
    titleParams: String = "",
    posterParams: String = "",
    viewModel: MovieViewModel,
    onBackClick: () -> Unit,
    onPlayClick: (mediaId: String, title: String, localFilePath: String) -> Unit,
    onOpenExtensions: () -> Unit,
    onOpenWatchOrder: (Int) -> Unit = {},
    onViewImage: (String, String, String) -> Unit = { _, _, _ -> },
) {
    val context = LocalContext.current
    val providers by ExtensionHost.providers.collectAsStateWithLifecycle()
    val installed by ExtensionHost.installed.collectAsStateWithLifecycle()

    var anime by remember(malId) { mutableStateOf<MalAnime?>(null) }
    var episodes by remember(malId) { mutableStateOf<List<MalEpisode>>(emptyList()) }
    var isLoading by remember(malId) { mutableStateOf(true) }
    var errorMessage by remember(malId) { mutableStateOf<String?>(null) }
    var retryTrigger by remember { mutableIntStateOf(0) }
    // Saveable, so coming back from the player lands where he left the
    // page (scroll and how many episodes were drawn), like TMDB.
    var visibleCount by rememberSaveable(malId) { mutableIntStateOf(30) }
    val listState = rememberSaveable(
        malId, saver = androidx.compose.foundation.lazy.LazyListState.Saver
    ) { androidx.compose.foundation.lazy.LazyListState() }
    var menuExpanded by remember { mutableStateOf(false) }
    BackHandler(enabled = menuExpanded) { menuExpanded = false }
    var showShareSheet by remember { mutableStateOf(false) }
    val continueWatching by viewModel.continueWatching.collectAsStateWithLifecycle()
    val downloads by viewModel.downloads.collectAsStateWithLifecycle(
        initialValue = emptyList()
    )
    val subtitleDownloads by viewModel.subtitleDownloads
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val watchlistItems by viewModel.watchlist.collectAsStateWithLifecycle()

    // Watch order loads beside the page, never in front of it:
    // episodes and the play button do not wait for relations.
    var watchOrder by remember(malId) { mutableStateOf<MalWatchOrder?>(null) }
    var watchOrderSettled by remember(malId) { mutableStateOf(false) }
    LaunchedEffect(malId) {
        watchOrder = MalClient.watchOrder(context, malId).getOrNull()
        watchOrderSettled = true
    }
    // Wide cover beside the page, like the watch order: MAL has
    // none of its own, Kitsu's banner replaces the stretched
    // poster when it arrives, and nothing waits on it.
    var coverUrl by remember(malId) { mutableStateOf<String?>(null) }
    LaunchedEffect(malId) {
        coverUrl = MalClient.cover(malId)
    }
    // Episodes arrive on their own request; until they settle the
    // page reserves their place with skeletons, so a slow network
    // never reads as «no episodes» and rows never pop in.
    var episodesSettled by remember(malId) { mutableStateOf(false) }
    var episodesError by remember(malId) { mutableStateOf<String?>(null) }
    // Filler marks from the same animefillerlist source TMDB uses,
    // numbered across the whole series; the watch order supplies
    // how many episodes the earlier MAL entries hold, so a second
    // season's episode 1 is not read as the series' episode 1.
    var fillerByAbsolute by remember(malId) {
        mutableStateOf<Map<Int, String>>(emptyMap())
    }
    LaunchedEffect(anime?.malId) {
        val loadedAnime = anime ?: return@LaunchedEffect
        if (!loadedAnime.isMovie) {
            // The filler site indexes by English slug, MAL by
            // romaji: try every name the entry carries.
            for (title in loadedAnime.matchTitles) {
                val found = viewModel.fillerFor(-malId, title)
                if (found.isNotEmpty()) {
                    fillerByAbsolute = found
                    break
                }
            }
        }
    }
    val fillerOffset = remember(watchOrder) {
        val order = watchOrder ?: return@remember null
        if (order.kind != MalOrderKind.MAIN) {
            null
        } else if (order.currentIndex <= 0) {
            0
        } else {
            order.mainLine.take(order.currentIndex)
                .sumOf { it.episodes ?: 0 }
        }
    }

    LaunchedEffect(malId, retryTrigger) {
        isLoading = true
        episodesSettled = false
        episodesError = null
        errorMessage = null
        val detailDeferred = async { MalClient.detail(malId) }
        val episodesDeferred = async { MalClient.episodes(malId) }
        detailDeferred.await()
            .onSuccess { loaded ->
                anime = loaded
                viewModel.rememberPlaybackSource(
                    parentId = malParentId(malId),
                    title = loaded.title,
                    posterPath = loaded.posterUrl.orEmpty(),
                    isMovieBox = false
                )
                com.aria.stream.data.local.WorkRefStore.putAsync(
                    context,
                    com.aria.stream.data.local.WorkRefEntity(
                        parentId = malParentId(malId),
                        kind = "mal",
                        malId = malId,
                        title = loaded.title,
                        posterUrl = loaded.posterUrl.orEmpty(),
                        mediaType = if (loaded.isMovie) "movie" else "tv"
                    )
                )
                viewModel.recordRecentView(
                    com.aria.stream.data.local.RecentViewedItem(
                        id = malParentId(malId),
                        title = loaded.title,
                        posterPath = loaded.posterUrl.orEmpty(),
                        mediaType = if (loaded.isMovie) "movie" else "tv",
                        year = loaded.year?.toString().orEmpty(),
                        rating = loaded.score ?: 0.0,
                        isMovieBox = false
                    )
                )
            }
            .onFailure { errorMessage = MalClient.errorMessage(it) }
        episodesDeferred.await()
            .onSuccess { episodes = it }
            .onFailure { episodesError = MalClient.errorMessage(it) }
        episodesSettled = true
        isLoading = false
    }

    val loaded = anime
    // MAL lists episodes itself; when its episode endpoint is empty
    // (some movies, unannounced runs) the known count still gives a
    // numbered list, and a movie is one entry.
    val shownEpisodes = remember(loaded, episodes) {
        when {
            loaded == null -> emptyList()
            loaded.isMovie -> listOf(
                MalEpisode(1, loaded.titleEnglish ?: loaded.title, null, null)
            )
            episodes.isNotEmpty() -> episodes
            (loaded.episodes ?: 0) > 0 -> (1..loaded.episodes!!).map {
                MalEpisode(it, null, null, null)
            }
            else -> emptyList()
        }
    }

    // Where he stopped on this work, if anywhere: the primary button
    // continues that episode (through the source sheet, never an
    // automatic source), its row is tinted and badged, and the drawn
    // window grows to include it.
    val resumeItem = remember(continueWatching, malId) {
        continueWatching.firstOrNull { it.parentId == malParentId(malId) }
    }
    val resumeEpisode = resumeItem?.episode?.takeIf { it > 0 }
    LaunchedEffect(resumeEpisode, shownEpisodes) {
        val index = shownEpisodes.indexOfFirst { it.number == resumeEpisode }
        if (index >= visibleCount) visibleCount = index + 30
    }
    // Where the resume row sits relative to the screen, for the
    // floating button, the same contract as the TMDB page: hidden
    // while the row is on screen, arrow facing it otherwise. The
    // LazyColumn layout info is the measure — header and
    // episodes-head are the two rows above the episodes — and the
    // placement only republishes when it actually changes, so
    // scrolling does not recompose the page.
    val resumeIndex = shownEpisodes.indexOfFirst { it.number == resumeEpisode }
    var resumeRowPlacement by remember(malId) {
        mutableStateOf<ResumePlacement?>(null)
    }
    var resumeLoading by remember(malId) { mutableStateOf(false) }
    val resumeScope = rememberCoroutineScope()
    LaunchedEffect(resumeIndex) {
        if (resumeIndex < 0) {
            resumeRowPlacement = null
            return@LaunchedEffect
        }
        val itemIndex = resumeIndex + 2
        var wasOnScreen = false
        snapshotFlow { listState.layoutInfo }.collect { info ->
            val visibleRow = info.visibleItemsInfo
                .firstOrNull { it.index == itemIndex }
            val placement = when {
                info.visibleItemsInfo.isEmpty() -> null
                visibleRow != null -> resumePlacement(
                    resumeSeason = 1,
                    selectedSeason = 1,
                    rowTop = visibleRow.offset.toFloat(),
                    rowHeight = visibleRow.size.toFloat(),
                    viewportTop = info.viewportStartOffset.toFloat(),
                    viewportBottom = info.viewportEndOffset.toFloat(),
                    wasOnScreen = wasOnScreen
                )
                else -> resumePlacement(
                    resumeSeason = 1,
                    selectedSeason = 1,
                    rowTop = null,
                    rowHeight = 0f,
                    viewportTop = 0f,
                    viewportBottom = 0f,
                    beyondWindow = if (
                        itemIndex < info.visibleItemsInfo.first().index
                    ) {
                        ResumeDirection.Up
                    } else {
                        ResumeDirection.Down
                    }
                )
            }
            if (placement != null) {
                wasOnScreen = placement.rowOnScreen
                resumeRowPlacement = placement
            }
        }
    }
    fun downloadedFile(episodeNumber: Int) = downloads.firstOrNull {
        it.mediaId == malParentId(malId) && it.season == 1 &&
            it.episode == episodeNumber && it.status == "completed" &&
            it.localFilePath.isNotBlank()
    }
    fun hasSubtitle(episodeNumber: Int): Boolean = subtitleDownloads.any {
        (it.tmdbId == malParentId(malId) && it.season == 1 &&
            it.episode == episodeNumber) ||
            it.mediaId == "${malParentId(malId)}-s1-e$episodeNumber"
    }
    fun saveWorkRef() {
        com.aria.stream.data.local.WorkRefStore.putAsync(
            context,
            com.aria.stream.data.local.WorkRefEntity(
                parentId = malParentId(malId),
                kind = "mal",
                malId = malId,
                title = loaded?.title ?: titleParams,
                posterUrl = loaded?.posterUrl ?: posterParams,
                mediaType = if (loaded?.isMovie == true) "movie" else "tv"
            )
        )
    }

    // Anime sources only, the same list the player's source slot
    // offers (see MalMatching.animeProviders).
    val animeProviders = remember(providers) {
        MalMatching.animeProviders(providers)
    }
    fun labelFor(provider: ExtensionProviderInfo): String {
        val siblings = providers.count {
            it.extensionInternalName == provider.extensionInternalName
        }
        return if (siblings > 1) provider.providerName
        else installed.firstOrNull {
            it.internalName == provider.extensionInternalName
        }?.name ?: provider.providerName
    }

    var sourceEpisode by remember { mutableStateOf<MalEpisode?>(null) }

    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 44.dp)
        ) {
            when {
                isLoading && loaded == null -> item(key = "skeleton") { DetailSkeleton() }
                errorMessage != null && loaded == null -> item(key = "error") {
                    Spacer(modifier = Modifier.height(120.dp))
                    ErrorContent(errorMessage!!, onRetry = { retryTrigger++ })
                }
                loaded != null -> {
                    item(key = "header") {
                        DetailHeader(
                            backdropUrl = coverUrl ?: loaded.backdropUrl
                                ?: loaded.posterUrl ?: posterParams,
                            title = loaded.title.ifBlank { titleParams },
                            year = loaded.year?.toString(),
                            rating = loaded.score ?: 0.0,
                            metaText = malMetaText(loaded, shownEpisodes.size),
                            genres = loaded.genres,
                            backdropHeight = 264.dp,
                            centerPosterUrl = loaded.posterUrl ?: posterParams,
                            genresCentered = false
                        ) {
                            // The English name with the facts that
                            // belong to it — status, studio, episode
                            // length — in two centred lines that wrap
                            // instead of truncating. The badges row
                            // above stays year, score and episode
                            // count only, like TMDB's.
                            val english = loaded.titleEnglish?.takeIf {
                                it.isNotBlank() &&
                                    !it.equals(loaded.title, ignoreCase = true)
                            }
                            // The studio rides beside the English
                            // name, one Latin line; mixing it into
                            // the Arabic facts line unbalanced both.
                            val englishLine = listOfNotNull(
                                english,
                                loaded.studios.firstOrNull()
                            ).joinToString(" • ").ifBlank { null }
                            val detailLine = malDetailLine(loaded)
                            if (englishLine != null || detailLine != null) {
                                if (englishLine != null) {
                                    Text(
                                        text = englishLine,
                                        fontSize = 13.sp,
                                        color = MaterialTheme.colorScheme.onBackground
                                            .copy(alpha = 0.65f),
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                if (detailLine != null) {
                                    if (englishLine != null) {
                                        Spacer(modifier = Modifier.height(4.dp))
                                    }
                                    Text(
                                        text = detailLine,
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onBackground
                                            .copy(alpha = 0.65f),
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                Spacer(modifier = Modifier.height(12.dp))
                            }
                            if (shownEpisodes.isEmpty() &&
                                !episodesSettled && !loaded.isMovie
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(52.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(
                                            com.aria.stream.ui.components
                                                .shimmerBrush()
                                        )
                                )
                            }
                            if (shownEpisodes.isNotEmpty() &&
                                (episodesSettled || loaded.isMovie)
                            ) {
                                val resume = shownEpisodes.firstOrNull {
                                    it.number == resumeEpisode
                                }
                                val primaryTarget = resume
                                    ?: shownEpisodes.first()
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    DetailPrimaryActionButton(
                                        text = when {
                                            resume != null && !loaded.isMovie ->
                                                "أكمل الحلقة ${resume.number}"
                                            // A film's resume row carries
                                            // no episode number, so the
                                            // row itself is the signal.
                                            loaded.isMovie &&
                                                resumeItem != null ->
                                                "أكمل الفيلم"
                                            loaded.isMovie -> "مشاهدة الفيلم"
                                            else -> "مشاهدة الحلقة الأولى"
                                        },
                                        icon = AriaIcons.PlayCircle,
                                        onClick = {
                                            // Like an episode row: a
                                            // downloaded target plays its
                                            // file at once (a film is
                                            // episode 1 on disk), anything
                                            // else asks for a source.
                                            val local = downloadedFile(
                                                primaryTarget.number
                                            )
                                            if (local != null) {
                                                onPlayClick(
                                                    ExtensionHost.mediaIdFor(
                                                        malParentId(malId),
                                                        1,
                                                        primaryTarget.number,
                                                        isTv = !loaded.isMovie
                                                    ),
                                                    if (loaded.isMovie) {
                                                        loaded.title
                                                    } else {
                                                        "${loaded.title} - الحلقة ${primaryTarget.number}"
                                                    },
                                                    local.localFilePath
                                                )
                                            } else {
                                                sourceEpisode = primaryTarget
                                            }
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                    DetailLikeAction(
                                        workId = malParentId(malId),
                                        mediaType = if (loaded.isMovie) {
                                            "movie"
                                        } else {
                                            "tv"
                                        },
                                        title = loaded.title,
                                        posterPath = loaded.posterUrl.orEmpty(),
                                        viewModel = viewModel
                                    )
                                }
                            }
                            if (!watchOrderSettled) {
                                Spacer(modifier = Modifier.height(14.dp))
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(
                                            com.aria.stream.ui.components
                                                .shimmerBrush()
                                        )
                                )
                            } else {
                                watchOrder?.takeIf { it.hasOrder }
                                    ?.let { order ->
                                        Spacer(
                                            modifier = Modifier.height(14.dp)
                                        )
                                        WatchOrderIndicator(
                                            order = order,
                                            onClick = {
                                                onOpenWatchOrder(malId)
                                            },
                                        )
                                    }
                            }
                            loaded.synopsis?.let { synopsis ->
                                Spacer(modifier = Modifier.height(24.dp))
                                DetailOverviewSection(
                                    title = "القصة",
                                    overview = synopsis,
                                    emptyText = synopsis
                                )
                            }
                        }
                    }
                    if (!loaded.isMovie) {
                        item(key = "episodes-head") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp)
                            ) {
                                Spacer(modifier = Modifier.height(24.dp))
                                Text(
                                    text = "الحلقات",
                                    style = MaterialTheme.typography.titleMedium
                                        .copy(fontWeight = FontWeight.Bold)
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                if (episodesError != null && episodesSettled) {
                                    Text(
                                        text = "تعذر تحميل الحلقات: ${episodesError.orEmpty()}",
                                        fontSize = 13.sp,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                    Text(
                                        text = "إعادة المحاولة",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier
                                            .heightIn(min = 44.dp)
                                            .pressClickable { retryTrigger++ }
                                            .padding(vertical = 10.dp)
                                    )
                                } else if (shownEpisodes.isEmpty() && episodesSettled) {
                                    Text(
                                        text = "لم يعلن MAL حلقات لهذا العمل بعد",
                                        fontSize = 13.sp,
                                        color = MaterialTheme.colorScheme.onBackground
                                            .copy(alpha = 0.65f)
                                    )
                                }
                            }
                        }
                        if (!episodesSettled) {
                            items(5, key = { "mal-ep-skeleton-$it" }) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(
                                            horizontal = 20.dp,
                                            vertical = 6.dp
                                        ),
                                    horizontalArrangement =
                                        Arrangement.spacedBy(12.dp),
                                    verticalAlignment =
                                        Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(width = 100.dp, height = 64.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(
                                                com.aria.stream.ui.components
                                                    .shimmerBrush()
                                            )
                                    )
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement =
                                            Arrangement.spacedBy(8.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth(0.7f)
                                                .height(14.dp)
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(
                                                    com.aria.stream.ui
                                                        .components
                                                        .shimmerBrush()
                                                )
                                        )
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth(0.4f)
                                                .height(11.dp)
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(
                                                    com.aria.stream.ui
                                                        .components
                                                        .shimmerBrush()
                                                )
                                        )
                                    }
                                }
                            }
                        }
                        items(
                            if (episodesSettled) {
                                shownEpisodes.take(visibleCount)
                            } else {
                                emptyList()
                            },
                            key = { "mal-ep-${it.number}" }
                        ) { episode ->
                            val isResume = episode.number == resumeEpisode
                            val local = downloadedFile(episode.number)
                            Box(
                                modifier = Modifier
                                    .padding(horizontal = 14.dp, vertical = 2.dp)
                                    .then(
                                        if (isResume) {
                                            Modifier
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(
                                                    MaterialTheme.colorScheme.primary
                                                        .copy(alpha = 0.10f)
                                                )
                                        } else {
                                            Modifier
                                        }
                                    )
                            ) {
                            EpisodeRowBase(
                                onClick = {
                                    // A downloaded episode plays its file;
                                    // anything else asks for a source.
                                    if (local != null) {
                                        onPlayClick(
                                            "${malParentId(malId)}-s1-e${episode.number}",
                                            "${loaded.title} - الحلقة ${episode.number}",
                                            local.localFilePath
                                        )
                                    } else {
                                        sourceEpisode = episode
                                    }
                                },
                                modifier = Modifier.padding(
                                    horizontal = 6.dp, vertical = 6.dp
                                )
                            ) {
                                // Kitsu's real still for this
                                // episode; when it has none, a clean
                                // number placeholder — never the
                                // work's poster repeated down the list.
                                EpisodeThumb(
                                    raw = episode.thumbnailUrl.orEmpty(),
                                    placeholder = {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .background(
                                                    MaterialTheme.colorScheme
                                                        .primary
                                                        .copy(alpha = 0.10f)
                                                ),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = episode.number.toString(),
                                                fontFamily = JetBrainsMonoFontFamily,
                                                fontSize = 20.sp,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme
                                                    .primary
                                            )
                                        }
                                    },
                                    overlay = {
                                        // How far he got, on the still
                                        // itself with the history card's
                                        // shared overlay — no bar under
                                        // the row.
                                        if (isResume && resumeItem != null) {
                                            WatchedProgressOverlay(
                                                positionMs = resumeItem.positionMs,
                                                durationMs = resumeItem.durationMs,
                                                barHeight = 5.dp,
                                                pillFontSize = 8.sp,
                                                pillInset = 6.dp,
                                                pillBottom = 9.dp,
                                                pillHorizontalPadding = 5.dp
                                            )
                                        }
                                    }
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    val episodeTitle = episode.title
                                        ?.takeIf { it.isNotBlank() }
                                    Text(
                                        text = episodeTitle
                                            ?: "الحلقة ${episode.number}",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onBackground,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    malEpisodeSubtitle(
                                        episode,
                                        titleShown = episodeTitle != null,
                                        fillerKind = fillerOffset?.let {
                                            fillerByAbsolute[
                                                it + episode.number
                                            ]
                                        }
                                    )?.let { subtitle ->
                                        Text(
                                            text = subtitle,
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme
                                                .onBackground
                                                .copy(alpha = 0.65f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    EpisodeStateBadges(
                                        isDownloaded = local != null,
                                        hasSubtitle = hasSubtitle(episode.number),
                                        modifier = Modifier.padding(top = 4.dp)
                                    )
                                }
                                Icon(
                                    imageVector = AriaIcons.PlayCircle,
                                    contentDescription = "اختيار مصدر الحلقة",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                            }
                        }
                        if (visibleCount < shownEpisodes.size) {
                            item(key = "more-episodes") {
                                AriaOutlinedButton(
                                    onClick = { visibleCount += 30 },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp, vertical = 8.dp)
                                        .height(48.dp)
                                ) {
                                    Text(
                                        text = "عرض المزيد (" +
                                            ArabicPlural.episodes(
                                                shownEpisodes.size - visibleCount
                                            ) + ")",
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        DetailBackButton(
            onClick = onBackClick,
            modifier = Modifier
                .align(Alignment.TopStart)
                .zIndex(1f)
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp)
        )
        if (menuExpanded) {
            MenuDismissLayer(
                onDismiss = { menuExpanded = false },
                modifier = Modifier.zIndex(0.5f)
            )
        }
        // The real floating capsule, same as TMDB: share (positive MAL
        // ids only — a Kitsu-only work has no MAL page to share), my
        // list with the status long press, and poster/backdrop in the
        // dots menu (MAL's cover is its poster). No subtitle button:
        // MAL episodes play through the anime extensions, which bring
        // their own subtitles.
        DetailActionCapsule(
            expanded = menuExpanded,
            onExpandedChange = { menuExpanded = it },
            viewModel = viewModel,
            isInMyList = watchlistItems.any { it.id == malParentId(malId) },
            onToggleMyList = {
                saveWorkRef()
                viewModel.toggleWatchlist(
                    id = malParentId(malId),
                    title = loaded?.title ?: titleParams,
                    posterPath = loaded?.posterUrl ?: posterParams,
                    mediaType = if (loaded?.isMovie == true) "movie" else "tv",
                    rating = loaded?.score ?: 0.0
                )
            },
            onSaveWithStatus = { status ->
                saveWorkRef()
                viewModel.saveToWatchlistWithStatus(
                    malParentId(malId),
                    loaded?.title ?: titleParams,
                    loaded?.posterUrl ?: posterParams,
                    if (loaded?.isMovie == true) "movie" else "tv",
                    loaded?.score ?: 0.0,
                    status
                )
            },
            onShare = if (malId > 0) {
                { showShareSheet = true }
            } else {
                null
            },
            posterUrl = loaded?.posterUrl ?: posterParams,
            backdropUrl = coverUrl ?: loaded?.backdropUrl
                ?: loaded?.posterUrl ?: posterParams,
            imageTitle = loaded?.title ?: titleParams,
            onViewImage = onViewImage,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .zIndex(1f)
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp)
        )
        // Out of sight is exactly when it is useful, like TMDB: one
        // tap scrolls to the episode he stopped on. It hides while
        // that row is on screen and its arrow faces the row.
        if (loaded != null && !loaded.isMovie && resumeIndex >= 0) {
            ResumeEpisodeButton(
                visible = resumeLoading ||
                    resumeRowPlacement?.rowOnScreen == false,
                direction = resumeRowPlacement?.direction
                    ?: ResumeDirection.Down,
                loading = resumeLoading,
                onClick = {
                    if (!resumeLoading) {
                        resumeLoading = true
                        resumeScope.launch {
                            try {
                                if (resumeIndex >= visibleCount) {
                                    visibleCount = resumeIndex + 30
                                    kotlinx.coroutines.delay(80)
                                }
                                val info = listState.layoutInfo
                                val viewport = info.viewportEndOffset -
                                    info.viewportStartOffset
                                // Land the row a third down the
                                // screen, clear of the floating
                                // controls above and this button below.
                                listState.animateScrollToItem(
                                    resumeIndex + 2,
                                    scrollOffset = -viewport / 3
                                )
                            } finally {
                                resumeLoading = false
                            }
                        }
                    }
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .zIndex(2f)
                    .navigationBarsPadding()
                    .padding(bottom = 18.dp)
            )
        }
    }

    val episode = sourceEpisode
    if (loaded != null && episode != null) {
        MalSourceSheet(
            anime = loaded,
            episode = episode,
            providers = animeProviders,
            labelFor = ::labelFor,
            onDismiss = { sourceEpisode = null },
            onOpenExtensions = {
                sourceEpisode = null
                onOpenExtensions()
            },
            onPlay = { mediaId, playTitle ->
                sourceEpisode = null
                onPlayClick(mediaId, playTitle, "")
            },
            viewModel = viewModel,
        )
    }

    if (malId > 0) {
        ShowShareSheet(
            visible = showShareSheet,
            title = loaded?.title ?: titleParams,
            id = malId.toString(),
            mediaType = "mal",
            onDismiss = { showShareSheet = false },
            onNativeShare = { url ->
                shareShowUrl(context, loaded?.title ?: titleParams, url)
                showShareSheet = false
            }
        )
    }
}

/** Work identity for MAL titles; ext_ prefix rides the player path. */
fun malParentId(malId: Int): String = "ext_mal$malId"

// ------------------------------------------------------------ source sheet

private sealed interface ProviderState {
    data object Checking : ProviderState
    data class Matched(
        val match: MalProviderMatch,
        val detail: ExtensionDetailItem,
    ) : ProviderState

    data class Ambiguous(
        val candidates: List<ExtensionSearchItem>,
    ) : ProviderState

    data object NotFound : ProviderState
    data class EpisodeMissing(
        val match: MalProviderMatch,
        val available: Int,
    ) : ProviderState

    data class Failed(val message: String) : ProviderState
}

@Composable
private fun MalSourceSheet(
    anime: MalAnime,
    episode: MalEpisode,
    providers: List<ExtensionProviderInfo>,
    labelFor: (ExtensionProviderInfo) -> String,
    onDismiss: () -> Unit,
    onOpenExtensions: () -> Unit,
    onPlay: (mediaId: String, title: String) -> Unit,
    viewModel: MovieViewModel,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val manager = remember { ExtensionHost.manager(context) }
    val states = remember(anime.malId, episode.number) {
        mutableStateMapOf<String, ProviderState>()
    }
    var resolvingProvider by remember { mutableStateOf<String?>(null) }
    var manualFor by remember { mutableStateOf<ExtensionProviderInfo?>(null) }
    var manualCandidates by remember {
        mutableStateOf<List<ExtensionSearchItem>>(emptyList())
    }
    var manualLoading by remember { mutableStateOf(false) }
    var manualError by remember { mutableStateOf<String?>(null) }
    var downloadChoices by remember {
        mutableStateOf<Triple<ExtensionProviderInfo, ProviderState.Matched,
            List<com.aria.stream.data.remote.moviebox.models.VideoFile>>?>(null)
    }

    suspend fun verifyMatch(
        provider: ExtensionProviderInfo,
        match: MalProviderMatch,
    ): ProviderState {
        val detail = manager.loadDetail(provider.providerName, match.detailUrl)
            .getOrElse { return ProviderState.Failed(ExtensionHost.errorMessage(it)) }
        if (anime.isMovie) return ProviderState.Matched(match, detail)
        val picked = MalMatching.pickEpisode(detail.episodes, episode.number)
        return if (picked != null) {
            ProviderState.Matched(match, detail)
        } else {
            ProviderState.EpisodeMissing(
                match,
                MalMatching.orderedEpisodes(detail.episodes)
                    .maxOfOrNull { it.episode ?: 0 } ?: 0
            )
        }
    }

    suspend fun resolveProvider(provider: ExtensionProviderInfo) {
        states[provider.providerName] = ProviderState.Checking
        val saved = MalMatchStore.saved(context, anime.malId, provider.providerName)
        if (saved != null) {
            states[provider.providerName] = verifyMatch(provider, saved)
            return
        }
        // Romaji first, English second: providers index by one or
        // the other, and the second search only runs when the first
        // found nothing usable.
        var decision: MalMatching.Decision = MalMatching.Decision.NotFound
        var failure: Throwable? = null
        val queries = listOfNotNull(anime.title, anime.titleEnglish)
            .map { it.trim() }.filter { it.isNotBlank() }.distinct()
        for (query in queries) {
            val result = manager.search(provider.providerName, query)
            result.onSuccess { found ->
                decision = MalMatching.decide(anime, found.items)
            }.onFailure { failure = it }
            if (decision !is MalMatching.Decision.NotFound) break
            if (failure != null) break
        }
        states[provider.providerName] = when (val decided = decision) {
            is MalMatching.Decision.Confident -> {
                val match = MalProviderMatch(
                    providerName = provider.providerName,
                    detailUrl = decided.item.url,
                    providerTitle = decided.item.name,
                    manual = false,
                )
                // Saved only once the match proves itself: a detail
                // page that fails to load must not pin a guess that
                // every later open then trusts.
                val verified = verifyMatch(provider, match)
                if (verified is ProviderState.Matched ||
                    verified is ProviderState.EpisodeMissing
                ) {
                    MalMatchStore.save(context, anime.malId, match)
                }
                verified
            }
            is MalMatching.Decision.Ambiguous ->
                ProviderState.Ambiguous(decided.candidates)
            MalMatching.Decision.NotFound ->
                if (failure != null) {
                    ProviderState.Failed(ExtensionHost.errorMessage(failure))
                } else {
                    ProviderState.NotFound
                }
        }
    }

    LaunchedEffect(anime.malId, episode.number, providers) {
        providers.map { provider ->
            async { resolveProvider(provider) }
        }.awaitAll()
    }

    fun playFrom(
        provider: ExtensionProviderInfo,
        state: ProviderState.Matched,
        download: Boolean,
    ) {
        if (resolvingProvider != null) return
        resolvingProvider = provider.providerName
        scope.launch {
            val data = if (anime.isMovie) {
                state.detail.dataUrl ?: state.detail.url
            } else {
                MalMatching.pickEpisode(state.detail.episodes, episode.number)
                    ?.data
            }
            if (data.isNullOrBlank()) {
                Toast.makeText(
                    context,
                    "هذه الحلقة غير موجودة لدى ${labelFor(provider)}",
                    Toast.LENGTH_LONG
                ).show()
                resolvingProvider = null
                return@launch
            }
            manager.loadLinks(provider.providerName, data)
                .onSuccess { links ->
                    val files = links.streams
                        .map {
                            ExtensionHost.streamToVideoFile(
                                it, 1, episode.number
                            )
                        }
                        .sortedByDescending { it.resolution }
                    if (files.isEmpty()) {
                        Toast.makeText(
                            context,
                            "لم يُرجع ${labelFor(provider)} روابط تشغيل لهذه الحلقة",
                            Toast.LENGTH_LONG
                        ).show()
                    } else if (download) {
                        val downloadable = files.filter { it.streamType != "hls" }
                        if (downloadable.isEmpty()) {
                            Toast.makeText(
                                context,
                                "الروابط المتاحة بصيغة HLS فقط، والتنزيل لا يدعمها بعد",
                                Toast.LENGTH_LONG
                            ).show()
                        } else {
                            // The viewer picks the quality, same sheet
                            // as extension downloads — never a silent
                            // highest-quality grab.
                            downloadChoices = Triple(provider, state, downloadable)
                        }
                    } else {
                        val parentId = malParentId(anime.malId)
                        val mediaId = ExtensionHost.mediaIdFor(
                            parentId, 1, episode.number, isTv = !anime.isMovie
                        )
                        ExtensionHost.playbackSession =
                            ExtensionHost.PlaybackSession(
                                mediaId = mediaId,
                                parentId = parentId,
                                title = anime.title,
                                providerName = provider.providerName,
                                extensionLabel = labelFor(provider),
                                posterUrl = anime.posterUrl.orEmpty(),
                                season = 1,
                                episode = episode.number,
                                isTv = !anime.isMovie,
                                files = files,
                                subtitles = links.subtitles,
                                detailUrl = state.match.detailUrl,
                                // MAL order in the player tab too: the
                                // provider's episodes renumbered to
                                // this MAL entry's season.
                                episodes = MalMatching
                                    .orderedEpisodes(state.detail.episodes)
                                    .map { it.copy(season = 1) },
                                group = MalMatching.pickEpisode(
                                    state.detail.episodes, episode.number
                                )?.group,
                                malId = anime.malId,
                            ).also { ExtensionHost.rememberSession(context, it) }
                        onPlay(
                            mediaId,
                            if (anime.isMovie) anime.title
                            else "${anime.title} - الحلقة ${episode.number}"
                        )
                    }
                }
                .onFailure {
                    Toast.makeText(
                        context,
                        ExtensionHost.errorMessage(it),
                        Toast.LENGTH_LONG
                    ).show()
                }
            resolvingProvider = null
        }
    }

    fun startDownload(
        provider: ExtensionProviderInfo,
        state: ProviderState.Matched,
        file: com.aria.stream.data.remote.moviebox.models.VideoFile,
    ) {
        com.aria.stream.data.local.WorkRefStore.putAsync(
            context,
            com.aria.stream.data.local.WorkRefEntity(
                parentId = malParentId(anime.malId),
                kind = "mal",
                providerName = provider.providerName,
                detailUrl = state.match.detailUrl,
                malId = anime.malId,
                title = anime.title,
                posterUrl = anime.posterUrl.orEmpty(),
                mediaType = if (anime.isMovie) "movie" else "tv",
                lastProvider = provider.providerName,
                group = MalMatching.pickEpisode(
                    state.detail.episodes, episode.number
                )?.group.orEmpty(),
                extensionLabel = labelFor(provider),
                lastSeason = 1,
                lastEpisode = episode.number
            )
        )
        viewModel.requestDownload(
            mediaId = malParentId(anime.malId),
            title = anime.title,
            posterPath = anime.posterUrl.orEmpty(),
            stillPath = anime.posterUrl.orEmpty(),
            mediaType = if (anime.isMovie) "movie" else "tv",
            season = 1,
            episode = episode.number,
            quality = com.aria.stream.utils.QualityLabels
                .qualityText(file.sizeString, file.resolution)
                ?: "جودة غير محددة",
            customUrl = file.url,
            customHeaders = file.headers,
            source = ExtensionHost.downloadSourceFor(labelFor(provider)),
            expectedSizeBytes = file.size
        )
        Toast.makeText(context, "بدأ التنزيل", Toast.LENGTH_SHORT).show()
        onDismiss()
    }

    fun openManual(provider: ExtensionProviderInfo) {
        manualFor = provider
        manualError = null
        val state = states[provider.providerName]
        if (state is ProviderState.Ambiguous) {
            manualCandidates = state.candidates
            manualLoading = false
            return
        }
        manualCandidates = emptyList()
        manualLoading = true
        scope.launch {
            val found = mutableListOf<ExtensionSearchItem>()
            var failure: Throwable? = null
            val queries = listOfNotNull(anime.title, anime.titleEnglish)
                .map { it.trim() }.filter { it.isNotBlank() }.distinct()
            for (query in queries) {
                manager.search(provider.providerName, query)
                    .onSuccess { result ->
                        result.items.forEach { item ->
                            if (found.none { it.url == item.url }) found += item
                        }
                    }
                    .onFailure { if (failure == null) failure = it }
            }
            // A slow search for one provider must not publish into
            // another provider's manual page opened meanwhile.
            if (manualFor?.providerName != provider.providerName) {
                return@launch
            }
            manualCandidates = found
            // A failed search is not an empty catalogue: say so, and
            // offer another try instead of «لا توجد نتائج».
            manualError = if (found.isEmpty()) {
                failure?.let { ExtensionHost.errorMessage(it) }
            } else {
                null
            }
            manualLoading = false
        }
    }

    fun pickManual(provider: ExtensionProviderInfo, item: ExtensionSearchItem) {
        val match = MalProviderMatch(
            providerName = provider.providerName,
            detailUrl = item.url,
            providerTitle = item.name,
            manual = true,
        )
        manualFor = null
        manualError = null
        scope.launch {
            // Saved only after the pick verifies, like the automatic
            // match: a dead detail page must not pin the choice.
            val verified = verifyMatch(provider, match)
            if (verified is ProviderState.Matched ||
                verified is ProviderState.EpisodeMissing
            ) {
                MalMatchStore.save(context, anime.malId, match)
            }
            states[provider.providerName] = verified
            if (verified is ProviderState.Matched) {
                playFrom(provider, verified, download = false)
            }
        }
    }

    AriaSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val manual = manualFor
            if (manual != null) {
                Text(
                    text = "اختر العمل لدى ${labelFor(manual)}",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "المطابقة غير مؤكدة، فالاختيار لك وسيُحفظ لهذا العمل",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                )
                when {
                    manualLoading -> Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp))
                        Text(
                            text = "جارٍ البحث عند ${labelFor(manual)}…",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                    manualError != null -> Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "تعذّر البحث لدى ${labelFor(manual)}: " +
                                manualError.orEmpty(),
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.error
                        )
                        AriaOutlinedButton(
                            onClick = { openManual(manual) },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.height(44.dp)
                        ) {
                            Text(
                                text = "إعادة المحاولة",
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                    manualCandidates.isEmpty() -> Text(
                        text = "لا توجد نتائج لدى ${labelFor(manual)} لهذا العمل",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onBackground
                            .copy(alpha = 0.65f)
                    )
                    else -> Column(
                        modifier = Modifier
                            .heightIn(max = 420.dp)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        manualCandidates.forEach { item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(
                                        MaterialTheme.colorScheme.surfaceVariant
                                    )
                                    .pressClickable { pickManual(manual, item) }
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                EpisodeThumb(raw = item.posterUrl.orEmpty())
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.name,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onBackground,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = listOfNotNull(
                                            item.year?.toString(),
                                            item.type,
                                        ).joinToString(" • "),
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onBackground
                                            .copy(alpha = 0.65f)
                                    )
                                }
                            }
                        }
                    }
                }
                AriaOutlinedButton(
                    onClick = {
                        manualFor = null
                        manualError = null
                    },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Text(text = "رجوع للمصادر", fontWeight = FontWeight.SemiBold)
                }
            } else {
                Text(
                    text = if (anime.isMovie) "مصادر الفيلم"
                    else "مصادر الحلقة ${episode.number}",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "إضافات الأنمي المثبتة فقط، وكل مصدر على حدة دون تبديل تلقائي",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                )
                if (providers.isEmpty()) {
                    Text(
                        text = "لا توجد إضافات أنمي مثبتة ومفعّلة بعد",
                        fontSize = 14.sp,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    AriaOutlinedButton(
                        onClick = onOpenExtensions,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Text(
                            text = "افتح الإضافات في الإعدادات",
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                providers.forEach { provider ->
                    val state = states[provider.providerName]
                        ?: ProviderState.Checking
                    ProviderSourceRow(
                        label = labelFor(provider),
                        state = state,
                        resolving = resolvingProvider == provider.providerName,
                        onPlay = {
                            if (state is ProviderState.Matched) {
                                playFrom(provider, state, download = false)
                            } else if (state is ProviderState.Ambiguous ||
                                state is ProviderState.NotFound ||
                                state is ProviderState.EpisodeMissing
                            ) {
                                openManual(provider)
                            } else if (state is ProviderState.Failed) {
                                scope.launch { resolveProvider(provider) }
                            }
                        },
                        onDownload = {
                            if (state is ProviderState.Matched) {
                                playFrom(provider, state, download = true)
                            }
                        },
                        onChangeMatch = { openManual(provider) },
                    )
                }
            }
        }
    }

    downloadChoices?.let { (provider, state, files) ->
        DownloadQualitySheet(
            files = files,
            sourceLabel = labelFor(provider),
            onDismiss = { downloadChoices = null },
            onPick = { file ->
                downloadChoices = null
                startDownload(provider, state, file)
            }
        )
    }
}

@Composable
private fun ProviderSourceRow(
    label: String,
    state: ProviderState,
    resolving: Boolean,
    onPlay: () -> Unit,
    onDownload: () -> Unit,
    onChangeMatch: () -> Unit,
) {
    val (status, actionable) = when (state) {
        ProviderState.Checking -> "جارٍ المطابقة…" to false
        is ProviderState.Matched ->
            (if (resolving) "جارٍ جلب الروابط…"
            else "جاهز: ${state.match.providerTitle}") to true
        is ProviderState.Ambiguous ->
            "المطابقة غير مؤكدة، اضغط واختر العمل بنفسك" to true
        ProviderState.NotFound ->
            "العمل غير موجود لدى هذا المصدر، اضغط للبحث اليدوي" to true
        is ProviderState.EpisodeMissing ->
            "العمل موجود لكن الحلقة لم تصل بعد " +
                "(آخر حلقة ${state.available})، اضغط لتغيير المطابقة" to true
        is ProviderState.Failed -> "${state.message}، اضغط لإعادة المحاولة" to true
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .then(
                if (actionable) Modifier.pressClickable(onClick = onPlay)
                else Modifier
            )
            .heightIn(min = 44.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (state is ProviderState.Checking || resolving) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp))
        } else {
            Icon(
                imageVector = AriaIcons.PlayCircle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = status,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (state is ProviderState.Matched ||
            state is ProviderState.Failed
        ) {
            // A failed provider may simply be matched to the wrong
            // work; changing the match is offered beside retrying.
            AriaIconButton(onClick = onChangeMatch, modifier = Modifier.size(44.dp)) {
                Icon(
                    imageVector = AriaIcons.Refresh,
                    contentDescription = "تغيير مطابقة $label",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(19.dp)
                )
            }
        }
        if (state is ProviderState.Matched) {
            AriaIconButton(onClick = onDownload, modifier = Modifier.size(44.dp)) {
                Icon(
                    imageVector = AriaIcons.Download,
                    contentDescription = "تنزيل من $label",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

/**
 * The one short fact in the badges row, like TMDB's seasons/runtime:
 * episode count, or the film's length. Everything else lives in
 * [malDetailLine] under the English name, so this row never crowds
 * or truncates, and never says «أنمي» on an anime page.
 */
private fun malMetaText(anime: MalAnime, episodeCount: Int): String = when {
    anime.isMovie -> malDurationMinutes(anime.duration)
        ?.let { ArabicPlural.minutes(it) } ?: "فيلم"
    episodeCount > 0 -> ArabicPlural.episodes(episodeCount)
    // The type (OVA/ONA/خاص) already sits in the detail line.
    else -> "حلقات غير معلنة"
}

/**
 * Status and episode length in one wrapping Arabic line; the
 * studio sits beside the English name instead.
 * A film's length already sits in the badges row, so it is not
 * repeated here.
 */
private fun malDetailLine(anime: MalAnime): String? {
    val parts = mutableListOf<String>()
    when (anime.type) {
        "OVA" -> parts += "OVA"
        "ONA" -> parts += "ONA"
        "Special" -> parts += "خاص"
        "Music" -> parts += "موسيقى"
    }
    when (anime.status) {
        "Finished Airing" -> parts += "مكتمل"
        "Currently Airing" -> parts += "مستمر"
        "Not yet aired" -> parts += "لم يُعرَض بعد"
    }
    if (!anime.isMovie) {
        malDurationMinutes(anime.duration)?.let {
            parts += "${ArabicPlural.minutes(it)} للحلقة"
        }
    }
    return parts.joinToString(" • ").ifBlank { null }
}

/** "24 min per ep" (both catalogs) as plain minutes. */
private fun malDurationMinutes(duration: String?): Int? {
    if (duration.isNullOrBlank()) return null
    val hours = Regex("(\\d+)\\s*hr").find(duration)
        ?.groupValues?.get(1)?.toIntOrNull() ?: 0
    val minutes = Regex("(\\d+)\\s*min").find(duration)
        ?.groupValues?.get(1)?.toIntOrNull() ?: 0
    return (hours * 60 + minutes).takeIf { it > 0 }
}

/**
 * The line under an episode title: its number and any filler/recap
 * mark. No air date. Null when it would only repeat the title —
 * an untitled episode already reads «الحلقة N» as its title.
 */
private fun malEpisodeSubtitle(
    episode: MalEpisode,
    titleShown: Boolean,
    fillerKind: String? = null,
): String? {
    val parts = mutableListOf<String>()
    if (titleShown) parts += "الحلقة ${episode.number}"
    episode.score?.takeIf { it > 0 }?.let {
        parts += "★ " + String.format(java.util.Locale.US, "%.1f", it)
    }
    when (fillerKind) {
        "filler" -> parts += "فلر"
        "mixed" -> parts += "فلر جزئي"
    }
    if (episode.filler && fillerKind == null) parts += "فلر"
    if (episode.recap) parts += "ملخص"
    return parts.joinToString(" • ").ifBlank { null }
}

/**
 * The one small watch-order line on the detail page: which part
 * this is, nothing more. The full vertical order lives on its
 * own page, so the detail page stays uncluttered.
 */
@Composable
private fun WatchOrderIndicator(
    order: MalWatchOrder,
    onClick: () -> Unit,
) {
    val label = when {
        order.kind == MalOrderKind.SUMMARY -> "عمل تلخيصي"
        order.kind == MalOrderKind.SIDE -> "عمل جانبي"
        order.kind == MalOrderKind.ALTERNATIVE -> "نسخة بديلة"
        order.mainLine.size > 1 && order.currentIndex == 0 ->
            "البداية • الجزء 1 من ${order.mainLine.size}"
        order.mainLine.size > 1 ->
            "الجزء ${order.currentIndex + 1} من ${order.mainLine.size}"
        else -> "ترتيب المشاهدة"
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surface)
            .pressClickable(onClick = onClick)
            .heightIn(min = 44.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.weight(1f),
        )
        if (label != "ترتيب المشاهدة") Text(
            text = "ترتيب المشاهدة",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
        )
        Icon(
            imageVector = AriaIcons.ChevronLeft,
            contentDescription = "فتح ترتيب المشاهدة",
            tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
            modifier = Modifier.size(18.dp),
        )
    }
}
