package com.aria.stream.mal

/**
 * MyAnimeList catalog models for the anime side of ARIA, the same role
 * TMDB plays for films and series. Entries keep their real MAL id
 * (official MAL API; Kitsu only fills episode titles), so titles and
 * episode order are the ones the Arabic extension providers follow.
 */
data class MalAnime(
    val malId: Int,
    /** Romaji title, the name providers index by. */
    val title: String,
    val titleEnglish: String?,
    val titleJapanese: String?,
    val synonyms: List<String> = emptyList(),
    val posterUrl: String?,
    /** Wide cover art when a catalog carries it (Kitsu does;
     * MAL's own API has only the portrait main_picture). */
    val backdropUrl: String? = null,
    /** MAL score out of 10, null when unrated. */
    val score: Double?,
    /** "TV", "Movie", "OVA", "ONA", "Special", "Music". */
    val type: String?,
    /** Total episodes when known; null while airing or unannounced. */
    val episodes: Int?,
    val year: Int?,
    val season: String?,
    /** "Finished Airing", "Currently Airing", "Not yet aired". */
    val status: String?,
    val synopsis: String?,
    val genres: List<String> = emptyList(),
    val studios: List<String> = emptyList(),
    val duration: String? = null,
) {
    val isMovie: Boolean get() = type.equals("Movie", ignoreCase = true)

    /** Every name a provider might index this title by, best first. */
    val matchTitles: List<String>
        get() = listOfNotNull(title, titleEnglish, titleJapanese)
            .plus(synonyms)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
}

data class MalEpisode(
    val number: Int,
    val title: String?,
    val aired: String?,
    val score: Double?,
    val filler: Boolean = false,
    val recap: Boolean = false,
    /** Kitsu's real still for this episode; null when it has none. */
    val thumbnailUrl: String? = null,
)

/** One saved link between a MAL title and one extension's own entry. */
data class MalProviderMatch(
    val providerName: String,
    val detailUrl: String,
    val providerTitle: String,
    /** True when the viewer picked it by hand; never overwritten silently. */
    val manual: Boolean,
)
