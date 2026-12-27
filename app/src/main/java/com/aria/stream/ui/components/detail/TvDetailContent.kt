package com.aria.stream.ui.components.detail

import com.aria.stream.ui.components.rememberAriaHaptics

import com.aria.stream.ui.components.AriaHaptic

import com.aria.stream.ui.components.AriaChip

import androidx.lifecycle.compose.collectAsStateWithLifecycle


import android.widget.Toast
import androidx.compose.animation.*
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.aria.stream.data.remote.TmdbMediaItem
import com.aria.stream.data.remote.TmdbSeasonDetails
import com.aria.stream.data.remote.TmdbTvDetails
import com.aria.stream.ui.components.AriaIcons
import com.aria.stream.ui.theme.JetBrainsMonoFontFamily
import com.aria.stream.ui.viewmodel.MovieViewModel
import com.aria.stream.ui.viewmodel.RequestState
import com.aria.stream.utils.isLatinText
import com.aria.stream.ui.components.episode.rememberEpisodePaging
import com.aria.stream.ui.components.episode.EpisodeLoadingRow
import com.aria.stream.ui.components.episode.fillerEpisodesBefore

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun TvDetailContent(
    tv: TmdbTvDetails,
    certification: String? = null,
    similarShows: List<TmdbMediaItem> = emptyList(),
    viewModel: MovieViewModel,
    seasonDetailsMap: Map<String, RequestState<TmdbSeasonDetails>>,
    selectedSeasonNumber: Int,
    onSeasonSelected: (Int) -> Unit,
    isPlayerPlaying: Boolean,
    onPlayEpisode: (Int, Int) -> Unit,
    onDownloadEpisode: (String, String, String, String, String, Int, Int) -> Unit,
    onDownloadFullSeries: () -> Unit = {},
    /** The page's own scroll state, so a long season can load as the reader reaches its end. */
    scrollState: ScrollState? = null,
    /** Bumped when the page asks to jump to the last-watched episode. */
    resumeRequest: Int = 0,
    /** Screen y where the page's scrolling column starts, used to place the row exactly. */
    scrollViewportTop: Float = 0f,
    /** Told when the jump has finished, so the button can drop its spinner. */
    onResumeHandled: () -> Unit = {},
    /** Where the resume episode sits relative to the screen, for the floating button. */
    onResumePlacementChanged: (ResumePlacement?) -> Unit = {},
    onSubtitleDownloadClick: (String, String, String, Int, Int) -> Unit = { _, _, _, _, _ -> },
    onViewEpisodeStill: (String, String) -> Unit = { _, _ -> },
    onNavigateToDetails: (Int, String) -> Unit = { _, _ -> },
    onOpenSimilar: () -> Unit = {},
    likeAction: (@Composable () -> Unit)? = null
) {
    val context = LocalContext.current
    val backupUrl = "https://image.tmdb.org/t/p/w780${tv.backdropPath ?: tv.posterPath}"

    // Season switcher selector states
    val validSeasons = tv.seasons?.filter { it.seasonNumber > 0 } ?: emptyList()

    LaunchedEffect(selectedSeasonNumber) {
        viewModel.fetchSeasonDetails(tv.id, selectedSeasonNumber)
    }

    Column {
        DetailHeader(
            backdropUrl = backupUrl,
            title = tv.name ?: "مسلسل درامي",
            copyText = tv.name ?: "",
            year = tv.firstAirDate?.take(4),
            rating = tv.voteAverage ?: 0.0,
            metaText = com.aria.stream.utils.ArabicPlural.seasons(validSeasons.size.coerceAtLeast(1)),
            certification = certification,
            genres = (tv.genres ?: emptyList()).map { it.name ?: "" },
            showBackdrop = !isPlayerPlaying,
            starIcon = Icons.Default.Star
        ) {
            // Action bar: download the full series, with the like control beside it
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                DetailPrimaryActionButton(
                    text = "تنزيل المسلسل كاملًا",
                    icon = AriaIcons.Download,
                    onClick = onDownloadFullSeries,
                    modifier = Modifier.weight(1f),
                    fontSize = 14.sp,
                    iconSize = 22.dp
                )

                likeAction?.invoke()
            }

            Spacer(modifier = Modifier.height(24.dp))

            DetailOverviewSection(
                title = "قصة المسلسل",
                overview = tv.overview,
                emptyText = "لا يتوفر نص القصة لهذا المسلسل حاليًا.",
                onOpenSimilar = onOpenSimilar
            )

            Spacer(modifier = Modifier.height(24.dp))

            // SEASONS SELECTOR AND EPISODES LISTING
            if (validSeasons.isNotEmpty()) {
                Text(
                    text = "الحلقات والمواسم",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    textAlign = TextAlign.Right,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))

                // Season Selector Horizontal Row
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End)
                ) {
                    // The season object itself is not a Bundle-compatible key.
                    items(validSeasons, key = { it.seasonNumber }) { s ->
                        val selected = selectedSeasonNumber == s.seasonNumber
                        val haptics = rememberAriaHaptics()
                        AriaChip(
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            onClick = {
                                if (!selected) haptics(AriaHaptic.SeasonSwitch)
                                onSeasonSelected(s.seasonNumber)
                            }
                        ) {
                            Text(
                                text = "الموسم ${s.seasonNumber}",
                                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onBackground,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 13.sp,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                // Episodes list under chosen Season key
                val seasonKey = "${tv.id}-$selectedSeasonNumber"
                val seasonState = seasonDetailsMap[seasonKey] ?: RequestState.Loading

                when (seasonState) {
                    is RequestState.Success -> {
                        val episodes = seasonState.data.episodes ?: emptyList()
                        // Filler flags come from animefillerlist.com, numbered across the
                        // whole series, so the earlier seasons' episode counts shift them.
                        var fillerByAbsoluteEpisode by remember(tv.id) {
                            mutableStateOf<Map<Int, String>>(emptyMap())
                        }
                        LaunchedEffect(tv.id, tv.name) {
                            fillerByAbsoluteEpisode = viewModel.fillerFor(tv.id, tv.name ?: "")
                        }
                        val episodesBeforeSeason = fillerEpisodesBefore(validSeasons, selectedSeasonNumber)
                        // The same two lists the downloads screen reads, so the row
                        // cannot disagree with it about what is on the device.
                        val downloadsNow by viewModel.downloads.collectAsStateWithLifecycle()
                        val subtitleDownloadsNow by viewModel.subtitleDownloads.collectAsStateWithLifecycle()
                        // A season can run to hundreds of episodes; drawing them all
                        // before the first frame is what kept this page blank on a
                        // long show. One page at a time, growing as he scrolls.
                        val episodePaging = rememberEpisodePaging(seasonKey)
                        // The next page is composed in one frame, which used to look
                        // like a freeze with nothing on screen. The skeleton row is
                        // given a frame to paint first, so the pause reads as loading.
                        var loadingNextPage by remember(seasonKey) { mutableStateOf(false) }
                        LaunchedEffect(scrollState, episodes.size) {
                            val st = scrollState ?: return@LaunchedEffect
                            snapshotFlow { st.value to st.maxValue }.collect { (value, max) ->
                                if (max > 0 && value >= max - 900 &&
                                    episodePaging.hasMore(episodes.size) &&
                                    !loadingNextPage
                                ) {
                                    loadingNextPage = true
                                    kotlinx.coroutines.delay(60)
                                    episodePaging.showMore(episodes.size)
                                    kotlinx.coroutines.delay(16)
                                    loadingNextPage = false
                                }
                            }
                        }
                        val continueWatching by viewModel.continueWatching.collectAsStateWithLifecycle()
                        val resumeEpisode = remember(continueWatching, tv.id) {
                            continueWatching.firstOrNull { it.parentId == tv.id.toString() }
                        }
                        val resumeEpisodeNumber = resumeEpisode
                            ?.takeIf { it.season == selectedSeasonNumber }
                            ?.episode
                        // The jump target lives somewhere in a long season, and only
                        // the first page is drawn. On request the window grows until it
                        // holds the episode, then the row brings itself into view — so
                        // nothing is loaded ahead of time and the page still opens fast.
                        // Keyed by season: a stale position from the previous
                        // season must never point the button the wrong way.
                        var resumeRowRootY by remember(seasonKey) { mutableFloatStateOf(Float.NaN) }
                        var resumeRowHeight by remember(seasonKey) { mutableFloatStateOf(0f) }
                        // A brief stronger tint after the jump lands, settling
                        // back to the row's calm everyday tint.
                        val resumeHighlight = remember(seasonKey) {
                            androidx.compose.animation.core.Animatable(0f)
                        }
                        // Report where the resume row sits as he scrolls, so the
                        // floating button shows only while the row is off screen
                        // and its arrow always faces the row. The row's root
                        // position moves with the scroll, so no scroll value is
                        // read during composition.
                        val resumeIndex = if (resumeEpisodeNumber != null) {
                            episodes.indexOfFirst { it.episodeNumber == resumeEpisodeNumber }
                        } else {
                            -1
                        }
                        LaunchedEffect(
                            resumeEpisode?.season,
                            resumeEpisodeNumber,
                            selectedSeasonNumber,
                            resumeIndex,
                            episodePaging.visibleCount,
                            scrollState,
                            scrollViewportTop
                        ) {
                            val resume = resumeEpisode ?: run {
                                onResumePlacementChanged(null)
                                return@LaunchedEffect
                            }
                            var wasOnScreen = false
                            snapshotFlow {
                                Triple(
                                    resumeRowRootY,
                                    resumeRowHeight,
                                    scrollState?.viewportSize ?: 0
                                )
                            }.collect { (rootY, rowHeight, viewportSize) ->
                                val placement = resumePlacement(
                                    resumeSeason = resume.season,
                                    selectedSeason = selectedSeasonNumber,
                                    rowTop = if (rootY.isNaN()) {
                                        null
                                    } else {
                                        rootY - scrollViewportTop
                                    },
                                    rowHeight = rowHeight,
                                    viewportTop = 0f,
                                    viewportBottom = viewportSize.toFloat(),
                                    beyondWindow = if (
                                        resumeEpisodeNumber != null &&
                                        resumeIndex >= episodePaging.visibleCount
                                    ) {
                                        ResumeDirection.Down
                                    } else {
                                        null
                                    },
                                    wasOnScreen = wasOnScreen
                                )
                                if (placement != null) {
                                    wasOnScreen = placement.rowOnScreen
                                    onResumePlacementChanged(placement)
                                }
                            }
                        }
                        LaunchedEffect(resumeRequest, resumeEpisodeNumber, selectedSeasonNumber) {
                            if (resumeRequest <= 0) return@LaunchedEffect
                            val number = resumeEpisodeNumber ?: run {
                                onResumeHandled()
                                return@LaunchedEffect
                            }
                            val index = episodes.indexOfFirst { it.episodeNumber == number }
                            if (index < 0) return@LaunchedEffect
                            var guard = 0
                            while (index >= episodePaging.visibleCount && guard < 40) {
                                episodePaging.showMore(episodes.size)
                                kotlinx.coroutines.delay(16)
                                guard++
                            }
                            kotlinx.coroutines.delay(80)
                            // Wait for the row to be laid out, work out its final
                            // offset, then move there once — no second visible jump.
                            var waited = 0
                            while (resumeRowRootY.isNaN() && waited < 40) {
                                kotlinx.coroutines.delay(16)
                                waited++
                            }
                            val state = scrollState
                            if (state != null && state.viewportSize > 0 && !resumeRowRootY.isNaN()) {
                                val contentY = state.value + (resumeRowRootY - scrollViewportTop)
                                val target = (contentY - state.viewportSize / 2f)
                                    .toInt()
                                    .coerceAtLeast(0)
                                runCatching { state.animateScrollTo(target) }
                            }
                            onResumeHandled()
                            // Mark the row he landed on, then let it settle.
                            resumeHighlight.snapTo(1f)
                            resumeHighlight.animateTo(
                                0f,
                                animationSpec = tween(durationMillis = 1400)
                            )
                        }
                        Column(
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            episodes.take(episodePaging.visibleCount).forEach { episode ->
                                val episodeMediaId = "${tv.id}-s$selectedSeasonNumber-e${episode.episodeNumber}"
                                val isResumeRow = resumeEpisodeNumber == episode.episodeNumber
                                // The row he stopped on carries a calm tint of its own,
                                // quiet enough in both the light and the dark theme.
                                val rowTint = MaterialTheme.colorScheme.primary.copy(
                                    alpha = (if (MaterialTheme.colorScheme.background.luminance() < 0.5f) 0.20f else 0.10f) +
                                        if (isResumeRow) resumeHighlight.value * 0.28f else 0f
                                )
                                Box(
                                    modifier = if (isResumeRow) {
                                        Modifier
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(rowTint)
                                            .onGloballyPositioned {
                                                resumeRowRootY = it.positionInRoot().y
                                                resumeRowHeight = it.size.height.toFloat()
                                            }
                                    } else {
                                        Modifier
                                    }
                                ) {
                                EpisodeRowCard(
                                    isLastWatched = isResumeRow,
                                    resumePositionMs = if (isResumeRow) {
                                        resumeEpisode?.positionMs ?: 0L
                                    } else {
                                        0L
                                    },
                                    resumeDurationMs = if (isResumeRow) {
                                        resumeEpisode?.durationMs ?: 0L
                                    } else {
                                        0L
                                    },
                                    episode = episode,
                                    fillerKind = fillerByAbsoluteEpisode[
                                        episodesBeforeSeason + episode.episodeNumber
                                    ],
                                    isDownloaded = downloadsNow.any {
                                        it.id == episodeMediaId && it.status == "completed"
                                    },
                                    hasSubtitle = subtitleDownloadsNow.any {
                                        it.mediaId == episodeMediaId
                                    },
                                    onPlay = { onPlayEpisode(selectedSeasonNumber, episode.episodeNumber) },
                                    onDownload = {
                                        onDownloadEpisode(
                                            tv.id.toString(),
                                            tv.name ?: "",
                                            tv.posterPath ?: "",
                                            "tv",
                                            episode.stillPath ?: "",
                                            selectedSeasonNumber,
                                            episode.episodeNumber
                                        )
                                    },
                                    onDownloadSubtitle = {
                                        onSubtitleDownloadClick(
                                            tv.id.toString(),
                                            tv.name ?: "${tv.id}",
                                            tv.posterPath ?: "",
                                            selectedSeasonNumber,
                                            episode.episodeNumber
                                        )
                                    },
                                    onViewStill = {
                                        episode.stillPath?.takeIf { it.isNotBlank() }?.let { still ->
                                            onViewEpisodeStill(
                                                "https://image.tmdb.org/t/p/original$still",
                                                "${tv.name ?: ""} - الموسم $selectedSeasonNumber الحلقة ${episode.episodeNumber}"
                                            )
                                        }
                                    }
                                )
                                }
                            }
                        }
                        if (loadingNextPage || episodePaging.hasMore(episodes.size)) {
                            EpisodeLoadingRow(remaining = episodePaging.remaining(episodes.size))
                        }
                    }
                    is RequestState.Loading -> {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            repeat(3) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(90.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(Brush.linearGradient(listOf(MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.surfaceVariant)))
                                )
                            }
                        }
                    }
                    is RequestState.Error -> {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "فشل تحميل الحلقات لهذا الموسم.",
                                color = MaterialTheme.colorScheme.error,
                                textAlign = TextAlign.Center
                            )
                            com.aria.stream.ui.components.AriaOutlinedButton(
                                onClick = {
                                    viewModel.fetchSeasonDetails(
                                        tv.id, selectedSeasonNumber
                                    )
                                },
                                shape = RoundedCornerShape(50)
                            ) {
                                Text(text = "إعادة المحاولة")
                            }
                        }
                    }
                    else -> {}
                }
            }
        }
    }
}
