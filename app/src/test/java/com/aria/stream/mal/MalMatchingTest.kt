package com.aria.stream.mal

import com.aria.stream.extensions.ExtensionEpisodeItem
import com.aria.stream.extensions.ExtensionSearchItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MalMatchingTest {

    private fun anime(
        title: String,
        english: String? = null,
        year: Int? = null,
        type: String? = "TV",
        synonyms: List<String> = emptyList(),
    ) = MalAnime(
        malId = 1,
        title = title,
        titleEnglish = english,
        titleJapanese = null,
        synonyms = synonyms,
        posterUrl = null,
        score = null,
        type = type,
        episodes = null,
        year = year,
        season = null,
        status = null,
        synopsis = null,
    )

    private fun candidate(
        name: String,
        year: Int? = null,
        type: String? = "Anime",
    ) = ExtensionSearchItem(
        name = name,
        url = "https://example.com/$name",
        apiName = "Anime3rb",
        posterUrl = null,
        posterHeaders = null,
        year = year,
        type = type,
        quality = null,
        score = null,
    )

    @Test
    fun `exact romaji title is confident`() {
        val decision = MalMatching.decide(
            anime("Shingeki no Kyojin", english = "Attack on Titan", year = 2013),
            listOf(
                candidate("Shingeki no Kyojin", year = 2013),
                candidate("Shingeki no Kyojin Season 2", year = 2017),
            )
        )
        assertTrue(decision is MalMatching.Decision.Confident)
        assertEquals(
            "Shingeki no Kyojin",
            (decision as MalMatching.Decision.Confident).item.name
        )
    }

    @Test
    fun `english title matches when provider indexes english`() {
        val decision = MalMatching.decide(
            anime("Shingeki no Kyojin", english = "Attack on Titan"),
            listOf(candidate("Attack on Titan"))
        )
        assertTrue(decision is MalMatching.Decision.Confident)
    }

    @Test
    fun `second season arc name alone is never confident for season one`() {
        val decision = MalMatching.decide(
            anime("Mashle", year = 2023),
            listOf(
                candidate(
                    "Mashle: Shinkakusha Kouho Senbatsu Shiken-hen",
                    year = 2024
                )
            )
        )
        assertTrue(decision is MalMatching.Decision.Ambiguous)
    }

    @Test
    fun `season spellings normalize to the same title`() {
        assertEquals(
            MalMatching.normalizeTitle("Shingeki no Kyojin Season 3"),
            MalMatching.normalizeTitle("Shingeki no Kyojin 3rd Season")
        )
        val decision = MalMatching.decide(
            anime("Shingeki no Kyojin Season 3", year = 2018),
            listOf(candidate("Shingeki no Kyojin 3rd Season", year = 2018))
        )
        assertTrue(decision is MalMatching.Decision.Confident)
    }

    @Test
    fun `benign suffix stays confident`() {
        val decision = MalMatching.decide(
            anime("Bleach", year = 2004),
            listOf(candidate("Bleach (Sub)", year = 2004))
        )
        assertTrue(decision is MalMatching.Decision.Confident)
    }

    @Test
    fun `same name different year remake is not confident`() {
        val decision = MalMatching.decide(
            anime("Hunter x Hunter", year = 2011),
            listOf(
                candidate("Hunter x Hunter", year = 1999),
                candidate("Hunter x Hunter", year = 2011),
            )
        )
        assertTrue(decision is MalMatching.Decision.Confident)
        assertEquals(
            2011,
            (decision as MalMatching.Decision.Confident).item.year
        )
    }

    @Test
    fun `movie entry does not confidently match a tv title`() {
        val decision = MalMatching.decide(
            anime("Kimetsu no Yaiba", type = "TV"),
            listOf(candidate("Kimetsu no Yaiba", type = "AnimeMovie"))
        )
        assertTrue(decision is MalMatching.Decision.Ambiguous)
    }

    @Test
    fun `nothing usable is not found`() {
        val decision = MalMatching.decide(
            anime("Bleach"),
            listOf(candidate("Naruto"), candidate("One Piece"))
        )
        assertEquals(MalMatching.Decision.NotFound, decision)
    }

    private fun episode(number: Int?, group: String? = null) =
        ExtensionEpisodeItem(
            data = "data-$group-$number",
            name = null,
            season = 1,
            episode = number,
            posterUrl = null,
            description = null,
            date = null,
            runTime = null,
            score = null,
            group = group,
        )

    @Test
    fun `episode pick is by number not list position`() {
        // Anime3rb lists newest first; position would play the finale.
        val reversed = listOf(episode(25), episode(24), episode(1))
        assertEquals(1, MalMatching.pickEpisode(reversed, 1)?.episode)
        assertEquals(25, MalMatching.pickEpisode(reversed, 25)?.episode)
        assertNull(MalMatching.pickEpisode(reversed, 26))
    }

    @Test
    fun `subbed group wins over dubbed`() {
        val episodes = listOf(
            episode(1, group = "Dubbed"),
            episode(1, group = "Subbed"),
        )
        assertEquals("Subbed", MalMatching.pickEpisode(episodes, 1)?.group)
        assertEquals(
            listOf("Subbed"),
            MalMatching.orderedEpisodes(episodes).map { it.group }
        )
    }
}
