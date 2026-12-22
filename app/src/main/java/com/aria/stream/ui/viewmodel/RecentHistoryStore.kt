package com.aria.stream.ui.viewmodel

import com.aria.stream.utils.PrefsKeys

import android.content.SharedPreferences
import com.aria.stream.data.local.RecentViewedItem
import com.aria.stream.utils.JsonPrefsBackup
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Local (SharedPreferences) store for recent search queries and recently viewed shows. */
class RecentHistoryStore(private val sharedPrefs: SharedPreferences) {

    // Recent search queries
    private val _recentSearches = MutableStateFlow<List<String>>(loadRecentSearches())
    val recentSearches: StateFlow<List<String>> = _recentSearches.asStateFlow()

    private fun loadRecentSearches(): List<String> {
        val json = sharedPrefs.getString(PrefsKeys.RECENT_SEARCH_QUERIES, "[]") ?: "[]"
        return try {
            val arr = org.json.JSONArray(json)
            val list = mutableListOf<String>()
            for (i in 0 until arr.length()) {
                val q = arr.getString(i).trim()
                if (q.isNotEmpty() && !list.contains(q)) list.add(q)
            }
            list
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException &&
                e !is kotlinx.coroutines.TimeoutCancellationException) throw e
            JsonPrefsBackup.preserveCorrupt(sharedPrefs, PrefsKeys.RECENT_SEARCH_QUERIES, json, e)
            emptyList()
        }
    }

    fun addRecentSearch(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        val current = _recentSearches.value.toMutableList()
        current.remove(q)
        current.add(0, q)
        val limited = current.take(12)
        _recentSearches.value = limited
        try {
            val arr = org.json.JSONArray(limited)
            sharedPrefs.edit().putString(PrefsKeys.RECENT_SEARCH_QUERIES, arr.toString()).apply()
        } catch (caught: Exception) {
            if (caught is kotlinx.coroutines.CancellationException &&
                caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
            }
    }

    fun removeRecentSearch(query: String) {
        val current = _recentSearches.value.toMutableList()
        current.remove(query)
        _recentSearches.value = current
        try {
            val arr = org.json.JSONArray(current)
            sharedPrefs.edit().putString(PrefsKeys.RECENT_SEARCH_QUERIES, arr.toString()).apply()
        } catch (caught: Exception) {
            if (caught is kotlinx.coroutines.CancellationException &&
                caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
            }
    }

    fun clearRecentSearches() {
        _recentSearches.value = emptyList()
        sharedPrefs.edit().remove(PrefsKeys.RECENT_SEARCH_QUERIES).apply()
    }

    // Recently viewed shows
    private val _recentViewedShows = MutableStateFlow<List<RecentViewedItem>>(loadRecentViewedShows())
    val recentViewedShows: StateFlow<List<RecentViewedItem>> = _recentViewedShows.asStateFlow()

    private fun loadRecentViewedShows(): List<RecentViewedItem> {
        val json = sharedPrefs.getString(PrefsKeys.RECENT_VIEWED_SHOWS, "[]") ?: "[]"
        return try {
            val arr = org.json.JSONArray(json)
            val list = mutableListOf<RecentViewedItem>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list.add(
                    RecentViewedItem(
                        id = obj.optString("id", ""),
                        title = obj.optString("title", ""),
                        posterPath = obj.optString("posterPath", ""),
                        mediaType = obj.optString("mediaType", "movie"),
                        year = obj.optString("year", ""),
                        rating = obj.optDouble("rating", 0.0),
                        isMovieBox = obj.optBoolean("isMovieBox", false),
                        viewedAt = obj.optLong("viewedAt", 0L)
                    )
                )
            }
            list
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException &&
                e !is kotlinx.coroutines.TimeoutCancellationException) throw e
            JsonPrefsBackup.preserveCorrupt(sharedPrefs, PrefsKeys.RECENT_VIEWED_SHOWS, json, e)
            emptyList()
        }
    }

    fun recordRecentView(item: RecentViewedItem) {
        if (item.id.isEmpty() || item.title.isEmpty()) return
        val current = _recentViewedShows.value.toMutableList()
        current.removeAll { it.id == item.id }
        current.add(0, item)
        val limited = current.take(15)
        _recentViewedShows.value = limited
        try {
            val arr = org.json.JSONArray()
            for (it in limited) {
                val obj = org.json.JSONObject()
                obj.put("id", it.id)
                obj.put("title", it.title)
                obj.put("posterPath", it.posterPath)
                obj.put("mediaType", it.mediaType)
                obj.put("year", it.year)
                obj.put("rating", it.rating)
                obj.put("isMovieBox", it.isMovieBox)
                obj.put("viewedAt", it.viewedAt)
                arr.put(obj)
            }
            sharedPrefs.edit().putString(PrefsKeys.RECENT_VIEWED_SHOWS, arr.toString()).apply()
        } catch (caught: Exception) {
            if (caught is kotlinx.coroutines.CancellationException &&
                caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
            }
    }

    fun clearRecentViewedShows() {
        _recentViewedShows.value = emptyList()
        sharedPrefs.edit().remove(PrefsKeys.RECENT_VIEWED_SHOWS).apply()
    }
}
