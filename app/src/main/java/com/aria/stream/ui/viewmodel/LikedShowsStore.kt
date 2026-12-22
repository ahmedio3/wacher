package com.aria.stream.ui.viewmodel

import com.aria.stream.utils.PrefsKeys

import android.content.SharedPreferences
import com.aria.stream.data.local.LikedShowEntity
import com.aria.stream.data.local.LocalDataDao
import com.aria.stream.utils.CrashReporter
import com.aria.stream.utils.JsonPrefsBackup
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
 *
 * Phase D: Room is the store once the migration flag is set; until then the
 * SharedPreferences JSON is. Every change dual-writes the JSON mirror this
 * release, the initial value comes from the JSON synchronously, and
 * [syncWithRoom] migrates or loads behind the flag without deleting the
 * JSON key. The cloud sync above this store is untouched.
 */
class LikedShowsStore(
    private val sharedPrefs: SharedPreferences,
    private val dao: LocalDataDao? = null,
    private val scope: CoroutineScope? = null
) {

    private val roomMutex = Mutex()

    @Volatile
    private var mutatedBeforeRoomLoad = false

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
        writeToRoom(list)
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

    // ---- Room (phase D) ----

    private fun entities(list: List<LikedShow>): List<LikedShowEntity> =
        list.map {
            LikedShowEntity(
                mediaKey = it.mediaKey,
                tmdbId = it.tmdbId,
                mediaType = it.mediaType,
                title = it.title,
                posterPath = it.posterPath,
                likedAt = it.likedAt
            )
        }

    private fun writeToRoom(list: List<LikedShow>) {
        mutatedBeforeRoomLoad = true
        val d = dao ?: return
        val s = scope ?: return
        s.launch {
            roomMutex.withLock {
                try {
                    d.replaceLikedShows(entities(list))
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException &&
                        e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                    CrashReporter.nonFatal(e, "liked shows room write")
                }
            }
        }
    }

    /**
     * Migrates the likes to Room behind the flag, or loads them from Room
     * when the flag is already set. The JSON key is never deleted here.
     */
    suspend fun syncWithRoom(): Boolean {
        val d = dao ?: return false
        return roomMutex.withLock {
            if (sharedPrefs.getBoolean(PrefsKeys.ROOM_MIGRATED_LIKED, false)) {
                val rows = d.allLikedShows()
                if (!mutatedBeforeRoomLoad) {
                    if (rows.isEmpty() && _liked.value.isNotEmpty()) {
                        d.replaceLikedShows(entities(_liked.value))
                    } else {
                        _liked.value = rows.map {
                            LikedShow(
                                mediaKey = it.mediaKey,
                                tmdbId = it.tmdbId,
                                mediaType = it.mediaType,
                                title = it.title,
                                posterPath = it.posterPath,
                                likedAt = it.likedAt
                            )
                        }
                    }
                }
                mutatedBeforeRoomLoad = false
                true
            } else {
                val current = _liked.value
                d.replaceLikedShows(entities(current))
                val verified = d.allLikedShows().size == current.size
                if (verified) {
                    sharedPrefs.edit()
                        .putBoolean(PrefsKeys.ROOM_MIGRATED_LIKED, true)
                        .commit()
                }
                mutatedBeforeRoomLoad = false
                verified
            }
        }
    }
}
