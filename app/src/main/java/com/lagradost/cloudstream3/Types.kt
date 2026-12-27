package com.lagradost.cloudstream3

import com.fasterxml.jackson.annotation.JsonAutoDetect
import com.fasterxml.jackson.annotation.JsonProperty
import kotlin.math.absoluteValue
import kotlin.math.roundToInt

/*
 * Clean-room host interface for CloudStream extensions.
 *
 * These types exist so a downloaded .cs3 extension can link against the
 * same class names and signatures it was compiled against. Only the
 * public surface (names, parameter order, defaults) mirrors the upstream
 * API; every implementation here is written for ARIA.
 */

enum class ProviderType { MetaProvider, DirectProvider }

enum class VPNStatus { None, MightBeNeeded, Torrent }

enum class ShowStatus { Completed, Ongoing }

enum class DubStatus(val id: Int) {
    None(-1),
    Dubbed(1),
    Subbed(0),
}

enum class TvType(@Suppress("UNUSED_PARAMETER") value: Int?) {
    Movie(1),
    AnimeMovie(2),
    TvSeries(3),
    Cartoon(4),
    Anime(5),
    OVA(6),
    Torrent(7),
    Documentary(8),
    AsianDrama(9),
    Live(10),
    NSFW(11),
    Others(12),
    Music(13),
    AudioBook(14),
    CustomMedia(15),
    Audio(16),
    Podcast(17),
    Video(18),
}

enum class SearchQuality(@Suppress("UNUSED_PARAMETER") value: Int?) {
    Cam(1), CamRip(2), HdCam(3), Telesync(4), WorkPrint(5), Telecine(6),
    HQ(7), HD(8), HDR(9), BlueRay(10), DVD(11), SD(12), FourK(13),
    UHD(14), SDR(15), WebRip(16),
}

enum class ActorRole { Main, Supporting, Background }

enum class SimklSyncServices(val originalName: String) {
    Simkl("simkl"), Imdb("imdb"), Tmdb("tmdb"), AniList("anilist"), Mal("mal"),
}

/** A rating stored as a fraction of the maximum, scaled to [0, 10^9]. */
@JsonAutoDetect(fieldVisibility = JsonAutoDetect.Visibility.ANY)
class Score private constructor(
    @JsonProperty("data") private val data: Int,
) {
    override fun hashCode(): Int = data.hashCode()
    override fun equals(other: Any?): Boolean = other is Score && data == other.data

    fun toOld(): Int = toInt(10000)
    fun toByte(maxScore: Int): Byte = toLong(maxScore).toByte()
    fun toInt(maxScore: Int = 10): Int = toLong(maxScore).toInt()
    fun toLong(maxScore: Int = 10): Long = (data.toLong() * maxScore.toLong()) / MAX.toLong()
    fun toFloat(maxScore: Int = 10): Float = (data.toFloat() / MAX.toFloat()) * maxScore.toFloat()
    fun toDouble(maxScore: Int = 10): Double = (data.toDouble() / MAX.toDouble()) * maxScore.toDouble()

    override fun toString(): String = toString(10)

    fun toStringNull(
        minScore: Double,
        maxScore: Int,
        decimals: Int = 1,
        removeTrailingZeros: Boolean = true,
        decimalChar: Char = '.',
    ): String? {
        if (toDouble() < minScore) return null
        return toString(maxScore, decimals, removeTrailingZeros, decimalChar)
    }

    fun toString(
        maxScore: Int,
        decimals: Int = 1,
        removeTrailingZeros: Boolean = true,
        decimalChar: Char = '.',
    ): String {
        require(maxScore in 1..1000) { "maxScore out of range" }
        require(decimals in 0..MAX_ZEROS) { "decimals out of range" }
        val value = toDouble(maxScore)
        var text = String.format(java.util.Locale.US, "%.${decimals}f", value)
        if (removeTrailingZeros && text.contains('.')) {
            text = text.trimEnd('0').trimEnd('.')
        }
        return if (decimalChar == '.') text else text.replace('.', decimalChar)
    }

    companion object {
        const val MAX: Int = 1_000_000_000
        const val MIN: Int = 0
        const val MAX_ZEROS: Int = 9

        fun fromOld(value: Int?): Score? {
            if (value == null || value < 0 || value > 10000) return null
            return Score(value * 100_000)
        }

        fun from(value: Int?, maxScore: Int): Score? {
            if (value == null || value < 0 || value > maxScore) return null
            return Score((MAX / maxScore) * value)
        }

        fun from(value: Double?, maxScore: Int): Score? {
            if (value == null || value < 0.0 || value > maxScore) return null
            return Score(((MAX / maxScore).toDouble() * value).roundToInt())
        }

        fun from(value: Float?, maxScore: Int): Score? {
            if (value == null || value < 0.0f || value > maxScore) return null
            return Score(((MAX / maxScore).toFloat() * value).roundToInt())
        }

        fun from(value: String?, maxScore: Int): Score? =
            from(value?.trim()?.toDoubleOrNull()?.absoluteValue, maxScore)

        fun from5(value: Int?): Score? = from(value, 5)
        fun from10(value: Int?): Score? = from(value, 10)
        fun from100(value: Int?): Score? = from(value, 100)
        fun from5(value: Double?): Score? = from(value, 5)
        fun from10(value: Double?): Score? = from(value, 10)
        fun from100(value: Double?): Score? = from(value, 100)
        fun from5(value: Float?): Score? = from(value, 5)
        fun from10(value: Float?): Score? = from(value, 10)
        fun from100(value: Float?): Score? = from(value, 100)
        fun from5(value: String?): Score? = from(value, 5)
        fun from10(value: String?): Score? = from(value, 10)
        fun from100(value: String?): Score? = from(value, 100)
    }
}

data class SubtitleFile(
    var lang: String,
    var url: String,
    var headers: Map<String, String>? = null,
) {
    constructor(lang: String, url: String) : this(lang, url, null)

    val langTag: String?
        get() {
            // Extensions label Arabic many ways ("ara", "ar-EG",
            // "Arabic (Egypt)", "عربي"); all of them must read as "ar"
            // or the player's Arabic-first pick misses the subtitle.
            val normalized = lang.trim().lowercase()
            return when {
                normalized.contains("arab") || normalized.contains("عرب") ||
                    normalized == "ar" || normalized == "ara" ||
                    normalized.startsWith("ar-") || normalized.startsWith("ar_") -> "ar"
                normalized.contains("english") || normalized == "en" ||
                    normalized == "eng" || normalized.startsWith("en-") ||
                    normalized.startsWith("en_") -> "en"
                else -> normalized.takeIf { it.length in 2..5 }
            }
        }
}

data class AudioFile(
    @JsonProperty("url") var url: String,
    @JsonProperty("headers") var headers: Map<String, String>? = null,
)

suspend fun newAudioFile(
    url: String,
    initializer: suspend AudioFile.() -> Unit = { },
): AudioFile {
    val builder = AudioFile(url)
    builder.initializer()
    return builder
}

data class HomePageResponse(
    val items: List<HomePageList>,
    val hasNext: Boolean = false,
)

data class HomePageList(
    val name: String,
    var list: List<SearchResponse>,
    val isHorizontalImages: Boolean = false,
)

data class SearchResponseList(
    val items: List<SearchResponse>,
    val hasNext: Boolean = false,
)

interface SearchResponse {
    val name: String
    val url: String
    val apiName: String
    var type: TvType?
    var posterUrl: String?
    var posterHeaders: Map<String, String>?
    var id: Int?
    var quality: SearchQuality?
    var score: Score?
}

data class Actor(
    val name: String,
    val image: String? = null,
)

data class ActorData(
    val actor: Actor,
    val role: ActorRole? = null,
    val roleString: String? = null,
    val voiceActor: Actor? = null,
)

data class AnimeSearchResponse(
    override val name: String,
    override val url: String,
    override val apiName: String,
    override var type: TvType? = null,
    override var posterUrl: String? = null,
    var year: Int? = null,
    var dubStatus: MutableSet<DubStatus>? = null,
    var otherName: String? = null,
    var episodes: MutableMap<DubStatus, Int> = mutableMapOf(),
    override var id: Int? = null,
    override var quality: SearchQuality? = null,
    override var posterHeaders: Map<String, String>? = null,
    override var score: Score? = null,
) : SearchResponse

data class MovieSearchResponse(
    override val name: String,
    override val url: String,
    override val apiName: String,
    override var type: TvType? = null,
    override var posterUrl: String? = null,
    var year: Int? = null,
    override var id: Int? = null,
    override var quality: SearchQuality? = null,
    override var posterHeaders: Map<String, String>? = null,
    override var score: Score? = null,
) : SearchResponse

data class TvSeriesSearchResponse(
    override val name: String,
    override val url: String,
    override val apiName: String,
    override var type: TvType? = null,
    override var posterUrl: String? = null,
    var year: Int? = null,
    var episodes: Int? = null,
    override var id: Int? = null,
    override var quality: SearchQuality? = null,
    override var posterHeaders: Map<String, String>? = null,
    override var score: Score? = null,
) : SearchResponse

data class LiveSearchResponse(
    override val name: String,
    override val url: String,
    override val apiName: String,
    override var type: TvType? = null,
    override var posterUrl: String? = null,
    override var id: Int? = null,
    override var quality: SearchQuality? = null,
    override var posterHeaders: Map<String, String>? = null,
    var lang: String? = null,
    override var score: Score? = null,
) : SearchResponse

data class TorrentSearchResponse(
    override val name: String,
    override val url: String,
    override val apiName: String,
    override var type: TvType?,
    override var posterUrl: String?,
    override var id: Int? = null,
    override var quality: SearchQuality? = null,
    override var posterHeaders: Map<String, String>? = null,
    override var score: Score? = null,
) : SearchResponse

data class TrailerData(
    val extractorUrl: String,
    val referer: String?,
    val raw: Boolean,
    val headers: Map<String, String> = mapOf(),
)

interface LoadResponse {
    var name: String
    var url: String
    var apiName: String
    var type: TvType
    var posterUrl: String?
    var year: Int?
    var plot: String?
    var score: Score?
    var tags: List<String>?
    var duration: Int?
    var trailers: MutableList<TrailerData>
    var recommendations: List<SearchResponse>?
    var actors: List<ActorData>?
    var comingSoon: Boolean
    var syncData: MutableMap<String, String>
    var posterHeaders: Map<String, String>?
    var backgroundPosterUrl: String?
    var logoUrl: String?
    var contentRating: String?
    var uniqueUrl: String

    var rating: Int?
        get() = score?.toOld()
        set(value) {
            score = Score.fromOld(value)
        }

    companion object {
        // The syncData keys extensions store tracker ids under. They must
        // stay distinct and non-blank: with every prefix empty, addMalId,
        // addAniListId and the rest all wrote the same "" key and each
        // overwrote the one before it.
        var malIdPrefix = "mal"
        var kitsuIdPrefix = "kitsu"
        var aniListIdPrefix = "anilist"
        var simklIdPrefix = "simkl"
        var imdbIdPrefix = "imdb"
        var isTrailersEnabled = true

        fun LoadResponse.isMovie(): Boolean =
            type.isMovieType() || this is MovieLoadResponse

        @JvmName("addActorNames")
        fun LoadResponse.addActors(actors: List<String>?) {
            this.actors = actors?.map { ActorData(Actor(it)) }
        }

        @JvmName("addActors")
        fun LoadResponse.addActors(actors: List<Pair<Actor, String?>>?) {
            this.actors = actors?.map { (actor, role) -> ActorData(actor, roleString = role) }
        }

        @JvmName("addActorsRole")
        fun LoadResponse.addActors(actors: List<Pair<Actor, ActorRole?>>?) {
            this.actors = actors?.map { (actor, role) -> ActorData(actor, role = role) }
        }

        @JvmName("addActorsOnly")
        fun LoadResponse.addActors(actors: List<Actor>?) {
            this.actors = actors?.map { ActorData(it) }
        }

        fun LoadResponse.getMalId(): String? = syncData[malIdPrefix]
        fun LoadResponse.getKitsuId(): String? = syncData[kitsuIdPrefix]
        fun LoadResponse.getAniListId(): String? = syncData[aniListIdPrefix]
        fun LoadResponse.getImdbId(): String? = syncData[imdbIdPrefix]

        fun LoadResponse.addMalId(id: Int?) {
            if (id != null) syncData[malIdPrefix] = id.toString()
        }

        fun LoadResponse.addKitsuId(id: Int?) {
            if (id != null) syncData[kitsuIdPrefix] = id.toString()
        }

        fun LoadResponse.addAniListId(id: Int?) {
            if (id != null) syncData[aniListIdPrefix] = id.toString()
        }

        fun LoadResponse.addSimklId(id: Int?) {
            if (id != null) syncData[simklIdPrefix] = id.toString()
        }

        fun LoadResponse.addImdbId(id: String?) {
            if (id != null) syncData[imdbIdPrefix] = id
        }

        fun LoadResponse.addImdbUrl(url: String?) = addImdbId(imdbUrlToIdNullable(url))

        @Suppress("UNUSED_PARAMETER")
        fun LoadResponse.addTraktId(id: String?) = Unit

        @Suppress("UNUSED_PARAMETER")
        fun LoadResponse.addKitsuId(id: String?) = Unit

        @Suppress("UNUSED_PARAMETER")
        fun LoadResponse.addTMDbId(id: String?) = Unit

        suspend fun LoadResponse.addTrailer(
            trailerUrl: String?,
            referer: String? = null,
            addRaw: Boolean = false,
        ) {
            if (!isTrailersEnabled || trailerUrl.isNullOrBlank()) return
            trailers.add(TrailerData(trailerUrl, referer, addRaw))
        }

        suspend fun LoadResponse.addTrailer(
            trailerUrl: String?,
            referer: String? = null,
            addRaw: Boolean = false,
            headers: Map<String, String> = mapOf(),
        ) {
            if (!isTrailersEnabled || trailerUrl.isNullOrBlank()) return
            trailers.add(TrailerData(trailerUrl, referer, addRaw, headers))
        }

        suspend fun LoadResponse.addTrailer(
            trailerUrls: List<String>?,
            referer: String? = null,
            addRaw: Boolean = false,
        ) {
            if (!isTrailersEnabled || trailerUrls == null) return
            trailers.addAll(
                trailerUrls.filter { it.isNotBlank() }
                    .map { TrailerData(it, referer, addRaw) }
            )
        }

        fun LoadResponse.addScore(score: String?, maxValue: Int = 10) {
            this.score = Score.from(score, maxValue)
        }

        fun LoadResponse.addScore(score: Score?) {
            this.score = score
        }

        fun LoadResponse.addRating(text: String?) {
            score = Score.from10(text)
        }

        fun LoadResponse.addRating(value: Int?) {
            score = Score.fromOld(value)
        }

        fun LoadResponse.addDuration(input: String?) {
            duration = getDurationFromString(input) ?: duration
        }
    }
}

data class NextAiring(
    val episode: Int,
    val unixTime: Long,
    val season: Int? = null,
)

data class SeasonData(
    @JsonProperty("season") val season: Int,
    @JsonProperty("name") val name: String? = null,
    @JsonProperty("displaySeason") val displaySeason: Int? = null,
)

interface EpisodeResponse {
    var showStatus: ShowStatus?
    var nextAiring: NextAiring?
    var seasonNames: List<SeasonData>?
    fun getLatestEpisodes(): Map<DubStatus, Int?>
    fun getTotalEpisodeIndex(episode: Int, season: Int): Int
}

data class Episode(
    var data: String,
    var name: String? = null,
    var season: Int? = null,
    var episode: Int? = null,
    var posterUrl: String? = null,
    var score: Score? = null,
    var description: String? = null,
    var date: Long? = null,
    var runTime: Int? = null,
) {
    var rating: Int?
        get() = score?.toInt(100)
        set(value) {
            score = Score.from(value, 100)
        }
}

interface IDownloadableMinimum {
    val url: String
    val referer: String
    val headers: Map<String, String>
}

data class TvSeriesLoadResponse(
    override var name: String,
    override var url: String,
    override var apiName: String,
    override var type: TvType,
    var episodes: List<Episode>,
    override var posterUrl: String? = null,
    override var year: Int? = null,
    override var plot: String? = null,
    override var showStatus: ShowStatus? = null,
    override var score: Score? = null,
    override var tags: List<String>? = null,
    override var duration: Int? = null,
    override var trailers: MutableList<TrailerData> = mutableListOf(),
    override var recommendations: List<SearchResponse>? = null,
    override var actors: List<ActorData>? = null,
    override var comingSoon: Boolean = false,
    override var syncData: MutableMap<String, String> = mutableMapOf(),
    override var posterHeaders: Map<String, String>? = null,
    override var nextAiring: NextAiring? = null,
    override var seasonNames: List<SeasonData>? = null,
    override var backgroundPosterUrl: String? = null,
    override var logoUrl: String? = null,
    override var contentRating: String? = null,
    override var uniqueUrl: String = url,
) : LoadResponse, EpisodeResponse {
    override fun getLatestEpisodes(): Map<DubStatus, Int?> {
        val maxSeason = episodes.mapNotNull { it.season }.maxOrNull()
        val max = episodes.filter { it.season == maxSeason }
            .mapNotNull { it.episode }.maxOrNull()
        return mapOf(DubStatus.None to max)
    }

    override fun getTotalEpisodeIndex(episode: Int, season: Int): Int {
        val display = seasonNames?.associate { it.season to it.displaySeason } ?: emptyMap()
        return episodes.count { ep ->
            val epSeason = display[ep.season] ?: ep.season ?: Int.MIN_VALUE
            epSeason in 1 until season
        } + episode
    }
}

data class AnimeLoadResponse(
    var engName: String? = null,
    var japName: String? = null,
    override var name: String,
    override var url: String,
    override var apiName: String,
    override var type: TvType,
    override var posterUrl: String? = null,
    override var year: Int? = null,
    var episodes: MutableMap<DubStatus, List<Episode>> = mutableMapOf(),
    override var showStatus: ShowStatus? = null,
    override var plot: String? = null,
    override var tags: List<String>? = null,
    var synonyms: List<String>? = null,
    override var score: Score? = null,
    override var duration: Int? = null,
    override var trailers: MutableList<TrailerData> = mutableListOf(),
    override var recommendations: List<SearchResponse>? = null,
    override var actors: List<ActorData>? = null,
    override var comingSoon: Boolean = false,
    override var syncData: MutableMap<String, String> = mutableMapOf(),
    override var posterHeaders: Map<String, String>? = null,
    override var nextAiring: NextAiring? = null,
    override var seasonNames: List<SeasonData>? = null,
    override var backgroundPosterUrl: String? = null,
    override var logoUrl: String? = null,
    override var contentRating: String? = null,
    override var uniqueUrl: String = url,
) : LoadResponse, EpisodeResponse {
    override fun getLatestEpisodes(): Map<DubStatus, Int?> =
        episodes.mapValues { (_, eps) ->
            val maxSeason = eps.mapNotNull { it.season }.maxOrNull()
            eps.filter { it.season == maxSeason }.mapNotNull { it.episode }.maxOrNull()
        }

    override fun getTotalEpisodeIndex(episode: Int, season: Int): Int {
        val display = seasonNames?.associate { it.season to it.displaySeason } ?: emptyMap()
        val before = episodes.values.maxOfOrNull { eps ->
            eps.count { ep ->
                val epSeason = display[ep.season] ?: ep.season ?: Int.MIN_VALUE
                epSeason in 1 until season
            }
        } ?: 0
        return before + episode
    }
}

fun AnimeLoadResponse.addEpisodes(status: DubStatus, episodes: List<Episode>?) {
    if (episodes.isNullOrEmpty()) return
    this.episodes[status] = (this.episodes[status] ?: emptyList()) + episodes
}

data class MovieLoadResponse(
    override var name: String,
    override var url: String,
    override var apiName: String,
    override var type: TvType,
    var dataUrl: String,
    override var posterUrl: String? = null,
    override var year: Int? = null,
    override var plot: String? = null,
    override var score: Score? = null,
    override var tags: List<String>? = null,
    override var duration: Int? = null,
    override var trailers: MutableList<TrailerData> = mutableListOf(),
    override var recommendations: List<SearchResponse>? = null,
    override var actors: List<ActorData>? = null,
    override var comingSoon: Boolean = false,
    override var syncData: MutableMap<String, String> = mutableMapOf(),
    override var posterHeaders: Map<String, String>? = null,
    override var backgroundPosterUrl: String? = null,
    override var logoUrl: String? = null,
    override var contentRating: String? = null,
    override var uniqueUrl: String = url,
) : LoadResponse

data class LiveStreamLoadResponse(
    override var name: String,
    override var url: String,
    override var apiName: String,
    var dataUrl: String,
    override var posterUrl: String? = null,
    override var year: Int? = null,
    override var plot: String? = null,
    override var type: TvType = TvType.Live,
    override var score: Score? = null,
    override var tags: List<String>? = null,
    override var duration: Int? = null,
    override var trailers: MutableList<TrailerData> = mutableListOf(),
    override var recommendations: List<SearchResponse>? = null,
    override var actors: List<ActorData>? = null,
    override var comingSoon: Boolean = false,
    override var syncData: MutableMap<String, String> = mutableMapOf(),
    override var posterHeaders: Map<String, String>? = null,
    override var backgroundPosterUrl: String? = null,
    override var logoUrl: String? = null,
    override var contentRating: String? = null,
    override var uniqueUrl: String = url,
) : LoadResponse

data class TorrentLoadResponse(
    override var name: String,
    override var url: String,
    override var apiName: String,
    var magnet: String?,
    var torrent: String?,
    override var plot: String?,
    override var type: TvType = TvType.Torrent,
    override var posterUrl: String? = null,
    override var year: Int? = null,
    override var score: Score? = null,
    override var tags: List<String>? = null,
    override var duration: Int? = null,
    override var trailers: MutableList<TrailerData> = mutableListOf(),
    override var recommendations: List<SearchResponse>? = null,
    override var actors: List<ActorData>? = null,
    override var comingSoon: Boolean = false,
    override var syncData: MutableMap<String, String> = mutableMapOf(),
    override var posterHeaders: Map<String, String>? = null,
    override var backgroundPosterUrl: String? = null,
    override var logoUrl: String? = null,
    override var contentRating: String? = null,
    override var uniqueUrl: String = url,
) : LoadResponse

data class Tracker(
    val malId: Int? = null,
    val kitsuId: String? = null,
    val aniId: String? = null,
    val image: String? = null,
    val cover: String? = null,
)

data class AniSearch(
    @JsonProperty("data") var data: Data? = Data(),
) {
    data class Data(
        @JsonProperty("Page") var page: Page? = Page(),
    ) {
        data class Page(
            @JsonProperty("media") var media: ArrayList<Media> = arrayListOf(),
        ) {
            data class Media(
                @JsonProperty("title") var title: Title? = null,
                @JsonProperty("id") var id: Int? = null,
                @JsonProperty("idMal") var idMal: Int? = null,
                @JsonProperty("seasonYear") var seasonYear: Int? = null,
                @JsonProperty("format") var format: String? = null,
                @JsonProperty("coverImage") var coverImage: CoverImage? = null,
                @JsonProperty("bannerImage") var bannerImage: String? = null,
            ) {
                data class CoverImage(
                    @JsonProperty("extraLarge") var extraLarge: String? = null,
                    @JsonProperty("large") var large: String? = null,
                )

                data class Title(
                    @JsonProperty("romaji") var romaji: String? = null,
                    @JsonProperty("english") var english: String? = null,
                ) {
                    fun isMatchingTitles(title: String?): Boolean =
                        title != null &&
                            (english.equals(title, true) || romaji.equals(title, true))
                }
            }
        }
    }
}

enum class TrackerType {
    MOVIE, TV, TV_SHORT, ONA, OVA, SPECIAL, MUSIC;

    companion object {
        fun getTypes(type: TvType): Set<TrackerType> = when (type) {
            TvType.Movie, TvType.AnimeMovie -> setOf(MOVIE)
            TvType.TvSeries -> setOf(TV, TV_SHORT)
            TvType.Anime -> setOf(TV, TV_SHORT, ONA, OVA)
            TvType.OVA -> setOf(OVA, SPECIAL, ONA)
            TvType.Others -> setOf(MUSIC)
            else -> emptySet()
        }
    }
}

data class ProvidersInfoJson(
    @JsonProperty("name") var name: String,
    @JsonProperty("url") var url: String,
    @JsonProperty("credentials") var credentials: String? = null,
    @JsonProperty("status") var status: Int,
)

data class SettingsJson(
    @JsonProperty("enableAdult") var enableAdult: Boolean = false,
)
