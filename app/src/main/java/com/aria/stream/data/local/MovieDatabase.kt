package com.aria.stream.data.local

import java.io.File
import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        WatchlistEntity::class,
        DownloadEntity::class,
        SubtitleDownloadEntity::class,
        EpisodeWatchStatusEntity::class,
        SeasonMetaEntity::class,
        SavedImageEntity::class,
        FillerShowEntity::class,
        FillerEpisodeEntity::class,
        SkipSegmentEntity::class,
        RecentSearchEntity::class,
        RecentViewedEntity::class,
        MovieBoxOverrideEntity::class,
        LikedShowEntity::class,
        ContinueWatchingEntity::class,
        PlaybackPositionEntity::class,
        WatchStatsTotalsEntity::class,
        WatchStatsDayEntity::class,
        WatchStatsTitleEntity::class,
        WatchStatsEpisodeEntity::class,
        WatchStatsSessionEntity::class,
        WorkRefEntity::class
    ],
    version = 25,
    exportSchema = false
)
abstract class MovieDatabase : RoomDatabase() {
    abstract val movieDao: MovieDao
    abstract val localDataDao: LocalDataDao

    companion object {
        @Volatile
        private var INSTANCE: MovieDatabase? = null

        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS ai_messages")
                db.execSQL("DROP TABLE IF EXISTS ai_conversations")
            }
        }

        val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS ai_messages")
                db.execSQL("DROP TABLE IF EXISTS ai_conversations")
            }
        }

        val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Historical migration for column addition on dropped table
            }
        }

        val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS `ai_messages`")
                db.execSQL("DROP TABLE IF EXISTS `ai_conversations`")
                db.execSQL("DROP TABLE IF EXISTS `saved_images`")
            }
        }

        val MIGRATION_18_19 = object : Migration(18, 19) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `saved_images` (" +
                        "`id` TEXT NOT NULL, " +
                        "`title` TEXT NOT NULL, " +
                        "`kind` TEXT NOT NULL, " +
                        "`sourceUrl` TEXT NOT NULL, " +
                        "`localFilePath` TEXT NOT NULL, " +
                        "`savedAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`id`))"
                )
            }
        }



        val MIGRATION_20_21 = object : Migration(20, 21) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `skip_segments` (" +
                        "`tmdbId` INTEGER NOT NULL, " +
                        "`season` INTEGER NOT NULL, " +
                        "`episode` INTEGER NOT NULL, " +
                        "`introStart` INTEGER, " +
                        "`introEnd` INTEGER, " +
                        "`recapStart` INTEGER, " +
                        "`recapEnd` INTEGER, " +
                        "`creditsStart` INTEGER, " +
                        "`creditsEnd` INTEGER, " +
                        "`fetchedAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`tmdbId`, `season`, `episode`))"
                )
            }
        }

        val MIGRATION_19_20 = object : Migration(19, 20) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `filler_shows` (" +
                        "`tmdbId` INTEGER NOT NULL, " +
                        "`slug` TEXT NOT NULL, " +
                        "`fetchedAt` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`tmdbId`))"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `filler_episodes` (" +
                        "`tmdbId` INTEGER NOT NULL, " +
                        "`absoluteEpisode` INTEGER NOT NULL, " +
                        "`kind` TEXT NOT NULL, " +
                        "PRIMARY KEY(`tmdbId`, `absoluteEpisode`))"
                )
            }
        }

        val MIGRATION_17_18 = object : Migration(17, 18) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Recreate instead of ALTER: Room 2.7 validates column defaults,
                // and the entity declares no SQL defaults. mediaId is backfilled
                // so existing downloads resolve without user action.
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `subtitle_downloads_new` (" +
                        "`id` TEXT NOT NULL, " +
                        "`tmdbId` TEXT NOT NULL, " +
                        "`title` TEXT NOT NULL, " +
                        "`mediaType` TEXT NOT NULL, " +
                        "`posterPath` TEXT NOT NULL, " +
                        "`season` INTEGER NOT NULL, " +
                        "`episode` INTEGER NOT NULL, " +
                        "`language` TEXT NOT NULL, " +
                        "`languageCode` TEXT NOT NULL, " +
                        "`source` TEXT NOT NULL, " +
                        "`localFilePath` TEXT NOT NULL, " +
                        "`fileName` TEXT NOT NULL, " +
                        "`batchId` TEXT NOT NULL, " +
                        "`originalUrl` TEXT NOT NULL, " +
                        "`downloadedAt` INTEGER NOT NULL, " +
                        "`mediaId` TEXT NOT NULL, " +
                        "`format` TEXT NOT NULL, " +
                        "`releaseName` TEXT NOT NULL, " +
                        "`fps` REAL, " +
                        "`isSelected` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`id`))"
                )
                db.execSQL(
                    "INSERT OR REPLACE INTO `subtitle_downloads_new` (" +
                        "`id`, `tmdbId`, `title`, `mediaType`, `posterPath`, `season`, `episode`, " +
                        "`language`, `languageCode`, `source`, `localFilePath`, `fileName`, `batchId`, " +
                        "`originalUrl`, `downloadedAt`, `mediaId`, `format`, `releaseName`, `fps`, `isSelected`) " +
                        "SELECT `id`, `tmdbId`, `title`, `mediaType`, `posterPath`, `season`, `episode`, " +
                        "`language`, `languageCode`, `source`, `localFilePath`, `fileName`, `batchId`, " +
                        "`originalUrl`, `downloadedAt`, " +
                        "CASE WHEN `mediaType` = 'tv' THEN `tmdbId` || '-s' || `season` || '-e' || `episode` ELSE `tmdbId` END, " +
                        "LOWER(SUBSTR(`localFilePath`, LENGTH(`localFilePath`) - 2)), '', NULL, 0 " +
                        "FROM `subtitle_downloads`"
                )
                db.execSQL("DROP TABLE `subtitle_downloads`")
                db.execSQL("ALTER TABLE `subtitle_downloads_new` RENAME TO `subtitle_downloads`")
            }
        }


        /**
         * The database used to be called cinemios_database. Copy it once, with
         * its write-ahead files, so a phone that already had the app opens its
         * downloads and history instead of an empty database.
         */
        private fun copyLegacyDatabase(context: Context) {
            try {
                val target = context.getDatabasePath("aria_database")
                if (target.exists()) return
                val legacy = context.getDatabasePath("cinemios_database")
                if (!legacy.exists()) return
                target.parentFile?.mkdirs()
                legacy.copyTo(target, overwrite = true)
                listOf("-wal", "-shm").forEach { suffix ->
                    val from = File(legacy.path + suffix)
                    if (from.exists()) from.copyTo(File(target.path + suffix), overwrite = true)
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException &&
                    e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                com.aria.stream.utils.CrashReporter.nonFatal(context, e, "legacy database copy")
            }
        }

        val MIGRATION_21_22 = object : Migration(21, 22) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Which source a download came from, so episodes from
                // different sources can merge into the same series and
                // carry a source tag.
                db.execSQL(
                    "ALTER TABLE `downloads` ADD COLUMN `source` TEXT NOT NULL DEFAULT ''"
                )
            }
        }

        /**
         * Phase D (1.3.98): tables for the stores that lived as JSON in
         * SharedPreferences. Creating empty tables only — the data itself is
         * copied store by store behind migration flags, least risky first
         * and statistics last, and the JSON keys stay as a dual-written
         * mirror this release. The statements are exposed so a unit test can
         * hold them against the schema Room generates from the entities.
         */
        val MIGRATION_22_23_STATEMENTS = listOf(
            "CREATE TABLE IF NOT EXISTS `recent_searches` (" +
                "`query` TEXT NOT NULL, `position` INTEGER NOT NULL, " +
                "PRIMARY KEY(`query`))",
            "CREATE TABLE IF NOT EXISTS `recent_viewed` (" +
                "`id` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                "`posterPath` TEXT NOT NULL, `mediaType` TEXT NOT NULL, " +
                "`year` TEXT NOT NULL, `rating` REAL NOT NULL, " +
                "`isMovieBox` INTEGER NOT NULL, `viewedAt` INTEGER NOT NULL, " +
                "`position` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            "CREATE TABLE IF NOT EXISTS `moviebox_overrides` (" +
                "`parentId` TEXT NOT NULL, `subjectId` TEXT NOT NULL, " +
                "`title` TEXT NOT NULL, `posterUrl` TEXT NOT NULL, " +
                "`type` TEXT NOT NULL, `seasonOverride` INTEGER, " +
                "`episodeOffset` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, " +
                "PRIMARY KEY(`parentId`))",
            "CREATE TABLE IF NOT EXISTS `liked_shows` (" +
                "`mediaKey` TEXT NOT NULL, `tmdbId` TEXT NOT NULL, " +
                "`mediaType` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                "`posterPath` TEXT NOT NULL, `likedAt` INTEGER NOT NULL, " +
                "PRIMARY KEY(`mediaKey`))",
            "CREATE TABLE IF NOT EXISTS `continue_watching` (" +
                "`id` TEXT NOT NULL, `parentId` TEXT NOT NULL, " +
                "`title` TEXT NOT NULL, `episodeTitle` TEXT NOT NULL, " +
                "`posterPath` TEXT NOT NULL, `imagePath` TEXT NOT NULL, " +
                "`mediaType` TEXT NOT NULL, `season` INTEGER NOT NULL, " +
                "`episode` INTEGER NOT NULL, `positionMs` INTEGER NOT NULL, " +
                "`durationMs` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, " +
                "`localFilePath` TEXT NOT NULL, `isMovieBox` INTEGER NOT NULL, " +
                "PRIMARY KEY(`id`))",
            "CREATE TABLE IF NOT EXISTS `playback_positions` (" +
                "`mediaId` TEXT NOT NULL, `positionMs` INTEGER NOT NULL, " +
                "`durationMs` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, " +
                "PRIMARY KEY(`mediaId`))",
            "CREATE TABLE IF NOT EXISTS `watch_stats_totals` (" +
                "`id` INTEGER NOT NULL, `totalMs` INTEGER NOT NULL, " +
                "`totalEpisodes` INTEGER NOT NULL, PRIMARY KEY(`id`))",
            "CREATE TABLE IF NOT EXISTS `watch_stats_days` (" +
                "`dayKey` TEXT NOT NULL, `watchedMs` INTEGER NOT NULL, " +
                "`episodes` INTEGER NOT NULL, PRIMARY KEY(`dayKey`))",
            "CREATE TABLE IF NOT EXISTS `watch_stats_titles` (" +
                "`mediaKey` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                "`mediaType` TEXT NOT NULL, `posterPath` TEXT NOT NULL, " +
                "`episodes` INTEGER NOT NULL, `watchedMs` INTEGER NOT NULL, " +
                "`lastWatchedAt` INTEGER NOT NULL, PRIMARY KEY(`mediaKey`))",
            "CREATE TABLE IF NOT EXISTS `watch_stats_episodes` (" +
                "`mediaId` TEXT NOT NULL, `dayKey` TEXT NOT NULL, " +
                "PRIMARY KEY(`mediaId`))",
            "CREATE TABLE IF NOT EXISTS `watch_stats_sessions` (" +
                "`rowId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`mediaId` TEXT NOT NULL, `title` TEXT NOT NULL, " +
                "`parentKey` TEXT NOT NULL, `mediaType` TEXT NOT NULL, " +
                "`season` INTEGER NOT NULL, `episode` INTEGER NOT NULL, " +
                "`posterPath` TEXT NOT NULL, `openedAt` INTEGER NOT NULL, " +
                "`endedAt` INTEGER NOT NULL, `watchedMs` INTEGER NOT NULL, " +
                "`completed` INTEGER NOT NULL, `source` TEXT NOT NULL, " +
                "`quality` TEXT NOT NULL, `ttffMs` INTEGER NOT NULL, " +
                "`failedUrl` TEXT NOT NULL, `failedReason` TEXT NOT NULL)"
        )

        val MIGRATION_22_23 = object : Migration(22, 23) {
            override fun migrate(db: SupportSQLiteDatabase) {
                MIGRATION_22_23_STATEMENTS.forEach { db.execSQL(it) }
            }
        }

        /**
         * Work descriptions: one new table only, so every list can
         * reopen extension/MAL works and the player can re-resolve a
         * session after process death. No existing table is touched.
         * The statement is exposed so a unit test can hold it against
         * the schema Room generates from the entity.
         */
        val MIGRATION_23_24_STATEMENTS = listOf(
            "CREATE TABLE IF NOT EXISTS `work_refs` (" +
                "`parentId` TEXT NOT NULL, `kind` TEXT NOT NULL, " +
                "`providerName` TEXT NOT NULL, `detailUrl` TEXT NOT NULL, " +
                "`malId` INTEGER NOT NULL, `title` TEXT NOT NULL, " +
                "`posterUrl` TEXT NOT NULL, `mediaType` TEXT NOT NULL, " +
                "`lastProvider` TEXT NOT NULL, `group` TEXT NOT NULL, " +
                "`extensionLabel` TEXT NOT NULL, `lastSeason` INTEGER NOT NULL, " +
                "`lastEpisode` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, " +
                "PRIMARY KEY(`parentId`))"
        )

        val MIGRATION_23_24 = object : Migration(23, 24) {
            override fun migrate(db: SupportSQLiteDatabase) {
                MIGRATION_23_24_STATEMENTS.forEach { db.execSQL(it) }
            }
        }

        /**
         * Recent searches remember their search mode: one added
         * column with an empty default, so every saved query keeps
         * working and simply has no mode until it is searched again.
         */
        val MIGRATION_24_25_STATEMENTS = listOf(
            "ALTER TABLE `recent_searches` ADD COLUMN `mode` " +
                "TEXT NOT NULL DEFAULT ''"
        )

        val MIGRATION_24_25 = object : Migration(24, 25) {
            override fun migrate(db: SupportSQLiteDatabase) {
                MIGRATION_24_25_STATEMENTS.forEach { db.execSQL(it) }
            }
        }

        fun getDatabase(context: Context): MovieDatabase {
            return INSTANCE ?: synchronized(this) {
                copyLegacyDatabase(context)
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    MovieDatabase::class.java,
                    "aria_database"
                ).addMigrations(
                    MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16,
                    MIGRATION_16_17, MIGRATION_17_18, MIGRATION_18_19, MIGRATION_19_20, MIGRATION_20_21,
                    MIGRATION_21_22, MIGRATION_22_23, MIGRATION_23_24, MIGRATION_24_25
                )
                    .fallbackToDestructiveMigrationOnDowngrade()
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
