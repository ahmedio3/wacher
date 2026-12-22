package com.aria.stream.ui.viewmodel

import com.aria.stream.utils.PrefsKeys

import android.content.SharedPreferences
import com.aria.stream.utils.JsonPrefsBackup
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** One title the signed-in account liked, mirrored locally so "أعجبني" can list it. */
data class LikedShow(
    val mediaKey: String,
    val tmdbId: String,
    val mediaType: String,
    val title: String,
    val posterPath: String = "",
    val likedAt: Long = 0L
)

/**
 * Local mirror of this account's likes.
 *
 * Firestore keeps one like document per account under each show, and those
 * documents carry no title, so a list of "what I liked" cannot be read back
 * from there without one query per show. The app therefore records the title
 * here when the like is made on this device.
 */
class LikedShowsStore(private val sharedPrefs: SharedPreferences) {

    private val _liked = MutableStateFlow(load())
    val liked: StateFlow<List<LikedShow>> = _liked.asStateFlow()

    private fun load(): List<LikedShow> {
        val raw = sharedPrefs.getString(PrefsKeys.LIKED_SHOWS, "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<LikedShow>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val key = obj.optString("mediaKey", "")
                if (key.isBlank()) continue
                list.add(
                    LikedShow(
                        mediaKey = key,
                        tmdbId = obj.optString("tmdbId", ""),
                        mediaType = obj.optString("mediaType", "movie"),
                        title = obj.optString("title", ""),
                        posterPath = obj.optString("posterPath", ""),
                        likedAt = obj.optLong("likedAt", 0L)
                    )
                )
            }
            list.sortedByDescending { it.likedAt }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException &&
                e !is kotlinx.coroutines.TimeoutCancellationException) throw e
            JsonPrefsBackup.preserveCorrupt(sharedPrefs, PrefsKeys.LIKED_SHOWS, raw, e)
            emptyList()
        }
    }

    private fun save(list: List<LikedShow>) {
        val arr = JSONArray()
        for (item in list) {
            arr.put(
                JSONObject().apply {
                    put("mediaKey", item.mediaKey)
                    put("tmdbId", item.tmdbId)
                    put("mediaType", item.mediaType)
                    put("title", item.title)
                    put("posterPath", item.posterPath)
                    put("likedAt", item.likedAt)
                }
            )
        }
        sharedPrefs.edit().putString(PrefsKeys.LIKED_SHOWS, arr.toString()).apply()
        _liked.value = list
    }

    fun put(show: LikedShow) {
        val list = _liked.value.filterNot { it.mediaKey == show.mediaKey } + show
        save(list.sortedByDescending { it.likedAt })
    }

    fun remove(mediaKey: String) {
        save(_liked.value.filterNot { it.mediaKey == mediaKey })
    }

    /** Replaces the cache with what the account's cloud mirror holds. */
    fun replaceAll(list: List<LikedShow>) {
        save(list.sortedByDescending { it.likedAt })
    }

    fun all(): List<LikedShow> = _liked.value

    /** True once this device has pushed its pre-mirror likes up to the account. */
    fun hasMigrated(uid: String): Boolean = sharedPrefs.getBoolean(PrefsKeys.likesMigrated(uid), false)

    fun markMigrated(uid: String) {
        sharedPrefs.edit().putBoolean(PrefsKeys.likesMigrated(uid), true).apply()
    }
}
