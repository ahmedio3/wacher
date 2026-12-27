package com.aria.stream.mal

import com.aria.stream.extensions.ExtensionEpisodeItem
import com.aria.stream.extensions.ExtensionProviderInfo
import com.aria.stream.extensions.ExtensionSearchItem
import java.text.Normalizer

/**
 * Matching a MAL title to one extension provider's own entry.
 *
 * Providers index by romaji or English names and keep MAL's episode
 * order, so a confident title match plus the same episode number is
 * the whole contract. When the match is not confident the viewer
 * chooses by hand; nothing here ever guesses silently, because
 * playing the wrong season is worse than one extra tap.
 */
object MalMatching {

    sealed interface Decision {
        /** One candidate is clearly this title; safe to use and save. */
        data class Confident(val item: ExtensionSearchItem, val score: Int) : Decision

        /** Candidates exist but none is clearly right; viewer chooses. */
        data class Ambiguous(val candidates: List<ExtensionSearchItem>) : Decision

        /** The provider returned nothing usable for this title. */
        data object NotFound : Decision
    }

    /** Score at or above which a lone candidate may be trusted. */
    const val CONFIDENT_SCORE = 84

    /** Lead over the runner-up a confident match must hold. */
    const val CONFIDENT_MARGIN = 12

    /**
     * Lowercase, accents folded, punctuation and season words removed,
     * so "Shingeki no Kyojin Season 3" and "shingeki-no-kyojin 3rd
     * Season" compare on their substance. The season number itself is
     * kept as its own token when it is not part of a season word.
     */
    fun normalizeTitle(raw: String): String {
        val folded = Normalizer.normalize(raw, Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
            .lowercase()
        val cleaned = folded
            .replace("&", " and ")
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
        if (cleaned.isEmpty()) return cleaned
        val tokens = cleaned.split(" ").filter { it.isNotBlank() }
        val kept = mutableListOf<String>()
        var i = 0
        while (i < tokens.size) {
            val token = tokens[i]
            val next = tokens.getOrNull(i + 1)
            when {
                // "season 3" / "part 2" / "cour 2": keep the number,
                // drop the word, so both spellings land on "3".
                token in SEASON_WORDS && next != null && next.all { it.isDigit() } -> {
                    kept += next
                    i += 2
                }
                // "3rd season" / "2nd part": same landing.
                token.matches(Regex("""\d+(st|nd|rd|th)""")) && next in SEASON_WORDS -> {
                    kept += token.filter { it.isDigit() }
                    i += 2
                }
                token in SEASON_WORDS -> i += 1
                token == "the" && kept.isEmpty() -> i += 1
                else -> {
                    kept += token
                    i += 1
                }
            }
        }
        return kept.joinToString(" ")
    }

    private val SEASON_WORDS = setOf("season", "part", "cour", "series")

    private val BENIGN_SUFFIX = setOf(
        "sub", "subbed", "dub", "dubbed", "tv", "hd", "uncensored", "complete"
    )

    private fun benignSuffixOnly(shorter: String, longer: String): Boolean {
        if (!longer.startsWith("$shorter ")) return false
        val extra = longer.removePrefix(shorter).trim().split(" ")
        return extra.isNotEmpty() && extra.all { it in BENIGN_SUFFIX }
    }

    /**
     * 0..100 for one provider candidate against every MAL name.
     * Exact normalized equality is 100; containment and token overlap
     * scale below it. Year agreement nudges, disagreement penalizes,
     * because same-name remakes are the classic wrong pick.
     */
    fun scoreCandidate(anime: MalAnime, candidate: ExtensionSearchItem): Int {
        val candidateTitle = normalizeTitle(candidate.name)
        if (candidateTitle.isEmpty()) return 0
        var best = 0
        for (title in anime.matchTitles) {
            val malTitle = normalizeTitle(title)
            if (malTitle.isEmpty()) continue
            val score = when {
                candidateTitle == malTitle -> 100
                // "Bleach" vs "Bleach Sub": only a benign suffix
                // apart, still the same entry.
                benignSuffixOnly(shorter = malTitle, longer = candidateTitle) ||
                    benignSuffixOnly(shorter = candidateTitle, longer = malTitle) -> 88
                // A real suffix is usually another season or arc
                // ("Mashle" vs its second season's arc name), so it
                // never earns confidence on its own.
                candidateTitle.startsWith("$malTitle ") ||
                    malTitle.startsWith("$candidateTitle ") -> 76
                candidateTitle.contains(malTitle) ||
                    malTitle.contains(candidateTitle) -> 68
                else -> {
                    val a = malTitle.split(" ").toSet()
                    val b = candidateTitle.split(" ").toSet()
                    val overlap = a.intersect(b).size
                    if (overlap == 0) 0
                    else (60.0 * overlap / maxOf(a.size, b.size)).toInt()
                }
            }
            if (score > best) best = score
            if (best == 100) break
        }
        if (best == 0) return 0
        val malYear = anime.year
        val candidateYear = candidate.year
        if (malYear != null && candidateYear != null) {
            best += when {
                candidateYear == malYear -> 4
                kotlin.math.abs(candidateYear - malYear) == 1 -> 0
                else -> -14
            }
        }
        // A movie entry for a TV title (or the reverse) is a wrong
        // pick even when the name is exact.
        val candidateType = candidate.type.orEmpty()
        if (candidateType.isNotBlank()) {
            val candidateIsMovie = candidateType.contains("Movie", ignoreCase = true)
            if (candidateIsMovie != anime.isMovie) best -= 18
        }
        return best.coerceIn(0, 104)
    }

    /**
     * Decides from one provider search page. The provider's own
     * ranking breaks near-ties only inside the ambiguous list the
     * viewer sees; confidence needs score and margin together.
     */
    fun decide(anime: MalAnime, candidates: List<ExtensionSearchItem>): Decision {
        val scored = candidates
            .map { it to scoreCandidate(anime, it) }
            .filter { it.second > 0 }
            .sortedByDescending { it.second }
        if (scored.isEmpty()) return Decision.NotFound
        val (topItem, topScore) = scored.first()
        val secondScore = scored.getOrNull(1)?.second ?: 0
        return if (topScore >= CONFIDENT_SCORE &&
            topScore - secondScore >= CONFIDENT_MARGIN
        ) {
            Decision.Confident(topItem, topScore)
        } else {
            Decision.Ambiguous(scored.take(24).map { it.first })
        }
    }

    /**
     * The provider episode carrying MAL episode [number], from one
     * dub/sub group. Subbed wins when both exist: the viewer watches
     * subtitled. Providers that number episodes are matched by
     * number, never by list position, because some list newest
     * first. Returns null when the provider has not reached this
     * episode. Unnumbered episodes match by their position in the
     * ordered list, as a temporary number.
     */
    fun pickEpisode(
        episodes: List<ExtensionEpisodeItem>,
        number: Int,
    ): ExtensionEpisodeItem? {
        val groups = episodes.mapNotNull { it.group }.distinct()
        val preferred = when {
            groups.isEmpty() -> episodes
            else -> {
                val subbed = groups.firstOrNull { it.equals("Subbed", true) }
                    ?: groups.first()
                episodes.filter { it.group == subbed }
            }
        }
        preferred.firstOrNull { it.episode == number }?.let { return it }
        // Unnumbered episodes take their position in the ordered
        // list as a temporary number, the same rule the player's
        // episode tab shows; a numbered entry at that position is
        // a different episode and never stands in.
        val ordered = preferred.sortedBy { it.episode ?: Int.MAX_VALUE }
        return ordered.getOrNull(number - 1)
            ?.takeIf { it.episode == null }
    }

    /** Types a provider declares when it serves anime directly. */
    val ANIME_PROVIDER_TYPES = setOf("Anime", "AnimeMovie", "OVA")

    /**
     * The providers a MAL work may play through: installed, enabled
     * anime extensions only — never MovieBox or a film-only
     * provider. Witanime and Akwam declare TvSeries/Movie in the
     * repository index, so series-capable providers stay and
     * declared-anime ones order first. The detail page's source
     * sheet and the player's source slot share this one list, so
     * both offer exactly the same sources.
     */
    fun animeProviders(
        providers: List<ExtensionProviderInfo>,
    ): List<ExtensionProviderInfo> = providers
        .filter { provider ->
            provider.types.any { it in ANIME_PROVIDER_TYPES || it == "TvSeries" }
        }
        .sortedByDescending { provider ->
            provider.types.any { it in ANIME_PROVIDER_TYPES }
        }

    /** Episodes of the preferred group, MAL order (ascending number). */
    fun orderedEpisodes(
        episodes: List<ExtensionEpisodeItem>,
    ): List<ExtensionEpisodeItem> {
        val groups = episodes.mapNotNull { it.group }.distinct()
        val preferred = when {
            groups.isEmpty() -> episodes
            else -> {
                val subbed = groups.firstOrNull { it.equals("Subbed", true) }
                    ?: groups.first()
                episodes.filter { it.group == subbed }
            }
        }
        return preferred.sortedBy { it.episode ?: Int.MAX_VALUE }
    }
}
