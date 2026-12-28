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

    /** Deletion tombstones by shelf key, mirrored to the account. */
    private val tombstones: MutableMap<String, Long> = loadTombstones()

    /** True while applying a cloud merge, so merged-out rows are not
     *  re-tombstoned with a fresh timestamp. */
    @Volatile
    private var applyingCloud = false

    private fun loadTombstones(): MutableMap<String, Long> {
        val json = sharedPrefs.getString(PrefsKeys.CONTINUE_WATCHING_DELETED, "{}") ?: "{}"
        return try {
            val obj = org.json.JSONObject(json)
            obj.keys().asSequence().associateWith { obj.optLong(it) }
                .filterValues { it > 0L }.toMutableMap()
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException &&
                e !is kotlinx.coroutines.TimeoutCancellationException) throw e
            mutableMapOf()
        }
    }

    private fun persistTombstones() {
        val pruned = pruneTombstones(tombstones)
        tombstones.clear(); tombstones.putAll(pruned)
        val obj = org.json.JSONObject()
        tombstones.forEach { (k, v) -> obj.put(k, v) }
        sharedPrefs.edit().putString(PrefsKeys.CONTINUE_WATCHING_DELETED, obj.toString()).apply()
    }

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

    /**
     * Replaces the whole shelf and persists it. Only [tombstoneKeys]
     * (explicit removal, a finished film) leave tombstones: a work
     * merely pushed past the storage cap is not a deletion, and
     * tombstoning it would delete it on the user's other devices.
     */
    fun replace(
        items: List<ContinueWatchingItem>,
        tombstoneKeys: Set<String> = emptySet()
    ) {
        if (!applyingCloud) {
            val now = System.currentTimeMillis()
            val after = items.associateBy { continueWatchingKey(it) }
            var changed = false
            tombstoneKeys.forEach { key ->
                if (key !in after) {
                    tombstones[key] = now; changed = true
                }
            }
            // Watching again after a deletion clears its tombstone.
            after.forEach { (key, item) ->
                val deletedAt = tombstones[key]
                if (deletedAt != null && item.updatedAt > deletedAt) {
                    tombstones.remove(key); changed = true
                }
            }
            if (changed) persistTombstones()
        }
        _continueWatching.value = items
        persistContinueWatching(items)
    }

    // ---- account sync ----

    /** The shelf as stored on the account: items + tombstones, no local paths. */
    fun cloudSnapshotJson(): String {
        val root = org.json.JSONObject()
        val arr = org.json.JSONArray()
        for (item in _continueWatching.value) {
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
            obj.put("isMovieBox", item.isMovieBox)
            arr.put(obj)
        }
        root.put("items", arr)
        val deleted = org.json.JSONObject()
        tombstones.forEach { (k, v) -> deleted.put(k, v) }
        root.put("deleted", deleted)
        return root.toString()
    }

    /**
     * Merges the account copy into this device and returns the merged
     * snapshot to push back, or null when the account copy is unusable.
     * Union by shelf key, newest entry wins, a tombstone at or after an
     * entry's update removes it — so a first sign-in loses nothing from
     * either side and a deletion stays deleted.
     */
    fun mergeCloud(json: String): String? {
        val parsed = parseCloudShelf(json) ?: return null
        val (remoteItems, remoteTombstones) = parsed
        val mergedTombstones = pruneTombstones(
            (tombstones.entries + remoteTombstones.entries)
                .groupBy({ it.key }, { it.value })
                .mapValues { it.value.max() }
        )
        val localById = _continueWatching.value.associateBy { it.id }
        val merged = mergeContinueWatching(
            local = _continueWatching.value,
            remote = remoteItems.map { item ->
                // A local file path is this device's own; keep it when the
                // winning entry is the same episode.
                val local = localById[item.id]
                if (local != null && local.localFilePath.isNotBlank()) {
                    item.copy(localFilePath = local.localFilePath)
                } else item
            },
            tombstones = mergedTombstones
        )
        tombstones.clear(); tombstones.putAll(mergedTombstones)
        persistTombstones()
        applyingCloud = true
        try {
            replace(merged)
        } finally {
            applyingCloud = false
        }
        return cloudSnapshotJson()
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
            val removedKeys = current
                .filterNot { it in cleaned }
                .map { continueWatchingKey(it) }
                .toSet()
            replace(cleaned, tombstoneKeys = removedKeys)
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
 * series, newest first. Storage keeps up to [limit] works so two
 * devices' shelves can union without truncating each other; the
 * home rail displays the newest twelve. An entry may sit at
 * position 0 with an unknown duration — that is the «next episode,
 * not started» state a finished episode leaves behind, and the
 * «just opened» state before the player knows the length. The old
 * rules demanded 5s watched and a known duration and dropped
 * finished series outright, so finishing episode 5 and opening 6
 * made the whole work vanish from continue watching.
 */
internal fun shapeContinueWatching(
    list: List<ContinueWatchingItem>,
    limit: Int = 60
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
        .take(limit)

/**
 * What a finished episode leaves on the shelf: the same work at
 * the next episode, unstarted. [next] comes from the episode
 * catalog when one is loaded, so a season finale points at the
 * next season's first episode instead of inventing one past the
 * end of this season, and a series finale leaves nothing at all
 * (null: the caller removes the work with a tombstone, like a
 * finished film). Only when the catalog is unknown does the old
 * blind +1 apply, so finishing an episode whose catalog never
 * loaded still keeps the work on the shelf pointing forward.
 */
internal fun nextEpisodeEntry(
    entry: ContinueWatchingItem,
    nowMs: Long,
    next: NextEpisode = NextEpisode.Unknown
): ContinueWatchingItem? {
    val (nextSeason, nextEpisode) = when (next) {
        is NextEpisode.Found -> next.season to next.episode
        NextEpisode.EndOfSeries -> return null
        NextEpisode.Unknown -> entry.season to entry.episode + 1
    }
    return entry.copy(
        id = "${entry.parentId}-s$nextSeason-e$nextEpisode",
        season = nextSeason,
        episode = nextEpisode,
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

/** One shelf identity per work: the series, or the film itself. */
internal fun continueWatchingKey(item: ContinueWatchingItem): String =
    if (item.mediaType == "tv") "tv:${item.parentId}" else "movie:${item.id}"

/** Tombstones older than 90 days, and beyond the newest hundred, go. */
internal fun pruneTombstones(
    tombstones: Map<String, Long>,
    nowMs: Long = System.currentTimeMillis()
): Map<String, Long> =
    tombstones.filterValues { nowMs - it < 90L * 24 * 60 * 60 * 1000 }
        .entries.sortedByDescending { it.value }.take(100)
        .associate { it.key to it.value }

/**
 * The account merge, pure so it is unit-tested: union by shelf key,
 * the newest entry wins, and a tombstone at or after an entry's last
 * update removes that work for good.
 */
internal fun mergeContinueWatching(
    local: List<ContinueWatchingItem>,
    remote: List<ContinueWatchingItem>,
    tombstones: Map<String, Long>
): List<ContinueWatchingItem> {
    val byKey = (local + remote).groupBy { continueWatchingKey(it) }
        .mapValues { (_, rows) -> rows.maxByOrNull { it.updatedAt }!! }
    return shapeContinueWatching(
        byKey.entries
            .filter { (key, item) -> (tombstones[key] ?: 0L) < item.updatedAt }
            .map { it.value }
    )
}

/** Parses the account shelf JSON; null when it is not that shape. */
internal fun parseCloudShelf(
    json: String
): Pair<List<ContinueWatchingItem>, Map<String, Long>>? = try {
    val root = org.json.JSONObject(json)
    val arr = root.optJSONArray("items") ?: org.json.JSONArray()
    val items = mutableListOf<ContinueWatchingItem>()
    for (i in 0 until arr.length()) {
        val obj = arr.optJSONObject(i) ?: continue
        val id = obj.optString("id", "")
        val parentId = obj.optString("parentId", "")
        if (id.isEmpty() || parentId.isEmpty()) continue
        items.add(
            ContinueWatchingItem(
                id = SubtitleHelper.canonicalMediaId(id),
                parentId = SubtitleHelper.parentMediaId(parentId),
                title = obj.optString("title", ""),
                episodeTitle = obj.optString("episodeTitle", ""),
                posterPath = obj.optString("posterPath", ""),
                imagePath = obj.optString("imagePath", ""),
                mediaType = obj.optString("mediaType", "movie"),
                season = obj.optInt("season", 0),
                episode = obj.optInt("episode", 0),
                positionMs = obj.optLong("positionMs", 0L),
                durationMs = obj.optLong("durationMs", 0L),
                updatedAt = obj.optLong("updatedAt", 0L),
                localFilePath = "",
                isMovieBox = obj.optBoolean("isMovieBox", false)
            )
        )
    }
    val deleted = root.optJSONObject("deleted") ?: org.json.JSONObject()
    val tombstones = deleted.keys().asSequence()
        .associateWith { deleted.optLong(it) }.filterValues { it > 0L }
    items to tombstones
} catch (e: Exception) {
    if (e is kotlinx.coroutines.CancellationException &&
        e !is kotlinx.coroutines.TimeoutCancellationException) throw e
    null
}
