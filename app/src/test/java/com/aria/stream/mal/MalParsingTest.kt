package com.aria.stream.mal

import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Jikan shape fixtures, written from its documented v4 responses.
 * The live API is unreachable from the build environment, so these
 * pin the parser to the documented shape instead.
 */
class MalParsingTest {

    private val mapper = ObjectMapper()

    @Test
    fun `anime parses with every field the screens use`() {
        val node = mapper.readTree(
            """
            {
              "mal_id": 16498,
              "title": "Shingeki no Kyojin",
              "title_english": "Attack on Titan",
              "title_japanese": "進撃の巨人",
              "title_synonyms": ["AoT", "SnK"],
              "type": "TV",
              "episodes": 25,
              "status": "Finished Airing",
              "season": "spring",
              "year": 2013,
              "score": 8.54,
              "synopsis": "Centuries ago, mankind was slaughtered...",
              "duration": "24 min per ep",
              "images": {"jpg": {
                "image_url": "https://cdn.example/small.jpg",
                "large_image_url": "https://cdn.example/large.jpg"
              }},
              "genres": [{"name": "Action"}, {"name": "Drama"}],
              "studios": [{"name": "Wit Studio"}]
            }
            """.trimIndent()
        )
        val anime = MalClient.parseAnime(node)!!
        assertEquals(16498, anime.malId)
        assertEquals("Shingeki no Kyojin", anime.title)
        assertEquals("Attack on Titan", anime.titleEnglish)
        assertEquals(listOf("AoT", "SnK"), anime.synonyms)
        assertEquals("https://cdn.example/large.jpg", anime.posterUrl)
        assertEquals(8.54, anime.score!!, 0.001)
        assertEquals(25, anime.episodes)
        assertEquals(2013, anime.year)
        assertEquals(listOf("Action", "Drama"), anime.genres)
        assertEquals(listOf("Wit Studio"), anime.studios)
        assertTrue(anime.matchTitles.contains("Attack on Titan"))
    }

    @Test
    fun `missing optional fields degrade instead of failing`() {
        val node = mapper.readTree(
            """{"mal_id": 21, "title": "One Piece", "episodes": null,
                "score": null, "year": null,
                "aired": {"prop": {"from": {"year": 1999}}}}"""
        )
        val anime = MalClient.parseAnime(node)!!
        assertNull(anime.episodes)
        assertNull(anime.score)
        assertEquals(1999, anime.year)
        assertNull(anime.posterUrl)
    }

    @Test
    fun `entry without id or title is dropped`() {
        assertNull(MalClient.parseAnime(mapper.readTree("""{"title": "X"}""")))
        assertNull(MalClient.parseAnime(mapper.readTree("""{"mal_id": 5}""")))
    }

    @Test
    fun `episode parses number title and flags`() {
        val node = mapper.readTree(
            """
            {"mal_id": 12, "title": "The Crumbling Wall",
             "aired": "2013-06-23T00:00:00+00:00", "score": 4.6,
             "filler": false, "recap": true}
            """.trimIndent()
        )
        val episode = MalClient.parseEpisode(node)!!
        assertEquals(12, episode.number)
        assertEquals("The Crumbling Wall", episode.title)
        assertTrue(episode.recap)
    }
}
