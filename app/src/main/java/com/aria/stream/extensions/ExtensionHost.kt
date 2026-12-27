package com.aria.stream.extensions

import android.app.Activity
import android.content.Context
import com.aria.stream.data.remote.moviebox.models.VideoFile
import com.aria.stream.utils.AriaPrefs
import com.aria.stream.utils.PrefsKeys
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.security.MessageDigest

/**
 * The one process-wide holder the UI talks to for extensions: the shared
 * [ExtensionManager], observable installed/provider lists for the search
 * picker and the settings page, the trust acknowledgement, and the
 * resolved playback session the player reads.
 *
 * A playback session lives only in memory on purpose: stream links from
 * an extension expire and carry headers, so persisting them would hand
 * the player dead links after a process death. The player says so
 * plainly and the viewer replays from the detail page.
 */
object ExtensionHost {

    private val lock = Any()
    private var managerRef: ExtensionManager? = null
    private val loadMutex = Mutex()

    private val _providers = MutableStateFlow<List<ExtensionProviderInfo>>(emptyList())
    /** Providers of every loaded (installed + enabled) extension. */
    val providers: StateFlow<List<ExtensionProviderInfo>> = _providers.asStateFlow()

    private val _installed = MutableStateFlow<List<InstalledExtension>>(emptyList())
    val installed: StateFlow<List<InstalledExtension>> = _installed.asStateFlow()

    private val _repositories = MutableStateFlow<List<SavedRepository>>(emptyList())
    val repositories: StateFlow<List<SavedRepository>> = _repositories.asStateFlow()

    private val _loadFailures =
        MutableStateFlow<Map<String, String>>(emptyMap())
    /** Startup load failure per internal name, for the installed row. */
    val loadFailures: StateFlow<Map<String, String>> =
        _loadFailures.asStateFlow()

    private val _operations = MutableStateFlow<Set<String>>(emptySet())
    /**
     * Internal names with an install/toggle/uninstall in flight. This
     * lives here, not in the settings page composition: leaving the
     * page must neither cancel the operation nor forget it is busy,
     * or a return visit could start a second one on top of it.
     */
    val operations: StateFlow<Set<String>> = _operations.asStateFlow()

    /**
     * Dispatcher operations run on; a test seam, Main in the app.
     * Resolved lazily at call time: touching Dispatchers.Main in the
     * initializer would break every plain JVM test that loads this
     * object, where no Main dispatcher exists.
     */
    internal var operationDispatcher: CoroutineDispatcher? = null

    /**
     * Runs one extension operation in an app-scoped scope, guarded by
     * [internalName]: a second call for the same extension while one
     * is in flight does nothing and returns false. The busy mark and
     * the final [refresh] happen here so they survive the caller
     * leaving the page; [block] only does the work and its own
     * user feedback.
     */
    fun runOperation(
        context: Context,
        internalName: String,
        block: suspend () -> Unit,
    ): Boolean {
        if (!tryBeginOperation(internalName)) return false
        val appContext = context.applicationContext
        val dispatcher = operationDispatcher ?: Dispatchers.Main.immediate
        CoroutineScope(SupervisorJob() + dispatcher).launch {
            try {
                block()
            } finally {
                refresh(appContext)
                endOperation(internalName)
            }
        }
        return true
    }

    /** Marks [internalName] busy; false when it already was. */
    internal fun tryBeginOperation(internalName: String): Boolean =
        synchronized(lock) {
            if (internalName in _operations.value) {
                false
            } else {
                _operations.value = _operations.value + internalName
                true
            }
        }

    internal fun endOperation(internalName: String) {
        synchronized(lock) {
            _operations.value = _operations.value - internalName
        }
    }

    private val _loadFinished = MutableStateFlow(false)
    /** True once the startup load of enabled extensions has settled. */
    val loadFinished: StateFlow<Boolean> = _loadFinished.asStateFlow()

    fun manager(context: Context): ExtensionManager = synchronized(lock) {
        managerRef ?: ExtensionManager(context.applicationContext).also { managerRef = it }
    }

    /** Re-reads installed/repositories/providers after any change. */
    fun refresh(context: Context) {
        val manager = manager(context)
        // A failure note dies once the extension actually loads
        // (toggle/install retry) or is uninstalled.
        if (_loadFailures.value.isNotEmpty()) {
            val installedNames = manager.installed()
                .map { it.internalName }.toSet()
            _loadFailures.value = _loadFailures.value.filterKeys {
                it in installedNames && !manager.isLoaded(it)
            }
        }
        _installed.value = manager.installed()
        _repositories.value = manager.repositories()
        _providers.value = manager.providers()
    }

    /**
     * Loads every enabled extension once at app start. Failures stay
     * per-extension inside the manager; this only publishes the result.
     */
    suspend fun loadAllEnabled(activity: Activity) {
        loadMutex.withLock {
            if (_loadFinished.value) return
            val results = try {
                manager(activity)
                    .loadAllEnabled(activity) { refresh(activity) }
            } catch (e: CancellationException) {
                // A cancelled startup load has not settled: publish
                // what did load, but leave the flag down so a later
                // call retries the rest instead of claiming done.
                refresh(activity)
                throw e
            }
            _loadFailures.value = results
                .filter { it.second.isFailure }
                .associate {
                    it.first.internalName to
                        errorMessage(it.second.exceptionOrNull())
                }
            refresh(activity)
            _loadFinished.value = true
        }
    }

    // ------------------------------------------------------------ trust gate

    /** The warning shown before the first extension is ever enabled. */
    const val TRUST_WARNING: String =
        "الإضافات كود خارجي يعمل داخل التطبيق بصلاحياته: يمكنه الوصول إلى الشبكة " +
            "وإلى بيانات التطبيق على جهازك. نزّل فقط من مستودعات تثق بها، " +
            "ولا تحدث التحديثات تلقائيًا أبدًا — ستختارها بنفسك من هنا."

    fun trustAcknowledged(context: Context): Boolean =
        AriaPrefs.get(context).getBoolean(PrefsKeys.EXTENSIONS_TRUST_ACK, false)

    fun acknowledgeTrust(context: Context) {
        AriaPrefs.get(context).edit()
            .putBoolean(PrefsKeys.EXTENSIONS_TRUST_ACK, true)
            .apply()
    }

    // ------------------------------------------------------------ search mode

    /** Search-picker mode value for one extension provider. */
    fun searchModeFor(providerName: String): String = "ext:$providerName"

    /** The provider name inside a search mode, or null for tmdb/moviebox. */
    fun providerFromMode(mode: String): String? =
        mode.removePrefix("ext:").takeIf { mode.startsWith("ext:") && it.isNotBlank() }

    fun isExtensionMode(mode: String): Boolean = providerFromMode(mode) != null

    // ------------------------------------------------------- playback session

    /**
     * Streams already resolved by an extension detail page, handed to the
     * existing player. [mediaId] is what the player route carries;
     * [parentId] is the stable work id downloads and positions group by.
     */
    data class PlaybackSession(
        val mediaId: String,
        val parentId: String,
        val title: String,
        val providerName: String,
        val extensionLabel: String,
        val posterUrl: String,
        val season: Int,
        val episode: Int,
        val isTv: Boolean,
        val files: List<VideoFile>,
        val subtitles: List<ExtensionSubtitleItem>,
        /** The detail page this session came from, for episode switches. */
        val detailUrl: String = "",
        /**
         * Every episode the detail page listed (one dub/sub group), so
         * the player's episodes tab and next-episode switch resolve
         * through this same extension instead of MovieBox/TMDB.
         */
        val episodes: List<ExtensionEpisodeItem> = emptyList(),
        /** Dub/sub group these episodes were listed under, when grouped. */
        val group: String? = null,
        /** MAL id when this session plays a MAL work, else 0. */
        val malId: Int = 0,
    )

    @Volatile
    var playbackSession: PlaybackSession? = null

    /**
     * Saves everything needed to rebuild this session after process
     * death — provider, detail url, group, season, episode — and
     * nothing that expires. Stream links are never persisted.
     */
    fun rememberSession(context: Context, session: PlaybackSession) {
        // Only an ext_mal parent is a MAL work. A direct extension
        // work may carry a declared MAL id for AniSkip, but it stays
        // an extension work and must reopen on its own page.
        val isMal = session.parentId.startsWith("ext_mal")
        com.aria.stream.data.local.WorkRefStore.putAsync(
            context,
            com.aria.stream.data.local.WorkRefEntity(
                parentId = session.parentId,
                kind = if (isMal) "mal" else "extension",
                providerName = session.providerName,
                detailUrl = session.detailUrl,
                malId = session.malId,
                title = session.title,
                posterUrl = session.posterUrl,
                mediaType = if (session.isTv) "tv" else "movie",
                lastProvider = session.providerName,
                group = session.group.orEmpty(),
                extensionLabel = session.extensionLabel,
                lastSeason = session.season,
                lastEpisode = session.episode
            )
        )
    }

    /** Stable work id for one extension title, safe in routes and rows. */
    fun parentIdFor(providerName: String, detailUrl: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$providerName\n$detailUrl".toByteArray(Charsets.UTF_8))
        return "ext_" + digest.joinToString("") { "%02x".format(it) }.take(16)
    }

    /**
     * Display/switch numbers for one ordered episode list, aligned
     * with [episodes]. A numbered episode keeps its number; an
     * unnumbered one takes its position in the ordered list as a
     * temporary number (skipping numbers already taken), instead
     * of every unnumbered episode pretending to be episode 1. The
     * episode's own data still does the fetching.
     */
    fun displayNumbers(episodes: List<ExtensionEpisodeItem>): List<Int> {
        val used = episodes.mapNotNull { it.episode }.toMutableSet()
        return episodes.mapIndexed { index, episode ->
            episode.episode ?: run {
                var candidate = index + 1
                while (candidate in used) candidate++
                used += candidate
                candidate
            }
        }
    }

    fun mediaIdFor(parentId: String, season: Int, episode: Int, isTv: Boolean): String =
        if (isTv && season > 0 && episode > 0) "$parentId-s$season-e$episode" else parentId

    /**
     * Shapes an extension stream as the app's [VideoFile] so it rides the
     * existing player and download paths, headers and referer included.
     * HLS is marked "hls" (the download button hides for it, as the
     * downloader only handles direct and DASH files).
     */
    fun streamToVideoFile(
        stream: ExtensionStreamItem,
        season: Int,
        episode: Int,
    ): VideoFile {
        val headers = LinkedHashMap<String, String>(stream.headers)
        if (stream.referer.isNotBlank() &&
            headers.keys.none { it.equals("Referer", ignoreCase = true) }
        ) {
            headers["Referer"] = stream.referer
        }
        // CloudStream's Qualities.Unknown is the sentinel 400, not a
        // real height: Anime3rb never sets a numeric quality and
        // carries it in the link name ("Anime3rb 1080p"), exactly how
        // CloudStream's own picker shows it. Treating 400 as a height
        // collapsed its three links into one "400p" row here.
        val resolution = when {
            stream.quality > 0 && stream.quality != UNKNOWN_QUALITY ->
                stream.quality
            else -> Regex("""(\d{3,4})\s*p""", RegexOption.IGNORE_CASE)
                .find(stream.name)?.groupValues?.get(1)?.toIntOrNull()
                ?.takeIf { it != UNKNOWN_QUALITY } ?: 0
        }
        val lowerUrl = stream.url.lowercase()
        val streamType = when {
            stream.isM3u8 || lowerUrl.contains(".m3u8") -> "hls"
            stream.isDash || lowerUrl.contains(".mpd") -> "dash"
            else -> "mp4"
        }
        return VideoFile(
            url = stream.url,
            resolution = resolution,
            size = 0L,
            sizeString = stream.name.trim(),
            season = season,
            episode = episode,
            resourceId = "ext:${stream.source}:${stream.name}",
            subtitlesAvailable = false,
            hasArabicSubtitle = false,
            arabicSubtitleUrl = null,
            allSubtitles = emptyList(),
            codec = null,
            duration = 0,
            sourceUrl = stream.url,
            streamType = streamType,
            cookie = null,
            headers = headers.ifEmpty { null },
        )
    }

    /** CloudStream Qualities.Unknown value; a sentinel, never a height. */
    const val UNKNOWN_QUALITY: Int = 400

    /** Whether this provider's episodes are shown reversed, per viewer. */
    fun episodesReversed(context: Context, providerName: String): Boolean =
        AriaPrefs.get(context).getBoolean(
            PrefsKeys.EXTENSION_EPISODES_REVERSED_PREFIX + providerName, false
        )

    fun setEpisodesReversed(context: Context, providerName: String, reversed: Boolean) {
        AriaPrefs.get(context).edit()
            .putBoolean(
                PrefsKeys.EXTENSION_EPISODES_REVERSED_PREFIX + providerName, reversed
            )
            .apply()
    }

    /**
     * The name a provider is shown by: the extension's own name,
     * unless the extension registers several providers, in which
     * case the provider name is the only one that tells them apart.
     */
    fun labelFor(
        provider: ExtensionProviderInfo,
        providers: List<ExtensionProviderInfo>,
        installed: List<InstalledExtension>,
    ): String {
        val siblings = providers.count {
            it.extensionInternalName == provider.extensionInternalName
        }
        return if (siblings > 1) provider.providerName
        else installed.firstOrNull {
            it.internalName == provider.extensionInternalName
        }?.name ?: provider.providerName
    }

    /** Download-row source value carrying the extension's own label. */
    fun downloadSourceFor(label: String): String =
        "ext:" + label.trim().ifBlank { "إضافة" }

    fun downloadLabelFor(source: String): String? =
        source.removePrefix("ext:").takeIf { source.startsWith("ext:") && it.isNotBlank() }

    // ---------------------------------------------------------------- errors

    /** One plain Arabic line for an extension failure; raw text stays in Log. */
    fun errorMessage(error: Throwable?): String {
        val extensionError = error as? ExtensionException
            ?: return com.aria.stream.utils.userMessageFor(
                error, "تعذر إكمال العملية، حاول مرة أخرى"
            )
        return when (extensionError.kind) {
            ExtensionErrorKind.InvalidInput ->
                "هذا ليس رمز مستودع ولا رابطًا صالحًا، جرّب رمزًا مثل arb أو رابط المستودع"
            ExtensionErrorKind.Network ->
                "تعذر الاتصال، تحقق من الشبكة وحاول مرة أخرى"
            ExtensionErrorKind.InvalidRepository ->
                "هذا المستودع غير صالح أو الرمز غير موجود"
            ExtensionErrorKind.HashMismatch ->
                "الملف المنزّل لا يطابق بصمة المستودع، لذا لم يُثبَّت"
            ExtensionErrorKind.RequiresResources ->
                "تحتاج هذه الإضافة إلى موارد مدمجة لا يدعمها التطبيق بعد"
            ExtensionErrorKind.InvalidPackage ->
                "ملف الإضافة غير صالح"
            ExtensionErrorKind.LoadFailed ->
                "تم تنزيل الإضافة لكنها لم تعمل، فعُطّلت"
            ExtensionErrorKind.ProviderFailed -> providerFailureMessage(extensionError)
            ExtensionErrorKind.NotFound ->
                "هذه الإضافة غير متاحة حاليًا"
            ExtensionErrorKind.Disabled ->
                "هذه الإضافة معطّلة"
        }
    }

    /**
     * The actual reason a provider call failed, in one Arabic line.
     * A generic line hid a missing host method behind every search
     * failure once; never again.
     */
    private fun providerFailureMessage(error: ExtensionException): String {
        val cause = generateSequence(error.cause) { it.cause }.lastOrNull()
        val detail = cause?.message?.takeIf { it.isNotBlank() }
        return when (cause) {
            is NoSuchMethodError, is NoClassDefFoundError, is AbstractMethodError ->
                "تحتاج الإضافة إلى شيء غير موجود في طبقة التوافق: " +
                    (detail ?: cause.javaClass.simpleName)
            is java.net.UnknownHostException ->
                "تعذر الوصول للموقع، تحقق من الشبكة وحاول مرة أخرى"
            is java.net.SocketTimeoutException, is java.net.ConnectException ->
                "لم يردّ الموقع في الوقت المناسب، حاول مرة أخرى"
            is javax.net.ssl.SSLException ->
                "مشكلة في اتصال الموقع الآمن (SSL)"
            is NotImplementedError ->
                "لا تدعم هذه الإضافة هذه العملية"
            is com.lagradost.cloudstream3.ErrorLoadingException ->
                detail ?: "تعذّر على الإضافة تحميل النتيجة"
            else -> when {
                detail == null -> "تعذّر على الإضافة جلب النتيجة، حاول مرة أخرى"
                detail.contains("cloudflare", ignoreCase = true) ||
                    detail.contains("challenge", ignoreCase = true) ->
                    "الموقع محجوب على شبكتك حاليًا (Cloudflare)"
                detail.contains("timed out", ignoreCase = true) ->
                    "استغرقت الإضافة وقتًا طويلًا، حاول مرة أخرى"
                else -> "تعذّر على الإضافة جلب النتيجة: $detail"
            }
        }
    }
}
