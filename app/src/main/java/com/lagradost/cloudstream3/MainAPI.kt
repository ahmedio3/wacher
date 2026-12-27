package com.lagradost.cloudstream3

import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.json.JsonMapper
import com.fasterxml.jackson.module.kotlin.kotlinModule
import com.lagradost.cloudstream3.syncproviders.SyncIdName
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import com.lagradost.cloudstream3.utils.ExtractorLink
import kotlinx.serialization.json.Json
import okhttp3.Interceptor
import java.util.Collections

@MustBeDocumented
@Retention(AnnotationRetention.BINARY)
@RequiresOptIn(
    message = "This API is only available on prerelease builds.",
    level = RequiresOptIn.Level.ERROR
)
annotation class Prerelease

@Retention(AnnotationRetention.BINARY)
@RequiresOptIn(
    message = "This API is internal and should not be used by extensions.",
    level = RequiresOptIn.Level.ERROR
)
annotation class InternalAPI

@Retention(AnnotationRetention.BINARY)
@RequiresOptIn(
    message = "Only use this if you need to bypass SSL certificate checks.",
    level = RequiresOptIn.Level.WARNING
)
annotation class UnsafeSSL

@InternalAPI
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
annotation class SkipSerializationTest

const val AllLanguagesName = "universal"

const val USER_AGENT =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/149.0.0.0 Safari/537.36"

class ErrorLoadingException(message: String? = null) : Exception(message)

const val PROVIDER_STATUS_KEY = "PROVIDER_STATUS_KEY"
const val PROVIDER_STATUS_BETA_ONLY = 3
const val PROVIDER_STATUS_SLOW = 2
const val PROVIDER_STATUS_OK = 1
const val PROVIDER_STATUS_DOWN = 0

val json = Json {
    encodeDefaults = true
    explicitNulls = false
    ignoreUnknownKeys = true
}

val mapper: JsonMapper = JsonMapper.builder()
    .addModule(kotlinModule())
    .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
    .build()

/** Registry of every provider currently loaded from extensions. */
object APIHolder {
    val unixTimeMS: Long get() = System.currentTimeMillis()
    val unixTime: Long get() = unixTimeMS / 1000L

    val allProviders: MutableList<MainAPI> =
        Collections.synchronizedList(mutableListOf<MainAPI>())

    var apis: List<MainAPI> = emptyList()
    var apiMap: Map<String, Int>? = null

    fun initAll() {
        synchronized(allProviders) {
            for (api in allProviders) runCatching { api.init() }
        }
        apiMap = null
    }

    fun String.capitalize(): String =
        replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }

    fun addPluginMapping(plugin: MainAPI) {
        synchronized(allProviders) {
            if (plugin !in apis) apis = apis + plugin
            apiMap = apis.mapIndexed { index, api -> api.name to index }.toMap()
        }
    }

    fun removePluginMapping(plugin: MainAPI) {
        synchronized(allProviders) {
            apis = apis.filter { it !== plugin }
            apiMap = apis.mapIndexed { index, api -> api.name to index }.toMap()
        }
    }

    fun getApiFromNameNull(apiName: String?): MainAPI? {
        if (apiName == null) return null
        synchronized(allProviders) {
            val map = apiMap
            if (map != null) map[apiName]?.let { return apis.getOrNull(it) }
            return allProviders.firstOrNull { it.name == apiName }
        }
    }

    fun getApiFromUrlNull(url: String?): MainAPI? {
        if (url == null) return null
        synchronized(allProviders) {
            return allProviders.firstOrNull {
                it.mainUrl.isNotBlank() && it.mainUrl != "NONE" && url.startsWith(it.mainUrl)
            }
        }
    }

    suspend fun getTracker(
        titles: List<String>,
        types: Set<TrackerType>?,
        year: Int?,
    ): Tracker? = getTracker(titles, types, year, false)

    /**
     * AniList tracking is not wired up in this host yet; extensions that
     * ask simply get no tracker instead of a crash.
     */
    @Suppress("UNUSED_PARAMETER")
    suspend fun getTracker(
        titles: List<String>,
        types: Set<TrackerType>?,
        year: Int?,
        lessAccurate: Boolean,
    ): Tracker? = null
}

data class MainPageData(
    val name: String,
    val data: String,
    val horizontalImages: Boolean = false,
)

data class MainPageRequest(
    val name: String,
    val data: String,
    val horizontalImages: Boolean,
)

fun mainPage(url: String, name: String, horizontalImages: Boolean = false): MainPageData =
    MainPageData(name = name, data = url, horizontalImages = horizontalImages)

fun mainPageOf(vararg elements: MainPageData): List<MainPageData> = elements.toList()

fun mainPageOf(vararg elements: Pair<String, String>): List<MainPageData> =
    elements.map { (url, name) -> MainPageData(name = name, data = url) }

fun newHomePageResponse(
    name: String,
    list: List<SearchResponse>,
    hasNext: Boolean? = null,
): HomePageResponse =
    HomePageResponse(listOf(HomePageList(name, list)), hasNext ?: list.isNotEmpty())

fun newHomePageResponse(
    data: MainPageRequest,
    list: List<SearchResponse>,
    hasNext: Boolean? = null,
): HomePageResponse = HomePageResponse(
    listOf(HomePageList(data.name, list, data.horizontalImages)),
    hasNext ?: list.isNotEmpty()
)

fun newHomePageResponse(list: HomePageList, hasNext: Boolean? = null): HomePageResponse =
    HomePageResponse(listOf(list), hasNext ?: list.list.isNotEmpty())

fun newHomePageResponse(list: List<HomePageList>, hasNext: Boolean? = null): HomePageResponse =
    HomePageResponse(list, hasNext ?: list.any { it.list.isNotEmpty() })

fun newSearchResponseList(
    list: List<SearchResponse>,
    hasNext: Boolean? = null,
): SearchResponseList = SearchResponseList(list, hasNext ?: list.isNotEmpty())

fun List<SearchResponse>.toNewSearchResponseList(hasNext: Boolean? = null): SearchResponseList =
    newSearchResponseList(this, hasNext)

/**
 * One content provider from an extension. Extensions subclass this and
 * override the calls they support; the host only ever calls them inside
 * its own error isolation, never directly from the UI.
 */
abstract class MainAPI {
    companion object {
        var overrideData: HashMap<String, ProvidersInfoJson>? = null
        var settingsForProvider: SettingsJson = SettingsJson()
    }

    fun init() {
        overrideData?.get(this::class.simpleName)?.let { overrideWithNewData(it) }
    }

    fun overrideWithNewData(data: ProvidersInfoJson) {
        if (!canBeOverridden) return
        name = data.name
        if (data.url.isNotBlank() && data.url != "NONE") mainUrl = data.url
        storedCredentials = data.credentials
    }

    open var name = "NONE"
    open var mainUrl = "NONE"
    open var storedCredentials: String? = null
    open var canBeOverridden: Boolean = true
    open var sequentialMainPage: Boolean = false
    open var sequentialMainPageDelay: Long = 0L
    open var sequentialMainPageScrollDelay: Long = 0L
    var lastHomepageRequest: Long = 0L
    open var lang = "en"
    open val instantLinkLoading = false
    open val hasChromecastSupport = true
    open val hasDownloadSupport = true
    open val usesWebView = false
    var sourcePlugin: String? = null
    open val hasMainPage = false
    open val hasQuickSearch = false
    open val loadLinksTimeoutMs: Long? = null
    open val getMainPageTimeoutMs: Long? = null
    open val searchTimeoutMs: Long? = null
    open val quickSearchTimeoutMs: Long? = null
    open val loadTimeoutMs: Long? = null
    open val supportedSyncNames = setOf<SyncIdName>()
    open val supportedTypes = setOf(
        TvType.Movie,
        TvType.TvSeries,
        TvType.Cartoon,
        TvType.Anime,
        TvType.OVA,
    )
    open val vpnStatus = VPNStatus.None
    open val providerType = ProviderType.DirectProvider
    open val mainPage = listOf(MainPageData("", "", false))

    open suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse? {
        throw NotImplementedError()
    }

    open suspend fun search(query: String, page: Int): SearchResponseList? {
        val results = search(query) ?: return null
        return newSearchResponseList(results, false)
    }

    open suspend fun search(query: String): List<SearchResponse>? {
        throw NotImplementedError()
    }

    open suspend fun quickSearch(query: String): List<SearchResponse>? {
        throw NotImplementedError()
    }

    open suspend fun load(url: String): LoadResponse? {
        throw NotImplementedError()
    }

    open suspend fun extractorVerifierJob(extractorData: String?) {
        throw NotImplementedError()
    }

    open suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
    ): Boolean {
        throw NotImplementedError()
    }

    open fun getVideoInterceptor(extractorLink: ExtractorLink): Interceptor? = null

    open suspend fun getLoadUrl(name: SyncIdName, id: String): String? = null
}

fun base64Decode(string: String): String =
    // UTF-8, as in CloudStream: a Latin-1 reading mangles every
    // non-ASCII title or token an extension decodes.
    String(base64DecodeArray(string), Charsets.UTF_8)

@OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
fun base64DecodeArray(string: String): ByteArray {
    // Extensions hand over urlsafe alphabets and missing padding;
    // normalize both instead of throwing on a readable payload.
    val cleaned = string.trim()
        .replace('-', '+').replace('_', '/')
        .filterNot { it.isWhitespace() }
    val padded = cleaned + "=".repeat((4 - cleaned.length % 4) % 4)
    return kotlin.io.encoding.Base64.decode(padded)
}

@OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
fun base64Encode(array: ByteArray): String =
    kotlin.io.encoding.Base64.encode(array)

fun MainAPI.fixUrlNull(url: String?): String? =
    if (url.isNullOrEmpty()) null else fixUrl(url)

fun MainAPI.fixUrl(url: String): String {
    if (url.startsWith("http") || url.startsWith("{\"") || url.startsWith("[")) return url
    if (url.isEmpty()) return ""
    if (url.startsWith("//")) return "https:$url"
    return if (url.startsWith('/')) mainUrl + url else "$mainUrl/$url"
}

fun sortUrls(urls: Set<ExtractorLink>): List<ExtractorLink> =
    urls.sortedBy { -it.quality }

fun capitalizeString(str: String): String = capitalizeStringNullable(str) ?: str

fun capitalizeStringNullable(str: String?): String? {
    if (str == null) return null
    return runCatching { str.replaceFirstChar(Char::titlecase) }.getOrDefault(str)
}

fun fixTitle(str: String): String =
    str.split(" ").joinToString(" ") { part ->
        part.lowercase().replaceFirstChar(Char::titlecase)
    }

fun imdbUrlToId(url: String): String? =
    Regex("/title/(tt[0-9]*)").find(url)?.groupValues?.get(1)
        ?: Regex("tt[0-9]{5,}").find(url)?.groupValues?.get(0)

fun imdbUrlToIdNullable(url: String?): String? =
    if (url == null) null else imdbUrlToId(url)

fun TvType.isMovieType(): Boolean = when (this) {
    TvType.AnimeMovie, TvType.Live, TvType.Movie, TvType.Torrent, TvType.Video -> true
    else -> false
}

fun TvType.isAudioType(): Boolean = when (this) {
    TvType.Audio, TvType.AudioBook, TvType.Music, TvType.Podcast -> true
    else -> false
}

fun TvType.isLiveStream(): Boolean = this == TvType.Live

fun TvType.isAnimeOp(): Boolean = this == TvType.Anime || this == TvType.OVA

fun getQualityFromString(string: String?): SearchQuality? {
    val check = (string ?: return null).trim().lowercase().replace(" ", "")
    return when (check) {
        "cam" -> SearchQuality.Cam
        "camrip", "rip" -> SearchQuality.CamRip
        "hdcam", "hdtc", "hdts" -> SearchQuality.HdCam
        "highquality", "hq" -> SearchQuality.HQ
        "highdefinition", "hdrip", "hd", "hdtv", "fhd" -> SearchQuality.HD
        "telecine", "tc" -> SearchQuality.Telecine
        "telesync", "ts" -> SearchQuality.Telesync
        "dvd", "dvdrip", "dvdscr" -> SearchQuality.DVD
        "blueray", "bluray", "blu", "br", "blue" -> SearchQuality.BlueRay
        "standard", "sd" -> SearchQuality.SD
        "4k" -> SearchQuality.FourK
        "uhd" -> SearchQuality.UHD
        "wp", "workprint" -> SearchQuality.WorkPrint
        "webrip", "webdl", "web" -> SearchQuality.WebRip
        "hdr" -> SearchQuality.HDR
        "sdr" -> SearchQuality.SDR
        else -> null
    }
}

fun MainAPI.updateUrl(url: String): String = runCatching {
    val original = java.net.URI(url)
    val updated = java.net.URI(mainUrl)
    java.net.URI(
        updated.scheme, updated.userInfo, updated.host, updated.port,
        original.path, original.query, original.fragment
    ).toString()
}.getOrDefault(url)

fun MainAPI.newAnimeSearchResponse(
    name: String,
    url: String,
    type: TvType = TvType.Anime,
    fix: Boolean = true,
    initializer: AnimeSearchResponse.() -> Unit = { },
): AnimeSearchResponse {
    val builder = AnimeSearchResponse(name, if (fix) fixUrl(url) else url, this.name, type)
    builder.initializer()
    return builder
}

fun MainAPI.newMovieSearchResponse(
    name: String,
    url: String,
    type: TvType = TvType.Movie,
    fix: Boolean = true,
    initializer: MovieSearchResponse.() -> Unit = { },
): MovieSearchResponse {
    val builder = MovieSearchResponse(name, if (fix) fixUrl(url) else url, this.name, type)
    builder.initializer()
    return builder
}

fun MainAPI.newTvSeriesSearchResponse(
    name: String,
    url: String,
    type: TvType = TvType.TvSeries,
    fix: Boolean = true,
    initializer: TvSeriesSearchResponse.() -> Unit = { },
): TvSeriesSearchResponse {
    val builder = TvSeriesSearchResponse(name, if (fix) fixUrl(url) else url, this.name, type)
    builder.initializer()
    return builder
}

fun MainAPI.newLiveSearchResponse(
    name: String,
    url: String,
    type: TvType = TvType.Live,
    fix: Boolean = true,
    initializer: LiveSearchResponse.() -> Unit = { },
): LiveSearchResponse {
    val builder = LiveSearchResponse(name, if (fix) fixUrl(url) else url, this.name, type)
    builder.initializer()
    return builder
}

fun MainAPI.newTorrentSearchResponse(
    name: String,
    url: String,
    type: TvType = TvType.Torrent,
    fix: Boolean = true,
    initializer: TorrentSearchResponse.() -> Unit = { },
): TorrentSearchResponse {
    val builder = TorrentSearchResponse(
        name = name,
        url = if (fix) fixUrl(url) else url,
        apiName = this.name,
        type = type,
        posterUrl = null,
    )
    builder.initializer()
    return builder
}

fun SearchResponse.addQuality(quality: String) {
    this.quality = getQualityFromString(quality)
}

fun SearchResponse.addPoster(url: String?, headers: Map<String, String>? = null) {
    posterUrl = url
    posterHeaders = headers
}

fun LoadResponse.addPoster(url: String?, headers: Map<String, String>? = null) {
    posterUrl = url
    posterHeaders = headers
}

fun AnimeSearchResponse.addDubStatus(status: DubStatus, episodes: Int? = null) {
    dubStatus = dubStatus?.also { it.add(status) } ?: mutableSetOf(status)
    if (type?.isMovieType() != true && episodes != null && episodes > 0) {
        this.episodes[status] = episodes
    }
}

fun AnimeSearchResponse.addDubStatus(isDub: Boolean, episodes: Int? = null) {
    addDubStatus(if (isDub) DubStatus.Dubbed else DubStatus.Subbed, episodes)
}

fun AnimeSearchResponse.addDub(episodes: Int?) {
    if (episodes == null || episodes <= 0) return
    addDubStatus(DubStatus.Dubbed, episodes)
}

fun AnimeSearchResponse.addSub(episodes: Int?) {
    if (episodes == null || episodes <= 0) return
    addDubStatus(DubStatus.Subbed, episodes)
}

fun AnimeSearchResponse.addDubStatus(
    dubExist: Boolean,
    subExist: Boolean,
    dubEpisodes: Int? = null,
    subEpisodes: Int? = null,
) {
    if (dubExist) addDubStatus(DubStatus.Dubbed, dubEpisodes)
    if (subExist) addDubStatus(DubStatus.Subbed, subEpisodes)
}

fun AnimeSearchResponse.addDubStatus(status: String, episodes: Int? = null) {
    if (status.contains("(dub)", ignoreCase = true)) {
        addDubStatus(DubStatus.Dubbed, episodes)
    } else if (status.contains("(sub)", ignoreCase = true)) {
        addDubStatus(DubStatus.Subbed, episodes)
    }
}

@JvmName("addSeasonNamesString")
fun EpisodeResponse.addSeasonNames(names: List<String>) {
    seasonNames = if (names.isEmpty()) null
    else names.mapIndexed { index, s -> SeasonData(season = index + 1, name = s) }
}

@JvmName("addSeasonNamesSeasonData")
fun EpisodeResponse.addSeasonNames(names: List<SeasonData>) {
    seasonNames = names.ifEmpty { null }
}

suspend fun MainAPI.newTvSeriesLoadResponse(
    name: String,
    url: String,
    type: TvType,
    episodes: List<Episode>,
    initializer: suspend TvSeriesLoadResponse.() -> Unit = { },
): TvSeriesLoadResponse {
    val builder = TvSeriesLoadResponse(
        name = name,
        url = url,
        apiName = this.name,
        type = type,
        episodes = episodes,
        comingSoon = episodes.isEmpty(),
    )
    builder.initializer()
    return builder
}

suspend fun MainAPI.newAnimeLoadResponse(
    name: String,
    url: String,
    type: TvType,
    comingSoonIfNone: Boolean = true,
    initializer: suspend AnimeLoadResponse.() -> Unit = { },
): AnimeLoadResponse {
    val builder = AnimeLoadResponse(name = name, url = url, apiName = this.name, type = type)
    builder.initializer()
    if (comingSoonIfNone) {
        builder.comingSoon = builder.episodes.values.all { it.isEmpty() }
    }
    return builder
}

suspend fun <T> MainAPI.newMovieLoadResponse(
    name: String,
    url: String,
    type: TvType,
    data: T?,
    initializer: suspend MovieLoadResponse.() -> Unit = { },
): MovieLoadResponse {
    if (data is String) return newMovieLoadResponse(name, url, type, data, initializer)
    val dataUrl = data?.toJson() ?: ""
    val builder = MovieLoadResponse(
        name = name, url = url, apiName = this.name, type = type,
        dataUrl = dataUrl, comingSoon = dataUrl.isBlank(),
    )
    builder.initializer()
    return builder
}

suspend fun MainAPI.newMovieLoadResponse(
    name: String,
    url: String,
    type: TvType,
    dataUrl: String,
    initializer: suspend MovieLoadResponse.() -> Unit = { },
): MovieLoadResponse {
    val builder = MovieLoadResponse(
        name = name, url = url, apiName = this.name, type = type,
        dataUrl = dataUrl, comingSoon = dataUrl.isBlank(),
    )
    builder.initializer()
    return builder
}

suspend fun MainAPI.newLiveStreamLoadResponse(
    name: String,
    url: String,
    dataUrl: String,
    initializer: suspend LiveStreamLoadResponse.() -> Unit = { },
): LiveStreamLoadResponse {
    val builder = LiveStreamLoadResponse(
        name = name, url = url, apiName = this.name,
        dataUrl = dataUrl, comingSoon = dataUrl.isBlank(),
    )
    builder.initializer()
    return builder
}

suspend fun MainAPI.newTorrentLoadResponse(
    name: String,
    url: String,
    magnet: String? = null,
    torrent: String? = null,
    initializer: suspend TorrentLoadResponse.() -> Unit = { },
): TorrentLoadResponse {
    val builder = TorrentLoadResponse(
        name = name, url = url, apiName = this.name,
        magnet = magnet, torrent = torrent, plot = null,
        comingSoon = magnet.isNullOrBlank() && torrent.isNullOrBlank(),
    )
    builder.initializer()
    return builder
}

fun MainAPI.newEpisode(
    url: String,
    initializer: Episode.() -> Unit = { },
    fix: Boolean = true,
): Episode {
    val builder = Episode(data = if (fix) fixUrl(url) else url)
    builder.initializer()
    return builder
}

fun <T> MainAPI.newEpisode(
    data: T,
    initializer: Episode.() -> Unit = { },
): Episode {
    if (data is String) return newEpisode(url = data, initializer = initializer)
    val builder = Episode(
        data = data?.toJson() ?: throw ErrorLoadingException("invalid newEpisode")
    )
    builder.initializer()
    return builder
}

fun Episode.addDate(date: String?, format: String = "yyyy-MM-dd") {
    if (date.isNullOrBlank()) return
    val trimmed = date.trim()
    this.date = runCatching {
        // ISO instant first, then the caller's format, then its date part.
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            format,
        )
        for (pattern in patterns) {
            val parsed = runCatching {
                java.text.SimpleDateFormat(pattern, java.util.Locale.US).apply {
                    isLenient = false
                }.parse(trimmed)
            }.getOrNull()
            if (parsed != null) return@runCatching parsed.time
        }
        java.text.SimpleDateFormat(format, java.util.Locale.US).apply {
            isLenient = false
        }.parse(trimmed.take(format.length))?.time
    }.getOrNull()
}

fun Episode.addDate(date: java.util.Date?) {
    this.date = date?.time
}

fun getDurationFromString(input: String?): Int? {
    val clean = input?.trim()?.replace(" ", "") ?: return null
    Regex("""(\d+)\s*(hr|hour|min|sec)""").findAll(input).let { values ->
        var seconds = 0
        for (match in values) {
            val time = match.groupValues[1].toIntOrNull() ?: continue
            seconds += when (match.groupValues[2]) {
                "hr", "hour" -> time * 3600
                "min" -> time * 60
                "sec" -> time
                else -> 0
            }
        }
        if (seconds > 0) return seconds / 60
    }
    Regex("""([0-9]*)h.*?([0-9]*)m""").find(clean)?.groupValues?.let { values ->
        val hours = values.getOrNull(1)?.toIntOrNull()
        val minutes = values.getOrNull(2)?.toIntOrNull()
        if (hours != null && minutes != null) return hours * 60 + minutes
    }
    Regex("""([0-9]*)m""").find(clean)?.groupValues?.let { values ->
        values.getOrNull(1)?.toIntOrNull()?.let { return it }
    }
    return null
}

fun LoadResponse?.isEpisodeBased(): Boolean =
    this is EpisodeResponse && type.isEpisodeBased()

fun LoadResponse?.isAnimeBased(): Boolean =
    this != null && (type == TvType.Anime || type == TvType.OVA)

fun TvType?.isEpisodeBased(): Boolean = when (this) {
    TvType.Anime, TvType.AsianDrama, TvType.Cartoon, TvType.TvSeries -> true
    else -> false
}

fun fetchUrls(text: String?): List<String> {
    if (text.isNullOrEmpty()) return emptyList()
    val regex = Regex("""(https?://(www\.)?[-a-zA-Z0-9@:%._+~#=]{1,256}\.[a-zA-Z0-9()]{1,6}\b([-a-zA-Z0-9()@:%_+.~#?&/=]*))""")
    return regex.findAll(text).map { it.value.trim().removeSurrounding("\"") }.toList()
}

fun isUpcoming(dateString: String?): Boolean {
    if (dateString.isNullOrBlank()) return false
    return runCatching {
        val parsed = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).apply {
            isLenient = false
        }.parse(dateString.trim().take(10)) ?: return false
        parsed.time > System.currentTimeMillis()
    }.getOrDefault(false)
}

fun String?.toRatingInt(): Int? =
    this?.replace(" ", "")?.trim()?.toDoubleOrNull()
        ?.let { kotlin.math.abs(it) }?.times(1000f)?.toInt()


/** Adds episodes under one dub status, merging with what is already there. */
fun AnimeLoadResponse.addEpisodes(
    status: DubStatus,
    newEpisodes: List<Episode>,
) {
    val existing = episodes[status].orEmpty()
    episodes = episodes.toMutableMap().apply {
        put(status, existing + newEpisodes)
    }
}

suspend fun newSubtitleFile(
    lang: String,
    url: String,
    initializer: suspend SubtitleFile.() -> Unit = { },
): SubtitleFile {
    val builder = SubtitleFile(lang, url, null)
    builder.initializer()
    return builder
}
