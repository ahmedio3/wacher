package com.aria.stream

import androidx.room.Room
import com.aria.stream.data.local.LocalDataMigration
import com.aria.stream.data.local.MovieDatabase
import com.aria.stream.data.local.WatchlistEntity
import com.aria.stream.data.repository.MovieRepository
import com.aria.stream.ui.viewmodel.WatchlistController
import com.aria.stream.utils.WorkKeys
import com.aria.stream.utils.WorkRouting
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * TMDB movie and TV ids are separate namespaces: the same number can
 * be both. Watchlist rows for TMDB works are keyed `movie:<id>` /
 * `tv:<id>` so the two never overwrite or toggle each other, while
 * MovieBox, MAL and extension ids keep their own forms untouched.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WorkKeysTest {

    @Test
    fun onlyBareShortDigitIdsAreTyped() {
        assertEquals("movie:693134", WorkKeys.keyFor("693134", "movie"))
        assertEquals("tv:693134", WorkKeys.keyFor("693134", "tv"))
        // Idempotent, and a typed key keeps its own type.
        assertEquals("movie:693134", WorkKeys.keyFor("movie:693134", "movie"))
        assertEquals("tv:693134", WorkKeys.keyFor("tv:693134", "movie"))
        // MovieBox subject ids (long digit strings) and prefixed
        // ids already name their namespace.
        assertEquals(
            "6391474290696802080",
            WorkKeys.keyFor("6391474290696802080", "movie")
        )
        assertEquals(
            "mb_6391474290696802080",
            WorkKeys.keyFor("mb_6391474290696802080", "tv")
        )
        assertEquals("ext_mal52991", WorkKeys.keyFor("ext_mal52991", "tv"))
        assertEquals("ext_0123456789abcdef", WorkKeys.keyFor("ext_0123456789abcdef", "tv"))
        // Unknown type: left bare rather than guessed.
        assertEquals("693134", WorkKeys.keyFor("693134", ""))
        assertEquals("693134", WorkKeys.keyFor("693134", "mal"))
    }

    @Test
    fun rawIdStripsOnlyTheTypePrefix() {
        assertEquals("693134", WorkKeys.rawId("movie:693134"))
        assertEquals("693134", WorkKeys.rawId("tv:693134"))
        assertEquals("693134", WorkKeys.rawId("693134"))
        assertEquals("mb_6391474290696802080", WorkKeys.rawId("mb_6391474290696802080"))
        assertTrue(WorkKeys.isTyped("tv:693134"))
        assertFalse(WorkKeys.isTyped("693134"))
        assertFalse(WorkKeys.isTyped("movie:6391474290696802080"))
        assertTrue(WorkKeys.isBareTmdbId("693134"))
        assertFalse(WorkKeys.isBareTmdbId("6391474290696802080"))
        assertFalse(WorkKeys.isBareTmdbId(""))
    }

    @Test
    fun matchesToleratesLegacyBareRowOfSameTypeOnly() {
        assertTrue(WorkKeys.matches("movie:693134", "movie", "693134", "movie"))
        assertTrue(WorkKeys.matches("693134", "movie", "693134", "movie"))
        // The legacy film row must not claim the series sharing its number.
        assertFalse(WorkKeys.matches("693134", "movie", "693134", "tv"))
        assertFalse(WorkKeys.matches("movie:693134", "movie", "693134", "tv"))
        assertTrue(WorkKeys.matches("mb_123", "tv", "mb_123", "tv"))
    }

    @Test
    fun typedKeysRouteToTheirTmdbPage() {
        assertEquals(
            WorkRouting.Route(WorkRouting.Kind.TMDB, "693134"),
            WorkRouting.routeFor("movie:693134")
        )
        assertEquals(
            WorkRouting.Route(WorkRouting.Kind.TMDB, "693134"),
            WorkRouting.routeFor("tv:693134")
        )
        assertEquals("tmdb", WorkRouting.kindNameFor("tv:693134"))
    }

    private fun freshRepository(): MovieRepository {
        val db = Room.inMemoryDatabaseBuilder(
            RuntimeEnvironment.getApplication(),
            MovieDatabase::class.java
        ).allowMainThreadQueries().build()
        return MovieRepository(db.movieDao)
    }

    private fun awaitTrue(description: String, condition: suspend () -> Boolean) =
        runBlocking {
            val deadline = System.currentTimeMillis() + 10_000L
            while (!condition()) {
                if (System.currentTimeMillis() > deadline) {
                    throw AssertionError("timed out waiting for: $description")
                }
                delay(20)
            }
        }

    @Test
    fun movieAndTvSharingANumberCoexistInTheWatchlist() {
        val repository = freshRepository()
        val controller = WatchlistController(
            repository,
            CoroutineScope(Dispatchers.Unconfined),
            { "PLAN_TO_WATCH" },
            { "en" }
        )
        controller.toggleWatchlist("693134", "Film", "", "movie", 8.0)
        awaitTrue("movie row saved") {
            repository.getWatchlistById("movie:693134") != null
        }
        controller.toggleWatchlist("693134", "Series", "", "tv", 9.0)
        awaitTrue("tv row saved") {
            repository.getWatchlistById("tv:693134") != null
        }
        // Toggling the film off leaves the series alone.
        controller.toggleWatchlist("693134", "Film", "", "movie", 8.0)
        awaitTrue("movie row soft-deleted") {
            repository.getWatchlistById("movie:693134")?.isDeleted == true
        }
        runBlocking {
            assertFalse(controller.isItemInWatchlist("693134", "movie").first())
            assertTrue(controller.isItemInWatchlist("693134", "tv").first())
            assertEquals(
                "Series",
                repository.getWatchlistById("tv:693134")?.title
            )
        }
    }

    @Test
    fun legacyBareRowIsRevivedAsTypedAndRemoved() = runBlocking {
        val repository = freshRepository()
        repository.addToWatchlist(
            WatchlistEntity(
                id = "693134", title = "Film", posterPath = "",
                mediaType = "movie", rating = 8.0,
                addedAt = 100L, status = "COMPLETED",
                isDeleted = true, updatedAt = 200L
            )
        )
        val controller = WatchlistController(
            repository,
            CoroutineScope(Dispatchers.Unconfined),
            { "PLAN_TO_WATCH" },
            { "en" }
        )
        // The series sharing the number does not see the film's row.
        assertFalse(controller.isItemInWatchlist("693134", "tv").first())
        controller.toggleWatchlist("693134", "Film", "", "movie", 8.0)
        awaitTrue("typed row saved") {
            repository.getWatchlistById("movie:693134") != null
        }
        awaitTrue("legacy row removed") {
            repository.getWatchlistById("693134") == null
        }
        val revived = repository.getWatchlistById("movie:693134")!!
        assertEquals(100L, revived.addedAt)
        assertEquals("COMPLETED", revived.status)
        assertFalse(revived.isDeleted)
    }

    @Test
    fun canonicalizeRekeysBareRowsAndKeepsTheNewer() = runBlocking {
        val repository = freshRepository()
        fun row(id: String, type: String, updatedAt: Long) = WatchlistEntity(
            id = id, title = id, posterPath = "", mediaType = type,
            rating = 0.0, addedAt = 1L, updatedAt = updatedAt
        )
        repository.addToWatchlist(row("111", "movie", 10L))
        repository.addToWatchlist(row("222", "tv", 10L))
        // Both forms present: the typed row is newer, bare goes.
        repository.addToWatchlist(row("333", "movie", 10L))
        repository.addToWatchlist(row("movie:333", "movie", 20L))
        // Both forms present: the bare row is newer, it wins.
        repository.addToWatchlist(row("444", "tv", 30L))
        repository.addToWatchlist(row("tv:444", "tv", 20L))
        // Untouched namespaces.
        repository.addToWatchlist(row("mb_6391474290696802080", "movie", 10L))
        repository.addToWatchlist(row("ext_mal52991", "tv", 10L))

        LocalDataMigration.canonicalizeWatchlist(repository)
        // Idempotent: a second pass changes nothing.
        LocalDataMigration.canonicalizeWatchlist(repository)

        assertNull(repository.getWatchlistById("111"))
        assertEquals("movie", repository.getWatchlistById("movie:111")?.mediaType)
        assertNull(repository.getWatchlistById("222"))
        assertEquals("tv", repository.getWatchlistById("tv:222")?.mediaType)
        assertNull(repository.getWatchlistById("333"))
        assertEquals(20L, repository.getWatchlistById("movie:333")?.updatedAt)
        assertNull(repository.getWatchlistById("444"))
        assertEquals(30L, repository.getWatchlistById("tv:444")?.updatedAt)
        assertEquals(
            "movie",
            repository.getWatchlistById("mb_6391474290696802080")?.mediaType
        )
        assertEquals("tv", repository.getWatchlistById("ext_mal52991")?.mediaType)
    }
}
