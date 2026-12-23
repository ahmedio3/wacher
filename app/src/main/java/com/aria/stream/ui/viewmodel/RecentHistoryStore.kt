package com.aria.stream.ui.viewmodel

import com.aria.stream.utils.PrefsKeys

import android.content.SharedPreferences
import com.aria.stream.data.local.LocalDataDao
import com.aria.stream.data.local.RecentSearchEntity
import com.aria.stream.data.local.RecentViewedEntity
import com.aria.stream.data.local.RecentViewedItem
import com.aria.stream.utils.CrashReporter
import com.aria.stream.utils.JsonPrefsBackup
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Recent search queries and recently viewed shows.
 *
 * Phase D: Room is the store once the migration flag is set; until then the
 * SharedPreferences JSON is. Either way every change dual-writes the JSON
 * mirror this release, so a rollback loses nothing and the JSON keys are
 * only deleted after two stable releases. The initial value always comes
 * from the JSON synchronously, so the first frame is never empty waiting on
 * the database; [syncWithRoom] then migrates or loads behind the flag.
 */
/** One recent search: the query and the entry it was searched in. */
data class RecentSearch(
    val query: String,
    /** "mal" | "tmdb" | "moviebox" | "ext:<provider>"; "" if unknown. */
    val mode: String = "",
)

class RecentHistoryStore(
    private val sharedPrefs: SharedPreferences,
    private val dao: LocalDataDao? = null,
    private val scope: CoroutineScope? = null
) {

    private val roomMutex = Mutex()

    /** Set by any change; a late Room load must not overwrite newer state. */
    @Volatile
    private var mutatedBeforeRoomLoad = false

    // Recent search queries, each with the mode it was made in
    private val _recentSearches =
        MutableStateFlow<List<RecentSearch>>(loadRecentSearches())
    val recentSearches: StateFlow<List<RecentSearch>> =
        _recentSearches.asStateFlow()

    private fun loadRecentSearches(): List<RecentSearch> {
        val json = sharedPrefs.getString(PrefsKeys.RECENT_SEARCH_QUERIES, "[]") ?: "[]"
        // Modes live beside the queries array, so the array keeps
        // the shape older builds wrote and read.
        val modes = try {
            val obj = org.json.JSONObject(
                sharedPrefs.getString(PrefsKeys.RECENT_SEARCH_MODES, "{}") ?: "{}"
            )
            obj.keys().asSequence().associateWith { obj.optString(it, "") }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException &&
                e !is kotlinx.coroutines.TimeoutCancellationException) throw e
            emptyMap()
        }
        return try {
            val arr = org.json.JSONArray(json)
            val list = mutableListOf<RecentSearch>()
            for (i in 0 until arr.length()) {
                val q = arr.getString(i).trim()
                if (q.isNotEmpty() && list.none { it.query == q }) {
                    list.add(RecentSearch(q, modes[q].orEmpty()))
                }
            }
            list
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException &&
                e !is kotlinx.coroutines.TimeoutCancellationException) throw e
            JsonPrefsBackup.preserveCorrupt(sharedPrefs, PrefsKeys.RECENT_SEARCH_QUERIES, json, e)
            emptyList()
        }
    }

    fun addRecentSearch(query: String, mode: String = "") {
        val q = query.trim()
        if (q.isEmpty()) return
        val current = _recentSearches.value.toMutableList()
        current.removeAll { it.query == q }
        current.add(0, RecentSearch(q, mode.trim()))
        val limited = current.take(12)
        _recentSearches.value = limited
        persistRecentSearches(limited)
    }

    fun removeRecentSearch(query: String) {
        val current = _recentSearches.value.toMutableList()
        current.removeAll { it.query == query }
        _recentSearches.value = current
        persistRecentSearches(current)
    }

    fun clearRecentSearches() {
        _recentSearches.value = emptyList()
        sharedPrefs.edit()
            .remove(PrefsKeys.RECENT_SEARCH_QUERIES)
            .remove(PrefsKeys.RECENT_SEARCH_MODES)
            .apply()
        writeSearchesToRoom(emptyList())
    }

    private fun persistRecentSearches(list: List<RecentSearch>) {
        try {
            val arr = org.json.JSONArray(list.map { it.query })
            val modes = org.json.JSONObject()
            list.forEach {
                if (it.mode.isNotBlank()) modes.put(it.query, it.mode)
            }
            sharedPrefs.edit()
                .putString(PrefsKeys.RECENT_SEARCH_QUERIES, arr.toString())
                .putString(PrefsKeys.RECENT_SEARCH_MODES, modes.toString())
                .apply()
        } catch (caught: Exception) {
            if (caught is kotlinx.coroutines.CancellationException &&
                caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
        }
        writeSearchesToRoom(list)
    }

    // Recently viewed shows
    private val _recentViewedShows = MutableStateFlow<List<RecentViewedItem>>(loadRecentViewedShows())
    val recentViewedShows: StateFlow<List<RecentViewedItem>> = _recentViewedShows.asStateFlow()

    private fun loadRecentViewedShows(): List<RecentViewedItem> {
        val json = sharedPrefs.getString(PrefsKeys.RECENT_VIEWED_SHOWS, "[]") ?: "[]"
        return try {
            val arr = org.json.JSONArray(json)
            val list = mutableListOf<RecentViewedItem>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list.add(
                    RecentViewedItem(
                        id = obj.optString("id", ""),
                        title = obj.optString("title", ""),
                        posterPath = obj.optString("posterPath", ""),
                        mediaType = obj.optString("mediaType", "movie"),
                        year = obj.optString("year", ""),
                        rating = obj.optDouble("rating", 0.0),
                        isMovieBox = obj.optBoolean("isMovieBox", false),
                        viewedAt = obj.optLong("viewedAt", 0L)
                    )
                )
            }
            list
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException &&
                e !is kotlinx.coroutines.TimeoutCancellationException) throw e
            JsonPrefsBackup.preserveCorrupt(sharedPrefs, PrefsKeys.RECENT_VIEWED_SHOWS, json, e)
            emptyList()
        }
    }

    fun recordRecentView(item: RecentViewedItem) {
        if (item.id.isEmpty() || item.title.isEmpty()) return
        val current = _recentViewedShows.value.toMutableList()
        current.removeAll { it.id == item.id }
        current.add(0, item)
        val limited = current.take(15)
        _recentViewedShows.value = limited
        try {
            val arr = org.json.JSONArray()
            for (it in limited) {
                val obj = org.json.JSONObject()
                obj.put("id", it.id)
                obj.put("title", it.title)
                obj.put("posterPath", it.posterPath)
                obj.put("mediaType", it.mediaType)
                obj.put("year", it.year)
                obj.put("rating", it.rating)
                obj.put("isMovieBox", it.isMovieBox)
                obj.put("viewedAt", it.viewedAt)
                arr.put(obj)
            }
            sharedPrefs.edit().putString(PrefsKeys.RECENT_VIEWED_SHOWS, arr.toString()).apply()
        } catch (caught: Exception) {
            if (caught is kotlinx.coroutines.CancellationException &&
                caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
        }
        writeViewedToRoom(limited)
    }

    fun clearRecentViewedShows() {
        _recentViewedShows.value = emptyList()
        sharedPrefs.edit().remove(PrefsKeys.RECENT_VIEWED_SHOWS).apply()
        writeViewedToRoom(emptyList())
    }

    // ---- Room (phase D) ----

    private fun searchEntities(
        list: List<RecentSearch>,
    ): List<RecentSearchEntity> = list.mapIndexed { index, search ->
        RecentSearchEntity(search.query, index, search.mode)
    }

    private fun viewedEntities(list: List<RecentViewedItem>): List<RecentViewedEntity> =
        list.mapIndexed { index, item ->
            RecentViewedEntity(
                id = item.id,
                title = item.title,
                posterPath = item.posterPath,
                mediaType = item.mediaType,
                year = item.year,
                rating = item.rating,
                isMovieBox = item.isMovieBox,
                viewedAt = item.viewedAt,
                position = index
            )
        }

    private fun writeSearchesToRoom(list: List<RecentSearch>) {
        mutatedBeforeRoomLoad = true
        val d = dao ?: return
        val s = scope ?: return
        s.launch {
            roomMutex.withLock {
                try {
                    d.replaceRecentSearches(searchEntities(list))
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException &&
                        e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                    CrashReporter.nonFatal(e, "recent searches room write")
                }
            }
        }
    }

    private fun writeViewedToRoom(list: List<RecentViewedItem>) {
        mutatedBeforeRoomLoad = true
        val d = dao ?: return
        val s = scope ?: return
        s.launch {
            roomMutex.withLock {
                try {
                    d.replaceRecentViewed(viewedEntities(list))
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException &&
                        e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                    CrashReporter.nonFatal(e, "recent viewed room write")
                }
            }
        }
    }

    /**
     * Migrates both lists to Room behind the flag, or loads them from Room
     * when the flag is already set. The JSON keys are never deleted here.
     * Returns true when Room holds the data (already did, or now does).
     */
    suspend fun syncWithRoom(): Boolean {
        val d = dao ?: return false
        return roomMutex.withLock {
            if (sharedPrefs.getBoolean(PrefsKeys.ROOM_MIGRATED_RECENT, false)) {
                val searches = d.allRecentSearches().map {
                    RecentSearch(it.query, it.mode)
                }
                val viewed = d.allRecentViewed().map {
                    RecentViewedItem(
                        id = it.id,
                        title = it.title,
                        posterPath = it.posterPath,
                        mediaType = it.mediaType,
                        year = it.year,
                        rating = it.rating,
                        isMovieBox = it.isMovieBox,
                        viewedAt = it.viewedAt
                    )
                }
                if (!mutatedBeforeRoomLoad) {
                    // An empty table beside a non-empty mirror means a write
                    // was lost; the mirror wins and Room is rewritten.
                    if (searches.isEmpty() && _recentSearches.value.isNotEmpty()) {
                        d.replaceRecentSearches(searchEntities(_recentSearches.value))
                    } else {
                        _recentSearches.value = searches
                    }
                    if (viewed.isEmpty() && _recentViewedShows.value.isNotEmpty()) {
                        d.replaceRecentViewed(viewedEntities(_recentViewedShows.value))
                    } else {
                        _recentViewedShows.value = viewed
                    }
                }
                mutatedBeforeRoomLoad = false
                true
            } else {
                val searches = _recentSearches.value
                val viewed = _recentViewedShows.value
                d.replaceRecentSearches(searchEntities(searches))
                d.replaceRecentViewed(viewedEntities(viewed))
                val verified = d.allRecentSearches().size == searches.size &&
                    d.allRecentViewed().size == viewed.size
                if (verified) {
                    sharedPrefs.edit()
                        .putBoolean(PrefsKeys.ROOM_MIGRATED_RECENT, true)
                        .commit()
                }
                mutatedBeforeRoomLoad = false
                verified
            }
        }
    }
}
