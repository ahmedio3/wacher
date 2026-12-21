package com.aria.stream.utils

import java.util.Locale

/**
 * Every number/time/size formatting rule in one place (1.3.89). These used
 * to be re-implemented per screen — file size three times, like count
 * twice, watch time twice with different meanings.
 */

/** 8.5 -> "8.5" (poster rating pill). */
fun formatRating(rating: Double): String = String.format(Locale.US, "%.1f", rating)

/** 1248 -> "1.2k" so the number stays short. */
fun formatCount(count: Int): String = if (count >= 1000) {
    val text = String.format(Locale.US, "%.1f", count / 1000.0)
    text.removeSuffix(".0") + "k"
} else {
    count.toString()
}

/** Downloaded-file size, binary units: "512.0MB" / "1.4GB". */
fun formatBytes(bytes: Long): String {
    if (bytes <= 0) return "0.0MB"
    val gb = bytes.toDouble() / (1024.0 * 1024.0 * 1024.0)
    if (gb >= 1.0) return String.format(Locale.US, "%.1fGB", gb)
    val mb = bytes.toDouble() / (1024.0 * 1024.0)
    return String.format(Locale.US, "%.1fMB", mb)
}

/** Remote-file size as MovieBox reports it, decimal units: "850MB" / "1.4GB". */
fun formatDecimalSize(size: Long): String {
    if (size <= 0) return "0 B"
    return if (size >= 1_000_000_000) {
        String.format(Locale.US, "%.1fGB", size / 1_000_000_000.0)
    } else {
        String.format(Locale.US, "%dMB", size / 1_000_000)
    }
}

/** Size with the unit spelled out: "1.4 GB" / "850.0 MB" / "0.0 B". */
fun formatSizeWithUnit(size: Long): String {
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    var v = size.toDouble()
    var i = 0
    while (v >= 1024 && i < units.lastIndex) {
        v /= 1024
        i++
    }
    return String.format(Locale.US, "%.1f %s", v, units[i])
}

/** Position/duration clock: 65_000 -> "1:05", 3_725_000 -> "1:02:05". */
fun formatClockTime(milliseconds: Long): String {
    val totalSeconds = (milliseconds / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, seconds)
    }
}

/** Player clock, minutes always two digits: 65_000 -> "01:05". */
fun formatPlayerTime(milliseconds: Long): String {
    val totalSeconds = (milliseconds / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}

/** Arabic watch duration for stats: 3_960_000 -> "1 س 6 د", 300_000 -> "5 د". */
fun formatWatchDuration(ms: Long): String {
    val totalMinutes = (ms / 60_000L).toInt()
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return when {
        hours > 0 && minutes > 0 -> "$hours س $minutes د"
        hours > 0 -> "$hours س"
        else -> "$minutes د"
    }
}

/** Stored watchlist status -> the Arabic label the user picked it by. */
fun watchStatusLabel(status: String): String = when (status) {
    "WATCHING" -> "أشاهده"
    "COMPLETED" -> "تم"
    else -> "أنوي مشاهدته"
}
