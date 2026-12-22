package com.aria.stream.ui.screens

import com.aria.stream.ui.components.rememberSettledEmpty

import androidx.lifecycle.compose.collectAsStateWithLifecycle

import com.aria.stream.ui.components.AriaItemFadeOutSpec
import com.aria.stream.ui.components.AriaItemPlacementSpec
import com.aria.stream.ui.components.ShowRow
import com.aria.stream.ui.components.SwipeToDelete

import com.aria.stream.ui.components.AriaIcons

import androidx.compose.material3.Icon

import androidx.compose.foundation.shape.CircleShape

import androidx.compose.foundation.layout.statusBarsPadding

import androidx.compose.foundation.layout.PaddingValues

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aria.stream.ui.components.SharedAsyncImage
import com.aria.stream.data.local.ContinueWatchingItem
import com.aria.stream.ui.components.home.ContinueWatchingCard
import com.aria.stream.ui.components.home.ContinueWatchingLayout
import com.aria.stream.ui.viewmodel.LikedShow
import com.aria.stream.ui.viewmodel.MovieViewModel
import com.aria.stream.utils.itemsByKey
import androidx.compose.animation.togetherWith
import com.aria.stream.ui.components.navigation.AriaSegmented

/**
 * "السجل": one page, two lists. A capsule segmented control switches between
 * what he started watching and what he liked.
 */
@Composable
fun HistoryScreen(
    viewModel: MovieViewModel,
    onBack: () -> Unit,
    onResume: (ContinueWatchingItem) -> Unit,
    onOpenLiked: (LikedShow) -> Unit,
    onOpenDetails: (ContinueWatchingItem) -> Unit = {},
    onViewPoster: (ContinueWatchingItem) -> Unit = {}
) {
    // Same as the downloads tabs: the chosen list comes back after the process
    // is killed, instead of resetting to the first one.
    var tab by rememberSaveable { mutableStateOf(0) }
    val watching by viewModel.continueWatching.collectAsStateWithLifecycle()
    val liked by viewModel.likedShows.collectAsStateWithLifecycle()
    val settledWatchingEmpty = rememberSettledEmpty(watching.isEmpty())
    val settledLikedEmpty = rememberSettledEmpty(liked.isEmpty())

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Content scrolls edge to edge under the floating controls, and
        // slides in the reading direction when the segment changes.
        androidx.compose.animation.AnimatedContent(
            targetState = tab,
            transitionSpec = {
                val forward = targetState > initialState
                val dir = if (forward) -1 else 1
                (androidx.compose.animation.slideInHorizontally(
                    animationSpec = androidx.compose.animation.core.tween(250),
                    initialOffsetX = { full -> dir * full / 6 }
                ) + androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(250))) togetherWith
                    (androidx.compose.animation.slideOutHorizontally(
                        animationSpec = androidx.compose.animation.core.tween(250),
                        targetOffsetX = { full -> -dir * full / 6 }
                    ) + androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(200)))
            },
            label = "history_tab"
        ) { currentTab ->
        if (currentTab == 0) {
            if (settledWatchingEmpty) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 20.dp),
                    contentAlignment = Alignment.Center
                ) { EmptyLine("لم تبدأ مشاهدة أي عمل بعد.") }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 118.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsByKey(watching, id = { it.id }) { item ->
                        SwipeToDelete(
                            onDelete = { viewModel.removeFromContinueWatching(item.id) },
                            cornerRadius = 16.dp,
                            modifier = Modifier.animateItem(
                                placementSpec = AriaItemPlacementSpec,
                                fadeOutSpec = AriaItemFadeOutSpec
                            )
                        ) {
                            ContinueWatchingCard(
                                item = item,
                                layout = ContinueWatchingLayout.Row,
                                onClick = { onResume(item) },
                                onOpenDetails = { onOpenDetails(item) },
                                onViewPoster = { onViewPoster(item) },
                                onRemove = { viewModel.removeFromContinueWatching(item.id) }
                            )
                        }
                    }
                }
            }
        } else {
            if (settledLikedEmpty) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 20.dp),
                    contentAlignment = Alignment.Center
                ) { EmptyLine("لم تُعجب بأي عمل بعد. اللايك يظهر هنا.") }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 118.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsByKey(liked, id = { it.mediaKey }) { show ->
                        SwipeToDelete(
                            onDelete = { viewModel.unlikeShow(show) },
                            cornerRadius = 16.dp,
                            modifier = Modifier.animateItem(
                                placementSpec = AriaItemPlacementSpec,
                                fadeOutSpec = AriaItemFadeOutSpec
                            )
                        ) {
                            LikedShowRow(show = show, onClick = { onOpenLiked(show) })
                        }
                    }
                }
            }
        }

        }

        // Floating controls: a round back button and the capsule, nothing solid
        // behind them, the same language as the rest of the player and home.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.92f))
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = AriaIcons.ChevronRight,
                    contentDescription = "رجوع",
                    tint = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.size(20.dp)
                )
            }
            AriaSegmented(
                options = listOf("متابعة المشاهدة", "أعجبني"),
                selected = tab,
                onSelect = { tab = it },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun EmptyLine(text: String) {
    Text(
        text = text,
        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(top = 12.dp)
    )
}

@Composable
private fun LikedShowRow(show: LikedShow, onClick: () -> Unit) {
    ShowRow(
        title = show.title,
        posterRaw = show.posterPath,
        subtitle = if (show.mediaType == "tv") "مسلسل" else "فيلم",
        posterWidth = 58.dp,
        posterHeight = 84.dp,
        cornerRadius = 16.dp,
        titleMaxLines = 2,
        onClick = onClick
    )
}


