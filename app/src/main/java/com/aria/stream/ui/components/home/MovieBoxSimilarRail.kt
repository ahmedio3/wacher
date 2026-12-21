package com.aria.stream.ui.components.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aria.stream.data.remote.moviebox.models.HomeSection
import com.aria.stream.data.remote.moviebox.models.SearchResult
import com.aria.stream.ui.components.AriaIcons
import com.aria.stream.ui.components.SkeletonItem
import com.aria.stream.ui.components.explore.ExplorePosterCard
import com.aria.stream.ui.theme.JetBrainsMonoFontFamily
import com.aria.stream.utils.isLatinText
import com.aria.stream.utils.itemsByKey

/**
 * Compact "powered by MovieBox" label shown once above the curated home rails.
 * Keeps the TMDB home content visually distinct from the MovieBox catalogue.
 */

@Composable
fun MovieBoxSimilarRail(
    items: List<SearchResult>,
    onItemClick: (SearchResult) -> Unit,
    isInMyList: (SearchResult) -> Boolean = { false },
    onToggleMyList: ((SearchResult) -> Unit)? = null,
    onShare: ((SearchResult) -> Unit)? = null
) {
    if (items.isEmpty()) return

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = AriaIcons.Sparkles,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(17.dp)
            )
            Text(
                text = "عروض مشابهة",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onBackground
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        LazyRow(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 0.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            itemsByKey(items, id = { it.subjectId }) { item ->
                Box(modifier = Modifier.width(112.dp)) {
                    ExplorePosterCard(
                        item = item,
                        onClick = { onItemClick(item) },
                        isInMyList = isInMyList(item),
                        onToggleMyList = onToggleMyList?.let { toggle -> { toggle(item) } },
                        onShare = onShare?.let { share -> { share(item) } }
                    )
                }
            }
        }
    }
}

