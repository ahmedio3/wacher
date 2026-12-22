package com.aria.stream.ui.viewmodel

import com.aria.stream.utils.PrefsKeys

import android.content.SharedPreferences
import com.aria.stream.data.local.LocalDataDao
import com.aria.stream.data.local.MovieBoxOverrideEntity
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
 * A MovieBox title the user picked by hand for one TMDB title.
 * Keyed by the TMDB id, so it survives restarts and title-language changes.
 */
data class MovieBoxOverride(
    val subjectId: String,
    val title: String,
    val posterUrl: String,
    val type: String,                 // "series" or "movie"
    val seasonOverride: Int? = null,  // MovieBox season for TMDB season N (null = same number)
    val episodeOffset: Int = 0,       // added to the TMDB episode number
    val createdAt: Long = System.currentTimeMillis()
)

/**
 * Manual MovieBox matches.
 *
 * Phase D: Room is the store once the migration flag is set; until then the
 * SharedPreferences JSON is. Every change dual-writes the JSON mirror this
 * release, the initial value comes from the JSON synchronously, and
 * [syncWithRoom] migrates or loads behind the flag without deleting the
 * JSON key.
 */
class MovieBoxOverrideStore(
    private val sharedPrefs: SharedPreferences,
    private val dao: LocalDataDao? = null,
    private val scope: CoroutineScope? = null
) {

    private val roomMutex = Mutex()

    @Volatile
    private var mutatedBeforeRoomLoad = false

    private val _overrides = MutableStateFlow(load())
    val overrides: StateFlow<Map<String, MovieBoxOverride>> = _overrides.asStateFlow()

    private fun load(): Map<String, MovieBoxOverride> {
        val json = sharedPrefs.getString(PrefsKeys.MOVIEBOX_OVERRIDES, "{}") ?: "{}"
        return try {
            val root = org.json.JSONObject(json)
            val map = mutableMapOf<String, MovieBoxOverride>()
            root.keys().forEach { key ->
                val obj = root.optJSONObject(key) ?: return@forEach
                val subjectId = obj.optString("subjectId", "")
                if (subjectId.isBlank()) return@forEach
                map[key] = MovieBoxOverride(
                    subjectId = subjectId,
                    title = obj.optString("title", ""),
                    posterUrl = obj.optString("posterUrl", ""),
                    type = obj.optString("type", "series"),
                    seasonOverride = if (obj.has("seasonOverride") && !obj.isNull("seasonOverride")) {
                        obj.optInt("seasonOverride")
                    } else null,
                    episodeOffset = obj.optInt("episodeOffset", 0),
                    createdAt = obj.optLong("createdAt", 0L)
                )
            }
            map
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException &&
                e !is kotlinx.coroutines.TimeoutCancellationException) throw e
            JsonPrefsBackup.preserveCorrupt(sharedPrefs, PrefsKeys.MOVIEBOX_OVERRIDES, json, e)
            emptyMap()
        }
    }

    private fun persist(map: Map<String, MovieBoxOverride>) {
        try {
            val root = org.json.JSONObject()
            map.forEach { (key, item) ->
                val obj = org.json.JSONObject()
                obj.put("subjectId", item.subjectId)
                obj.put("title", item.title)
                obj.put("posterUrl", item.posterUrl)
                obj.put("type", item.type)
                obj.put("seasonOverride", item.seasonOverride ?: org.json.JSONObject.NULL)
                obj.put("episodeOffset", item.episodeOffset)
                obj.put("createdAt", item.createdAt)
                root.put(key, obj)
            }
            sharedPrefs.edit().putString(PrefsKeys.MOVIEBOX_OVERRIDES, root.toString()).apply()
        } catch (caught: Exception) {
            if (caught is kotlinx.coroutines.CancellationException &&
                caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
        }
        writeToRoom(map)
    }

    fun get(parentId: String): MovieBoxOverride? = _overrides.value[parentId]

    fun put(parentId: String, override: MovieBoxOverride) {
        val next = _overrides.value.toMutableMap()
        next[parentId] = override
        _overrides.value = next
        persist(next)
    }

    fun remove(parentId: String) {
        val next = _overrides.value.toMutableMap()
        if (next.remove(parentId) != null) {
            _overrides.value = next
            persist(next)
        }
    }

    // ---- Room (phase D) ----

    private fun entities(map: Map<String, MovieBoxOverride>): List<MovieBoxOverrideEntity> =
        map.map { (parentId, item) ->
            MovieBoxOverrideEntity(
                parentId = parentId,
                subjectId = item.subjectId,
                title = item.title,
                posterUrl = item.posterUrl,
                type = item.type,
                seasonOverride = item.seasonOverride,
                episodeOffset = item.episodeOffset,
                createdAt = item.createdAt
            )
        }

    private fun writeToRoom(map: Map<String, MovieBoxOverride>) {
        mutatedBeforeRoomLoad = true
        val d = dao ?: return
        val s = scope ?: return
        s.launch {
            roomMutex.withLock {
                try {
                    d.replaceMovieBoxOverrides(entities(map))
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException &&
                        e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                    CrashReporter.nonFatal(e, "moviebox overrides room write")
                }
            }
        }
    }

    /**
     * Migrates the matches to Room behind the flag, or loads them from Room
     * when the flag is already set. The JSON key is never deleted here.
     */
    suspend fun syncWithRoom(): Boolean {
        val d = dao ?: return false
        return roomMutex.withLock {
            if (sharedPrefs.getBoolean(PrefsKeys.ROOM_MIGRATED_OVERRIDES, false)) {
                val rows = d.allMovieBoxOverrides()
                if (!mutatedBeforeRoomLoad) {
                    if (rows.isEmpty() && _overrides.value.isNotEmpty()) {
                        d.replaceMovieBoxOverrides(entities(_overrides.value))
                    } else {
                        _overrides.value = rows.associate { row ->
                            row.parentId to MovieBoxOverride(
                                subjectId = row.subjectId,
                                title = row.title,
                                posterUrl = row.posterUrl,
                                type = row.type,
                                seasonOverride = row.seasonOverride,
                                episodeOffset = row.episodeOffset,
                                createdAt = row.createdAt
                            )
                        }
                    }
                }
                mutatedBeforeRoomLoad = false
                true
            } else {
                val current = _overrides.value
                d.replaceMovieBoxOverrides(entities(current))
                val verified = d.allMovieBoxOverrides().size == current.size
                if (verified) {
                    sharedPrefs.edit()
                        .putBoolean(PrefsKeys.ROOM_MIGRATED_OVERRIDES, true)
                        .commit()
                }
                mutatedBeforeRoomLoad = false
                verified
            }
        }
    }
}
