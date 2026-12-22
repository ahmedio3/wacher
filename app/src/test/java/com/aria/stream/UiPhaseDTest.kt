package com.aria.stream

import com.aria.stream.data.local.WatchlistEntity
import com.aria.stream.ui.screens.WatchlistFilter
import com.aria.stream.ui.screens.WatchlistSort
import com.aria.stream.ui.screens.filterWatchlist
import com.aria.stream.ui.screens.normalizeWatchlistSearch
import com.aria.stream.ui.screens.watchlistStatusCounts
import com.aria.stream.ui.viewmodel.SubtitleProviderMemory
import com.aria.stream.utils.PlaybackSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * UI phase D (1.4.3) guards: per-title subtitle provider memory, real
 * playback/download settings, and a manageable list. The pure rules are
 * tested here; the screens only draw their results.
 */
class UiPhaseDTest {

    // --- Subtitle provider memory ---

    @Test
    fun everyProviderHasItsOwnSheetPage() {
        val pages = SubtitleProviderMemory.providers.map { SubtitleProviderMemory.pageOf(it) }
        assertEquals(pages.size, pages.toSet().size)
        assertEquals(0, SubtitleProviderMemory.pageOf("unknown"))
        SubtitleProviderMemory.providers.forEach { provider ->
            assertEquals(provider, SubtitleProviderMemory.providerOfPage(SubtitleProviderMemory.pageOf(provider)))
        }
    }

    // --- Playback settings ---

    @Test
    fun speedOnlyAcceptsOfferedSteps() {
        assertEquals(1f, PlaybackSettings.sanitizeSpeed(1f))
        assertEquals(1.25f, PlaybackSettings.sanitizeSpeed(1.25f))
        assertEquals(1f, PlaybackSettings.sanitizeSpeed(3f))
        assertEquals(1f, PlaybackSettings.sanitizeSpeed(0f))
        assertEquals("1x", PlaybackSettings.speedLabel(1f))
        assertEquals("1.25x", PlaybackSettings.speedLabel(1.25f))
        assertEquals("0.75x", PlaybackSettings.speedLabel(0.75f))
    }

    @Test
    fun qualityStartsAtThePreferenceWhenOffered() {
        assertEquals(480, PlaybackSettings.chooseResolution(listOf(1080, 720, 480), 480))
        assertEquals(1080, PlaybackSettings.chooseResolution(listOf(1080, 720, 480), 1080))
        assertEquals(360, PlaybackSettings.chooseResolution(listOf(360, 720), 360))
    }

    @Test
    fun qualityFallsToTheNearestOffered() {
        // No 480p: the nearest above starts, not the biggest file.
        assertEquals(720, PlaybackSettings.chooseResolution(listOf(1080, 720), 480))
        // No 1080p: 720p, never the 4K multi-gigabyte entry.
        assertEquals(720, PlaybackSettings.chooseResolution(listOf(2160, 720, 480), 1080))
        // Unlabelled streams go last.
        assertEquals(480, PlaybackSettings.chooseResolution(listOf(0, 480), 720))
        assertNull(PlaybackSettings.chooseResolution(emptyList(), 480))
    }

    // --- Manageable list ---

    private fun item(
        id: String,
        title: String,
        mediaType: String = "tv",
        status: String = "PLAN_TO_WATCH",
        rating: Double = 0.0,
        addedAt: Long = 0L
    ) = WatchlistEntity(
        id = id, title = title, posterPath = "", mediaType = mediaType,
        rating = rating, status = status, addedAt = addedAt
    )

    private val list = listOf(
        item("1", "أنمي الأول", status = "WATCHING", rating = 8.0, addedAt = 300),
        item("2", "فيلم الثاني", mediaType = "movie", status = "COMPLETED", rating = 9.0, addedAt = 200),
        item("3", "مسلسل الثالث", status = "PLAN_TO_WATCH", rating = 7.0, addedAt = 100)
    )

    @Test
    fun statusCountersCountEveryStatus() {
        val counts = watchlistStatusCounts(list)
        assertEquals(3, counts[WatchlistFilter.ALL])
        assertEquals(1, counts[WatchlistFilter.WATCHING])
        assertEquals(1, counts[WatchlistFilter.COMPLETED])
        assertEquals(1, counts[WatchlistFilter.PLAN_TO_WATCH])
    }

    @Test
    fun filterByStatusAndType() {
        assertEquals(
            listOf("1"),
            filterWatchlist(list, "", WatchlistFilter.WATCHING, WatchlistFilter.TYPE_ALL, WatchlistSort.NEWEST)
                .map { it.id }
        )
        assertEquals(
            listOf("2"),
            filterWatchlist(list, "", WatchlistFilter.ALL, WatchlistFilter.TYPE_MOVIE, WatchlistSort.NEWEST)
                .map { it.id }
        )
        assertEquals(
            emptyList<String>(),
            filterWatchlist(list, "", WatchlistFilter.COMPLETED, WatchlistFilter.TYPE_TV, WatchlistSort.NEWEST)
                .map { it.id }
        )
    }

    @Test
    fun searchIgnoresHamzaAndTaMarbutaForms() {
        assertEquals("انمي الاول", normalizeWatchlistSearch("أنمي الأول"))
        assertEquals(
            listOf("1"),
            filterWatchlist(list, "انمي", WatchlistFilter.ALL, WatchlistFilter.TYPE_ALL, WatchlistSort.NEWEST)
                .map { it.id }
        )
    }

    @Test
    fun sortOrdersAreReal() {
        fun ids(sort: WatchlistSort) =
            filterWatchlist(list, "", WatchlistFilter.ALL, WatchlistFilter.TYPE_ALL, sort).map { it.id }
        assertEquals(listOf("1", "2", "3"), ids(WatchlistSort.NEWEST))
        assertEquals(listOf("3", "2", "1"), ids(WatchlistSort.OLDEST))
        assertEquals(listOf("2", "1", "3"), ids(WatchlistSort.RATING))
    }
}
