package com.aria.stream.ui.components.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aria.stream.data.local.ContinueWatchingItem
import com.aria.stream.utils.itemsByKey
import com.aria.stream.ui.components.AriaTextButton

@Composable
fun ContinueWatchingSection(
    items: List<ContinueWatchingItem>,
    onResume: (ContinueWatchingItem) -> Unit,
    onOpenDetails: (ContinueWatchingItem) -> Unit = {},
    onViewPoster: (ContinueWatchingItem) -> Unit = {},
    onRemove: (ContinueWatchingItem) -> Unit = {},
    onSeeAll: (() -> Unit)? = null
) {
    val rowState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
    if (items.isEmpty()) return

    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "متابعة المشاهدة",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onBackground
            )
            if (onSeeAll != null) {
                AriaTextButton(onClick = onSeeAll, shape = RoundedCornerShape(10.dp)) {
                    Text("عرض الكل", fontSize = 12.sp)
                }
            }
        }

        LazyRow(
            state = rowState,
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            itemsByKey(items, id = { it.id }) { item ->
                ContinueWatchingCard(
                    item = item,
                    layout = ContinueWatchingLayout.Shelf,
                    onClick = { onResume(item) },
                    onOpenDetails = { onOpenDetails(item) },
                    onViewPoster = { onViewPoster(item) },
                    onRemove = { onRemove(item) }
                )
            }
        }
    }
}
