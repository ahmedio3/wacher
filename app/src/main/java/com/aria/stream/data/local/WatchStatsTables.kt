package com.aria.stream.data.local

import org.json.JSONArray
import org.json.JSONObject

/**
 * Lossless conversion between the watch-statistics JSON blob and its Room
 * tables (phase D).
 *
 * The blob stays the in-memory model and the exact format the cloud mirror
 * pushes and pulls, so [WatchStatsStore]'s counting and session logic and
 * the account sync are untouched by the migration; only where the bytes
 * rest changes. [compose] reproduces the blob's shape exactly, including
 * which optional session fields are omitted when empty, so a blob that goes
 * to Room and back is the same blob.
 */
object WatchStatsTables {

    /** The five statistics tables as one unit, written in one transaction. */
    data class Data(
        val totals: WatchStatsTotalsEntity,
        val days: List<WatchStatsDayEntity>,
        val titles: List<WatchStatsTitleEntity>,
        val episodes: List<WatchStatsEpisodeEntity>,
        val sessions: List<WatchStatsSessionEntity>
    ) {
        val isEmpty: Boolean
            get() = totals.totalMs <= 0L && totals.totalEpisodes <= 0 &&
                days.isEmpty() && titles.isEmpty() &&
                episodes.isEmpty() && sessions.isEmpty()
    }

    fun decompose(data: JSONObject): Data {
        val daysJson = data.optJSONObject("days") ?: JSONObject()
        val days = daysJson.keys().asSequence().mapNotNull { key ->
            val o = daysJson.optJSONObject(key) ?: return@mapNotNull null
            WatchStatsDayEntity(
                dayKey = key,
                watchedMs = o.optLong("ms"),
                episodes = o.optInt("episodes")
            )
        }.toList()

        val titlesJson = data.optJSONObject("titles") ?: JSONObject()
        val titles = titlesJson.keys().asSequence().mapNotNull { key ->
            val o = titlesJson.optJSONObject(key) ?: return@mapNotNull null
            WatchStatsTitleEntity(
                mediaKey = key,
                title = o.optString("title"),
                mediaType = o.optString("type", "movie"),
                posterPath = o.optString("poster"),
                episodes = o.optInt("episodes"),
                watchedMs = o.optLong("ms"),
                lastWatchedAt = o.optLong("last")
            )
        }.toList()

        val episodesJson = data.optJSONObject("episodes") ?: JSONObject()
        val episodes = episodesJson.keys().asSequence().map { key ->
            WatchStatsEpisodeEntity(mediaId = key, dayKey = episodesJson.optString(key))
        }.toList()

        val sessionsJson = data.optJSONArray("sessions")
        val sessions = (0 until (sessionsJson?.length() ?: 0)).mapNotNull { i ->
            val o = sessionsJson?.optJSONObject(i) ?: return@mapNotNull null
            WatchStatsSessionEntity(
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
        }

        return Data(
            totals = WatchStatsTotalsEntity(
                id = 1,
                totalMs = data.optLong("totalMs"),
                totalEpisodes = data.optInt("totalEpisodes")
            ),
            days = days,
            titles = titles,
            episodes = episodes,
            sessions = sessions
        )
    }

    fun compose(tables: Data): JSONObject {
        val data = JSONObject()
        data.put("totalMs", tables.totals.totalMs)
        data.put("totalEpisodes", tables.totals.totalEpisodes)

        val episodes = JSONObject()
        for (episode in tables.episodes) episodes.put(episode.mediaId, episode.dayKey)
        data.put("episodes", episodes)

        val days = JSONObject()
        for (day in tables.days) {
            days.put(
                day.dayKey,
                JSONObject().apply {
                    put("ms", day.watchedMs)
                    put("episodes", day.episodes)
                }
            )
        }
        data.put("days", days)

        val titles = JSONObject()
        for (title in tables.titles) {
            titles.put(
                title.mediaKey,
                JSONObject().apply {
                    put("title", title.title)
                    put("type", title.mediaType)
                    if (title.posterPath.isNotBlank()) put("poster", title.posterPath)
                    put("ms", title.watchedMs)
                    put("episodes", title.episodes)
                    put("last", title.lastWatchedAt)
                }
            )
        }
        data.put("titles", titles)

        val sessions = JSONArray()
        for (session in tables.sessions) {
            sessions.put(
                JSONObject().apply {
                    put("id", session.mediaId)
                    put("t", session.title)
                    put("k", session.parentKey)
                    put("ty", session.mediaType)
                    if (session.season > 0) put("s", session.season)
                    if (session.episode > 0) put("e", session.episode)
                    if (session.posterPath.isNotBlank()) put("p", session.posterPath)
                    put("a", session.openedAt)
                    put("b", session.endedAt)
                    put("w", session.watchedMs)
                    put("c", session.completed)
                    if (session.source.isNotBlank()) put("src", session.source)
                    if (session.quality.isNotBlank()) put("q", session.quality)
                    if (session.ttffMs > 0L) put("tf", session.ttffMs)
                    if (session.failedUrl.isNotBlank()) put("fu", session.failedUrl)
                    if (session.failedReason.isNotBlank()) put("fr", session.failedReason)
                }
            )
        }
        data.put("sessions", sessions)
        return data
    }
}
