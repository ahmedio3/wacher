package com.aistudio.cinemios.fxtyr.utils

import android.content.Context
import com.aistudio.cinemios.fxtyr.data.local.DownloadEntity

/**
 * Tracks which finished downloads the user has not seen yet, so the app can show
 * small red badges without ever nagging: nothing is shown when nothing is new, and
 * the whole feature goes silent when the setting is off.
 */
object DownloadBadges {
    private const val PREFS = "watchera_prefs"
    private const val KEY_ENABLED = "download_badges"
    private const val KEY_SEEN_MS = "dl_badges_seen_ms"
    private const val KEY_CLEARED = "dl_badges_cleared"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun enabled(context: Context): Boolean = prefs(context).getBoolean(KEY_ENABLED, true)

    /** Downloads that finished (or failed) since the downloads page was last opened. */
    fun newDownloads(context: Context, downloads: List<DownloadEntity>): List<DownloadEntity> {
        if (!enabled(context)) return emptyList()
        val p = prefs(context)
        val lastSeen = p.getLong(KEY_SEEN_MS, 0L)
        val cleared = p.getStringSet(KEY_CLEARED, emptySet()) ?: emptySet()
        return downloads.filter {
            (it.status == "completed" || it.status == "failed") &&
                it.addedAt > lastSeen &&
                !cleared.contains(it.id)
        }
    }

    fun newIdsByType(context: Context, downloads: List<DownloadEntity>): Map<String, Set<String>> =
        newDownloads(context, downloads).groupBy { it.mediaType }.mapValues { entry ->
            entry.value.map { it.id }.toSet()
        }

    fun count(context: Context, downloads: List<DownloadEntity>): Int =
        newDownloads(context, downloads).size

    /** Opening the downloads page clears the tab badge. */
    fun markPageOpened(context: Context) {
        prefs(context).edit()
            .putLong(KEY_SEEN_MS, System.currentTimeMillis())
            .putStringSet(KEY_CLEARED, emptySet())
            .apply()
    }

    /** Opening a section (movies / series) clears the badge of the items it holds. */
    fun markItemsSeen(context: Context, ids: Collection<String>) {
        if (ids.isEmpty()) return
        val p = prefs(context)
        val current = p.getStringSet(KEY_CLEARED, emptySet())?.toMutableSet() ?: mutableSetOf()
        current.addAll(ids)
        p.edit().putStringSet(KEY_CLEARED, current).apply()
    }
}
