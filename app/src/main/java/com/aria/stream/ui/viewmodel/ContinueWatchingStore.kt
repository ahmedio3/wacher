package com.aria.stream.ui.viewmodel

import com.aria.stream.utils.PrefsKeys

import android.content.SharedPreferences
import com.aria.stream.data.local.ContinueWatchingEntity
import com.aria.stream.data.local.ContinueWatchingItem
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

/**
 * The "continue watching" shelf.
 *
 * Phase D: Room is the store once the migration flag is set; until then the
 * SharedPreferences JSON is. Every change dual-writes the JSON mirror this
 * release, the initial value comes from the JSON synchronously, and
 * [syncWithRoom] migrates or loads behind the flag without deleting the
 * JSON key. The resume position itself also lives in
 * [com.aria.stream.data.local.PlaybackPositionStore], the one pos/dur
 * source of truth the player and the download rows share.
 */
class ContinueWatchingStore(
    private val sharedPrefs: SharedPreferences,
    private val dao: LocalDataDao? = null,
    private val scope: CoroutineScope? = null
) {

    private val roomMutex = Mutex()

    @Volatile
    private var mutatedBeforeRoomLoad = false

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
                // Legacy entries whose episode ids (including the old
                // "-afy" form) were stored as movies: the id itself
                // still says season/episode.
                val tvInfo = SubtitleHelper.parseTvMediaId(id)
                list.add(
                    ContinueWatchingItem(
                        // One shelf identity per episode, whatever
                        // source suffix the download row carried.
                        id = SubtitleHelper.canonicalMediaId(id),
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
            shape(list)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException &&
                e !is kotlinx.coroutines.TimeoutCancellationException) throw e
            JsonPrefsBackup.preserveCorrupt(sharedPrefs, PrefsKeys.CONTINUE_WATCHING, json, e)
            emptyList()
        }
    }

    /** The shelf rules, applied the same to JSON-loaded and Room-loaded rows. */
    private fun shape(list: List<ContinueWatchingItem>): List<ContinueWatchingItem> =
        shapeContinueWatching(list)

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
        writeToRoom(items)
    }

    /** Replaces the whole shelf and persists it. */
    fun replace(items: List<ContinueWatchingItem>) {
        _continueWatching.value = items
        persistContinueWatching(items)
    }

    /** Drops one entry (the whole series for an episode id) from the shelf. */
    fun remove(mediaId: String) {
        val tvInfo = SubtitleHelper.parseTvMediaId(mediaId)
        val canonical = SubtitleHelper.canonicalMediaId(mediaId)
        val current = _continueWatching.value
        val cleaned = current.filterNot {
            if (tvInfo != null) it.mediaType == "tv" && it.parentId == tvInfo.parentId
            else SubtitleHelper.canonicalMediaId(it.id) == canonical
        }
        if (cleaned.size != current.size) {
            replace(cleaned)
        }
    }

    // ---- Room (phase D) ----

    private fun entities(items: List<ContinueWatchingItem>): List<ContinueWatchingEntity> =
        items.map {
            ContinueWatchingEntity(
                id = it.id,
                parentId = it.parentId,
                title = it.title,
                episodeTitle = it.episodeTitle,
                posterPath = it.posterPath,
                imagePath = it.imagePath,
                mediaType = it.mediaType,
                season = it.season,
                episode = it.episode,
                positionMs = it.positionMs,
                durationMs = it.durationMs,
                updatedAt = it.updatedAt,
                localFilePath = it.localFilePath,
                isMovieBox = it.isMovieBox
            )
        }

    private fun writeToRoom(items: List<ContinueWatchingItem>) {
        mutatedBeforeRoomLoad = true
        val d = dao ?: return
        val s = scope ?: return
        s.launch {
            roomMutex.withLock {
                try {
                    d.replaceContinueWatching(entities(items))
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException &&
                        e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                    CrashReporter.nonFatal(e, "continue watching room write")
                }
            }
        }
    }

    /**
     * Migrates the shelf to Room behind the flag, or loads it from Room when
     * the flag is already set. The JSON key is never deleted here.
     */
    suspend fun syncWithRoom(): Boolean {
        val d = dao ?: return false
        return roomMutex.withLock {
            if (sharedPrefs.getBoolean(PrefsKeys.ROOM_MIGRATED_CONTINUE, false)) {
                val rows = d.allContinueWatching()
                if (!mutatedBeforeRoomLoad) {
                    if (rows.isEmpty() && _continueWatching.value.isNotEmpty()) {
                        d.replaceContinueWatching(entities(_continueWatching.value))
                    } else {
                        _continueWatching.value = shape(rows.map {
                            ContinueWatchingItem(
                                id = SubtitleHelper.canonicalMediaId(it.id),
                                parentId = SubtitleHelper.parentMediaId(it.parentId),
                                title = it.title,
                                episodeTitle = it.episodeTitle,
                                posterPath = it.posterPath,
                                imagePath = it.imagePath,
                                mediaType = it.mediaType,
                                season = it.season,
                                episode = it.episode,
                                positionMs = it.positionMs,
                                durationMs = it.durationMs,
                                updatedAt = it.updatedAt,
                                localFilePath = it.localFilePath,
                                isMovieBox = it.isMovieBox
                            )
                        })
                    }
                }
                mutatedBeforeRoomLoad = false
                true
            } else {
                val current = _continueWatching.value
                d.replaceContinueWatching(entities(current))
                val verified = d.allContinueWatching().size == current.size
                if (verified) {
                    sharedPrefs.edit()
                        .putBoolean(PrefsKeys.ROOM_MIGRATED_CONTINUE, true)
                        .commit()
                }
                mutatedBeforeRoomLoad = false
                verified
            }
        }
    }
}


/**
 * The shelf rules, pure so they are unit-tested: one entry per
 * series, newest first, at most twelve. An entry may sit at
 * position 0 with an unknown duration — that is the «next episode,
 * not started» state a finished episode leaves behind, and the
 * «just opened» state before the player knows the length. The old
 * rules demanded 5s watched and a known duration and dropped
 * finished series outright, so finishing episode 5 and opening 6
 * made the whole work vanish from continue watching.
 */
internal fun shapeContinueWatching(
    list: List<ContinueWatchingItem>
): List<ContinueWatchingItem> =
    list.filter {
        val progress = if (it.durationMs > 0L) {
            it.positionMs.toFloat() / it.durationMs.toFloat()
        } else {
            0f
        }
        it.positionMs >= 0L &&
            (it.durationMs <= 0L || it.positionMs <= it.durationMs) &&
            progress < 0.80f
    }
        .sortedByDescending { it.updatedAt }
        .distinctBy {
            if (it.mediaType == "tv") "tv:${it.parentId}"
            else "movie:${it.id}"
        }
        .take(12)

/**
 * What a finished episode leaves on the shelf: the same work at
 * the next episode, unstarted. Season boundaries are the detail
 * page's business; the shelf only promises the work stays and
 * points forward, never that episode N+1 exists in this season.
 */
internal fun nextEpisodeEntry(
    entry: ContinueWatchingItem,
    nowMs: Long
): ContinueWatchingItem {
    val next = entry.episode + 1
    return entry.copy(
        id = "${entry.parentId}-s${entry.season}-e$next",
        episode = next,
        episodeTitle = "",
        // The finished episode's still and local file are its own:
        // carrying them over played the previous episode under the
        // next episode's identity. The series poster stays.
        imagePath = "",
        localFilePath = "",
        positionMs = 0L,
        durationMs = 0L,
        updatedAt = nowMs
    )
}
