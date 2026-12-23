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
import com.aria.stream.ui.components.AriaSheet
import com.aria.stream.ui.components.EpisodeRowBase
import com.aria.stream.ui.components.EpisodeThumb
import com.aria.stream.ui.components.PosterCard
import com.aria.stream.ui.components.detail.DetailBackButton
import com.aria.stream.ui.components.detail.DetailHeader
import com.aria.stream.ui.components.detail.DetailOverviewSection
import com.aria.stream.ui.components.detail.DetailPrimaryActionButton
import com.aria.stream.ui.components.detail.DetailSkeleton
import com.aria.stream.ui.components.detail.ErrorContent
import com.aria.stream.ui.components.floatingMaterial
import com.aria.stream.ui.components.pressClickable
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
    onPlayClick: (mediaId: String, title: String) -> Unit,
    onOpenExtensionDetail: (providerName: String, url: String, title: String, posterUrl: String) -> Unit,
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
                viewModel.rememberPlaybackSource(
                    parentId = ExtensionHost.parentIdFor(providerName, detailUrl),
                    title = loaded.name,
                    posterPath = loaded.posterUrl.orEmpty(),
                    isMovieBox = false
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
    var selectedSeason by remember(providerName, detailUrl) { mutableIntStateOf(0) }
    var selectedGroup by remember(providerName, detailUrl) { mutableStateOf<String?>(null) }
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
    var visibleCount by remember(selectedSeason, selectedGroup) { mutableIntStateOf(30) }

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
                            "$extensionLabel مرجّعش روابط تشغيل للعنصر ده",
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
                },
            )
            onPlayClick(mediaId, playTitle)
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
                    "الروابط المتاحة HLS بس، والتنزيل مش بيدعمها لسه",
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
                                    text = "العنصر ده لسه منزلش عند $extensionLabel",
                                    fontSize = 13.sp,
                                    color = MaterialTheme.colorScheme.onBackground
                                        .copy(alpha = 0.65f),
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            } else if (isTv) {
                                val first = visibleEpisodes.minByOrNull { it.episode ?: Int.MAX_VALUE }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    DetailPrimaryActionButton(
                                        text = if (resolvingKey != null) "جاري جلب الروابط…"
                                        else "مشاهدة الآن",
                                        icon = AriaIcons.PlayCircle,
                                        onClick = {
                                            if (first != null) {
                                                play(
                                                    data = first.data,
                                                    season = first.season ?: 1,
                                                    episode = first.episode ?: 1,
                                                    playTitle = episodePlayTitle(loaded.name, first)
                                                )
                                            }
                                        },
                                        modifier = Modifier.weight(1.5f)
                                    )
                                }
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    DetailPrimaryActionButton(
                                        text = if (resolvingKey != null) "جاري جلب الروابط…"
                                        else "مشاهدة الآن",
                                        icon = AriaIcons.PlayCircle,
                                        onClick = {
                                            play(
                                                data = loaded.dataUrl ?: loaded.url,
                                                season = 0,
                                                episode = 0,
                                                playTitle = loaded.name
                                            )
                                        },
                                        modifier = Modifier.weight(1.5f)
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
                            ExtensionEpisodeRow(
                                episode = episode,
                                fallbackPoster = loaded.posterUrl.orEmpty(),
                                resolving = resolvingKey == episode.data,
                                onPlay = {
                                    play(
                                        data = episode.data,
                                        season = episode.season ?: 1,
                                        episode = episode.episode ?: 1,
                                        playTitle = episodePlayTitle(loaded.name, episode)
                                    )
                                },
                                onDownload = {
                                    download(
                                        data = episode.data,
                                        season = episode.season ?: 1,
                                        episode = episode.episode ?: 1,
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
                                        text = "عرض المزيد (${visibleEpisodes.size - visibleCount} حلقة)",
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
                                        PosterCard(
                                            title = item.name,
                                            posterRaw = item.posterUrl.orEmpty(),
                                            rating = item.score ?: 0.0,
                                            subtitle = item.year?.toString().orEmpty(),
                                            cardWidth = 104.dp,
                                            posterHeight = 150.dp,
                                            cornerRadius = 14.dp,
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

        // Which extension this page belongs to, floating like the header.
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .zIndex(1f)
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .height(44.dp)
                .floatingMaterial(
                    shape = RoundedCornerShape(50.dp),
                    color = MaterialTheme.colorScheme.surface,
                    borderColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                )
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = extensionLabel,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }

    downloadChoices?.let { choices ->
        AriaSheet(
            onDismissRequest = { downloadChoices = null },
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
                Text(
                    text = "اختر جودة التنزيل",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "من $extensionLabel، وهيتعلّم التنزيل باسم الإضافة.",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f)
                )
                choices.files.forEach { file ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .pressClickable {
                                downloadChoices = null
                                viewModel.requestDownload(
                                    mediaId = ExtensionHost.parentIdFor(
                                        providerName, detailUrl
                                    ),
                                    title = choices.title,
                                    posterPath = choices.posterUrl,
                                    stillPath = choices.stillPath,
                                    mediaType = if (isTv) "tv" else "movie",
                                    season = choices.season,
                                    episode = choices.episode,
                                    quality = if (file.resolution > 0) {
                                        "${file.resolution}p"
                                    } else {
                                        "جودة غير محددة"
                                    },
                                    customUrl = file.url,
                                    customHeaders = file.headers,
                                    source = ExtensionHost.downloadSourceFor(extensionLabel),
                                    expectedSizeBytes = file.size
                                )
                                Toast.makeText(
                                    context, "بدأ التنزيل", Toast.LENGTH_SHORT
                                ).show()
                            }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = AriaIcons.Download,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (file.resolution > 0) "${file.resolution}p"
                                else "جودة غير محددة",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            val sub = listOf(file.sizeString, file.streamType.uppercase())
                                .filter { it.isNotBlank() }
                                .joinToString(" • ")
                            if (sub.isNotBlank()) {
                                Text(
                                    text = sub,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onBackground
                                        .copy(alpha = 0.65f)
                                )
                            }
                        }
                    }
                }
            }
        }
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
    fallbackPoster: String,
    resolving: Boolean,
    onPlay: () -> Unit,
    onDownload: () -> Unit,
) {
    EpisodeRowBase(
        onClick = onPlay,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
    ) {
        EpisodeThumb(raw = episode.posterUrl?.takeIf { it.isNotBlank() } ?: fallbackPoster)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = episode.name?.takeIf { it.isNotBlank() }
                    ?: "الحلقة ${episode.episode ?: ""}".trim(),
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (resolving) "جاري جلب الروابط…" else episodeSubtitle(episode),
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

private fun episodeSubtitle(episode: ExtensionEpisodeItem): String {
    val parts = mutableListOf<String>()
    val season = episode.season ?: 1
    val number = episode.episode
    if (number != null) parts.add("الموسم $season • الحلقة $number")
    episode.group?.let { parts.add(groupLabel(it)) }
    episode.runTime?.takeIf { it > 0 }?.let { parts.add(ArabicPlural.minutes(it)) }
    episode.score?.takeIf { it > 0 }?.let {
        parts.add(String.format(java.util.Locale.US, "%.1f", it))
    }
    return parts.joinToString(" • ")
}

private fun episodePlayTitle(title: String, episode: ExtensionEpisodeItem): String =
    "$title - الموسم ${episode.season ?: 1} الحلقة ${episode.episode ?: 1}"

private fun detailMetaText(detail: ExtensionDetailItem, isTv: Boolean): String {
    val typeLabel = when (detail.type) {
        "Anime" -> "أنمي"
        "AnimeMovie" -> "فيلم أنمي"
        "TvSeries" -> "مسلسل"
        "Movie" -> "فيلم"
        "Cartoon" -> "كرتون"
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
