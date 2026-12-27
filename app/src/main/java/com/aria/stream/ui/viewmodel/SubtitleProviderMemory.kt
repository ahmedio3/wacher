package com.aria.stream.ui.viewmodel

import android.content.Context
import com.aria.stream.utils.AriaPrefs
import com.aria.stream.utils.PrefsKeys
import java.io.File

/**
 * Which subtitle provider last worked for each title (1.4.3).
 *
 * The memory is per title, never one global preference: a series whose
 * Arabic subtitles live on Subdl opens Subdl again for its next episode,
 * while another title that only MovieBox carries still opens MovieBox.
 * A title with no memory starts at the provider picker; the picker marks
 * the provider used most recently anywhere, so the likely choice is still
 * one glance away.
 *
 * Only a manual pick that actually downloaded counts. The automatic
 * MovieBox subtitle in the player does not write here, so it can never
 * overwrite a provider the user chose by hand.
 */
object SubtitleProviderMemory {

    /** Provider keys in picker order; the sheet page for each is [pageOf]. */
    val providers: List<String> =
        listOf("moviebox", "subdl", "opensubtitles", "tsdb", "subf2m", "mirai")

    fun label(provider: String): String = when (provider) {
        "moviebox" -> "MovieBox"
        "subdl" -> "Subdl"
        "opensubtitles" -> "OpenSubtitles"
        "tsdb" -> "TSDB"
        "subf2m" -> "subf2m"
        "mirai" -> "Mirai"
        else -> provider
    }

    /** Page number inside SubtitleSourceSheet (0 is the picker itself). */
    fun pageOf(provider: String): Int = when (provider) {
        "moviebox" -> 1
        "subdl" -> 2
        "opensubtitles" -> 3
        "tsdb" -> 4
        "subf2m" -> 5
        "mirai" -> 6
        else -> 0
    }

    fun providerOfPage(page: Int): String? =
        providers.firstOrNull { pageOf(it) == page }

    private fun prefs(context: Context) = AriaPrefs.get(context)

    /**
     * Typed memory key for one work: a film and a series sharing a
     * numeric TMDB id must not inherit each other's provider.
     * Without a known type the bare id is used, as before.
     */
    fun workKey(workId: String, isTv: Boolean?): String = when (isTv) {
        true -> "tv:$workId"
        false -> "movie:$workId"
        null -> workId
    }

    /**
     * The provider remembered for this title, or null for a new
     * title. The typed entry wins; the legacy bare-id entry is a
     * read fallback only and is never deleted or rewritten, so a
     * downgrade keeps the memory it understands.
     */
    fun forWork(context: Context, workId: String, isTv: Boolean? = null): String? {
        if (workId.isBlank()) return null
        val prefs = prefs(context)
        val typed = if (isTv != null) {
            prefs.getString(PrefsKeys.subtitleProviderFor(workKey(workId, isTv)), null)
                ?.takeIf { it in providers }
        } else {
            null
        }
        return typed ?: prefs
            .getString(PrefsKeys.subtitleProviderFor(workId), null)
            ?.takeIf { it in providers }
    }

    /** The provider that worked most recently, for any title. */
    fun lastUsed(context: Context): String? =
        prefs(context)
            .getString(PrefsKeys.SUBTITLE_PROVIDER_LAST, null)
            ?.takeIf { it in providers }

    /**
     * First lines of the subtitle that last worked for this title, kept so
     * the picker can show what will actually be read before downloading
     * anything again. Empty when nothing is remembered.
     */
    fun previewFor(context: Context, workId: String, isTv: Boolean? = null): String {
        if (workId.isBlank()) return ""
        val prefs = prefs(context)
        if (isTv != null) {
            val typed = prefs.getString(
                PrefsKeys.subtitlePreviewFor(workKey(workId, isTv)), ""
            ).orEmpty()
            if (typed.isNotBlank()) return typed
        }
        return prefs.getString(PrefsKeys.subtitlePreviewFor(workId), "") ?: ""
    }

    /**
     * Records a successful manual download: [provider] becomes this
     * title's provider and the most recent one overall, and the first
     * lines of [file] become the title's preview.
     */
    fun remember(
        context: Context,
        workId: String,
        provider: String,
        file: File?,
        isTv: Boolean? = null,
    ) {
        if (provider !in providers) return
        val preview = file?.let { previewLines(it) }.orEmpty()
        // Writes go to the typed key only; the legacy bare-id entry
        // is left exactly as it was (never deleted, never updated
        // to this work's provider, which the other type sharing the
        // id would then inherit through the read fallback).
        val key = workKey(workId, isTv)
        prefs(context).edit().apply {
            putString(PrefsKeys.SUBTITLE_PROVIDER_LAST, provider)
            if (workId.isNotBlank()) {
                putString(PrefsKeys.subtitleProviderFor(key), provider)
                if (preview.isNotBlank()) {
                    putString(PrefsKeys.subtitlePreviewFor(key), preview)
                }
            }
        }.apply()
    }

    /**
     * The first two spoken lines of a subtitle file, one per line, each
     * trimmed to a readable length. Credits and empty cues are skipped by
     * taking lines with real text; an unreadable file yields "".
     */
    fun previewLines(file: File): String {
        val lines = SubtitleParser.parseBlock(file)
        return lines.asSequence()
            .map { it.text.replace(Regex("\\s+"), " ").trim() }
            .filter { it.length >= 2 }
            .distinct()
            .take(2)
            .map { if (it.length > 90) it.take(90).trimEnd() + "…" else it }
            .joinToString("\n")
    }
}
