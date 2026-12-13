package com.aria.stream.utils

import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.grid.LazyGridItemScope
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable

/**
 * Keys for the lazy lists.
 *
 * Compose throws `IllegalArgumentException: Key "..." was already used` when two
 * items of the same list end up with the same key, and the empty string counts as
 * a key. The ids these lists key on come from TMDB, MovieBox and Firestore payloads
 * and from caches written by older versions of the app, so any of them can be
 * missing, blank, or repeated inside one response.
 *
 * Every list therefore builds its keys here: the real id when there is one, a
 * `#2`, `#3` suffix when the same id repeats, and the item's position when the id
 * is blank. The result is always a non-empty String that is unique inside its own
 * list, which is also what Compose needs for the saveable state of the item.
 */
fun <T> uniqueLazyKeys(items: List<T>, prefix: String = "item", id: (T) -> Any?): List<String> {
    val used = HashSet<String>(maxOf(16, items.size * 2))
    val keys = ArrayList<String>(items.size)
    items.forEachIndexed { index, item ->
        val raw = id(item)?.toString()?.trim().orEmpty()
        val base = if (raw.isEmpty()) "$prefix@$index" else raw
        var candidate = base
        var repeat = 1
        while (!used.add(candidate)) {
            candidate = "$base#$repeat"
            repeat++
        }
        keys.add(candidate)
    }
    return keys
}

/** `items` for a LazyColumn / LazyRow that cannot produce a blank or repeated key. */
fun <T> LazyListScope.itemsByKey(
    items: List<T>,
    prefix: String = "item",
    id: (T) -> Any?,
    itemContent: @Composable LazyItemScope.(T) -> Unit
) {
    val keys = uniqueLazyKeys(items, prefix, id)
    items(count = items.size, key = { index -> keys[index] }) { index ->
        itemContent(items[index])
    }
}

/** `items` for a LazyVerticalGrid / LazyHorizontalGrid that cannot produce a blank or repeated key. */
fun <T> LazyGridScope.itemsByKey(
    items: List<T>,
    prefix: String = "item",
    id: (T) -> Any?,
    itemContent: @Composable LazyGridItemScope.(T) -> Unit
) {
    val keys = uniqueLazyKeys(items, prefix, id)
    items(count = items.size, key = { index -> keys[index] }) { index ->
        itemContent(items[index])
    }
}
