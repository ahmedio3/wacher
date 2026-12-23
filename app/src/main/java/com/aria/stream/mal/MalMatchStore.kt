package com.aria.stream.mal

import android.content.Context
import com.aria.stream.utils.AriaPrefs
import com.aria.stream.utils.PrefsKeys

/**
 * Saved MAL-to-extension matches. A manual pick is the viewer's word
 * and is never overwritten by a later automatic decision; a
 * confident automatic match is saved too, so opening the next
 * episode does not re-search every provider.
 */
object MalMatchStore {

    private fun key(malId: Int, providerName: String): String =
        PrefsKeys.MAL_MATCH_PREFIX + malId + "_" + providerName

    fun saved(context: Context, malId: Int, providerName: String): MalProviderMatch? {
        val raw = AriaPrefs.get(context).getString(key(malId, providerName), null)
            ?: return null
        val parts = raw.split("|", limit = 3)
        if (parts.size < 3 || parts[2].isBlank()) return null
        return MalProviderMatch(
            providerName = providerName,
            detailUrl = parts[2],
            providerTitle = parts[1],
            manual = parts[0] == "manual",
        )
    }

    fun save(context: Context, malId: Int, match: MalProviderMatch) {
        val existing = saved(context, malId, match.providerName)
        if (existing?.manual == true && !match.manual) return
        val kind = if (match.manual) "manual" else "auto"
        AriaPrefs.get(context).edit()
            .putString(
                key(malId, match.providerName),
                "$kind|${match.providerTitle.replace("|", " ")}|${match.detailUrl}"
            )
            .apply()
    }

    fun clear(context: Context, malId: Int, providerName: String) {
        AriaPrefs.get(context).edit().remove(key(malId, providerName)).apply()
    }
}
