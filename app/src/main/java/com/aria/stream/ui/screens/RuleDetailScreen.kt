package com.aria.stream.ui.screens

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aria.stream.data.remote.rules.RuleDetails
import com.aria.stream.data.remote.rules.RuleEpisode
import com.aria.stream.data.remote.rules.RulesCatalog
import com.aria.stream.data.remote.rules.RulesEngine
import com.aria.stream.data.remote.rules.RulesIdentity
import com.aria.stream.ui.components.AriaIconButton
import com.aria.stream.ui.components.AriaIcons
import com.aria.stream.ui.components.EpisodeRowBase
import com.aria.stream.ui.components.EpisodeThumb
import com.aria.stream.ui.components.detail.DetailBackButton
import com.aria.stream.ui.components.detail.DetailHeader
import com.aria.stream.ui.components.detail.DetailOverviewSection
import com.aria.stream.ui.components.detail.DetailPrimaryActionButton
import com.aria.stream.ui.components.detail.DetailSkeleton
import com.aria.stream.ui.components.detail.ErrorContent
import com.aria.stream.ui.viewmodel.MovieViewModel
import kotlinx.coroutines.launch

/**
 * Detail page for a rule-driven source work, in its own source's identity:
 * poster, overview and episode stills come from the source itself, with
 * no TMDB matching. The same screen serves every catalog source.
 */
@Composable
fun RuleDetailScreen(
    sourceId: String,
    slug: String,
    mediaType: String,
    titleParams: String = "",
    posterParams: String = "",
    viewModel: MovieViewModel,
    onBackClick: () -> Unit,
    onPlayClick: (String, String, Int, Int) -> Unit,
    onViewImage: (String, String, String) -> Unit = { _, _, _ -> }
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val ruleSources by RulesCatalog.sources.collectAsStateWithLifecycle()
    val source = ruleSources.firstOrNull { it.id == sourceId }

    var details by remember(sourceId, slug) { mutableStateOf<RuleDetails?>(null) }
    var errorMessage by remember(sourceId, slug) { mutableStateOf<String?>(null) }
    var retryTrigger by remember { mutableIntStateOf(0) }
    var downloadingEpisode by remember { mutableStateOf<Int?>(null) }
    var visibleEpisodes by remember(sourceId, slug) { mutableIntStateOf(30) }

    LaunchedEffect(Unit) { RulesCatalog.load(context) }

    LaunchedEffect(sourceId, slug, retryTrigger) {
        val current = RulesCatalog.source(sourceId)
        if (current == null) {
            // Catalog may still be loading from disk or network.
            if (retryTrigger == 0) return@LaunchedEffect
            errorMessage = "المصدر $sourceId غير موجود في فهرس المصادر الحالي"
            return@LaunchedEffect
        }
        errorMessage = null
        RulesEngine.details(context, current, slug)
            .onSuccess { details = it }
            .onFailure { errorMessage = it.message ?: "تعذر تحميل تفاصيل العمل" }
    }

    // Retry once the catalog lands if the first attempt ran before it.
    LaunchedEffect(ruleSources) {
        if (details == null && source != null && retryTrigger == 0) retryTrigger = 1
    }

    val parentId = RulesIdentity.parentId(sourceId, slug)
    val isTv = mediaType == "tv"
    val displayTitle = details?.title?.ifBlank { null } ?: titleParams
    val displayPoster = details?.posterUrl?.ifBlank { null } ?: posterParams

    fun play(episode: Int) {
        val playTitle = if (isTv) {
            "$displayTitle - الحلقة $episode"
        } else {
            displayTitle
        }
        onPlayClick(parentId, playTitle, if (isTv) 1 else 0, if (isTv) episode else 0)
    }

    fun download(episode: Int, stillPath: String) {
        val current = source ?: return
        if (downloadingEpisode != null) return
        downloadingEpisode = episode
        scope.launch {
            val result = RulesEngine.streams(
                context, current, slug, if (isTv) episode else 1, isTv
            )
            downloadingEpisode = null
            result.onSuccess { files ->
                val downloadable = files.filter { it.streamType != "hls" }
                if (downloadable.isEmpty()) {
                    Toast.makeText(
                        context,
                        "التنزيل غير متاح لهذا البث، التشغيل فقط",
                        Toast.LENGTH_SHORT
                    ).show()
                    return@onSuccess
                }
                val preferred = com.aria.stream.utils.PlaybackSettings
                    .playbackQuality(context, current.id)
                val chosenResolution = com.aria.stream.utils.PlaybackSettings
                    .chooseResolution(downloadable.map { it.resolution }, preferred)
                val file = downloadable.firstOrNull { it.resolution == chosenResolution }
                    ?: downloadable.first()
                viewModel.requestDownload(
                    mediaId = parentId,
                    title = displayTitle,
                    posterPath = displayPoster,
                    stillPath = stillPath,
                    mediaType = if (isTv) "tv" else "movie",
                    season = if (isTv) 1 else 0,
                    episode = if (isTv) episode else 0,
                    quality = "${file.resolution}p",
                    customUrl = file.url,
                    customHeaders = file.headers,
                    source = current.id,
                    expectedSizeBytes = file.size
                )
                Toast.makeText(context, "بدأ التنزيل", Toast.LENGTH_SHORT).show()
            }.onFailure { failure ->
                Toast.makeText(
                    context,
                    failure.message ?: "تعذر جلب روابط التنزيل",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        when {
            details == null && errorMessage == null -> {
                Column(modifier = Modifier.fillMaxSize()) {
                    DetailSkeleton()
                }
            }
            details == null -> {
                Column(modifier = Modifier.fillMaxSize()) {
                    Spacer(modifier = Modifier.height(120.dp))
                    ErrorContent(
                        msg = errorMessage ?: "تعذر تحميل تفاصيل العمل",
                        onRetry = { retryTrigger++ }
                    )
                }
            }
            else -> {
                val data = details!!
                val episodes = data.episodes
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 32.dp)
                ) {
                    item(key = "header") {
                        DetailHeader(
                            backdropUrl = data.backdropUrl,
                            title = displayTitle,
                            year = data.year.ifBlank { null },
                            rating = data.rating,
                            metaText = listOfNotNull(
                                source?.name,
                                data.altTitle.ifBlank { null },
                                if (episodes.isNotEmpty()) "${episodes.size} حلقة" else null
                            ).joinToString(" • "),
                            genres = data.genres,
                            centerPosterUrl = displayPoster.ifBlank { null }
                        ) {}
                    }
                    item(key = "actions") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            DetailPrimaryActionButton(
                                text = if (isTv && episodes.isNotEmpty()) {
                                    "مشاهدة الحلقة ${episodes.first().number}"
                                } else {
                                    "مشاهدة الآن"
                                },
                                icon = AriaIcons.Play,
                                onClick = { play(episodes.firstOrNull()?.number ?: 1) },
                                modifier = Modifier.weight(1f)
                            )
                            AriaIconButton(
                                onClick = {
                                    download(
                                        episodes.firstOrNull()?.number ?: 1,
                                        episodes.firstOrNull()?.posterUrl.orEmpty()
                                    )
                                },
                                modifier = Modifier.size(52.dp)
                            ) {
                                androidx.compose.material3.Icon(
                                    imageVector = AriaIcons.Download,
                                    contentDescription = "تنزيل"
                                )
                            }
                        }
                    }
                    if (data.overview.isNotBlank() || data.meta.isNotEmpty()) {
                        item(key = "overview") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp)
                            ) {
                                DetailOverviewSection(
                                    title = "القصة",
                                    overview = data.overview.ifBlank { null },
                                    emptyText = "لا يوجد وصف متاح لهذا العمل."
                                )
                                if (data.meta.isNotEmpty()) {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    data.meta.forEach { (label, value) ->
                                        Text(
                                            text = "$label: $value",
                                            fontSize = 13.sp,
                                            color = MaterialTheme.colorScheme.onBackground
                                                .copy(alpha = 0.75f),
                                            modifier = Modifier.padding(vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                    if (isTv && episodes.isNotEmpty()) {
                        item(key = "episodes-title") {
                            Text(
                                text = "الحلقات",
                                style = MaterialTheme.typography.titleMedium
                                    .copy(fontWeight = FontWeight.Bold),
                                modifier = Modifier.padding(
                                    horizontal = 20.dp, vertical = 12.dp
                                )
                            )
                        }
                        items(
                            items = episodes.take(visibleEpisodes),
                            key = { "ep-${it.number}" }
                        ) { episode ->
                            RuleEpisodeRow(
                                episode = episode,
                                downloading = downloadingEpisode == episode.number,
                                onPlay = { play(episode.number) },
                                onDownload = { download(episode.number, episode.posterUrl) }
                            )
                        }
                        if (episodes.size > visibleEpisodes) {
                            item(key = "more") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    com.aria.stream.ui.components.AriaTextButton(
                                        onClick = { visibleEpisodes += 30 }
                                    ) {
                                        Text("عرض المزيد من الحلقات")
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
                .statusBarsPadding()
                .padding(16.dp)
        )
    }
}

@Composable
private fun RuleEpisodeRow(
    episode: RuleEpisode,
    downloading: Boolean,
    onPlay: () -> Unit,
    onDownload: () -> Unit
) {
    EpisodeRowBase(
        onClick = onPlay,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
    ) {
        EpisodeThumb(raw = episode.posterUrl)
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 12.dp)
        ) {
            Text(
                text = "الحلقة ${episode.number}",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onBackground
            )
            val subtitle = listOf(episode.title, episode.duration)
                .filter { it.isNotBlank() }
                .joinToString(" • ")
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        AriaIconButton(
            onClick = onDownload,
            enabled = !downloading,
            modifier = Modifier.size(44.dp)
        ) {
            androidx.compose.material3.Icon(
                imageVector = AriaIcons.Download,
                contentDescription = "تنزيل الحلقة ${episode.number}"
            )
        }
    }
}
