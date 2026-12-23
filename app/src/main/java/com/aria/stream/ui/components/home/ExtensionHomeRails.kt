package com.aria.stream.ui.components.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aria.stream.data.local.RecentViewedItem
import com.aria.stream.data.local.WatchlistEntity
import com.aria.stream.extensions.ExtensionHost
import com.aria.stream.extensions.ExtensionProviderInfo
import com.aria.stream.extensions.ExtensionSearchItem
import com.aria.stream.mal.MalAnime
import com.aria.stream.mal.MalClient
import com.aria.stream.ui.components.PosterCard
import com.aria.stream.ui.components.shareShowUrl
import com.aria.stream.ui.screens.malParentId
import com.aria.stream.ui.viewmodel.MovieViewModel
import com.aria.stream.utils.itemsByKey
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

/** One extension's home rail: its first main-page section. */
private data class ExtensionRail(
    val provider: ExtensionProviderInfo,
    val label: String,
    val sectionName: String,
    val items: List<ExtensionSearchItem>,
)

/**
 * Home rails for the extension side, below the TMDB sections so
 * they never disturb them: one rail per enabled extension that
 * declares a main page (its first section), then MAL's ranking.
 * Cards are the same PosterCard, with my-list and share, and a
 * tap opens the work's own detail page through [onOpenWork].
 * A provider that fails or times out simply has no rail; the
 * home page never waits on it.
 */
@Composable
fun ExtensionHomeRails(
    viewModel: MovieViewModel,
    watchlistItems: List<WatchlistEntity>,
    onOpenWork: (
        parentId: String,
        mediaType: String,
        title: String,
        poster: String,
    ) -> Unit,
    onShareMal: (title: String, malId: Int) -> Unit,
) {
    val context = LocalContext.current
    val providers by ExtensionHost.providers.collectAsStateWithLifecycle()
    val installed by ExtensionHost.installed.collectAsStateWithLifecycle()

    val mainPageProviders = remember(providers) {
        providers.filter { it.hasMainPage && it.mainPage.isNotEmpty() }
    }
    var rails by remember { mutableStateOf<List<ExtensionRail>>(emptyList()) }
    val providersKey = mainPageProviders.joinToString(",") { it.providerName }
    LaunchedEffect(providersKey) {
        if (mainPageProviders.isEmpty()) {
            rails = emptyList()
            return@LaunchedEffect
        }
        val manager = ExtensionHost.manager(context)
        rails = coroutineScope {
            mainPageProviders.map { provider ->
                async {
                    val result = withTimeoutOrNull(20_000L) {
                        manager.getMainPage(provider.providerName, provider.mainPage.first())
                    }?.getOrNull()
                    val section = result?.sections
                        ?.firstOrNull { it.items.isNotEmpty() }
                        ?: return@async null
                    ExtensionRail(
                        provider = provider,
                        label = ExtensionHost.labelFor(
                            provider, providers, installed
                        ),
                        sectionName = section.name,
                        items = section.items.take(20),
                    )
                }
            }.awaitAll().filterNotNull()
        }
    }

    var malItems by remember { mutableStateOf<List<MalAnime>>(emptyList()) }
    LaunchedEffect(Unit) {
        malItems = MalClient.ranking().getOrNull().orEmpty()
    }

    Column {
        rails.forEach { rail ->
            key(rail.provider.providerName) {
                RailTitle(
                    if (rail.sectionName.isBlank()) {
                        rail.label
                    } else {
                        "${rail.label} • ${rail.sectionName}"
                    }
                )
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    itemsByKey(rail.items, id = { it.url }) { item ->
                        val itemProvider = item.apiName.ifBlank {
                            rail.provider.providerName
                        }
                        val parentId = ExtensionHost
                            .parentIdFor(itemProvider, item.url)
                        val mediaType = if (
                            item.type == "Movie" || item.type == "AnimeMovie"
                        ) {
                            "movie"
                        } else {
                            "tv"
                        }
                        fun saveRef() {
                            com.aria.stream.data.local.WorkRefStore.putAsync(
                                context,
                                com.aria.stream.data.local.WorkRefEntity(
                                    parentId = parentId,
                                    kind = "extension",
                                    providerName = itemProvider,
                                    detailUrl = item.url,
                                    title = item.name,
                                    posterUrl = item.posterUrl.orEmpty(),
                                    mediaType = mediaType,
                                    extensionLabel = rail.label,
                                )
                            )
                        }
                        PosterCard(
                            title = item.name,
                            posterRaw = item.posterUrl.orEmpty(),
                            rating = item.score ?: 0.0,
                            subtitle = item.year?.toString().orEmpty(),
                            cardWidth = 120.dp,
                            posterHeight = 175.dp,
                            isInMyList = watchlistItems.any { it.id == parentId },
                            onToggleMyList = {
                                saveRef()
                                viewModel.toggleWatchlist(
                                    parentId, item.name,
                                    item.posterUrl.orEmpty(),
                                    mediaType, item.score ?: 0.0
                                )
                            },
                            onShare = {
                                saveRef()
                                shareShowUrl(
                                    context,
                                    item.name,
                                    com.aria.stream.utils.ShareLinks
                                        .extensionUrl(
                                            itemProvider, item.url, item.name
                                        ) + "\n" + item.url
                                )
                            },
                            onClick = {
                                saveRef()
                                viewModel.recordRecentView(
                                    RecentViewedItem(
                                        id = parentId,
                                        title = item.name,
                                        posterPath = item.posterUrl.orEmpty(),
                                        mediaType = mediaType,
                                        year = item.year?.toString().orEmpty(),
                                        rating = item.score ?: 0.0,
                                        isMovieBox = false
                                    )
                                )
                                onOpenWork(
                                    parentId, mediaType, item.name,
                                    item.posterUrl.orEmpty()
                                )
                            }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(28.dp))
            }
        }

        if (malItems.isNotEmpty()) {
            RailTitle("أنمي رائج على MAL")
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                itemsByKey(malItems, id = { it.malId }) { item ->
                    val parentId = malParentId(item.malId)
                    val mediaType = if (item.isMovie) "movie" else "tv"
                    PosterCard(
                        title = item.title,
                        posterRaw = item.posterUrl.orEmpty(),
                        rating = item.score ?: 0.0,
                        subtitle = item.year?.toString().orEmpty(),
                        cardWidth = 120.dp,
                        posterHeight = 175.dp,
                        isInMyList = watchlistItems.any { it.id == parentId },
                        onToggleMyList = {
                            com.aria.stream.data.local.WorkRefStore.putAsync(
                                context,
                                com.aria.stream.data.local.WorkRefEntity(
                                    parentId = parentId,
                                    kind = "mal",
                                    malId = item.malId,
                                    title = item.title,
                                    posterUrl = item.posterUrl.orEmpty(),
                                    mediaType = mediaType,
                                )
                            )
                            viewModel.toggleWatchlist(
                                parentId, item.title,
                                item.posterUrl.orEmpty(),
                                mediaType, item.score ?: 0.0
                            )
                        },
                        onShare = { onShareMal(item.title, item.malId) },
                        onClick = {
                            viewModel.recordRecentView(
                                RecentViewedItem(
                                    id = parentId,
                                    title = item.title,
                                    posterPath = item.posterUrl.orEmpty(),
                                    mediaType = mediaType,
                                    year = item.year?.toString().orEmpty(),
                                    rating = item.score ?: 0.0,
                                    isMovieBox = false
                                )
                            )
                            onOpenWork(
                                parentId, mediaType, item.title,
                                item.posterUrl.orEmpty()
                            )
                        }
                    )
                }
            }
            Spacer(modifier = Modifier.height(28.dp))
        }
    }
}

@Composable
private fun RailTitle(title: String) {
    Text(
        text = title,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp),
        style = MaterialTheme.typography.titleMedium
            .copy(fontWeight = FontWeight.Bold),
        color = MaterialTheme.colorScheme.onBackground,
        maxLines = 1,
    )
}
