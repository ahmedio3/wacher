package com.aria.stream.ui.components.episode

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * How much of a long season is on screen right now.
 *
 * A season can hold hundreds of episodes, and composing every row at once — each
 * with its own image — is what made the series page sit blank on a long show.
 * The list starts with one page and grows as the reader reaches its end.
 */
@Stable
class EpisodePaging(private val pageSize: Int = 25) {

    var visibleCount by mutableIntStateOf(pageSize)
        private set

    fun hasMore(total: Int): Boolean = visibleCount < total

    fun remaining(total: Int): Int = (total - visibleCount).coerceAtLeast(0)

    /**
     * Make sure [index] is drawn. Opening a series at episode 200 must not leave
     * the highlight outside the loaded pages.
     */
    fun reveal(index: Int) {
        if (index >= visibleCount) {
            visibleCount = ((index / pageSize) + 1) * pageSize
        }
    }

    /** One more page, never past the end. */
    fun showMore(total: Int) {
        if (visibleCount < total) {
            visibleCount = (visibleCount + pageSize).coerceAtMost(total)
        }
    }
}

@Composable
fun rememberEpisodePaging(key: Any?, pageSize: Int = 25): EpisodePaging =
    remember(key) { EpisodePaging(pageSize) }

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
            text = "جارٍ تحميل $remaining حلقة…",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
            modifier = Modifier.padding(start = 8.dp)
        )
    }
}
