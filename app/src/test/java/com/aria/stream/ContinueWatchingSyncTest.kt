package com.aria.stream

import com.aria.stream.data.local.ContinueWatchingItem
import com.aria.stream.ui.viewmodel.mergeContinueWatching
import com.aria.stream.ui.viewmodel.parseCloudShelf
import com.aria.stream.ui.viewmodel.pruneTombstones
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The account merge behind cloud continue watching: a new phone gets
 * the shelf back, a first sign-in loses nothing from either side, and
 * a deletion stays deleted instead of resurrecting from the account.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ContinueWatchingSyncTest {

    private fun series(parentId: String, episode: Int, updatedAt: Long) =
        ContinueWatchingItem(
            id = "$parentId-s1-e$episode",
            parentId = parentId,
            title = parentId,
            mediaType = "tv",
            season = 1,
            episode = episode,
            positionMs = 60_000L,
            durationMs = 1_440_000L,
            updatedAt = updatedAt
        )

    private fun film(id: String, updatedAt: Long) = ContinueWatchingItem(
        id = id,
        parentId = id,
        title = id,
        mediaType = "movie",
        positionMs = 60_000L,
        durationMs = 5_400_000L,
        updatedAt = updatedAt
    )

    @Test
    fun firstSignInUnionsBothSidesNewestWins() {
        val local = listOf(series("a", episode = 3, updatedAt = 300L), film("m1", 100L))
        val remote = listOf(series("a", episode = 2, updatedAt = 200L), series("b", 1, 400L))
        val merged = mergeContinueWatching(local, remote, emptyMap())
        assertEquals(listOf("b", "a", "m1"), merged.map { it.parentId })
        // The newer local entry for series a wins over the account's older one.
        assertEquals(3, merged.first { it.parentId == "a" }.episode)
    }

    @Test
    fun tombstoneRemovesWorkAndStaysDeleted() {
        val remote = listOf(series("a", episode = 3, updatedAt = 300L))
        val merged = mergeContinueWatching(
            local = emptyList(),
            remote = remote,
            tombstones = mapOf("tv:a" to 300L)
        )
        assertTrue(merged.isEmpty())
    }

    @Test
    fun watchingAgainAfterDeletionBringsWorkBack() {
        val remote = listOf(series("a", episode = 4, updatedAt = 500L))
        val merged = mergeContinueWatching(
            local = emptyList(),
            remote = remote,
            tombstones = mapOf("tv:a" to 300L)
        )
        assertEquals(listOf("a"), merged.map { it.parentId })
    }

    @Test
    fun mergeOfTwoFullShelvesKeepsBothSides() {
        // Twelve works on each device, none shared: the merged
        // snapshot pushed back must not truncate either side.
        val local = (1..12).map { series("a$it", 1, 1_000L + it) }
        val remote = (1..12).map { series("b$it", 1, 2_000L + it) }
        val merged = mergeContinueWatching(local, remote, emptyMap())
        assertEquals(24, merged.size)
    }

    @Test
    fun cloudShelfParsesItemsAndTombstones() {
        val json = """
            {"items":[{"id":"ext_mal1-s1-e2","parentId":"ext_mal1","title":"T",
            "mediaType":"tv","season":1,"episode":2,"positionMs":10,
            "durationMs":100,"updatedAt":42,"isMovieBox":false}],
            "deleted":{"movie:m9":77}}
        """.trimIndent()
        val parsed = parseCloudShelf(json)!!
        assertEquals(1, parsed.first.size)
        assertEquals(42L, parsed.first.first().updatedAt)
        assertEquals(mapOf("movie:m9" to 77L), parsed.second)
    }

    @Test
    fun oldTombstonesArePruned() {
        val now = 200L * 24 * 60 * 60 * 1000
        val pruned = pruneTombstones(
            mapOf("tv:old" to 1L, "tv:new" to now - 1_000L),
            nowMs = now
        )
        assertEquals(setOf("tv:new"), pruned.keys)
    }
}
