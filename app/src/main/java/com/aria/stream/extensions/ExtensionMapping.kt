package com.aria.stream.extensions

import com.lagradost.cloudstream3.AnimeLoadResponse
import com.lagradost.cloudstream3.AnimeSearchResponse
import com.lagradost.cloudstream3.Episode
import com.lagradost.cloudstream3.EpisodeResponse
import com.lagradost.cloudstream3.LiveStreamLoadResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MovieLoadResponse
import com.lagradost.cloudstream3.MovieSearchResponse
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TorrentLoadResponse
import com.lagradost.cloudstream3.TvSeriesLoadResponse
import com.lagradost.cloudstream3.TvSeriesSearchResponse
import com.lagradost.cloudstream3.utils.ExtractorLink

/** Converts compat responses into the host models the UI consumes. */

internal fun MainAPI.toProviderInfo(extensionInternalName: String): ExtensionProviderInfo =
    ExtensionProviderInfo(
        extensionInternalName = extensionInternalName,
        providerName = name,
        mainUrl = mainUrl,
        lang = lang,
        types = supportedTypes.map { it.name },
        hasMainPage = hasMainPage,
        hasQuickSearch = hasQuickSearch,
        mainPage = mainPage
            .filter { it.name.isNotBlank() || it.data.isNotBlank() }
            .map { MainPageSection(it.name, it.data, it.horizontalImages) },
    )

internal fun SearchResponse.toSearchItem(): ExtensionSearchItem {
    val anime = this as? AnimeSearchResponse
    return ExtensionSearchItem(
        name = name,
        url = url,
        apiName = apiName,
        posterUrl = posterUrl,
        posterHeaders = posterHeaders,
        year = when (this) {
            is AnimeSearchResponse -> year
            is MovieSearchResponse -> year
            is TvSeriesSearchResponse -> year
            else -> null
        },
        type = type?.name,
        quality = quality?.name,
        score = score?.toDouble(10),
        dubStatus = anime?.dubStatus?.map { it.name } ?: emptyList(),
        episodeCounts = anime?.episodes?.mapKeys { it.key.name } ?: emptyMap(),
    )
}

internal fun Episode.toEpisodeItem(group: String? = null): ExtensionEpisodeItem =
    ExtensionEpisodeItem(
        data = data,
        name = name,
        season = season,
        episode = episode,
        posterUrl = posterUrl,
        description = description,
        date = date,
        runTime = runTime,
        score = score?.toDouble(10),
        group = group,
    )

internal fun LoadResponse.toDetailItem(): ExtensionDetailItem {
    val episodes = when (this) {
        is TvSeriesLoadResponse -> episodes.map { it.toEpisodeItem() }
        is AnimeLoadResponse -> episodes.entries.flatMap { (status, eps) ->
            eps.map { it.toEpisodeItem(group = status.name) }
        }
        else -> emptyList()
    }
    val dataUrl = when (this) {
        is MovieLoadResponse -> dataUrl
        is LiveStreamLoadResponse -> dataUrl
        is TorrentLoadResponse -> magnet ?: torrent
        else -> null
    }
    return ExtensionDetailItem(
        name = name,
        url = url,
        apiName = apiName,
        type = type.name,
        posterUrl = posterUrl,
        backgroundPosterUrl = backgroundPosterUrl,
        logoUrl = logoUrl,
        year = year,
        plot = plot,
        score = score?.toDouble(10),
        tags = tags,
        duration = duration,
        showStatus = (this as? EpisodeResponse)?.showStatus?.name,
        episodes = episodes,
        recommendations = recommendations?.map { it.toSearchItem() } ?: emptyList(),
        actors = actors.orEmpty().map { data ->
            ExtensionActorItem(
                name = data.actor.name,
                imageUrl = data.actor.image,
                role = data.roleString ?: data.role?.name
            )
        },
        trailers = trailers.map { it.extractorUrl }
            .filter { it.startsWith("http") }
            .distinct(),
        comingSoon = comingSoon,
        dataUrl = dataUrl,
        // The MAL id an extension stored through addMalId, read back under
        // the same syncData key it was written with.
        malId = syncData[LoadResponse.malIdPrefix]
            ?.toIntOrNull()?.takeIf { it > 0 },
    )
}

internal fun ExtractorLink.toStreamItem(): ExtensionStreamItem = ExtensionStreamItem(
    source = source,
    name = name,
    url = url,
    referer = referer,
    quality = quality,
    headers = getAllHeaders(),
    type = type.name,
    isM3u8 = isM3u8,
    isDash = isDash,
    extractorData = extractorData,
)

internal fun SubtitleFile.toSubtitleItem(): ExtensionSubtitleItem =
    ExtensionSubtitleItem(lang = lang, url = url, headers = headers, langTag = langTag)
