package com.aria.stream.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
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
import com.aria.stream.data.remote.moviebox.models.VideoFile
import com.aria.stream.extensions.ExtensionDetailItem
import com.aria.stream.extensions.ExtensionEpisodeItem
import com.aria.stream.extensions.ExtensionHost
import com.aria.stream.ui.components.AriaIconButton
import com.aria.stream.ui.components.AriaIcons
import com.aria.stream.ui.components.AriaOutlinedButton
import com.aria.stream.ui.components.MenuDismissLayer
import com.aria.stream.ui.components.pressClickable
import com.aria.stream.ui.components.shareShowUrl
import com.aria.stream.ui.components.EpisodeRowBase
import com.aria.stream.ui.components.EpisodeThumb
import com.aria.stream.ui.components.PosterCard
import com.aria.stream.ui.components.detail.CastCircleCard
import com.aria.stream.ui.components.detail.DetailActionCapsule
import com.aria.stream.ui.components.detail.DetailBackButton
import com.aria.stream.ui.components.detail.DetailLikeAction
import com.aria.stream.ui.components.detail.DownloadQualitySheet
import com.aria.stream.ui.components.detail.EpisodeStateBadges
import com.aria.stream.ui.components.detail.SubtitleDownloadSheet
import com.aria.stream.ui.components.detail.DetailHeader
import com.aria.stream.ui.components.detail.DetailOverviewSection
import com.aria.stream.ui.components.detail.DetailPrimaryActionButton
import com.aria.stream.ui.components.detail.DetailSkeleton
import com.aria.stream.ui.components.detail.ErrorContent
import com.aria.stream.ui.viewmodel.MovieViewModel
import com.aria.stream.utils.ArabicPlural
import com.aria.stream.utils.itemsByKey
import kotlinx.coroutines.launch

/**
 * Detail page for one extension title, drawn from the extension's own
 * data (poster, plot, episodes with stills) with the shared detail
 * components. Playing resolves links through the extension and hands
 * them to the existing player as a session; downloading offers only
 * non-HLS files, tagged with the extension's name.
 */
@Composable
fun ExtensionDetailScreen(
    providerName: String,
    detailUrl: String,
    titleParams: String = "",
    posterParams: String = "",
    viewModel: MovieViewModel,
    onBackClick: () -> Unit,
    onPlayClick: (mediaId: String, title: String, localFilePath: String) -> Unit,
    onOpenExtensionDetail: (providerName: String, url: String, title: String, posterUrl: String) -> Unit,
    onViewImage: (String, String, String) -> Unit = { _, _, _ -> },
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val manager = remember { ExtensionHost.manager(context) }
    val providers by ExtensionHost.providers.collectAsStateWithLifecycle()
    val installed by ExtensionHost.installed.collectAsStateWithLifecycle()
    val extensionLabel = remember(providers, installed, providerName) {
        val internalName = providers
            .firstOrNull { it.providerName == providerName }?.extensionInternalName
        installed.firstOrNull { it.internalName == internalName }?.name
            ?: providerName
    }

    var detail by remember(providerName, detailUrl) {
        mutableStateOf<ExtensionDetailItem?>(null)
    }
    var isLoading by remember(providerName, detailUrl) { mutableStateOf(true) }
    var errorMessage by remember(providerName, detailUrl) { mutableStateOf<String?>(null) }
    var retryTrigger by remember { mutableIntStateOf(0) }
    var resolvingKey by remember { mutableStateOf<String?>(null) }
    var downloadChoices by remember {
        mutableStateOf<DownloadChoices?>(null)
    }

    LaunchedEffect(providerName, detailUrl, retryTrigger) {
        isLoading = true
        errorMessage = null
        manager.loadDetail(providerName, detailUrl)
            .onSuccess { loaded ->
                detail = loaded
                val parentId = ExtensionHost.parentIdFor(providerName, detailUrl)
                viewModel.rememberPlaybackSource(
                    parentId = parentId,
                    title = loaded.name,
                    posterPath = loaded.posterUrl.orEmpty(),
                    isMovieBox = false
                )
                // The saved description is what lets every list reopen
                // this work and the player rebuild its session later.
                com.aria.stream.data.local.WorkRefStore.putAsync(
                    context,
                    com.aria.stream.data.local.WorkRefEntity(
                        parentId = parentId,
                        kind = "extension",
                        providerName = providerName,
                        detailUrl = detailUrl,
                        title = loaded.name,
                        posterUrl = loaded.posterUrl.orEmpty(),
                        mediaType = if (loaded.episodes.isNotEmpty()) "tv" else "movie",
                        extensionLabel = extensionLabel
                    )
                )
                viewModel.recordRecentView(
                    com.aria.stream.data.local.RecentViewedItem(
                        id = parentId,
                        title = loaded.name,
                        posterPath = loaded.posterUrl.orEmpty(),
                        mediaType = if (loaded.episodes.isNotEmpty()) "tv" else "movie",
                        year = loaded.year?.toString().orEmpty(),
                        rating = loaded.score ?: 0.0,
                        isMovieBox = false
                    )
                )
            }
            .onFailure { errorMessage = ExtensionHost.errorMessage(it) }
        isLoading = false
    }

    val loaded = detail
    val isTv = loaded != null && loaded.episodes.isNotEmpty()
    val seasons = remember(loaded) {
        loaded?.episodes?.map { it.season ?: 1 }?.distinct()?.sorted().orEmpty()
    }
    val groups = remember(loaded) {
        loaded?.episodes?.mapNotNull { it.group }?.distinct().orEmpty()
    }
    // Saveable: scroll, season/group and drawn count survive the player.
    var selectedSeason by rememberSaveable(providerName, detailUrl) {
        mutableIntStateOf(0)
    }
    var selectedGroup by rememberSaveable(providerName, detailUrl) {
        mutableStateOf<String?>(null)
    }
    val listState = rememberSaveable(
        providerName, detailUrl,
        saver = androidx.compose.foundation.lazy.LazyListState.Saver
    ) { androidx.compose.foundation.lazy.LazyListState() }
    var menuExpanded by remember { mutableStateOf(false) }
    BackHandler(enabled = menuExpanded) { menuExpanded = false }
    var showSubtitleSheet by remember { mutableStateOf(false) }
    val continueWatching by viewModel.continueWatching.collectAsStateWithLifecycle()
    val downloads by viewModel.downloads.collectAsStateWithLifecycle(
        initialValue = emptyList()
    )
    val subtitleDownloads by viewModel.subtitleDownloads
        .collectAsStateWithLifecycle(initialValue = emptyList())
    val watchlistItems by viewModel.watchlist.collectAsStateWithLifecycle()
    val parentId = ExtensionHost.parentIdFor(providerName, detailUrl)
    LaunchedEffect(seasons, groups) {
        if (seasons.isNotEmpty() && selectedSeason !in seasons) {
            selectedSeason = seasons.first()
        }
        if (groups.isNotEmpty() && selectedGroup !in groups) {
            // Subbed first: Ahmed watches subtitled, not dubbed.
            selectedGroup = groups.firstOrNull { it.equals("Subbed", true) } ?: groups.first()
        }
    }
    // Some providers list newest first (Anime3rb starts at the last
    // episode); the flip is the viewer's, remembered per provider.
    var episodesReversed by remember(providerName) {
        mutableStateOf(ExtensionHost.episodesReversed(context, providerName))
    }
    val visibleEpisodes = remember(
        loaded, selectedSeason, selectedGroup, episodesReversed
    ) {
        val filtered = loaded?.episodes.orEmpty().filter { episode ->
            (episode.season ?: 1) == selectedSeason &&
                (selectedGroup == null || episode.group == selectedGroup)
        }
        if (episodesReversed) filtered.reversed() else filtered
    }
    // Unnumbered episodes take their position in the ordered list
    // as a temporary number (the player's rule), keyed by group,
    // season and the episode's own data, which still fetches it.
    val episodeNumbers = remember(loaded) {
        val numbers = mutableMapOf<String, Int>()
        loaded?.episodes.orEmpty()
            .groupBy { (it.season ?: 1) to it.group }
            .values.forEach { groupEpisodes ->
                val ordered = groupEpisodes
                    .sortedBy { it.episode ?: Int.MAX_VALUE }
                val display = ExtensionHost.displayNumbers(ordered)
                ordered.forEachIndexed { index, episode ->
                    numbers[
                        "${episode.group}|${episode.season ?: 1}|${episode.data}"
                    ] = display[index]
                }
            }
        numbers
    }
    fun numberOf(episode: ExtensionEpisodeItem): Int =
        episode.episode ?: episodeNumbers[
            "${episode.group}|${episode.season ?: 1}|${episode.data}"
        ] ?: 1
    var visibleCount by rememberSaveable(selectedSeason, selectedGroup) {
        mutableIntStateOf(30)
    }
    // Where he stopped on this work: the primary button continues that
    // episode from this same provider, its season/group open selected,
    // its row is tinted and badged, and the window grows to include it.
    val resumeItem = remember(continueWatching, parentId) {
        continueWatching.firstOrNull { it.parentId == parentId }
    }
    val resumeEpisodeItem = remember(
        loaded, resumeItem, selectedGroup, episodeNumbers
    ) {
        val resume = resumeItem ?: return@remember null
        loaded?.episodes?.firstOrNull { episode ->
            (episode.season ?: 1) == resume.season &&
                numberOf(episode) == resume.episode &&
                (selectedGroup == null || episode.group == selectedGroup ||
                    episode.group == null)
        } ?: loaded?.episodes?.firstOrNull { episode ->
            (episode.season ?: 1) == resume.season &&
                numberOf(episode) == resume.episode
        }
    }
    LaunchedEffect(loaded, resumeItem) {
        val resume = resumeItem ?: return@LaunchedEffect
        if (loaded == null) return@LaunchedEffect
        if (resume.season in seasons) selectedSeason = resume.season
    }
    LaunchedEffect(resumeEpisodeItem, visibleEpisodes) {
        val index = visibleEpisodes.indexOf(resumeEpisodeItem)
        if (index >= visibleCount) visibleCount = index + 30
    }
    fun downloadedFile(season: Int, episode: Int) = downloads.firstOrNull {
        it.mediaId == parentId && it.season == season &&
            it.episode == episode && it.status == "completed" &&
            it.localFilePath.isNotBlank()
    }
    fun hasSubtitle(season: Int, episode: Int): Boolean =
        subtitleDownloads.any {
            (it.tmdbId == parentId && it.season == season &&
                it.episode == episode) ||
                it.mediaId == "$parentId-s$season-e$episode"
        }
    fun saveWorkRef() {
        com.aria.stream.data.local.WorkRefStore.putAsync(
            context,
            com.aria.stream.data.local.WorkRefEntity(
                parentId = parentId,
                kind = "extension",
                providerName = providerName,
                detailUrl = detailUrl,
                // Kept with the work so a restored session still knows
                // its MAL id (AniSkip) after process death.
                malId = loaded?.malId ?: 0,
                title = loaded?.name ?: titleParams,
                posterUrl = loaded?.posterUrl ?: posterParams,
                mediaType = if (isTv) "tv" else "movie",
                extensionLabel = extensionLabel
            )
        )
    }

    fun resolve(
        data: String,
        season: Int,
        episode: Int,
        onFiles: (List<VideoFile>, List<com.aria.stream.extensions.ExtensionSubtitleItem>) -> Unit,
    ) {
        if (resolvingKey != null) return
        resolvingKey = data
        scope.launch {
            manager.loadLinks(providerName, data)
                .onSuccess { links ->
                    val files = links.streams
                        .map { ExtensionHost.streamToVideoFile(it, season, episode) }
                        .sortedByDescending { it.resolution }
                    if (files.isEmpty()) {
                        Toast.makeText(
                            context,
                            "لم يُرجع $extensionLabel روابط تشغيل لهذا العنصر",
                            Toast.LENGTH_LONG
                        ).show()
                    } else {
                        onFiles(files, links.subtitles)
                    }
                }
                .onFailure {
                    Toast.makeText(
                        context,
                        ExtensionHost.errorMessage(it),
                        Toast.LENGTH_LONG
                    ).show()
                }
            resolvingKey = null
        }
    }

    fun play(data: String, season: Int, episode: Int, playTitle: String) {
        val current = loaded ?: return
        resolve(data, season, episode) { files, subtitles ->
            val parentId = ExtensionHost.parentIdFor(providerName, detailUrl)
            val mediaId = ExtensionHost.mediaIdFor(parentId, season, episode, isTv)
            ExtensionHost.playbackSession = ExtensionHost.PlaybackSession(
                mediaId = mediaId,
                parentId = parentId,
                title = current.name,
                providerName = providerName,
                extensionLabel = extensionLabel,
                posterUrl = current.posterUrl.orEmpty(),
                season = season,
                episode = episode,
                isTv = isTv,
                files = files,
                subtitles = subtitles,
                detailUrl = detailUrl,
                episodes = current.episodes.filter { episode ->
                    selectedGroup == null || episode.group == selectedGroup
                }.sortedBy { it.episode ?: Int.MAX_VALUE },
                group = selectedGroup,
                // The MAL id the extension itself declared, so the
                // player can ask AniSkip for this work directly.
                malId = current.malId ?: 0,
            ).also { ExtensionHost.rememberSession(context, it) }
            onPlayClick(mediaId, playTitle, "")
        }
    }

    fun download(
        data: String,
        season: Int,
        episode: Int,
        stillPath: String,
    ) {
        val current = loaded ?: return
        resolve(data, season, episode) { files, _ ->
            val downloadable = files.filter { it.streamType != "hls" }
            if (downloadable.isEmpty()) {
                Toast.makeText(
                    context,
                    "الروابط المتاحة بصيغة HLS فقط، والتنزيل لا يدعمها بعد",
                    Toast.LENGTH_LONG
                ).show()
            } else {
                downloadChoices = DownloadChoices(
                    title = current.name,
                    posterUrl = current.posterUrl.orEmpty(),
                    stillPath = stillPath,
                    season = season,
                    episode = episode,
                    files = downloadable,
                )
            }
        }
    }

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
                            backdropUrl = loaded.backgroundPosterUrl
                                ?: loaded.posterUrl ?: posterParams,
                            title = loaded.name.ifBlank { titleParams },
                            year = loaded.year?.toString(),
                            rating = loaded.score ?: 0.0,
                            metaText = detailMetaText(loaded, isTv),
                            genres = loaded.tags.orEmpty(),
                            backdropHeight = 264.dp,
                            centerPosterUrl = loaded.posterUrl ?: posterParams,
                            genresCentered = false
                        ) {
                            if (loaded.comingSoon) {
                                Text(
                                    text = "لم يتوفر هذا العنصر بعد لدى $extensionLabel",
                                    fontSize = 13.sp,
                                    color = MaterialTheme.colorScheme.onBackground
                                        .copy(alpha = 0.65f),
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            } else if (isTv) {
                                val first = visibleEpisodes.minByOrNull { numberOf(it) }
                                val target = resumeEpisodeItem ?: first
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    DetailPrimaryActionButton(
                                        text = when {
                                            resolvingKey != null ->
                                                "جارٍ جلب الروابط…"
                                            resumeEpisodeItem != null ->
                                                "أكمل الحلقة ${numberOf(resumeEpisodeItem)}"
                                            else -> "مشاهدة الآن"
                                        },
                                        icon = AriaIcons.PlayCircle,
                                        onClick = {
                                            if (target != null) {
                                                val local = downloadedFile(
                                                    target.season ?: 1,
                                                    numberOf(target)
                                                )
                                                if (local != null) {
                                                    onPlayClick(
                                                        ExtensionHost.mediaIdFor(
                                                            parentId,
                                                            target.season ?: 1,
                                                            numberOf(target),
                                                            true
                                                        ),
                                                        episodePlayTitle(
                                                            loaded.name, target,
                                                            numberOf(target)
                                                        ),
                                                        local.localFilePath
                                                    )
                                                } else {
                                                    play(
                                                        data = target.data,
                                                        season = target.season ?: 1,
                                                        episode = numberOf(target),
                                                        playTitle = episodePlayTitle(
                                                            loaded.name, target,
                                                            numberOf(target)
                                                        )
                                                    )
                                                }
                                            }
                                        },
                                        modifier = Modifier.weight(1.5f)
                                    )
                                    DetailLikeAction(
                                        workId = parentId,
                                        mediaType = "tv",
                                        title = loaded.name,
                                        posterPath = loaded.posterUrl.orEmpty(),
                                        viewModel = viewModel
                                    )
                                }
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    DetailPrimaryActionButton(
                                        text = when {
                                            resolvingKey != null ->
                                                "جارٍ جلب الروابط…"
                                            resumeItem != null -> "أكمل الفيلم"
                                            else -> "مشاهدة الآن"
                                        },
                                        icon = AriaIcons.PlayCircle,
                                        onClick = {
                                            val local = downloadedFile(0, 0)
                                            if (local != null) {
                                                onPlayClick(
                                                    parentId, loaded.name,
                                                    local.localFilePath
                                                )
                                            } else {
                                                play(
                                                    data = loaded.dataUrl ?: loaded.url,
                                                    season = 0,
                                                    episode = 0,
                                                    playTitle = loaded.name
                                                )
                                            }
                                        },
                                        modifier = Modifier.weight(1.5f)
                                    )
                                    DetailLikeAction(
                                        workId = parentId,
                                        mediaType = "movie",
                                        title = loaded.name,
                                        posterPath = loaded.posterUrl.orEmpty(),
                                        viewModel = viewModel
                                    )
                                    AriaIconButton(
                                        onClick = {
                                            download(
                                                data = loaded.dataUrl ?: loaded.url,
                                                season = 0,
                                                episode = 0,
                                                stillPath = loaded.backgroundPosterUrl.orEmpty()
                                            )
                                        },
                                        modifier = Modifier
                                            .size(52.dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(MaterialTheme.colorScheme.surfaceVariant)
                                    ) {
                                        Icon(
                                            imageVector = AriaIcons.ArrowDownCircle,
                                            contentDescription = "تنزيل",
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }

                            val plot = loaded.plot?.takeIf { it.isNotBlank() }
                            if (plot != null) {
                                Spacer(modifier = Modifier.height(24.dp))
                                DetailOverviewSection(
                                    title = if (isTv) "قصة المسلسل" else "القصة",
                                    overview = plot,
                                    emptyText = plot
                                )
                            }
                            loaded.trailers.firstOrNull()?.let { trailer ->
                                Spacer(modifier = Modifier.height(16.dp))
                                AriaOutlinedButton(
                                    onClick = {
                                        runCatching {
                                            context.startActivity(
                                                android.content.Intent(
                                                    android.content.Intent.ACTION_VIEW,
                                                    android.net.Uri.parse(trailer)
                                                )
                                            )
                                        }.onFailure {
                                            Toast.makeText(
                                                context,
                                                "تعذّر فتح الإعلان التشويقي",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                ) {
                                    Text(
                                        text = "مشاهدة الإعلان التشويقي",
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }

                    if (loaded.actors.isNotEmpty()) {
                        item(key = "cast") {
                            Column(modifier = Modifier.padding(top = 24.dp)) {
                                Text(
                                    text = "طاقم العمل",
                                    style = MaterialTheme.typography.titleMedium
                                        .copy(fontWeight = FontWeight.Bold),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp)
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 20.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    itemsByKey(
                                        loaded.actors.take(20),
                                        id = { it.name }
                                    ) { actor ->
                                        CastCircleCard(
                                            name = actor.name,
                                            imageUrl = actor.imageUrl,
                                            role = actor.role
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (isTv) {
                        item(key = "episodes-head") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp)
                            ) {
                                Spacer(modifier = Modifier.height(24.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "الحلقات",
                                        style = MaterialTheme.typography.titleMedium
                                            .copy(fontWeight = FontWeight.Bold),
                                        modifier = Modifier.weight(1f)
                                    )
                                    AriaIconButton(
                                        onClick = {
                                            episodesReversed = !episodesReversed
                                            ExtensionHost.setEpisodesReversed(
                                                context, providerName, episodesReversed
                                            )
                                        },
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(
                                                if (episodesReversed) {
                                                    MaterialTheme.colorScheme.primary
                                                        .copy(alpha = 0.16f)
                                                } else {
                                                    MaterialTheme.colorScheme.surfaceVariant
                                                }
                                            )
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.SwapVert,
                                            contentDescription = "عكس ترتيب الحلقات",
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                                if (groups.size > 1) {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        groups.forEach { group ->
                                            ChoiceChip(
                                                label = groupLabel(group),
                                                selected = group == selectedGroup,
                                                onClick = { selectedGroup = group }
                                            )
                                        }
                                    }
                                }
                                if (seasons.size > 1) {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    LazyRow(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        itemsByKey(seasons, id = { it }) { season ->
                                            ChoiceChip(
                                                label = "الموسم $season",
                                                selected = season == selectedSeason,
                                                onClick = { selectedSeason = season }
                                            )
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(14.dp))
                            }
                        }
                        items(
                            visibleEpisodes.take(visibleCount),
                            key = { episode ->
                                "ep-${episode.group}-${episode.season}-${episode.episode}-${episode.data}"
                            }
                        ) { episode ->
                            val season = episode.season ?: 1
                            val number = numberOf(episode)
                            val local = downloadedFile(season, number)
                            val isResume = resumeItem != null &&
                                resumeItem.season == season &&
                                resumeItem.episode == number
                            ExtensionEpisodeRow(
                                episode = episode,
                                number = number,
                                fallbackPoster = loaded.posterUrl.orEmpty(),
                                resolving = resolvingKey == episode.data,
                                isDownloaded = local != null,
                                hasSubtitle = hasSubtitle(season, number),
                                isLastWatched = isResume,
                                progressFraction = if (isResume) {
                                    resumeItem?.let {
                                        if (it.durationMs > 0) {
                                            it.positionMs.toFloat() / it.durationMs
                                        } else {
                                            null
                                        }
                                    }
                                } else {
                                    null
                                },
                                onPlay = {
                                    if (local != null) {
                                        onPlayClick(
                                            ExtensionHost.mediaIdFor(
                                                parentId, season, number, true
                                            ),
                                            episodePlayTitle(
                                                loaded.name, episode, number
                                            ),
                                            local.localFilePath
                                        )
                                    } else {
                                        play(
                                            data = episode.data,
                                            season = season,
                                            episode = number,
                                            playTitle = episodePlayTitle(
                                                loaded.name, episode, number
                                            )
                                        )
                                    }
                                },
                                onDownload = {
                                    download(
                                        data = episode.data,
                                        season = episode.season ?: 1,
                                        episode = number,
                                        stillPath = episode.posterUrl.orEmpty()
                                    )
                                }
                            )
                        }
                        if (visibleCount < visibleEpisodes.size) {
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
                                        text = "عرض المزيد (${ArabicPlural.episodes(visibleEpisodes.size - visibleCount)})",
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }

                    if (loaded.recommendations.isNotEmpty()) {
                        item(key = "recommendations") {
                            Column(modifier = Modifier.padding(top = 24.dp)) {
                                Text(
                                    text = "مقترحات من $extensionLabel",
                                    style = MaterialTheme.typography.titleMedium
                                        .copy(fontWeight = FontWeight.Bold),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 20.dp)
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 20.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    itemsByKey(
                                        loaded.recommendations,
                                        id = { it.url }
                                    ) { item ->
                                        val itemProvider = item.apiName
                                            .ifBlank { providerName }
                                        val itemParentId = ExtensionHost
                                            .parentIdFor(itemProvider, item.url)
                                        val itemMediaType = if (
                                            item.type == "Movie" ||
                                            item.type == "AnimeMovie"
                                        ) {
                                            "movie"
                                        } else {
                                            "tv"
                                        }
                                        PosterCard(
                                            title = item.name,
                                            posterRaw = item.posterUrl.orEmpty(),
                                            rating = item.score ?: 0.0,
                                            subtitle = item.year?.toString().orEmpty(),
                                            cardWidth = 104.dp,
                                            posterHeight = 150.dp,
                                            cornerRadius = 14.dp,
                                            isInMyList = watchlistItems.any {
                                                it.id == itemParentId
                                            },
                                            onToggleMyList = {
                                                com.aria.stream.data.local
                                                    .WorkRefStore.putAsync(
                                                        context,
                                                        com.aria.stream.data.local
                                                            .WorkRefEntity(
                                                                parentId = itemParentId,
                                                                kind = "extension",
                                                                providerName = itemProvider,
                                                                detailUrl = item.url,
                                                                title = item.name,
                                                                posterUrl = item.posterUrl
                                                                    .orEmpty(),
                                                                mediaType = itemMediaType,
                                                                extensionLabel = extensionLabel
                                                            )
                                                    )
                                                viewModel.toggleWatchlist(
                                                    itemParentId,
                                                    item.name,
                                                    item.posterUrl.orEmpty(),
                                                    itemMediaType,
                                                    item.score ?: 0.0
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
                                            onClick = {
                                                onOpenExtensionDetail(
                                                    item.apiName.ifBlank { providerName },
                                                    item.url,
                                                    item.name,
                                                    item.posterUrl.orEmpty()
                                                )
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
        // The real floating capsule, same as TMDB: share (an aria://ext
        // link back to this page, plus the extension's own url as text),
        // subtitle download, my list with the status long press, and
        // poster/backdrop in the dots menu.
        DetailActionCapsule(
            expanded = menuExpanded,
            onExpandedChange = { menuExpanded = it },
            viewModel = viewModel,
            isInMyList = watchlistItems.any { it.id == parentId },
            onToggleMyList = {
                saveWorkRef()
                viewModel.toggleWatchlist(
                    id = parentId,
                    title = loaded?.name ?: titleParams,
                    posterPath = loaded?.posterUrl ?: posterParams,
                    mediaType = if (isTv) "tv" else "movie",
                    rating = loaded?.score ?: 0.0
                )
            },
            onSaveWithStatus = { status ->
                saveWorkRef()
                viewModel.saveToWatchlistWithStatus(
                    parentId,
                    loaded?.name ?: titleParams,
                    loaded?.posterUrl ?: posterParams,
                    if (isTv) "tv" else "movie",
                    loaded?.score ?: 0.0,
                    status
                )
            },
            onShare = {
                shareShowUrl(
                    context,
                    loaded?.name ?: titleParams,
                    com.aria.stream.utils.ShareLinks.extensionUrl(
                        providerName, detailUrl, loaded?.name ?: titleParams
                    ) + "\n" + detailUrl
                )
            },
            onDownloadSubtitle = { showSubtitleSheet = true },
            posterUrl = loaded?.posterUrl ?: posterParams,
            backdropUrl = loaded?.backgroundPosterUrl
                ?: loaded?.posterUrl ?: posterParams,
            imageTitle = loaded?.name ?: titleParams,
            onViewImage = onViewImage,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .zIndex(1f)
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp)
        )
    }

    downloadChoices?.let { choices ->
        DownloadQualitySheet(
            files = choices.files,
            sourceLabel = extensionLabel,
            onDismiss = { downloadChoices = null },
            onPick = { file ->
                downloadChoices = null
                viewModel.requestDownload(
                    mediaId = parentId,
                    title = choices.title,
                    posterPath = choices.posterUrl,
                    stillPath = choices.stillPath,
                    mediaType = if (isTv) "tv" else "movie",
                    season = choices.season,
                    episode = choices.episode,
                    quality = com.aria.stream.utils.QualityLabels
                        .qualityText(file.sizeString, file.resolution)
                        ?: "جودة غير محددة",
                    customUrl = file.url,
                    customHeaders = file.headers,
                    source = ExtensionHost.downloadSourceFor(extensionLabel),
                    expectedSizeBytes = file.size
                )
                Toast.makeText(context, "بدأ التنزيل", Toast.LENGTH_SHORT).show()
            }
        )
    }
    if (showSubtitleSheet) {
        SubtitleDownloadSheet(
            workId = parentId,
            title = loaded?.name ?: titleParams,
            posterPath = loaded?.posterUrl ?: posterParams,
            isTv = isTv,
            season = if (isTv) resumeItem?.season ?: selectedSeason else 0,
            episode = if (isTv) resumeItem?.episode ?: 1 else 0,
            viewModel = viewModel,
            onDismiss = { showSubtitleSheet = false }
        )
    }
}

private data class DownloadChoices(
    val title: String,
    val posterUrl: String,
    val stillPath: String,
    val season: Int,
    val episode: Int,
    val files: List<VideoFile>,
)

@Composable
private fun ExtensionEpisodeRow(
    episode: ExtensionEpisodeItem,
    number: Int,
    fallbackPoster: String,
    resolving: Boolean,
    onPlay: () -> Unit,
    onDownload: () -> Unit,
    isDownloaded: Boolean = false,
    hasSubtitle: Boolean = false,
    isLastWatched: Boolean = false,
    progressFraction: Float? = null,
) {
    Box(
        modifier = Modifier
            .padding(horizontal = 14.dp, vertical = 2.dp)
            .then(
                if (isLastWatched) {
                    Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
                        )
                } else {
                    Modifier
                }
            )
    ) {
    EpisodeRowBase(
        onClick = onPlay,
        modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp)
    ) {
        EpisodeThumb(raw = episode.posterUrl?.takeIf { it.isNotBlank() } ?: fallbackPoster)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = episode.name?.takeIf { it.isNotBlank() }
                    ?: "الحلقة $number",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (resolving) {
                    "جارٍ جلب الروابط…"
                } else {
                    episodeSubtitle(episode, number)
                },
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            episode.description?.takeIf { it.isNotBlank() }?.let { description ->
                Text(
                    text = description,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            EpisodeStateBadges(
                isDownloaded = isDownloaded,
                hasSubtitle = hasSubtitle,
                isLastWatched = isLastWatched,
                progressFraction = progressFraction,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
        AriaIconButton(
            onClick = onDownload,
            modifier = Modifier.size(44.dp)
        ) {
            Icon(
                imageVector = AriaIcons.Download,
                contentDescription = "تنزيل الحلقة",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
        }
    }
    }
}

@Composable
private fun ChoiceChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.surfaceVariant
            )
            .pressClickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) {
        Text(
            text = label,
            color = if (selected) MaterialTheme.colorScheme.onPrimary
            else MaterialTheme.colorScheme.onBackground,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            fontSize = 13.sp
        )
    }
}

private fun groupLabel(group: String): String = when {
    group.equals("Subbed", true) -> "مترجم"
    group.equals("Dubbed", true) -> "مدبلج"
    else -> group
}

private fun episodeSubtitle(
    episode: ExtensionEpisodeItem,
    number: Int,
): String {
    val parts = mutableListOf<String>()
    val season = episode.season ?: 1
    parts.add("الموسم $season • الحلقة $number")
    episode.group?.let { parts.add(groupLabel(it)) }
    episode.runTime?.takeIf { it > 0 }?.let { parts.add(ArabicPlural.minutes(it)) }
    episode.score?.takeIf { it > 0 }?.let {
        parts.add(String.format(java.util.Locale.US, "%.1f", it))
    }
    return parts.joinToString(" • ")
}

private fun episodePlayTitle(
    title: String,
    episode: ExtensionEpisodeItem,
    number: Int,
): String =
    "$title - الموسم ${episode.season ?: 1} الحلقة $number"

private fun detailMetaText(detail: ExtensionDetailItem, isTv: Boolean): String {
    val typeLabel = when (detail.type) {
        "Anime" -> "أنمي"
        "AnimeMovie" -> "فيلم أنمي"
        "TvSeries" -> "مسلسل"
        "Movie" -> "فيلم"
        "Cartoon" -> "رسوم متحركة"
        "OVA" -> "OVA"
        "AsianDrama" -> "دراما آسيوية"
        "Live" -> "بث مباشر"
        "Documentary" -> "وثائقي"
        else -> detail.type
    }
    val parts = mutableListOf(typeLabel)
    if (isTv) {
        parts.add(ArabicPlural.episodes(detail.episodes.size))
    } else {
        detail.duration?.takeIf { it > 0 }?.let { parts.add(ArabicPlural.minutes(it)) }
    }
    when (detail.showStatus) {
        "Ongoing" -> parts.add("مستمر")
        "Completed" -> parts.add("مكتمل")
    }
    return parts.joinToString(" • ")
}
