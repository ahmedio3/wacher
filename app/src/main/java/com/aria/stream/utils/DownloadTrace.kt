package com.aria.stream.utils

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A short, in-memory history of one download, so a failure report can say what
 * happened on the way instead of only where it ended.
 *
 * Nothing is persisted and nothing is sent by itself: the history rides along
 * with the report that a failure or a pause already sends. The URL is never
 * recorded whole — it carries a token — only its host.
 */
object DownloadTrace {

    private const val MAX_EVENTS = 30
    private val events = LinkedHashMap<String, ArrayDeque<String>>()

    @Synchronized
    fun note(downloadId: String, event: String) {
        val queue = events.getOrPut(downloadId) { ArrayDeque() }
        val time = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date())
        queue.addLast("$time $event")
        while (queue.size > MAX_EVENTS) queue.removeFirst()
    }

    @Synchronized
    fun dump(downloadId: String): String =
        events[downloadId]?.joinToString("\n") ?: "no events"

    @Synchronized
    fun clear(downloadId: String) {
        events.remove(downloadId)
    }

    @Synchronized
    fun hasException(downloadId: String): Boolean =
        events[downloadId]?.any { it.contains("exception ") } == true

    /** True when this download ended because the phone had no network. */
    @Synchronized
    fun hasNoNetwork(downloadId: String): Boolean =
        events[downloadId]?.any { it.contains("NoNetworkException") } == true

    /** Host only: the full URL carries a token and must never leave the device. */
    fun hostOf(url: String): String = try {
        java.net.URL(url).host ?: "?"
    } catch (caught: Exception) {
        if (caught is kotlinx.coroutines.CancellationException &&
            caught !is kotlinx.coroutines.TimeoutCancellationException) throw caught
        "?"
    }
}
