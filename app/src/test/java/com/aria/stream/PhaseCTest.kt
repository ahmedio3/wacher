package com.aria.stream

import com.aria.stream.utils.PrefsKeys
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Phase C unification guards: the preference file names and keys were moved
 * into one place, and their values must stay byte-for-byte what earlier
 * builds wrote, or the data stored under them would be orphaned.
 */
class PhaseCTest {

    @Test
    fun preferenceFileNamesAreUnchanged() {
        assertEquals("aria_prefs", PrefsKeys.FILE_MAIN)
        assertEquals("watchera_prefs", PrefsKeys.FILE_LEGACY_MAIN)
        assertEquals("player_prefs", PrefsKeys.FILE_PLAYER)
        assertEquals("quality_prefs", PrefsKeys.FILE_QUALITY)
        assertEquals("series_season_prefs", PrefsKeys.FILE_SERIES_SEASON)
        assertEquals("local_videos", PrefsKeys.FILE_LOCAL_VIDEOS)
        assertEquals("aniapi_matches", PrefsKeys.FILE_ANIAPI_MATCHES)
    }

    @Test
    fun preferenceKeysAreUnchanged() {
        assertEquals("legacy_prefs_copied", PrefsKeys.LEGACY_COPIED)
        assertEquals("dark_mode", PrefsKeys.DARK_MODE)
        assertEquals("floating_menu_style", PrefsKeys.FLOATING_MENU_STYLE)
        assertEquals("show_dl_fab", PrefsKeys.SHOW_DOWNLOAD_FAB)
        assertEquals("fab_x", PrefsKeys.FAB_X)
        assertEquals("fab_y", PrefsKeys.FAB_Y)
        assertEquals("arabic_posters", PrefsKeys.ARABIC_POSTERS)
        assertEquals("default_watch_status", PrefsKeys.DEFAULT_WATCH_STATUS)
        assertEquals("home_show_continue", PrefsKeys.HOME_SHOW_CONTINUE)
        assertEquals("home_show_mylist", PrefsKeys.HOME_SHOW_MY_LIST)
        assertEquals("search_query", PrefsKeys.SEARCH_QUERY)
        assertEquals("search_mode", PrefsKeys.SEARCH_MODE)
        assertEquals("liked_shows_v1", PrefsKeys.LIKED_SHOWS)
        assertEquals("moviebox_overrides_v1", PrefsKeys.MOVIEBOX_OVERRIDES)
        assertEquals("recent_search_queries", PrefsKeys.RECENT_SEARCH_QUERIES)
        assertEquals("recent_viewed_shows", PrefsKeys.RECENT_VIEWED_SHOWS)
        assertEquals("continue_watching_v1", PrefsKeys.CONTINUE_WATCHING)
        assertEquals("has_fetched_subtitle_once", PrefsKeys.HAS_FETCHED_SUBTITLE_ONCE)
        assertEquals("watch_stats_v1", PrefsKeys.WATCH_STATS)
        assertEquals("stream_source_anime", PrefsKeys.STREAM_SOURCE_ANIME)
        assertEquals("stream_source_other", PrefsKeys.STREAM_SOURCE_OTHER)
        assertEquals("stream_source", PrefsKeys.STREAM_SOURCE_LEGACY)
        assertEquals("sub_y", PrefsKeys.SUBTITLE_Y_OFFSET)
        assertEquals("sub_size", PrefsKeys.SUBTITLE_SIZE)
        assertEquals("sub_weight", PrefsKeys.SUBTITLE_WEIGHT)
        assertEquals("subtitle_tree_uri", PrefsKeys.SUBTITLE_TREE_URI)
        assertEquals("picked_files", PrefsKeys.PICKED_FILES)
        assertEquals("playlists", PrefsKeys.PLAYLISTS)
    }

    @Test
    fun idBearingKeysAreFormedExactlyAsBefore() {
        assertEquals("likes_migrated_uid1", PrefsKeys.likesMigrated("uid1"))
        assertEquals("season_42", PrefsKeys.season("42"))
        assertEquals("q_My_Movie", PrefsKeys.quality("My Movie"))
        assertEquals("pos_7", PrefsKeys.playerPosition("7"))
        assertEquals("dur_7", PrefsKeys.playerDuration("7"))
        assertEquals("sub_offset_7", PrefsKeys.subtitleOffset("7"))
        assertEquals("sub_hidden_7", PrefsKeys.subtitleHidden("7"))
        assertEquals("123:2:animeify", PrefsKeys.aniapiMatch(123, 2, "animeify"))
    }
}
