package com.aria.stream.ui.components.detail

import androidx.lifecycle.compose.collectAsStateWithLifecycle

import com.aria.stream.utils.formatRating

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
    onSubtitleDownloadClick: (String, String, String, Int, Int) -> Unit = { _, _, _, _, _ -> },
    onViewEpisodeStill: (String, String) -> Unit = { _, _ -> },
    onNavigateToDetails: (Int, String) -> Unit = { _, _ -> },
    onOpenSimilar: () -> Unit = {},
    likeAction: (@Composable () -> Unit)? = null
) {
    val clipboardManager = LocalClipboardManager.current
    val context = LocalContext.current
    val backupUrl = "https://image.tmdb.org/t/p/w780${tv.backdropPath ?: tv.posterPath}"

    // Season switcher selector states
    val validSeasons = tv.seasons?.filter { it.seasonNumber > 0 } ?: emptyList()

    LaunchedEffect(selectedSeasonNumber) {
        viewModel.fetchSeasonDetails(tv.id, selectedSeasonNumber)
    }

    Column {
        if (!isPlayerPlaying) {
            // Full-width backdrop; the gradient is functional, keeping the title readable.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(290.dp)
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            ) {
                AsyncImage(
                    model = backupUrl,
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
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Titles and Meta
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = tv.name ?: "مسلسل درامي",
                modifier = Modifier.combinedClickable(
                    onClick = {},
                    onLongClick = {
                        clipboardManager.setText(AnnotatedString(tv.name ?: ""))
                        Toast.makeText(context, "تم نسخ الاسم", Toast.LENGTH_SHORT).show()
                    }
                ),
                style = MaterialTheme.typography.displaySmall.copy(
                    fontWeight = FontWeight.Bold,
                    fontFamily = if (isLatinText(tv.name ?: "")) JetBrainsMonoFontFamily else null,
                    textDirection = if (isLatinText(tv.name ?: "")) TextDirection.Ltr else TextDirection.Unspecified
                ),
                color = MaterialTheme.colorScheme.onBackground,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(6.dp))

            // Badges row: Year | Rating | Seasons | Certification
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = tv.firstAirDate?.take(4) ?: "مجهول",
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontFamily = if (isLatinText(tv.firstAirDate?.take(4) ?: "")) JetBrainsMonoFontFamily else null,
                        textDirection = if (isLatinText(tv.firstAirDate?.take(4) ?: "")) TextDirection.Ltr else TextDirection.Unspecified
                    )
                )
                Text(
                    text = "•",
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Default.Star,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = formatRating(tv.voteAverage ?: 0.0),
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
                Text(
                    text = com.aria.stream.utils.ArabicPlural.seasons(tv.seasons?.size ?: 1),
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                    style = MaterialTheme.typography.bodyMedium
                )
                if (certification != null) {
                    Text(
                        text = "•",
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                            Text(
                                text = certification,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 11.sp,
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr)
                            )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            FlowGenresRow(genres = tv.genres ?: emptyList())

            Spacer(modifier = Modifier.height(20.dp))

            // Action bar: download the full series, with the like control beside it
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onDownloadFullSeries,
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary
                    )
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = AriaIcons.Download,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(22.dp)
                        )
                        Text(
                            "تنزيل المسلسل كاملًا",
                            color = MaterialTheme.colorScheme.onPrimary,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                    }
                }

                likeAction?.invoke()
            }

            Spacer(modifier = Modifier.height(24.dp))

            // Overviews bloc, with the similar-shows entry on its heading row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "قصة المسلسل",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    textAlign = TextAlign.Right,
                    modifier = Modifier.weight(1f)
                )
                SimilarShowsChip(onClick = onOpenSimilar)
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = if (tv.overview.isNullOrEmpty()) "لا يتوفر نص القصة باللغة العربية لهذا المسلسل حالياً." else tv.overview,
                style = MaterialTheme.typography.bodyMedium.copy(
                    lineHeight = 22.sp,
                    fontFamily = if (isLatinText(tv.overview ?: "")) JetBrainsMonoFontFamily else null,
                    textDirection = if (isLatinText(tv.overview ?: "")) TextDirection.Ltr else TextDirection.Unspecified
                ),
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.8f),
                textAlign = if (isLatinText(tv.overview ?: "")) TextAlign.Left else TextAlign.Right,
                modifier = Modifier.fillMaxWidth()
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
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant)
                                .clickable { onSeasonSelected(s.seasonNumber) }
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Text(
                                text = "الموسم ${s.seasonNumber}",
                                color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onBackground,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 13.sp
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
                        var resumeRowRootY by remember { mutableFloatStateOf(-1f) }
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
                            while (resumeRowRootY < 0f && waited < 40) {
                                kotlinx.coroutines.delay(16)
                                waited++
                            }
                            val state = scrollState
                            if (state != null && state.viewportSize > 0 && resumeRowRootY >= 0f) {
                                val contentY = state.value + (resumeRowRootY - scrollViewportTop)
                                val target = (contentY - state.viewportSize / 2f)
                                    .toInt()
                                    .coerceAtLeast(0)
                                runCatching { state.animateScrollTo(target) }
                            }
                            onResumeHandled()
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
                                    alpha = if (MaterialTheme.colorScheme.background.luminance() < 0.5f) 0.20f else 0.10f
                                )
                                Box(
                                    modifier = if (isResumeRow) {
                                        Modifier
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(rowTint)
                                            .onGloballyPositioned {
                                                resumeRowRootY = it.positionInRoot().y
                                            }
                                    } else {
                                        Modifier
                                    }
                                ) {
                                EpisodeRowCard(
                                    isLastWatched = isResumeRow,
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
                        Text(
                            text = "فشل تحميل الحلقات لهذا الموسم.",
                            color = MaterialTheme.colorScheme.error,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    else -> {}
                }
            }
        }
    }
}
