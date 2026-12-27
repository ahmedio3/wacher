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
 * Keyed by the typed TMDB id ("movie:<id>" / "tv:<id>"), so a film
 * and a series that share a numeric TMDB id keep separate matches,
 * and the match survives restarts and title-language changes.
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

    companion object {
        /** Canonical typed key for one TMDB work. */
        fun keyFor(parentId: String, isTv: Boolean): String =
            (if (isTv) "tv:" else "movie:") + rawId(parentId)

        /** Typed key from a stored override type ("series" is TV). */
        fun keyForType(parentId: String, type: String): String =
            keyFor(parentId, type == "series" || type == "tv")

        /** The bare TMDB id inside a typed or legacy raw key. */
        fun rawId(key: String): String = when {
            key.startsWith("movie:") -> key.removePrefix("movie:")
            key.startsWith("tv:") -> key.removePrefix("tv:")
            else -> key
        }

        fun isTypedKey(key: String): Boolean =
            key.startsWith("movie:") || key.startsWith("tv:")
    }

    /**
     * Canonicalizes a loaded map: legacy raw keys are renamed using
     * the type stored with the match, and a typed entry always
     * wins over the raw mirror of the same work.
     */
    private fun canonicalize(
        entries: Map<String, MovieBoxOverride>
    ): Map<String, MovieBoxOverride> {
        val result = mutableMapOf<String, MovieBoxOverride>()
        // Raw mirrors first, typed entries second so typed wins.
        entries.entries.sortedBy { isTypedKey(it.key) }.forEach { (key, item) ->
            result[keyForType(key, item.type)] = item
        }
        return result
    }

    /**
     * The persisted shape: every typed entry plus its legacy raw
     * mirror, so a downgrade to a build that only knows raw keys
     * still finds the match. When a film and a series share an id
     * the newer match owns the single raw mirror; both typed
     * entries stay intact either way.
     */
    private fun withRawMirrors(
        map: Map<String, MovieBoxOverride>
    ): Map<String, MovieBoxOverride> {
        val result = LinkedHashMap<String, MovieBoxOverride>()
        map.entries.sortedBy { it.value.createdAt }.forEach { (key, item) ->
            result[rawId(key)] = item
        }
        result.putAll(map)
        return result
    }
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
            canonicalize(map)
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
            withRawMirrors(map).forEach { (key, item) ->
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

    /**
     * The match for one work. [isTv] picks the typed key; without
     * it a typed [parentId] reads directly and a bare id falls back
     * to whichever typed entry exists (legacy callers only — new
     * callers pass the type so a shared numeric id cannot cross).
     */
    fun get(parentId: String, isTv: Boolean? = null): MovieBoxOverride? {
        val map = _overrides.value
        return when {
            isTv != null -> map[keyFor(parentId, isTv)]
            isTypedKey(parentId) -> map[parentId]
            else -> map[keyFor(parentId, true)] ?: map[keyFor(parentId, false)]
        }
    }

    fun put(parentId: String, override: MovieBoxOverride) {
        val next = _overrides.value.toMutableMap()
        next[keyForType(parentId, override.type)] = override
        _overrides.value = next
        persist(next)
    }

    /**
     * Removes one work's match. Without [isTv] both typed entries
     * for the bare id go (the legacy single-entry meaning); the
     * raw mirror is rewritten by the next persist either way.
     */
    fun remove(parentId: String, isTv: Boolean? = null) {
        val next = _overrides.value.toMutableMap()
        val removed = when {
            isTv != null -> next.remove(keyFor(parentId, isTv)) != null
            isTypedKey(parentId) -> next.remove(parentId) != null
            else -> {
                val tv = next.remove(keyFor(parentId, true)) != null
                val movie = next.remove(keyFor(parentId, false)) != null
                tv || movie
            }
        }
        if (removed) {
            _overrides.value = next
            persist(next)
        }
    }

    // ---- Room (phase D) ----

    private fun entities(map: Map<String, MovieBoxOverride>): List<MovieBoxOverrideEntity> =
        withRawMirrors(map).map { (parentId, item) ->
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
                        _overrides.value = canonicalize(rows.associate { row ->
                            row.parentId to MovieBoxOverride(
                                subjectId = row.subjectId,
                                title = row.title,
                                posterUrl = row.posterUrl,
                                type = row.type,
                                seasonOverride = row.seasonOverride,
                                episodeOffset = row.episodeOffset,
                                createdAt = row.createdAt
                            )
                        })
                    }
                }
                mutatedBeforeRoomLoad = false
                true
            } else {
                val current = _overrides.value
                d.replaceMovieBoxOverrides(entities(current))
                // Rows include the raw mirrors, so verification
                // counts canonical works, not physical rows.
                val stored = d.allMovieBoxOverrides()
                val verified = stored.map { keyForType(it.parentId, it.type) }
                    .distinct().size == current.size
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
