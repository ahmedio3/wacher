package com.aria.stream.ui.viewmodel

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import com.aria.stream.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream
import kotlin.math.abs

object SubtitleHelper {
    internal const val USER_AGENT = "ARIA v1.0 (Android)"
    /** Typed failure so the UI can distinguish "no results" from a real error. */
    sealed class SubtitleError(val userMessage: String) {
        data object MissingKey : SubtitleError("مفتاح المصدر غير مُعد في هذا الإصدار.")
        data object Unauthorized : SubtitleError("المفتاح غير صالح أو انتهت صلاحيته. تحقق من إعدادات المصدر.")
        data object ServerRefused : SubtitleError("رفض الخادم الطلب. تحقق من إعدادات المصدر.")
        data class RateLimited(val retryAfterSec: Long? = null) :
            SubtitleError("تم تجاوز حد الطلبات. حاول بعد قليل.")
        data class Http(val code: Int) : SubtitleError("فشل الطلب من الخادم (HTTP $code).")
        data class Network(val detail: String) : SubtitleError("تعذر الاتصال بالخادم: $detail")
        data object NotSubtitle : SubtitleError("الملف الذي تم تنزيله ليس ترجمة صالحة.")
        data object UnsupportedFormat : SubtitleError("صيغة الترجمة غير مدعومة أو الملف تالف.")
        data object Empty : SubtitleError("الملف الذي تم تنزيله فارغ.")
        data object NoEpisodeMatch : SubtitleError("لم أجد حلقة مطابقة داخل الملف. لم يتم تطبيق أي ترجمة.")
        data object NoResults : SubtitleError("لا توجد ترجمات متاحة من هذا المصدر.")
    }

    data class SubtitleItem(
        val name: String,
        val lang: String,
        val url: String,
        val langCode: String,
        val source: String = "MovieBox",
        val fileId: String? = null,
        val downloadCount: Int = 0,
        val releaseName: String = "",
        val fps: Double? = null,
        val format: String = "",
        val hashMatch: Boolean = false
    )

    /** Parsed `<parent>-s<season>-e<episode>` id for TV episodes. */
    data class TvMediaInfo(val parentId: String, val season: Int, val episode: Int)

    // Strict on purpose: local file paths/content URIs often contain "-s" in
    // their own names and must stay movies unless they end exactly like an
    // episode id.
    // Downloads carry a source suffix on the episode id ("-afy" for
    // the legacy source, "-ext" for an extension) so the same episode
    // can exist from more than one source; it is still that episode,
    // and without this the player and continue-watching treated an
    // extension episode as a movie.
    private val TV_MEDIA_ID_REGEX =
        Regex("""^(.+)-s(\d+)-e(\d+)(-afy|-ext)?$""", RegexOption.IGNORE_CASE)

    /** Returns TV info only for ids shaped exactly like `<parent>-s<season>-e<episode>`. */
    fun parseTvMediaId(mediaId: String): TvMediaInfo? {
        val match = TV_MEDIA_ID_REGEX.matchEntire(mediaId) ?: return null
        val parent = match.groupValues[1]
        val season = match.groupValues[2].toIntOrNull() ?: return null
        val episode = match.groupValues[3].toIntOrNull() ?: return null
        if (parent.isBlank()) return null
        return TvMediaInfo(parent, season, episode)
    }

    fun isTvMediaId(mediaId: String): Boolean = parseTvMediaId(mediaId) != null

    /**
     * The one identity a work/episode has for position and continue
     * watching, whatever source downloaded or played it: the download
     * row keeps its source suffix ("-ext", legacy "-afy") so rows
     * from different sources stay apart, but where playback stopped
     * must not split by source.
     */
    fun canonicalMediaId(mediaId: String): String =
        mediaId.removeSuffix("-ext").removeSuffix("-afy")

    /** Parent work id for any media/download id, source suffix included or not. */
    fun parentMediaId(mediaId: String): String =
        parseTvMediaId(mediaId)?.parentId ?: canonicalMediaId(mediaId)

    /**
     * Metadata used to rank subtitles for a local video: release name, exact
     * OpenSubtitles hash, and the real video frame rate.
     */
    data class VideoFingerprint(
        val fileName: String,
        val fileSize: Long,
        val movieHash: String?,
        val fps: Double?
    )
}
