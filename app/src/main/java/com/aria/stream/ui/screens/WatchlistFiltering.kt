package com.aria.stream.ui.screens

import com.aria.stream.data.local.WatchlistEntity

/**
 * Filtering, searching and sorting for "قائمتي" (1.4.3), kept as plain
 * functions over the list so the screen only draws the result and the
 * rules can be tested without a device.
 */

/** Status filter values; [ALL] means every status. */
object WatchlistFilter {
    const val ALL = "ALL"
    const val PLAN_TO_WATCH = "PLAN_TO_WATCH"
    const val WATCHING = "WATCHING"
    const val COMPLETED = "COMPLETED"

    val statuses: List<String> = listOf(ALL, PLAN_TO_WATCH, WATCHING, COMPLETED)

    const val TYPE_ALL = "ALL"
    const val TYPE_MOVIE = "movie"
    const val TYPE_TV = "tv"

    val types: List<String> = listOf(TYPE_ALL, TYPE_MOVIE, TYPE_TV)
}

/** Sort orders the list offers, in menu order. */
enum class WatchlistSort(val label: String) {
    NEWEST("الأحدث إضافة"),
    OLDEST("الأقدم إضافة"),
    RATING("الأعلى تقييمًا"),
    TITLE("الاسم أبجديًا")
}

/** How many titles sit in each status, for the filter counters. */
fun watchlistStatusCounts(items: List<WatchlistEntity>): Map<String, Int> =
    WatchlistFilter.statuses.associateWith { status ->
        if (status == WatchlistFilter.ALL) items.size
        else items.count { it.status == status }
    }

/**
 * Arabic-insensitive comparison form: hamza variants, ة/ه and ي/ى fold
 * together and diacritics drop, so searching "انوي" or a title typed
 * without its hamzas still finds it.
 */
fun normalizeWatchlistSearch(text: String): String = text.lowercase()
    .replace(Regex("[ً-ٰٟ]"), "")
    .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا')
    .replace('ة', 'ه').replace('ى', 'ي').replace('ؤ', 'و').replace('ئ', 'ي')
    .trim()

/** The titles [query], [status] and [type] leave, in [sort] order. */
fun filterWatchlist(
    items: List<WatchlistEntity>,
    query: String,
    status: String,
    type: String,
    sort: WatchlistSort
): List<WatchlistEntity> {
    val needle = normalizeWatchlistSearch(query)
    val filtered = items.filter { item ->
        (status == WatchlistFilter.ALL || item.status == status) &&
            (type == WatchlistFilter.TYPE_ALL || item.mediaType == type) &&
            (needle.isEmpty() || normalizeWatchlistSearch(item.title).contains(needle))
    }
    return when (sort) {
        WatchlistSort.NEWEST -> filtered.sortedByDescending { it.addedAt }
        WatchlistSort.OLDEST -> filtered.sortedBy { it.addedAt }
        WatchlistSort.RATING -> filtered.sortedByDescending { it.rating }
        WatchlistSort.TITLE -> filtered.sortedBy { normalizeWatchlistSearch(it.title) }
    }
}
