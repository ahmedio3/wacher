package com.aria.stream.ui.viewmodel

import com.aria.stream.utils.PrefsKeys

import android.content.SharedPreferences
import com.aria.stream.utils.JsonPrefsBackup
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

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

/** Local (SharedPreferences, JSON) storage for the manual MovieBox matches. */
class MovieBoxOverrideStore(private val sharedPrefs: SharedPreferences) {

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
}
