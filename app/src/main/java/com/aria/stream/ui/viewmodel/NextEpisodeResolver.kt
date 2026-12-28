package com.aria.stream.ui.viewmodel

import com.aria.stream.data.remote.TmdbSeasonDetails
import com.aria.stream.data.remote.moviebox.models.MovieBoxSeason
import com.aria.stream.extensions.ExtensionEpisodeItem
import com.aria.stream.extensions.ExtensionHost

/**
 * One season's real episode numbers. Numbers may skip (a source
 * listing [1, 2, 4] has no episode 3), so nothing here may assume
 * a contiguous 1..count range unless the source itself said so.
 */
internal data class SeasonEpisodes(
    val season: Int,
    val episodes: List<Int>
)

/** What follows the current episode, as far as the catalog knows. */
internal sealed interface NextEpisode {
    data class Found(val season: Int, val episode: Int) : NextEpisode

    /** The catalog is known complete past this point: nothing follows. */
    data object EndOfSeries : NextEpisode

    /** The catalog is missing or partial: do not guess an episode. */
    data object Unknown : NextEpisode
}

/**
 * The next episode after ([currentSeason], [currentEpisode]) in
 * [catalog], crossing into the first episode of the next season
 * that has any. Pure so it is unit-tested.
 *
 * [endKnown] is the caller's assertion that the catalog covers
 * everything after the current episode (an extension session or a
 * MovieBox season list, which only contain available episodes, or
 * TMDB saying no later season exists). Without it, finding nothing
 * later means [NextEpisode.Unknown], never the end: a partial
 * catalog must not delete a series from the shelf.
 *
 * Season 0 (specials) never crosses in either direction: playing a
 * special advances within the specials, and a regular season never
 * advances into them.
 */
internal fun resolveNextEpisode(
    currentSeason: Int,
    currentEpisode: Int,
    catalog: List<SeasonEpisodes>,
    endKnown: Boolean
): NextEpisode {
    val bySeason = catalog
        .filter { it.season >= 0 }
        .groupBy { it.season }
        .mapValues { (_, rows) ->
            rows.flatMap { it.episodes }.filter { it > 0 }.distinct().sorted()
        }
        .filterValues { it.isNotEmpty() }
    if (bySeason.isEmpty()) return NextEpisode.Unknown

    bySeason[currentSeason]
        ?.firstOrNull { it > currentEpisode }
        ?.let { return NextEpisode.Found(currentSeason, it) }

    if (currentSeason > 0) {
        val laterSeason = bySeason.keys.filter { it > currentSeason }.minOrNull()
        if (laterSeason != null) {
            return NextEpisode.Found(laterSeason, bySeason.getValue(laterSeason).first())
        }
    }

    return if (endKnown) NextEpisode.EndOfSeries else NextEpisode.Unknown
}

/** Merges catalogs from several sources into one. */
internal fun mergeEpisodeCatalogs(
    catalogs: List<List<SeasonEpisodes>>
): List<SeasonEpisodes> =
    catalogs.flatten()
        .groupBy { it.season }
        .map { (season, rows) ->
            SeasonEpisodes(season, rows.flatMap { it.episodes }.distinct().sorted())
        }

/**
 * An extension session's catalog, numbered the way the player
 * numbers its rows: an unnumbered episode takes its display
 * number within its season, so the resolved identity is the one
 * the switch code can find again. A MAL session is one flat
 * season by construction, so its last episode is the end of that
 * work and never crosses into a sequel entry.
 */
internal fun extensionEpisodeCatalog(
    episodes: List<ExtensionEpisodeItem>
): List<SeasonEpisodes> =
    episodes.groupBy { it.season ?: 1 }.map { (season, rows) ->
        val ordered = rows.sortedBy { it.episode ?: Int.MAX_VALUE }
        SeasonEpisodes(season, ExtensionHost.displayNumbers(ordered))
    }

/** MovieBox seasons list only available episodes, gaps included. */
internal fun movieBoxEpisodeCatalog(
    seasons: List<MovieBoxSeason>
): List<SeasonEpisodes> =
    seasons.map { SeasonEpisodes(it.number, it.episodeNumbers()) }

/**
 * TMDB seasons that were actually fetched. Announced but unaired
 * episodes are excluded by air date, so crossing a season never
 * lands on an episode that does not exist yet; an episode with no
 * air date is kept, as TMDB omits it for older shows.
 */
internal fun tmdbEpisodeCatalog(
    seasonDetails: Map<Int, TmdbSeasonDetails>,
    today: String
): List<SeasonEpisodes> =
    seasonDetails.map { (season, details) ->
        SeasonEpisodes(
            season,
            details.episodes.orEmpty()
                .filter { ep ->
                    val airDate = ep.airDate
                    airDate.isNullOrBlank() || airDate <= today
                }
                .map { it.episodeNumber }
        )
    }

/** Today as an ISO date, for air-date comparison (minSdk is 24). */
internal fun todayIsoDate(): String =
    java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
        .format(java.util.Date())

/** Downloaded episodes are known to exist, whatever else is loaded. */
internal fun downloadedEpisodeCatalog(
    episodes: List<Pair<Int, Int>>
): List<SeasonEpisodes> =
    episodes.filter { (season, episode) -> season > 0 && episode > 0 }
        .groupBy { it.first }
        .map { (season, rows) -> SeasonEpisodes(season, rows.map { it.second }) }
