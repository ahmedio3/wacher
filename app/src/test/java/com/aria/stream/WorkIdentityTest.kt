package com.aria.stream

import androidx.room.Room
import com.aria.stream.data.local.MovieDatabase
import com.aria.stream.data.local.WorkRefEntity
import com.aria.stream.data.local.WorkRefStore
import com.aria.stream.ui.viewmodel.SubtitleHelper
import com.aria.stream.utils.QualityLabels
import com.aria.stream.utils.WorkRouting
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Guards for the work-identity foundation: extension download ids
 * parse as TV, position identity ignores the source suffix, every
 * list's parent id routes to the right detail page, the quality
 * button shows a quality (never a truncated name or 0p), and the
 * v23→v24 migration creates exactly the table Room expects.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WorkIdentityTest {

    @Test
    fun extensionDownloadIdParsesAsTv() {
        val info = SubtitleHelper.parseTvMediaId("ext_0123456789abcdef-s1-e12-ext")
        assertNotNull(info)
        assertEquals("ext_0123456789abcdef", info!!.parentId)
        assertEquals(1, info.season)
        assertEquals(12, info.episode)

        val mal = SubtitleHelper.parseTvMediaId("ext_mal52991-s1-e3-ext")
        assertEquals("ext_mal52991", mal!!.parentId)
        assertEquals(3, mal.episode)

        // The legacy suffix and the plain form still parse.
        assertEquals("123", SubtitleHelper.parseTvMediaId("123-s2-e4-afy")!!.parentId)
        assertEquals("123", SubtitleHelper.parseTvMediaId("123-s2-e4")!!.parentId)
        assertNull(SubtitleHelper.parseTvMediaId("ext_0123456789abcdef"))
    }

    @Test
    fun canonicalIdentityDropsSourceSuffixOnly() {
        assertEquals(
            "ext_abc-s1-e2",
            SubtitleHelper.canonicalMediaId("ext_abc-s1-e2-ext")
        )
        assertEquals("ext_abc", SubtitleHelper.canonicalMediaId("ext_abc-ext"))
        assertEquals("123-s1-e2", SubtitleHelper.canonicalMediaId("123-s1-e2-afy"))
        assertEquals("123-s1-e2", SubtitleHelper.canonicalMediaId("123-s1-e2"))
        assertEquals(
            "ext_mal52991",
            SubtitleHelper.parentMediaId("ext_mal52991-s1-e3-ext")
        )
        assertEquals("ext_abc", SubtitleHelper.parentMediaId("ext_abc-ext"))
    }

    @Test
    fun parentIdsRouteToTheirDetailPage() {
        assertEquals(
            WorkRouting.Route(WorkRouting.Kind.MAL, "52991"),
            WorkRouting.routeFor("ext_mal52991")
        )
        assertEquals(
            WorkRouting.Route(WorkRouting.Kind.MOVIEBOX, "6391474290696802080"),
            WorkRouting.routeFor("mb_6391474290696802080")
        )
        // Kitsu-only works carry a negative MAL id and still reopen.
        assertEquals(
            WorkRouting.Route(WorkRouting.Kind.MAL, "-12"),
            WorkRouting.routeFor("ext_mal-12")
        )
        // Bare long subject ids (statistics, downloads, continue
        // watching) are MovieBox, not unopenable.
        assertEquals(
            WorkRouting.Route(WorkRouting.Kind.MOVIEBOX, "6391474290696802080"),
            WorkRouting.routeFor("6391474290696802080")
        )
        assertEquals(
            WorkRouting.Route(WorkRouting.Kind.TMDB, "693134"),
            WorkRouting.routeFor("693134")
        )
        assertEquals(
            WorkRouting.Route(WorkRouting.Kind.EXTENSION, "ext_0123456789abcdef"),
            WorkRouting.routeFor("ext_0123456789abcdef")
        )
        assertEquals(
            WorkRouting.Kind.UNKNOWN,
            WorkRouting.routeFor("something-else").kind
        )
        assertEquals(
            WorkRouting.Kind.EXTENSION,
            WorkRouting.routeFor("something-else", savedKind = "extension").kind
        )
    }

    @Test
    fun qualityButtonShowsQualityNotTruncatedName() {
        assertEquals("480p", QualityLabels.compactLabel("Anime3rb 480p", 0))
        assertEquals("472p", QualityLabels.compactLabel("VOE 472p", 0))
        assertEquals("720p", QualityLabels.compactLabel("Anime3rb 480p", 720))
        // No quality anywhere: a plain word, never a name fragment.
        assertEquals("الجودة", QualityLabels.compactLabel("Anime3rb", 0))
        assertEquals("الجودة", QualityLabels.compactLabel("", 0))
        // The expanded row keeps the full name.
        assertEquals("Anime3rb 480p", QualityLabels.rowLabel("Anime3rb 480p", 0))
        assertEquals("VOE 472p", QualityLabels.rowLabel("VOE 472p", 472))
        assertEquals("480p", QualityLabels.rowLabel("", 480))
        assertEquals("جودة غير محددة", QualityLabels.rowLabel("", 0))
        // Never 0p.
        assertEquals("", QualityLabels.streamResolutionText("Anime3rb", 0))
        assertEquals("480p", QualityLabels.streamResolutionText("Anime3rb 480p", 0))
        assertNull(QualityLabels.qualityText("Anime3rb", 0))
    }

    @Test
    fun workRefMergeKeepsKnownFields() {
        val detail = WorkRefEntity(
            parentId = "ext_abc",
            kind = "extension",
            providerName = "Anime3rb",
            detailUrl = "https://example.com/title",
            title = "Title",
            posterUrl = "https://example.com/p.jpg",
            mediaType = "tv"
        )
        val playback = WorkRefEntity(
            parentId = "ext_abc",
            lastProvider = "Anime3rb",
            group = "Subbed",
            lastSeason = 1,
            lastEpisode = 7
        )
        val merged = WorkRefStore.merge(detail, playback)
        assertEquals("Anime3rb", merged.providerName)
        assertEquals("https://example.com/title", merged.detailUrl)
        assertEquals("Title", merged.title)
        assertEquals("Subbed", merged.group)
        assertEquals(7, merged.lastEpisode)
    }

    @Test
    fun pendingWorkRefIsVisibleBeforeRoomWritesIt() {
        // First tap on an extension card: nothing stored or cached
        // yet, only the write putAsync just handed over. The open
        // that follows in the same tap must already see provider
        // and url, instead of failing until a second tap.
        val pending = WorkRefEntity(
            parentId = "ext_first_tap",
            kind = "extension",
            providerName = "Anime3rb",
            detailUrl = "https://example.com/one-piece",
            title = "One Piece",
            mediaType = "tv"
        )
        val visible = WorkRefStore.visibleRef(null, null, pending)
        assertNotNull(visible)
        assertEquals("Anime3rb", visible!!.providerName)
        assertEquals("https://example.com/one-piece", visible.detailUrl)

        // A pending partial write merges over the stored row instead
        // of blanking what it does not know.
        val stored = pending.copy(lastProvider = "Anime3rb", lastEpisode = 12)
        val partial = WorkRefEntity(
            parentId = "ext_first_tap",
            title = "One Piece"
        )
        val merged = WorkRefStore.visibleRef(stored, null, partial)
        assertEquals("Anime3rb", merged!!.providerName)
        assertEquals(12, merged.lastEpisode)
    }

    @Test
    fun migration2324MatchesRoomSchema() {
        val context = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, MovieDatabase::class.java)
            .allowMainThreadQueries()
            .build()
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
        for (statement in MovieDatabase.MIGRATION_23_24_STATEMENTS) {
            val table = Regex("`([a-z_]+)`").find(statement)!!.groupValues[1]
            val roomSql = generated[table]
            assertNotNull("Room did not create $table", roomSql)
            assertEquals(
                "migration SQL for $table must match the entity schema",
                normalize(roomSql!!),
                normalize(statement)
            )
        }
        // The table round-trips through the DAO.
        runBlocking {
            db.localDataDao.upsertWorkRef(
                WorkRefEntity(
                    parentId = "ext_mal52991",
                    kind = "mal",
                    malId = 52991,
                    lastProvider = "Anime3rb",
                    lastEpisode = 3
                )
            )
            val row = db.localDataDao.workRef("ext_mal52991")
            assertEquals(52991, row!!.malId)
            assertEquals("Anime3rb", row.lastProvider)
            assertEquals(3, row.lastEpisode)
        }
        db.close()
    }

    @Test
    fun migration2425AddsRecentSearchModeWithDefault() {
        // The added column must match the entity Room generates,
        // default included, or Room rejects the migrated database.
        val context = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, MovieDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        var generatedSql = ""
        db.openHelper.writableDatabase
            .query(
                "SELECT sql FROM sqlite_master " +
                    "WHERE type = 'table' AND name = 'recent_searches'"
            )
            .use { cursor ->
                if (cursor.moveToNext()) generatedSql = cursor.getString(0)
            }
        assertTrue(
            "entity schema must carry the mode default: $generatedSql",
            generatedSql.contains("`mode` TEXT NOT NULL DEFAULT ''")
        )
        assertEquals(
            listOf(
                "ALTER TABLE `recent_searches` ADD COLUMN `mode` " +
                    "TEXT NOT NULL DEFAULT ''"
            ),
            MovieDatabase.MIGRATION_24_25_STATEMENTS
        )
        db.close()
    }
}
