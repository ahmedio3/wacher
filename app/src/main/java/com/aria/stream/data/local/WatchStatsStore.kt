package com.aria.stream.data.local

import android.content.SharedPreferences
import com.aria.stream.utils.CrashReporter
import com.aria.stream.utils.JsonPrefsBackup
import com.aria.stream.utils.PrefsKeys
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

/** One title in the stats: how many episodes, how much time, when it was last watched. */
data class TitleWatchStat(
    val mediaKey: String,
    val title: String,
    val mediaType: String,
    val posterPath: String,
    val episodes: Int,
    val watchedMs: Long,
    val lastWatchedAt: Long
)

/** One day of watching, keyed by the 6 AM to 6 AM day it belongs to. */
data class DayWatch(
    val dayKey: String,
    val watchedMs: Long,
    val episodes: Int
)

/**
 * One stretch of watching: from the moment an episode was opened until the player
 * stopped reporting it. A pause of more than three minutes ends the session, so
 * coming back later is a new entry, which is what a log should say.
 */
data class WatchSession(
    val mediaId: String,
    val title: String,
    val parentKey: String,
    val mediaType: String,
    val season: Int,
    val episode: Int,
    val posterPath: String,
    val openedAt: Long,
    val endedAt: Long,
    val watchedMs: Long,
    val completed: Boolean,
    /** Which source played this stretch, its quality label, and how long it took
     *  to reach the first frame. Recorded quietly, shown only in the watch log. */
    val source: String = "",
    val quality: String = "",
    val ttffMs: Long = 0L,
    /** The last stream that failed for this stretch, with its host and reason. */
    val failedUrl: String = "",
    val failedReason: String = ""
) {
    val episodeLabel: String
        get() = when {
            mediaType != "tv" -> ""
            season > 0 && episode > 0 -> "الموسم $season · الحلقة $episode"
            episode > 0 -> "الحلقة $episode"
            else -> ""
        }
}

/** Everything the achievements page draws, already totalled. */
data class WatchStats(
    val totalWatchedMs: Long = 0L,
    val totalEpisodes: Int = 0,
    val totalTitles: Int = 0,
    val todayEpisodes: Int = 0,
    val todayWatchedMs: Long = 0L,
    val titles: List<TitleWatchStat> = emptyList(),
    val last7Days: List<DayWatch> = emptyList(),
    val streakDays: Int = 0,
    /** Newest first. */
    val sessions: List<WatchSession> = emptyList()
) {
    val hasAnything: Boolean get() = totalWatchedMs > 0L || totalEpisodes > 0
}

/**
 * Watch statistics, mirrored to the user's account by
 * [com.aria.stream.data.social.SocialRepository].
 *
 * The in-memory model is still one JSON blob — it is the exact format the
 * cloud mirror pushes and pulls — but phase D moves where it rests: Room
 * tables once the migration flag is set, the SharedPreferences blob until
 * then, and every persist dual-writes the blob mirror this release so a
 * rollback loses nothing. The blob key is deleted only after two stable
 * releases. Statistics migrate last of all the stores, because of the cloud
 * mirror: [snapshotJson] and [restoreFrom] keep their exact behaviour.
 *
 * A "day" runs from 06:00 to 06:00, the same boundary everywhere in the app, so
 * what he watched at 2 AM belongs to the night before. Watch time is recorded as
 * it is watched — every report adds the seconds played since the last one — so a
 * session that crosses 06:00 splits by itself across the two days, and seeking
 * adds nothing because the position jumps without playing.
 */
class WatchStatsStore(
    private val prefs: SharedPreferences,
    private val dao: LocalDataDao? = null,
    private val scope: CoroutineScope? = null
) {

    companion object {
        /** The day rolls over at 06:00 local time, not at midnight. */
        const val DAY_START_HOUR = 6
        private const val KEY = com.aria.stream.utils.PrefsKeys.WATCH_STATS
        private const val KEEP_DAYS = 400
        /** A gap larger than this is a seek, not playback. */
        private const val MAX_STEP_MS = 120_000L
        /** An episode counts once it is this far through. */
        private const val COMPLETE_FRACTION = 0.80f
        /** A pause longer than this closes the session instead of extending it. */
        private const val SESSION_GAP_MS = 180_000L
        /** The log is bounded by count, so the blob cannot grow without limit. */
        private const val MAX_SESSIONS = 800

        /** "yyyy-MM-dd" of the 6 AM day a timestamp belongs to. */
        fun dayKeyFor(timestampMs: Long): String {
            val cal = Calendar.getInstance()
            cal.timeInMillis = timestampMs - DAY_START_HOUR * 3_600_000L
            return String.format(
                "%04d-%02d-%02d",
                cal.get(Calendar.YEAR),
                cal.get(Calendar.MONTH) + 1,
                cal.get(Calendar.DAY_OF_MONTH)
            )
        }
    }

    /**
     * The blob, filled by the background load in init: parsing it
     * (up to 800 sessions) must not block the main thread at
     * startup. Every access holds [dataLock], because the
     * serialize/build work now runs on a background thread while
     * the player keeps reporting progress on Main.
     */
    private val data: JSONObject = JSONObject()
    private val dataLock = Any()
    private val lastPositions = HashMap<String, Long>()

    /** Mutations that arrived before the initial parse finished. */
    private val pendingMutations = mutableListOf<() -> Unit>()

    @Volatile
    private var initialLoaded = false

    private val _loaded = MutableStateFlow(false)
    /** True once the stored blob has been parsed and queued work applied. */
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    /** Serializes background serialize/build/publish so stats never go backwards. */
    private val backgroundMutex = Mutex()

    /** Suspends until the initial parse (and any queued mutation) is in. */
    suspend fun awaitLoaded() {
        _loaded.first { it }
    }

    /**
     * Runs [block] now, or queues it behind the initial parse so an
     * early progress report is applied on top of the stored blob
     * instead of being overwritten by it (or overwriting it).
     */
    private fun enqueueOrRun(block: () -> Unit) {
        synchronized(dataLock) {
            if (initialLoaded) block() else pendingMutations.add(block)
        }
    }

    private val roomMutex = Mutex()

    /** Set by any change; a late Room load must not overwrite newer state. */
    @Volatile
    private var mutatedBeforeRoomLoad = false

    // The session currently being written to, kept by index into data.sessions.
    private var openIndex = -1
    private var openMediaId = ""
    private var openLastAt = 0L
    private var lastPersistAt = 0L

    private val _stats = MutableStateFlow(WatchStats())
    val stats: StateFlow<WatchStats> = _stats.asStateFlow()

    init {
        val loadScope = scope ?: CoroutineScope(SupervisorJob() + Dispatchers.IO)
        loadScope.launch(Dispatchers.IO) {
            val parsed = load()
            synchronized(dataLock) {
                parsed.keys().asSequence().toList()
                    .forEach { key -> data.put(key, parsed.get(key)) }
                initialLoaded = true
                while (pendingMutations.isNotEmpty()) {
                    pendingMutations.removeAt(0).invoke()
                }
            }
            backgroundMutex.withLock {
                _stats.value = synchronized(dataLock) { buildStats(data) }
            }
            // Loaded means the parsed stats are published, not just
            // parsed: awaiters read stats.value right after this.
            _loaded.value = true
        }
    }

    private fun load(): JSONObject {
        val raw = prefs.getString(KEY, "{}") ?: "{}"
        return try {
            JSONObject(raw)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException &&
                e !is kotlinx.coroutines.TimeoutCancellationException) throw e
            JsonPrefsBackup.preserveCorrupt(prefs, KEY, raw, e)
            JSONObject()
        }
    }

    // Set by the player as playback starts, read when the session entry is created.
    private var pendingSource: String = ""
    private var pendingQuality: String = ""
    private var pendingTtffMs: Long = 0L
    private var pendingFailedUrl: String = ""
    private var pendingFailedReason: String = ""

    /**
     * Notes how this playback started: which source, which quality label, and the
     * milliseconds from the play tap to the first frame. It lands in the watch log
     * with the session, so every session quietly leaves a number behind.
     */
    fun notePlayback(source: String, quality: String, ttffMs: Long) {
        enqueueOrRun {
            pendingSource = source
            pendingQuality = quality
            pendingTtffMs = ttffMs
        }
    }

    /** Records the stream that failed, so the log shows the host without a repro. */
    fun notePlaybackFailure(url: String, host: String, reason: String) {
        enqueueOrRun {
            pendingFailedUrl = url
            pendingFailedReason = if (host.isBlank()) reason else "$host — $reason"
        }
    }

    /**
     * Records one progress report from the player. [title] is the display name,
     * [parentKey] groups episodes under one title, and [posterPath] may be empty.
     */
    fun recordProgress(
        mediaId: String,
        title: String,
        mediaType: String,
        parentKey: String,
        posterPath: String,
        positionMs: Long,
        durationMs: Long,
        nowMs: Long = System.currentTimeMillis(),
        season: Int = 0,
        episode: Int = 0
    ) {
        enqueueOrRun {
            recordProgressLocked(
                mediaId, title, mediaType, parentKey, posterPath,
                positionMs, durationMs, nowMs, season, episode
            )
        }
    }

    private fun recordProgressLocked(
        mediaId: String,
        title: String,
        mediaType: String,
        parentKey: String,
        posterPath: String,
        positionMs: Long,
        durationMs: Long,
        nowMs: Long,
        season: Int,
        episode: Int
    ) {
        if (mediaId.isBlank() || durationMs <= 0L || positionMs <= 0L) return
        mutatedBeforeRoomLoad = true
        val previous = lastPositions[mediaId] ?: 0L
        lastPositions[mediaId] = positionMs
        val step = positionMs - previous
        val dayKey = dayKeyFor(nowMs)
        val completed = positionMs.toFloat() / durationMs.toFloat() >= COMPLETE_FRACTION

        // A new episode, or the same one after a long pause, starts a new log
        // entry. Its first report carries no measurable playback, because the
        // gap is not something he watched.
        val continuing = openMediaId == mediaId && nowMs - openLastAt <= SESSION_GAP_MS
        // Only forward playback counts: a seek, a rewind or a resume adds no time.
        val watched = if (continuing && step in 1..MAX_STEP_MS) step else 0L

        val episodes = data.optJSONObject("episodes") ?: JSONObject()
        val days = data.optJSONObject("days") ?: JSONObject()
        val titles = data.optJSONObject("titles") ?: JSONObject()

        val isNewEpisode = completed && !episodes.has(mediaId)

        if (watched > 0L || isNewEpisode) {
            val day = days.optJSONObject(dayKey) ?: JSONObject()
            day.put("ms", day.optLong("ms") + watched)
            if (isNewEpisode) day.put("episodes", day.optInt("episodes") + 1)
            days.put(dayKey, day)

            val entry = titles.optJSONObject(parentKey) ?: JSONObject()
            entry.put("title", entry.optString("title").ifBlank { title })
            entry.put("type", mediaType)
            if (posterPath.isNotBlank()) entry.put("poster", posterPath)
            entry.put("ms", entry.optLong("ms") + watched)
            if (isNewEpisode) entry.put("episodes", entry.optInt("episodes") + 1)
            entry.put("last", nowMs)
            titles.put(parentKey, entry)
        }

        if (isNewEpisode) {
            episodes.put(mediaId, dayKey)
            data.put("totalEpisodes", data.optInt("totalEpisodes") + 1)
        }
        data.put("totalMs", data.optLong("totalMs") + watched)
        writeSession(mediaId, title, mediaType, parentKey, posterPath, season, episode, nowMs, watched, completed)
        data.put("episodes", episodes)
        data.put("days", prune(days))
        data.put("titles", titles)
        persist(force = isNewEpisode)
    }

    /**
     * Appends to, or extends, the log entry for this stretch of watching. The end
     * time moves with every report, so it is the last moment the player said it
     * was playing; opening the episode again later starts a second entry.
     */
    private fun writeSession(
        mediaId: String,
        title: String,
        mediaType: String,
        parentKey: String,
        posterPath: String,
        season: Int,
        episode: Int,
        nowMs: Long,
        watched: Long,
        completed: Boolean
    ) {
        val sessions = data.optJSONArray("sessions")
            ?: JSONArray().also { data.put("sessions", it) }

        val continuing = openMediaId == mediaId &&
            openIndex in 0 until sessions.length() &&
            nowMs - openLastAt <= SESSION_GAP_MS

        val entry = if (continuing) {
            sessions.optJSONObject(openIndex)
        } else {
            val fresh = JSONObject()
            fresh.put("id", mediaId)
            fresh.put("t", title)
            fresh.put("k", parentKey)
            fresh.put("ty", mediaType)
            if (season > 0) fresh.put("s", season)
            if (episode > 0) fresh.put("e", episode)
            if (posterPath.isNotBlank()) fresh.put("p", posterPath)
            fresh.put("a", nowMs)
            fresh.put("b", nowMs)
            fresh.put("w", 0L)
            fresh.put("c", false)
            if (pendingSource.isNotBlank()) fresh.put("src", pendingSource)
            if (pendingQuality.isNotBlank()) fresh.put("q", pendingQuality)
            if (pendingTtffMs > 0L) fresh.put("tf", pendingTtffMs)
            if (pendingFailedUrl.isNotBlank()) fresh.put("fu", pendingFailedUrl)
            if (pendingFailedReason.isNotBlank()) fresh.put("fr", pendingFailedReason)
            sessions.put(fresh)
            // Oldest first, so the front is what goes when the log is full.
            while (sessions.length() > MAX_SESSIONS) sessions.remove(0)
            openIndex = sessions.length() - 1
            openMediaId = mediaId
            fresh
        }

        if (entry != null) {
            entry.put("b", nowMs)
            entry.put("w", entry.optLong("w") + watched)
            if (completed) entry.put("c", true)
            if (title.isNotBlank() && entry.optString("t").isBlank()) entry.put("t", title)
            if (posterPath.isNotBlank() && entry.optString("p").isBlank()) entry.put("p", posterPath)
        }
        openLastAt = nowMs
    }

    /** Keeps the day buckets bounded so the blob cannot grow without limit. */
    private fun prune(days: JSONObject): JSONObject {
        if (days.length() <= KEEP_DAYS) return days
        val keys = days.keys().asSequence().toList().sorted()
        val drop = keys.size - KEEP_DAYS
        keys.take(drop).forEach { days.remove(it) }
        return days
    }

    /**
     * Writes the blob and rebuilds the totals. Reports arrive every few seconds
     * during playback, so the write is throttled: the in-memory blob is always
     * current, and only the disk copy and the flow wait for the next tick.
     */
    private fun persist(force: Boolean = true) {
        val now = System.currentTimeMillis()
        synchronized(dataLock) {
            if (!force && now - lastPersistAt < 10_000L) return
            lastPersistAt = now
        }
        // Serializing the whole blob and rebuilding the totals every
        // ~10s of playback must not run on Main. The snapshot is
        // taken under dataLock on the background thread, so it is
        // always a consistent, current copy.
        val s = scope
        if (s == null) {
            persistNow()
        } else {
            s.launch(Dispatchers.Default) {
                backgroundMutex.withLock { persistNow() }
            }
        }
    }

    private fun persistNow() {
        // Dual-write this release: the blob mirror stays current beside the
        // Room tables, so rolling back to the previous build loses nothing.
        val snapshot = synchronized(dataLock) {
            val text = data.toString()
            _stats.value = buildStats(data)
            text
        }
        prefs.edit().putString(KEY, snapshot).apply()
        writeToRoom(snapshot)
    }

    /** Writes one blob snapshot to the statistics tables, in order. */
    private fun writeToRoom(snapshot: String) {
        val d = dao ?: return
        val s = scope ?: return
        s.launch {
            roomMutex.withLock {
                try {
                    d.replaceWatchStats(WatchStatsTables.decompose(JSONObject(snapshot)))
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException &&
                        e !is kotlinx.coroutines.TimeoutCancellationException) throw e
                    CrashReporter.nonFatal(e, "watch stats room write")
                }
            }
        }
    }

    /**
     * Migrates the statistics to Room behind the flag, or loads them from
     * Room when the flag is already set. Runs last of all the stores
     * because of the cloud mirror, and never deletes the blob key: the
     * mirror keeps being dual-written this release either way.
     */
    suspend fun syncWithRoom(): Boolean {
        val d = dao ?: return false
        // Migrating before the initial parse would write an empty
        // blob over Room and call it verified.
        awaitLoaded()
        return roomMutex.withLock {
            if (prefs.getBoolean(PrefsKeys.ROOM_MIGRATED_STATS, false)) {
                val tables = readTables(d)
                if (!mutatedBeforeRoomLoad) {
                    val current = WatchStatsTables.decompose(JSONObject(snapshotJson()))
                    if (tables.isEmpty && !current.isEmpty) {
                        // Empty tables beside a non-empty mirror: a write was
                        // lost, the mirror wins and Room is rewritten.
                        d.replaceWatchStats(current)
                    } else if (!tables.isEmpty) {
                        val composed = WatchStatsTables.compose(tables)
                        synchronized(dataLock) {
                            data.keys().asSequence().toList().forEach { data.remove(it) }
                            composed.keys().asSequence().toList()
                                .forEach { key -> data.put(key, composed.get(key)) }
                            // A session open across the load would point into the
                            // old blob's array; close it so the next report
                            // starts a fresh entry instead of extending a ghost.
                            openIndex = -1
                            openMediaId = ""
                            _stats.value = buildStats(data)
                        }
                    }
                }
                mutatedBeforeRoomLoad = false
                true
            } else {
                val tables = WatchStatsTables.decompose(JSONObject(snapshotJson()))
                d.replaceWatchStats(tables)
                val stored = readTables(d)
                val verified = stored.totals == tables.totals &&
                    stored.days.size == tables.days.size &&
                    stored.titles.size == tables.titles.size &&
                    stored.episodes.size == tables.episodes.size &&
                    stored.sessions.size == tables.sessions.size
                if (verified) {
                    prefs.edit()
                        .putBoolean(PrefsKeys.ROOM_MIGRATED_STATS, true)
                        .commit()
                }
                mutatedBeforeRoomLoad = false
                verified
            }
        }
    }

    private suspend fun readTables(d: LocalDataDao): WatchStatsTables.Data =
        WatchStatsTables.Data(
            totals = d.watchStatsTotals()
                ?: WatchStatsTotalsEntity(id = 1, totalMs = 0L, totalEpisodes = 0),
            days = d.allWatchStatsDays(),
            titles = d.allWatchStatsTitles(),
            episodes = d.allWatchStatsEpisodes(),
            sessions = d.allWatchStatsSessions()
        )

    /**
     * The blob as stored, for the cloud mirror. Serializes on the
     * caller's thread, so callers keep it off Main.
     */
    fun snapshotJson(): String = synchronized(dataLock) { data.toString() }

    /**
     * Replaces the local blob with one pulled from the account. Only used when the
     * device has nothing of its own, so a reinstall comes back with its history.
     */
    fun restoreFrom(json: String) {
        mutatedBeforeRoomLoad = true
        enqueueOrRun {
            val s = scope
            if (s == null) {
                restoreNow(json)
            } else {
                // Parsing a pulled blob is background work too.
                s.launch(Dispatchers.Default) {
                    backgroundMutex.withLock { restoreNow(json) }
                }
            }
        }
    }

    private fun restoreNow(json: String) {
        try {
            val incoming = JSONObject(json)
            if (incoming.length() == 0) return
            mutatedBeforeRoomLoad = true
            synchronized(dataLock) {
                data.keys().asSequence().toList().forEach { data.remove(it) }
                incoming.keys().asSequence().toList()
                    .forEach { key -> data.put(key, incoming.get(key)) }
                openIndex = -1
                openMediaId = ""
            }
            persist()
        } catch (caught: Exception) {
            if (caught is kotlinx.coroutines.CancellationException &&
                caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
        }
    }

    fun refresh() {
        enqueueOrRun {
            val s = scope
            if (s == null) {
                _stats.value = synchronized(dataLock) { buildStats(data) }
            } else {
                s.launch(Dispatchers.Default) {
                    backgroundMutex.withLock {
                        _stats.value = synchronized(dataLock) { buildStats(data) }
                    }
                }
            }
        }
    }

    /**
     * Removes works from the statistics entirely: title rows, their
     * watch-log sessions, the completed-episode marks those sessions
     * carried, and their share of the totals and day buckets. The
     * caller pushes the pruned blob to the account.
     */
    fun deleteTitles(mediaKeys: Set<String>) {
        if (mediaKeys.isEmpty()) return
        mutatedBeforeRoomLoad = true
        enqueueOrRun { deleteTitlesLocked(mediaKeys) }
    }

    private fun deleteTitlesLocked(mediaKeys: Set<String>) {
        mutatedBeforeRoomLoad = true
        val titles = data.optJSONObject("titles") ?: JSONObject()
        val sessions = data.optJSONArray("sessions") ?: JSONArray()
        val episodes = data.optJSONObject("episodes") ?: JSONObject()
        val days = data.optJSONObject("days") ?: JSONObject()

        var removedMs = 0L
        var removedEpisodes = 0
        mediaKeys.forEach { key ->
            val entry = titles.optJSONObject(key) ?: return@forEach
            removedMs += entry.optLong("ms")
            removedEpisodes += entry.optInt("episodes")
            titles.remove(key)
        }

        val keptSessions = JSONArray()
        for (i in 0 until sessions.length()) {
            val session = sessions.optJSONObject(i) ?: continue
            if (session.optString("k") in mediaKeys) {
                if (session.optBoolean("c")) episodes.remove(session.optString("id"))
                val day = days.optJSONObject(dayKeyFor(session.optLong("a")))
                if (day != null) {
                    day.put("ms", (day.optLong("ms") - session.optLong("w")).coerceAtLeast(0L))
                    if (session.optBoolean("c")) {
                        day.put("episodes", (day.optInt("episodes") - 1).coerceAtLeast(0))
                    }
                }
            } else {
                keptSessions.put(session)
            }
        }
        // The open session may have been one of the deleted; close it so
        // the next report starts fresh instead of extending a ghost.
        openIndex = -1
        openMediaId = ""
        data.put("titles", titles)
        data.put("sessions", keptSessions)
        data.put("episodes", episodes)
        data.put("days", days)
        data.put("totalMs", (data.optLong("totalMs") - removedMs).coerceAtLeast(0L))
        data.put(
            "totalEpisodes",
            (data.optInt("totalEpisodes") - removedEpisodes).coerceAtLeast(0)
        )
        persist()
    }

    private fun buildStats(source: JSONObject): WatchStats {
        val totalMs = source.optLong("totalMs")
        val totalEpisodes = source.optInt("totalEpisodes")
        val todayKey = dayKeyFor(System.currentTimeMillis())

        val titlesJson = source.optJSONObject("titles") ?: JSONObject()
        val titles = titlesJson.keys().asSequence().mapNotNull { key ->
            val o = titlesJson.optJSONObject(key) ?: return@mapNotNull null
            TitleWatchStat(
                mediaKey = key,
                title = o.optString("title"),
                mediaType = o.optString("type", "movie"),
                posterPath = o.optString("poster"),
                episodes = o.optInt("episodes"),
                watchedMs = o.optLong("ms"),
                lastWatchedAt = o.optLong("last")
            )
        }.sortedByDescending { it.watchedMs }.toList()

        val daysJson = source.optJSONObject("days") ?: JSONObject()
        val today = daysJson.optJSONObject(todayKey)
        val last7 = (0 until 7).map { back ->
            val cal = Calendar.getInstance()
            cal.timeInMillis = System.currentTimeMillis() - back * 86_400_000L
            val key = dayKeyFor(cal.timeInMillis)
            val o = daysJson.optJSONObject(key)
            DayWatch(key, o?.optLong("ms") ?: 0L, o?.optInt("episodes") ?: 0)
        }.reversed()

        // Streak: consecutive 6 AM days with any watch time, ending today or yesterday.
        var streak = 0
        var offset = 0
        while (offset < 400) {
            val cal = Calendar.getInstance()
            cal.timeInMillis = System.currentTimeMillis() - offset * 86_400_000L
            val key = dayKeyFor(cal.timeInMillis)
            val ms = daysJson.optJSONObject(key)?.optLong("ms") ?: 0L
            if (ms > 0L) {
                streak++
                offset++
            } else if (offset == 0) {
                // Today may still be empty; the streak can end yesterday.
                offset++
            } else {
                break
            }
        }

        val sessionsJson = source.optJSONArray("sessions")
        val sessions = (0 until (sessionsJson?.length() ?: 0)).mapNotNull { i ->
            val o = sessionsJson?.optJSONObject(i) ?: return@mapNotNull null
            WatchSession(
                mediaId = o.optString("id"),
                title = o.optString("t"),
                parentKey = o.optString("k"),
                mediaType = o.optString("ty", "movie"),
                season = o.optInt("s"),
                episode = o.optInt("e"),
                posterPath = o.optString("p"),
                openedAt = o.optLong("a"),
                endedAt = o.optLong("b"),
                watchedMs = o.optLong("w"),
                completed = o.optBoolean("c"),
                source = o.optString("src"),
                quality = o.optString("q"),
                ttffMs = o.optLong("tf"),
                failedUrl = o.optString("fu"),
                failedReason = o.optString("fr")
            )
        }.asReversed()

        return WatchStats(
            totalWatchedMs = totalMs,
            totalEpisodes = totalEpisodes,
            totalTitles = titles.count { it.episodes > 0 },
            todayEpisodes = today?.optInt("episodes") ?: 0,
            todayWatchedMs = today?.optLong("ms") ?: 0L,
            titles = titles,
            last7Days = last7,
            streakDays = streak,
            sessions = sessions
        )
    }
}
