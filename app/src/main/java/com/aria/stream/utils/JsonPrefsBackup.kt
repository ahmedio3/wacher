package com.aria.stream.utils

import android.content.SharedPreferences
import android.util.Log

/**
 * Preserves a preferences JSON blob that failed to decode.
 *
 * The local stores used to catch a decode failure, return an empty value and
 * then let the next ordinary save write that empty value over the original.
 * A single damaged byte therefore became permanent data loss. The raw value
 * is now copied beside the live key before the store falls back, and the
 * failure is reported without including the user's stored data in the report.
 */
object JsonPrefsBackup {

    private const val TAG = "JsonPrefsBackup"
    private const val BACKUP_SUFFIX = "_corrupt_backup"

    fun backupKey(key: String): String = key + BACKUP_SUFFIX

    /**
     * Copies [raw] to the backup key for [key], unless that exact value is
     * already preserved. Returns the backup key, or null when there was no
     * non-blank raw value to preserve.
     *
     * [report] is injectable so unit tests do not send a real crash report.
     */
    fun preserveCorrupt(
        prefs: SharedPreferences,
        key: String,
        raw: String?,
        error: Throwable,
        report: (Throwable, String) -> Unit = { throwable, note ->
            CrashReporter.nonFatal(throwable, note)
        }
    ): String? {
        if (raw.isNullOrBlank()) return null

        val backupKey = backupKey(key)
        try {
            if (prefs.getString(backupKey, null) != raw) {
                // commit(), not apply(): this copy is the only thing standing
                // between a damaged blob and the next save overwriting it.
                prefs.edit().putString(backupKey, raw).commit()
            }
        } catch (backupError: Exception) {
            Log.w(TAG, "could not preserve corrupt prefs value for $key", backupError)
        }

        Log.w(TAG, "corrupt prefs JSON preserved for $key", error)
        report(error, "corrupt prefs JSON: $key")
        return backupKey
    }
}
