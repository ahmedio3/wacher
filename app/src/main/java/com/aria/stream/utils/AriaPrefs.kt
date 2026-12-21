package com.aria.stream.utils

import android.content.Context
import android.content.SharedPreferences

/**
 * The app's preferences file, under its own name now.
 *
 * A phone that ran the previous build keeps its settings: the old file is read
 * once and every value copied across, then a flag stops it from happening again.
 * The old file is left untouched so nothing is destroyed if the copy is cut
 * short.
 */
object AriaPrefs {

    const val NAME = "aria_prefs"

    private const val LEGACY_NAME = "watchera_prefs"
    private const val LEGACY_COPIED = "legacy_prefs_copied"

    fun get(context: Context): SharedPreferences {
        val prefs = context.getSharedPreferences(NAME, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(LEGACY_COPIED, false)) {
            copyLegacy(context, prefs)
            prefs.edit().putBoolean(LEGACY_COPIED, true).apply()
        }
        return prefs
    }

    private fun copyLegacy(context: Context, prefs: SharedPreferences) {
        try {
            val legacy = context.getSharedPreferences(LEGACY_NAME, Context.MODE_PRIVATE)
            val values = legacy.all
            if (values.isEmpty()) return
            prefs.edit().apply {
                values.forEach { (key, value) ->
                    when (value) {
                        is String -> putString(key, value)
                        is Int -> putInt(key, value)
                        is Long -> putLong(key, value)
                        is Float -> putFloat(key, value)
                        is Boolean -> putBoolean(key, value)
                        is Set<*> -> putStringSet(key, value.filterIsInstance<String>().toSet())
                    }
                }
            }.apply()
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException &&
                e !is kotlinx.coroutines.TimeoutCancellationException) throw e
            CrashReporter.nonFatal(context, e, "legacy preferences copy")
        }
    }
}
