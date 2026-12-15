package com.aria.stream.data.local

import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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

/** Everything the achievements page draws, already totalled. */
data class WatchStats(
    val totalWatchedMs: Long = 0L,
    val totalEpisodes: Int = 0,
    val totalTitles: Int = 0,
    val todayEpisodes: Int = 0,
    val todayWatchedMs: Long = 0L,
    val titles: List<TitleWatchStat> = emptyList(),
    val last7Days: List<DayWatch> = emptyList(),
    val streakDays: Int = 0
) {
    val hasAnything: Boolean get() = totalWatchedMs > 0L || totalEpisodes > 0
}

/**
 * Watch statistics, kept in SharedPreferences as one JSON blob and mirrored to the
 * user's account by [com.aria.stream.data.social.SocialRepository].
 *
 * A "day" runs from 06:00 to 06:00, the same boundary everywhere in the app, so
 * what he watched at 2 AM belongs to the night before. Watch time is recorded as
 * it is watched — every report adds the seconds played since the last one — so a
 * session that crosses 06:00 splits by itself across the two days, and seeking
 * adds nothing because the position jumps without playing.
 */
class WatchStatsStore(private val prefs: SharedPreferences) {

    companion object {
        /** The day rolls over at 06:00 local time, not at midnight. */
        const val DAY_START_HOUR = 6
        private const val KEY = "watch_stats_v1"
        private const val KEEP_DAYS = 400
        /** A gap larger than this is a seek, not playback. */
        private const val MAX_STEP_MS = 120_000L
        /** An episode counts once it is this far through. */
        private const val COMPLETE_FRACTION = 0.90f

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

    private val data: JSONObject = load()
    private val lastPositions = HashMap<String, Long>()

    private val _stats = MutableStateFlow(buildStats(data))
    val stats: StateFlow<WatchStats> = _stats.asStateFlow()

    private fun load(): JSONObject = try {
        JSONObject(prefs.getString(KEY, "{}") ?: "{}")
    } catch (_: Exception) {
        JSONObject()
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
        nowMs: Long = System.currentTimeMillis()
    ) {
        if (mediaId.isBlank() || durationMs <= 0L || positionMs <= 0L) return
        val previous = lastPositions[mediaId] ?: 0L
        lastPositions[mediaId] = positionMs
        val step = positionMs - previous
        // Only forward playback counts: a seek, a rewind or a resume adds no time.
        val watched = if (step in 1..MAX_STEP_MS) step else 0L
        val dayKey = dayKeyFor(nowMs)
        val completed = positionMs.toFloat() / durationMs.toFloat() >= COMPLETE_FRACTION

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
        data.put("episodes", episodes)
        data.put("days", prune(days))
        data.put("titles", titles)
        persist()
    }

    /** Keeps the day buckets bounded so the blob cannot grow without limit. */
    private fun prune(days: JSONObject): JSONObject {
        if (days.length() <= KEEP_DAYS) return days
        val keys = days.keys().asSequence().toList().sorted()
        val drop = keys.size - KEEP_DAYS
        keys.take(drop).forEach { days.remove(it) }
        return days
    }

    private fun persist() {
        prefs.edit().putString(KEY, data.toString()).apply()
        _stats.value = buildStats(data)
    }

    /** The blob as stored, for the cloud mirror. */
    fun snapshotJson(): String = data.toString()

    /**
     * Replaces the local blob with one pulled from the account. Only used when the
     * device has nothing of its own, so a reinstall comes back with its history.
     */
    fun restoreFrom(json: String) {
        try {
            val incoming = JSONObject(json)
            if (incoming.length() == 0) return
            data.keys().asSequence().toList().forEach { data.remove(it) }
            incoming.keys().asSequence().toList().forEach { key -> data.put(key, incoming.get(key)) }
            persist()
        } catch (_: Exception) {
        }
    }

    fun refresh() {
        _stats.value = buildStats(data)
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

        return WatchStats(
            totalWatchedMs = totalMs,
            totalEpisodes = totalEpisodes,
            totalTitles = titles.count { it.episodes > 0 },
            todayEpisodes = today?.optInt("episodes") ?: 0,
            todayWatchedMs = today?.optLong("ms") ?: 0L,
            titles = titles,
            last7Days = last7,
            streakDays = streak
        )
    }
}
