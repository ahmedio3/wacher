package com.aria.stream.ui.screens

import com.aria.stream.ui.components.IosIcons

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
import androidx.compose.runtime.collectAsState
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
import com.aria.stream.ui.components.home.ContinueWatchingRow
import com.aria.stream.ui.viewmodel.LikedShow
import com.aria.stream.ui.viewmodel.MovieViewModel
import com.aria.stream.utils.itemsByKey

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
    val watching by viewModel.continueWatching.collectAsState()
    val liked by viewModel.likedShows.collectAsState()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Content scrolls edge to edge under the floating controls.
        if (tab == 0) {
            if (watching.isEmpty()) {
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
                        ContinueWatchingRow(
                            item = item,
                            onClick = { onResume(item) },
                            onOpenDetails = { onOpenDetails(item) },
                            onViewPoster = { onViewPoster(item) },
                            onRemove = { viewModel.removeFromContinueWatching(item.id) }
                        )
                    }
                }
            }
        } else {
            if (liked.isEmpty()) {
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
                        LikedShowRow(show = show, onClick = { onOpenLiked(show) })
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
                    imageVector = IosIcons.ChevronRight,
                    contentDescription = "رجوع",
                    tint = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.size(20.dp)
                )
            }
            SegmentedCapsule(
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
    val poster = show.posterPath
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surface)
            .clickable(onClick = onClick)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(width = 58.dp, height = 84.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            if (poster.isNotBlank()) {
                SharedAsyncImage(
                    raw = poster,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = show.title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                fontSize = 14.sp
            )
            Text(
                text = if (show.mediaType == "tv") "مسلسل" else "فيلم",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.65f)
            )
        }
    }
}

/** iOS-style capsule with a sliding selection pill. */
@Composable
private fun SegmentedCapsule(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        options.forEachIndexed { index, label ->
            val isSelected = index == selected
            val weight = if (isSelected) 1.15f else 1f
            val alpha by animateFloatAsState(if (isSelected) 1f else 0f, label = "seg")
            Box(
                modifier = Modifier
                    .weight(weight)
                    .clip(RoundedCornerShape(11.dp))
                    .background(
                        if (isSelected) MaterialTheme.colorScheme.surface
                        else Color.Transparent
                    )
                    .clickable { onSelect(index) }
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    fontSize = 13.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (isSelected) 1f else 0.65f)
                )
            }
        }
    }
}
