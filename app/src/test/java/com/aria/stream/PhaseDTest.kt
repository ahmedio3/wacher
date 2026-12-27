package com.aria.stream

import android.content.Context
import android.content.SharedPreferences
import androidx.room.Room
import com.aria.stream.data.local.ContinueWatchingItem
import com.aria.stream.data.local.LocalDataMigration
import com.aria.stream.data.local.MovieDatabase
import com.aria.stream.data.local.PlaybackPositionStore
import com.aria.stream.data.local.WatchStatsStore
import com.aria.stream.data.local.WatchStatsTables
import com.aria.stream.ui.viewmodel.ContinueWatchingStore
import com.aria.stream.ui.viewmodel.LikedShowsStore
import com.aria.stream.ui.viewmodel.MovieBoxOverrideStore
import com.aria.stream.ui.viewmodel.MovieBoxOverride
import com.aria.stream.ui.viewmodel.RecentHistoryStore
import com.aria.stream.ui.viewmodel.SubtitleProviderMemory
import com.aria.stream.utils.AriaPrefs
import com.aria.stream.utils.JsonPrefsBackup
import com.aria.stream.utils.PrefsKeys
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Phase D guards: the SharedPreferences JSON stores migrate to Room behind
 * per-store flags, least risky first and statistics last, dual-reading and
 * dual-writing so the legacy keys survive this release untouched and a
 * rollback loses nothing.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PhaseDTest {

    private val context: Context get() = RuntimeEnvironment.getApplication()
    private val scope = CoroutineScope(Dispatchers.Unconfined)

    private fun freshPrefs(tag: String): SharedPreferences =
        context.getSharedPreferences("phase_d_${tag}_${System.nanoTime()}", Context.MODE_PRIVATE)

    private fun freshDb(): MovieDatabase =
        Room.inMemoryDatabaseBuilder(context, MovieDatabase::class.java)
            .allowMainThreadQueries()
            .build()

    private fun awaitTrue(description: String, condition: () -> Boolean) = runBlocking {
        val deadline = System.currentTimeMillis() + 10_000L
        while (!condition()) {
            if (System.currentTimeMillis() > deadline) {
                throw AssertionError("timed out waiting for: $description")
            }
            delay(25L)
        }
    }

    @Test
    fun migrationSqlMatchesRoomSchema() {
        val db = freshDb()
        val generated = mutableMapOf<String, String>()
        db.openHelper.writableDatabase
            .query("SELECT name, sql FROM sqlite_master WHERE type = 'table'")
            .use { cursor ->
                while (cursor.moveToNext()) {
                    generated[cursor.getString(0)] = cursor.getString(1)
                }
            }
        fun normalize(sql: String): String =
            sql.replace("IF NOT EXISTS ", "")
                .replace(Regex("\\s+"), " ")
                .trim()
        // The 22->23 statements are historical: recent_searches has
        // since gained its mode column in 24->25, so the current
        // entity schema is the 22->23 create plus that later column,
        // in entity order. Folding the actual 24->25 column
        // definition in keeps this a real check of both migrations:
        // if either drifts from the entity, the comparison fails.
        // (Adding mode to the 22->23 create instead would break the
        // 24->25 ALTER for anyone migrating through both.)
        val modeAlter = MovieDatabase.MIGRATION_24_25_STATEMENTS.single()
        assertTrue(
            "24->25 must add the mode column to recent_searches: $modeAlter",
            modeAlter.startsWith(
                "ALTER TABLE `recent_searches` ADD COLUMN "
            )
        )
        val modeColumn = modeAlter.substringAfter("ADD COLUMN ")
        for (statement in MovieDatabase.MIGRATION_22_23_STATEMENTS) {
            val table = Regex("`([a-z_]+)`").find(statement)!!.groupValues[1]
            val roomSql = generated[table]
            assertNotNull("Room did not create $table", roomSql)
            val expected = if (table == "recent_searches") {
                statement.replace(
                    ", PRIMARY KEY",
                    ", $modeColumn, PRIMARY KEY"
                )
            } else {
                statement
            }
            assertEquals(
                "migration SQL for $table must match the entity schema",
                normalize(roomSql!!),
                normalize(expected)
            )
        }
        db.close()
    }

    @Test
    fun recentMigrationKeepsLegacyJsonAndDualReadsRoom() = runBlocking {
        val prefs = freshPrefs("recent")
        val searchesJson = """["dune","attack on titan"]"""
        val viewedJson =
            """[{"id":"693134","title":"Dune","posterPath":"/d.jpg","mediaType":"movie",""" +
                """"year":"2024","rating":8.2,"isMovieBox":false,"viewedAt":123}]"""
        prefs.edit()
            .putString(PrefsKeys.RECENT_SEARCH_QUERIES, searchesJson)
            .putString(PrefsKeys.RECENT_VIEWED_SHOWS, viewedJson)
            .commit()
        val db = freshDb()
        val store = RecentHistoryStore(prefs, db.localDataDao, scope)

        assertTrue(store.syncWithRoom())
        assertTrue(prefs.getBoolean(PrefsKeys.ROOM_MIGRATED_RECENT, false))
        // The legacy keys are neither deleted nor rewritten by migration.
        assertEquals(searchesJson, prefs.getString(PrefsKeys.RECENT_SEARCH_QUERIES, null))
        assertEquals(viewedJson, prefs.getString(PrefsKeys.RECENT_VIEWED_SHOWS, null))
        assertEquals(
            listOf("dune", "attack on titan"),
            db.localDataDao.allRecentSearches().map { it.query }
        )
        assertEquals("Dune", db.localDataDao.allRecentViewed().single().title)

        // Dual-read: with the flag set, Room is the source even if the
        // mirror is gone.
        prefs.edit()
            .remove(PrefsKeys.RECENT_SEARCH_QUERIES)
            .remove(PrefsKeys.RECENT_VIEWED_SHOWS)
            .commit()
        val reopened = RecentHistoryStore(prefs, db.localDataDao, scope)
        assertTrue(reopened.recentSearches.value.isEmpty())
        assertTrue(reopened.syncWithRoom())
        assertEquals(
            listOf("dune", "attack on titan"),
            reopened.recentSearches.value.map { it.query }
        )
        assertEquals("Dune", reopened.recentViewedShows.value.single().title)
        db.close()
    }

    @Test
    fun overridesLikedAndContinueMigrateWithMirrorsIntact() = runBlocking {
        val prefs = freshPrefs("stores")
        val overridesJson =
            """{"1399":{"subjectId":"mb-1","title":"Game of Thrones","posterUrl":"u",""" +
                """"type":"series","seasonOverride":null,"episodeOffset":2,"createdAt":7}}"""
        val likedJson =
            """[{"mediaKey":"tv:1399","tmdbId":"1399","mediaType":"tv",""" +
                """"title":"Game of Thrones","posterPath":"/g.jpg","likedAt":99}]"""
        val continueJson =
            """[{"id":"1399-s1-e2","parentId":"1399","title":"Game of Thrones",""" +
                """"episodeTitle":"The Kingsroad","posterPath":"/g.jpg","imagePath":"/b.jpg",""" +
                """"mediaType":"tv","season":1,"episode":2,"positionMs":600000,""" +
                """"durationMs":3600000,"updatedAt":555,"localFilePath":"","isMovieBox":false}]"""
        prefs.edit()
            .putString(PrefsKeys.MOVIEBOX_OVERRIDES, overridesJson)
            .putString(PrefsKeys.LIKED_SHOWS, likedJson)
            .putString(PrefsKeys.CONTINUE_WATCHING, continueJson)
            .commit()
        val db = freshDb()

        val overrides = MovieBoxOverrideStore(prefs, db.localDataDao, scope)
        val liked = LikedShowsStore(prefs, db.localDataDao, scope)
        val shelf = ContinueWatchingStore(prefs, db.localDataDao, scope)
        assertTrue(overrides.syncWithRoom())
        assertTrue(liked.syncWithRoom())
        assertTrue(shelf.syncWithRoom())

        assertTrue(prefs.getBoolean(PrefsKeys.ROOM_MIGRATED_OVERRIDES, false))
        assertTrue(prefs.getBoolean(PrefsKeys.ROOM_MIGRATED_LIKED, false))
        assertTrue(prefs.getBoolean(PrefsKeys.ROOM_MIGRATED_CONTINUE, false))
        assertEquals(overridesJson, prefs.getString(PrefsKeys.MOVIEBOX_OVERRIDES, null))
        assertEquals(likedJson, prefs.getString(PrefsKeys.LIKED_SHOWS, null))
        assertEquals(continueJson, prefs.getString(PrefsKeys.CONTINUE_WATCHING, null))

        // Typed row plus its legacy raw mirror for downgrade.
        val overrideRows = db.localDataDao.allMovieBoxOverrides()
        assertEquals(setOf("tv:1399", "1399"), overrideRows.map { it.parentId }.toSet())
        val overrideRow = overrideRows.single { it.parentId == "tv:1399" }
        assertEquals("mb-1", overrideRow.subjectId)
        assertEquals(2, overrideRow.episodeOffset)
        assertEquals(null, overrideRow.seasonOverride)
        assertEquals("Game of Thrones", db.localDataDao.allLikedShows().single().title)
        val shelfRow = db.localDataDao.allContinueWatching().single()
        assertEquals(600_000L, shelfRow.positionMs)
        assertEquals("The Kingsroad", shelfRow.episodeTitle)

        // A change after migration dual-writes: Room and the JSON mirror.
        liked.remove("tv:1399")
        awaitTrue("liked removal reaches Room") {
            runBlocking { db.localDataDao.allLikedShows().isEmpty() }
        }
        assertEquals("[]", prefs.getString(PrefsKeys.LIKED_SHOWS, null))
        db.close()
    }

    @Test
    fun corruptJsonBackupSurvivesMigration() = runBlocking {
        val prefs = freshPrefs("corrupt")
        val corrupt = """[{"id":"""
        prefs.edit().putString(PrefsKeys.CONTINUE_WATCHING, corrupt).commit()
        val db = freshDb()
        val shelf = ContinueWatchingStore(prefs, db.localDataDao, scope)
        assertTrue(shelf.continueWatching.value.isEmpty())
        assertEquals(
            corrupt,
            prefs.getString(JsonPrefsBackup.backupKey(PrefsKeys.CONTINUE_WATCHING), null)
        )

        assertTrue(shelf.syncWithRoom())
        // Migration neither deletes the damaged value nor its phase A backup.
        assertEquals(corrupt, prefs.getString(PrefsKeys.CONTINUE_WATCHING, null))
        assertEquals(
            corrupt,
            prefs.getString(JsonPrefsBackup.backupKey(PrefsKeys.CONTINUE_WATCHING), null)
        )
        db.close()
    }

    @Test
    fun statsBlobRoundTripsThroughTables() {
        val blob = JSONObject(
            """
            {"totalMs":7200000,"totalEpisodes":3,
             "episodes":{"1399-s1-e1":"2026-12-20","1399-s1-e2":"2026-12-20","693134":"2026-12-21"},
             "days":{"2026-12-20":{"ms":3600000,"episodes":2},"2026-12-21":{"ms":3600000,"episodes":1}},
             "titles":{"1399":{"title":"Game of Thrones","type":"tv","poster":"/g.jpg","ms":3600000,"episodes":2,"last":111},
                       "693134":{"title":"Dune","type":"movie","ms":3600000,"episodes":1,"last":222}},
             "sessions":[
               {"id":"1399-s1-e1","t":"Game of Thrones","k":"1399","ty":"tv","s":1,"e":1,"p":"/g.jpg","a":1000,"b":2000,"w":1800000,"c":true,"src":"MovieBox","q":"720p","tf":900},
               {"id":"693134","t":"Dune","k":"693134","ty":"movie","a":3000,"b":4000,"w":3600000,"c":true,"fu":"https://x/y","fr":"host — 403"}
             ]}
            """.trimIndent()
        )
        val composed = WatchStatsTables.compose(WatchStatsTables.decompose(blob))
        val tables = WatchStatsTables.decompose(composed)
        assertEquals(7_200_000L, tables.totals.totalMs)
        assertEquals(3, tables.totals.totalEpisodes)
        assertEquals(2, tables.days.size)
        assertEquals(2, tables.titles.size)
        assertEquals(3, tables.episodes.size)
        assertEquals(2, tables.sessions.size)
        // Session order and optional fields survive exactly.
        assertEquals("1399-s1-e1", tables.sessions[0].mediaId)
        assertEquals("MovieBox", tables.sessions[0].source)
        assertEquals(900L, tables.sessions[0].ttffMs)
        assertEquals("", tables.sessions[1].posterPath)
        assertEquals("host — 403", tables.sessions[1].failedReason)
        val sessionsJson = composed.getJSONArray("sessions")
        assertFalse(sessionsJson.getJSONObject(1).has("s"))
        assertFalse(sessionsJson.getJSONObject(1).has("p"))
        assertTrue(sessionsJson.getJSONObject(0).has("src"))
    }

    @Test
    fun statsMigrateAndLoadBackFromRoom() = runBlocking {
        val prefs = freshPrefs("stats")
        val blob =
            """{"totalMs":3600000,"totalEpisodes":1,"episodes":{"693134":"2026-12-21"},""" +
                """"days":{"2026-12-21":{"ms":3600000,"episodes":1}},""" +
                """"titles":{"693134":{"title":"Dune","type":"movie","ms":3600000,"episodes":1,"last":222}},""" +
                """"sessions":[{"id":"693134","t":"Dune","k":"693134","ty":"movie","a":3000,"b":4000,"w":3600000,"c":true}]}"""
        prefs.edit().putString(PrefsKeys.WATCH_STATS, blob).commit()
        val db = freshDb()
        val store = WatchStatsStore(prefs, db.localDataDao, scope)
        // The blob parses in the background now, not on Main.
        awaitTrue("stats blob parsed") { store.loaded.value }
        assertEquals(3_600_000L, store.stats.value.totalWatchedMs)

        assertTrue(store.syncWithRoom())
        assertTrue(prefs.getBoolean(PrefsKeys.ROOM_MIGRATED_STATS, false))
        assertEquals(blob, prefs.getString(PrefsKeys.WATCH_STATS, null))
        assertEquals(3_600_000L, db.localDataDao.watchStatsTotals()!!.totalMs)
        assertEquals(1, db.localDataDao.allWatchStatsSessions().size)

        // Dual-read: mirror gone, flag set, Room restores the same numbers
        // and the cloud snapshot keeps its shape.
        prefs.edit().remove(PrefsKeys.WATCH_STATS).commit()
        val reopened = WatchStatsStore(prefs, db.localDataDao, scope)
        assertFalse(reopened.stats.value.hasAnything)
        assertTrue(reopened.syncWithRoom())
        assertEquals(3_600_000L, reopened.stats.value.totalWatchedMs)
        assertEquals(1, reopened.stats.value.totalEpisodes)
        val snapshot = JSONObject(reopened.snapshotJson())
        assertEquals(3_600_000L, snapshot.getLong("totalMs"))
        assertEquals(1, snapshot.getJSONArray("sessions").length())
        db.close()
    }

    @Test
    fun playbackPositionsUnifyLegacyKeysAndShelf() = runBlocking {
        resetPlaybackPositionStore()
        val playerPrefs =
            context.getSharedPreferences(PrefsKeys.FILE_PLAYER, Context.MODE_PRIVATE)
        val mainPrefs = AriaPrefs.get(context)
        playerPrefs.edit().clear().commit()
        mainPrefs.edit().remove(PrefsKeys.ROOM_MIGRATED_POSITIONS).commit()
        playerPrefs.edit()
            .putLong(PrefsKeys.playerPosition("693134"), 45_000L)
            .putLong(PrefsKeys.playerDuration("693134"), 3_600_000L)
            .putLong(PrefsKeys.playerPosition("1399-s1-e2"), 600_000L)
            .commit()

        PlaybackPositionStore.init(context)
        val shelf = listOf(
            ContinueWatchingItem(
                id = "555-s2-e1", parentId = "555", title = "Shelf Only",
                mediaType = "tv", season = 2, episode = 1,
                positionMs = 120_000L, durationMs = 1_800_000L, updatedAt = 42L
            )
        )
        assertTrue(PlaybackPositionStore.migrateIfNeeded(shelf))
        assertTrue(mainPrefs.getBoolean(PrefsKeys.ROOM_MIGRATED_POSITIONS, false))
        // Legacy keys stay; the shelf-only position joined the same store.
        assertEquals(45_000L, playerPrefs.getLong(PrefsKeys.playerPosition("693134"), 0L))
        assertEquals(45_000L, PlaybackPositionStore.position("693134"))
        assertEquals(3_600_000L, PlaybackPositionStore.duration("693134"))
        assertEquals(120_000L, PlaybackPositionStore.position("555-s2-e1"))

        val dao = MovieDatabase.getDatabase(context).localDataDao
        val rows = dao.allPlaybackPositions().associateBy { it.mediaId }
        assertEquals(45_000L, rows["693134"]!!.positionMs)
        assertEquals(600_000L, rows["1399-s1-e2"]!!.positionMs)
        assertEquals(120_000L, rows["555-s2-e1"]!!.positionMs)

        // One write path: cache, legacy mirror and Room all move together.
        PlaybackPositionStore.put("693134", 50_000L, 3_600_000L)
        assertEquals(50_000L, PlaybackPositionStore.position("693134"))
        assertEquals(50_000L, playerPrefs.getLong(PrefsKeys.playerPosition("693134"), 0L))
        awaitTrue("position write reaches Room") {
            runBlocking {
                dao.allPlaybackPositions()
                    .firstOrNull { it.mediaId == "693134" }?.positionMs == 50_000L
            }
        }

        // Clearing drops the position, keeps the duration, as removing the
        // old pos_ key did.
        PlaybackPositionStore.clearPosition("693134")
        assertEquals(0L, PlaybackPositionStore.position("693134"))
        assertEquals(3_600_000L, PlaybackPositionStore.duration("693134"))
        assertFalse(playerPrefs.contains(PrefsKeys.playerPosition("693134")))
    }

    @Test
    fun migrationRunsLeastRiskyFirstAndStatsLast() = runBlocking {
        resetPlaybackPositionStore()
        val prefs = freshPrefs("order")
        prefs.edit()
            .putString(PrefsKeys.RECENT_SEARCH_QUERIES, """["dune"]""")
            .putString(PrefsKeys.WATCH_STATS, """{"totalMs":1000,"totalEpisodes":0}""")
            .commit()
        val mainPrefs = AriaPrefs.get(context)
        mainPrefs.edit().remove(PrefsKeys.ROOM_MIGRATED_POSITIONS).commit()
        PlaybackPositionStore.init(context)

        val db = freshDb()
        val done = LocalDataMigration.runAll(
            recentHistory = RecentHistoryStore(prefs, db.localDataDao, scope),
            movieBoxOverrides = MovieBoxOverrideStore(prefs, db.localDataDao, scope),
            likedShows = LikedShowsStore(prefs, db.localDataDao, scope),
            continueWatching = ContinueWatchingStore(prefs, db.localDataDao, scope),
            watchStats = WatchStatsStore(prefs, db.localDataDao, scope)
        )
        assertEquals(
            listOf(
                "recent",
                "moviebox_overrides",
                "liked_shows",
                "continue_watching",
                "playback_positions",
                "watch_stats"
            ),
            done
        )
        // Every legacy key is still exactly where it was.
        assertEquals("""["dune"]""", prefs.getString(PrefsKeys.RECENT_SEARCH_QUERIES, null))
        assertEquals(
            """{"totalMs":1000,"totalEpisodes":0}""",
            prefs.getString(PrefsKeys.WATCH_STATS, null)
        )
        db.close()
    }

    /** The position store is a process singleton; tests start it clean. */
    private fun resetPlaybackPositionStore() {
        val clazz = PlaybackPositionStore::class.java
        for (field in listOf("playerPrefs", "mainPrefs", "dao")) {
            clazz.getDeclaredField(field).apply {
                isAccessible = true
                set(PlaybackPositionStore, null)
            }
        }
        clazz.getDeclaredField("mutatedIds").apply {
            isAccessible = true
            (get(PlaybackPositionStore) as MutableSet<*>).clear()
        }
        @Suppress("UNCHECKED_CAST")
        val positions = clazz.getDeclaredField("_positions").apply { isAccessible = true }
            .get(PlaybackPositionStore)
                as kotlinx.coroutines.flow.MutableStateFlow<
                    Map<String, com.aria.stream.data.local.PlaybackPositionEntity>>
        positions.value = emptyMap()
    }

    @Test
    fun movieBoxOverridesKeepMovieAndSeriesWithSameIdApart() {
        val prefs = freshPrefs("typed-overrides")
        // Legacy raw entry: renamed by its stored type on load.
        prefs.edit().putString(
            PrefsKeys.MOVIEBOX_OVERRIDES,
            """{"42":{"subjectId":"mb-series","title":"Series","posterUrl":"u",""" +
                """"type":"series","seasonOverride":null,"episodeOffset":0,"createdAt":1}}"""
        ).commit()
        val store = MovieBoxOverrideStore(prefs)
        assertEquals("mb-series", store.get("42", isTv = true)?.subjectId)
        assertEquals(null, store.get("42", isTv = false))

        store.put(
            "42",
            MovieBoxOverride("mb-movie", "Movie", "u", "movie", createdAt = 2L)
        )
        assertEquals("mb-series", store.get("42", isTv = true)?.subjectId)
        assertEquals("mb-movie", store.get("42", isTv = false)?.subjectId)

        // Persisted shape carries both typed entries and one raw
        // mirror (the newer match) for a downgrade.
        val persisted = JSONObject(prefs.getString(PrefsKeys.MOVIEBOX_OVERRIDES, "{}"))
        assertEquals("mb-series", persisted.getJSONObject("tv:42").getString("subjectId"))
        assertEquals("mb-movie", persisted.getJSONObject("movie:42").getString("subjectId"))
        assertEquals("mb-movie", persisted.getJSONObject("42").getString("subjectId"))

        // Removing the film leaves the series match untouched.
        store.remove("42", isTv = false)
        assertEquals(null, store.get("42", isTv = false))
        assertEquals("mb-series", store.get("42", isTv = true)?.subjectId)
        val afterRemove = JSONObject(prefs.getString(PrefsKeys.MOVIEBOX_OVERRIDES, "{}"))
        assertEquals("mb-series", afterRemove.getJSONObject("42").getString("subjectId"))
    }

    @Test
    fun subtitleProviderMemoryIsTypedWithRawFallback() {
        val workId = "typed-${System.nanoTime()}"
        val prefs = AriaPrefs.get(context)
        // Legacy bare-id memory is a read fallback for either type.
        prefs.edit()
            .putString(PrefsKeys.subtitleProviderFor(workId), "subdl")
            .commit()
        assertEquals("subdl", SubtitleProviderMemory.forWork(context, workId, isTv = true))
        assertEquals("subdl", SubtitleProviderMemory.forWork(context, workId, isTv = false))

        SubtitleProviderMemory.remember(context, workId, "moviebox", null, isTv = false)
        assertEquals(
            "moviebox",
            SubtitleProviderMemory.forWork(context, workId, isTv = false)
        )
        // The series sharing the id still reads the legacy entry,
        // and that entry was neither deleted nor rewritten.
        assertEquals("subdl", SubtitleProviderMemory.forWork(context, workId, isTv = true))
        assertEquals(
            "subdl",
            prefs.getString(PrefsKeys.subtitleProviderFor(workId), null)
        )
    }

    @Test
    fun watchStatsQueuesProgressReportedBeforeInitialParse() {
        val prefs = freshPrefs("stats-queue")
        prefs.edit().putString(
            PrefsKeys.WATCH_STATS,
            """{"totalMs":1000,"totalEpisodes":1,"episodes":{},"days":{},""" +
                """"titles":{},"sessions":[]}"""
        ).commit()
        val store = WatchStatsStore(prefs, null, scope)
        // Reported before the background parse lands: it must apply
        // on top of the stored blob, not replace or be replaced.
        store.recordProgress(
            mediaId = "777", title = "Film", mediaType = "movie",
            parentKey = "777", posterPath = "",
            positionMs = 900L, durationMs = 1000L
        )
        awaitTrue("queued progress applied") {
            store.loaded.value && store.stats.value.totalEpisodes == 2
        }
        assertEquals(1000L, store.stats.value.totalWatchedMs)
    }
}
