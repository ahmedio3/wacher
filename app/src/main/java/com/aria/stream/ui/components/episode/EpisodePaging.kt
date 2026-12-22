package com.aria.stream.ui.components.episode

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.drop
import com.aria.stream.ui.components.pressClickable

/**
 * How much of a long season is on screen right now.
 *
 * A season can hold hundreds of episodes, and composing every row at once — each
 * with its own image — is what made the series page sit blank on a long show.
 * The list starts with one page and grows as the reader reaches its end.
 */
@Stable
class EpisodePaging(
    private val pageSize: Int = 25,
    initialVisibleCount: Int = pageSize
) {

    var visibleCount by mutableIntStateOf(initialVisibleCount.coerceAtLeast(pageSize))
        private set

    fun hasMore(total: Int): Boolean = visibleCount < total

    fun remaining(total: Int): Int = (total - visibleCount).coerceAtLeast(0)

    /** One more page, never past the end. */
    fun showMore(total: Int) {
        if (visibleCount < total) {
            visibleCount = (visibleCount + pageSize).coerceAtMost(total)
        }
    }
}

/**
 * Saveable, so returning from the player to a long season restores how much
 * of it was already drawn — with only the first page back, the restored
 * scroll position would have nothing to land on and the page would snap up.
 */
@Composable
fun rememberEpisodePaging(key: Any?, pageSize: Int = 25): EpisodePaging =
    androidx.compose.runtime.saveable.rememberSaveable(
        key,
        saver = androidx.compose.runtime.saveable.Saver<EpisodePaging, Int>(
            save = { it.visibleCount },
            restore = { EpisodePaging(pageSize, it) }
        )
    ) { EpisodePaging(pageSize) }

/**
 * A moving window over one season, used by the player.
 *
 * Unlike [EpisodePaging], which always starts at episode 1, this one opens on the
 * batch that holds the episode being watched: opening episode 300 of a 366 episode
 * season builds 25 rows, not 300. The window then grows in both directions — a
 * batch upwards when he scrolls past the start, a batch downwards at the end.
 */
@Stable
class EpisodeWindow(
    private val pageSize: Int = 25,
    seedIndex: Int = -1,
    total: Int = 0
) {
    var start by mutableIntStateOf(0)
        private set

    var end by mutableIntStateOf(0)
        private set

    init {
        if (seedIndex >= 0) {
            val batchStart = (seedIndex / pageSize) * pageSize
            start = batchStart
            end = (batchStart + pageSize).coerceAtMost(maxOf(total, batchStart + pageSize))
        } else {
            start = 0
            end = if (total > 0) pageSize.coerceAtMost(total) else pageSize
        }
    }

    fun hasEarlier(): Boolean = start > 0

    fun hasLater(total: Int): Boolean = end < total

    fun laterCount(total: Int): Int = (total - end).coerceAtLeast(0)

    fun loadEarlier() {
        if (start > 0) start = (start - pageSize).coerceAtLeast(0)
    }

    fun loadLater(total: Int) {
        if (end < total) end = (end + pageSize).coerceAtMost(total)
    }
}

/** Key of the "earlier episodes" row that sits above a window that did not start at episode 1. */
const val EPISODE_EARLIER_KEY = "__episodes_earlier__"

/**
 * Wires a paged episode list to its scroll state: loads an older batch when he
 * reaches the top of the window, a newer one at the end, and keeps the row he was
 * reading in place after a backwards load so the list does not jump.
 *
 * Returns the action the "earlier episodes" row should run when tapped.
 */
@Composable
fun rememberEpisodeWindowScroll(
    state: LazyListState,
    ids: List<String>,
    hasEarlier: Boolean,
    hasLater: Boolean,
    topRows: Int,
    onLoadEarlier: () -> Unit,
    onLoadLater: () -> Unit
): () -> Unit {
    val anchorId = remember { mutableStateOf<String?>(null) }
    val anchorOffset = remember { mutableIntStateOf(0) }
    val pendingEarlier = remember { mutableStateOf(false) }

    val requestEarlier: () -> Unit = {
        val info = state.layoutInfo
        val first = info.visibleItemsInfo.firstOrNull { it.key != EPISODE_EARLIER_KEY }
        anchorId.value = (first?.key as? String) ?: ids.firstOrNull()
        anchorOffset.value = first?.offset ?: 0
        pendingEarlier.value = true
        onLoadEarlier()
    }

    // Reaching the top of the window asks for the batch above it. The first
    // reading is skipped: the list is still settling onto the opened episode.
    LaunchedEffect(state, hasEarlier) {
        if (!hasEarlier) return@LaunchedEffect
        snapshotFlow { state.layoutInfo.visibleItemsInfo.firstOrNull()?.index ?: -1 }
            .drop(1)
            .collect { firstIndex -> if (firstIndex == 0) requestEarlier() }
    }

    // Reaching the end asks for the next batch.
    LaunchedEffect(state, hasLater) {
        if (!hasLater) return@LaunchedEffect
        snapshotFlow {
            val info = state.layoutInfo
            (info.visibleItemsInfo.lastOrNull()?.index ?: -1) to info.totalItemsCount
        }.drop(1).collect { (lastVisible, total) ->
            if (total > 0 && lastVisible >= total - 3) onLoadLater()
        }
    }

    // A batch was added above the rows he was reading: put the same row back at
    // the same height, otherwise the content jumps under his finger.
    LaunchedEffect(ids.size) {
        if (!pendingEarlier.value) return@LaunchedEffect
        pendingEarlier.value = false
        val id = anchorId.value ?: return@LaunchedEffect
        val index = ids.indexOfFirst { it == id }
        if (index >= 0) state.scrollToItem(index + topRows, anchorOffset.value)
    }

    return requestEarlier
}

/** The row at the end of a partly loaded list: says more is coming, not a blank screen. */
@Composable
fun EpisodeLoadingRow(
    remaining: Int,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(16.dp),
            strokeWidth = 2.dp,
            color = MaterialTheme.colorScheme.primary
        )
        Text(
            text = "جارٍ تحميل ${com.aria.stream.utils.ArabicPlural.episodes(remaining)}…",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.65f),
            modifier = Modifier.padding(start = 8.dp)
        )
    }
}

/** The row above a window that did not start at episode 1: tapping it loads the batch above. */
@Composable
fun EpisodeEarlierRow(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .pressClickable(onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(14.dp),
            strokeWidth = 2.dp,
            color = MaterialTheme.colorScheme.primary
        )
        Text(
            text = "الحلقات السابقة",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f),
            modifier = Modifier.padding(start = 8.dp)
        )
    }
}
