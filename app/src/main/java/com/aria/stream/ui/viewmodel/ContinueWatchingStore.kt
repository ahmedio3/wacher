package com.aria.stream.ui.viewmodel

import com.aria.stream.utils.PrefsKeys

import android.content.SharedPreferences
import com.aria.stream.data.local.ContinueWatchingItem
import com.aria.stream.utils.JsonPrefsBackup
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Local (SharedPreferences, JSON) store for the "continue watching" shelf. */
class ContinueWatchingStore(private val sharedPrefs: SharedPreferences) {

    private val _continueWatching = MutableStateFlow<List<ContinueWatchingItem>>(loadContinueWatching())
    val continueWatching: StateFlow<List<ContinueWatchingItem>> = _continueWatching.asStateFlow()

    private fun loadContinueWatching(): List<ContinueWatchingItem> {
        val json = sharedPrefs.getString(PrefsKeys.CONTINUE_WATCHING, "[]") ?: "[]"
        return try {
            val arr = org.json.JSONArray(json)
            val list = mutableListOf<ContinueWatchingItem>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id", "")
                val parentId = obj.optString("parentId", "")
                if (id.isEmpty() || parentId.isEmpty()) continue
                // Entries saved before AFY episode ids parsed as TV were
                // stored as movies; the id itself still says season/episode.
                val tvInfo = SubtitleHelper.parseTvMediaId(id)
                list.add(
                    ContinueWatchingItem(
                        id = id,
                        parentId = tvInfo?.parentId ?: parentId,
                        title = obj.optString("title", ""),
                        episodeTitle = obj.optString("episodeTitle", ""),
                        posterPath = obj.optString("posterPath", ""),
                        imagePath = obj.optString("imagePath", ""),
                        mediaType = if (tvInfo != null) "tv" else obj.optString("mediaType", "movie"),
                        season = tvInfo?.season ?: obj.optInt("season", 0),
                        episode = tvInfo?.episode ?: obj.optInt("episode", 0),
                        positionMs = obj.optLong("positionMs", 0L),
                        durationMs = obj.optLong("durationMs", 0L),
                        updatedAt = obj.optLong("updatedAt", 0L),
                        localFilePath = obj.optString("localFilePath", ""),
                        isMovieBox = obj.optBoolean("isMovieBox", false)
                    )
                )
            }
            list.filter {
                val progress = if (it.durationMs > 0L) {
                    it.positionMs.toFloat() / it.durationMs.toFloat()
                } else 0f
                it.durationMs > 0L &&
                    it.positionMs >= 5_000L &&
                    it.positionMs <= it.durationMs &&
                    progress < 0.80f
            }
                .sortedByDescending { it.updatedAt }
                .distinctBy { if (it.mediaType == "tv") "tv:${it.parentId}" else "movie:${it.id}" }
                .take(12)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException &&
                e !is kotlinx.coroutines.TimeoutCancellationException) throw e
            JsonPrefsBackup.preserveCorrupt(sharedPrefs, PrefsKeys.CONTINUE_WATCHING, json, e)
            emptyList()
        }
    }

    private fun persistContinueWatching(items: List<ContinueWatchingItem>) {
        try {
            val arr = org.json.JSONArray()
            for (item in items) {
                val obj = org.json.JSONObject()
                obj.put("id", item.id)
                obj.put("parentId", item.parentId)
                obj.put("title", item.title)
                obj.put("episodeTitle", item.episodeTitle)
                obj.put("posterPath", item.posterPath)
                obj.put("imagePath", item.imagePath)
                obj.put("mediaType", item.mediaType)
                obj.put("season", item.season)
                obj.put("episode", item.episode)
                obj.put("positionMs", item.positionMs)
                obj.put("durationMs", item.durationMs)
                obj.put("updatedAt", item.updatedAt)
                obj.put("localFilePath", item.localFilePath)
                obj.put("isMovieBox", item.isMovieBox)
                arr.put(obj)
            }
            sharedPrefs.edit().putString(PrefsKeys.CONTINUE_WATCHING, arr.toString()).apply()
        } catch (caught: Exception) {
            if (caught is kotlinx.coroutines.CancellationException &&
                caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
        }
    }

    /** Replaces the whole shelf and persists it. */
    fun replace(items: List<ContinueWatchingItem>) {
        _continueWatching.value = items
        persistContinueWatching(items)
    }

    /** Drops one entry (the whole series for an episode id) from the shelf. */
    fun remove(mediaId: String) {
        val tvInfo = SubtitleHelper.parseTvMediaId(mediaId)
        val current = _continueWatching.value
        val cleaned = current.filterNot {
            if (tvInfo != null) it.mediaType == "tv" && it.parentId == tvInfo.parentId
            else it.id == mediaId
        }
        if (cleaned.size != current.size) {
            replace(cleaned)
        }
    }
}
