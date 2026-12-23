package com.aria.stream.mal

import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Kitsu JSON:API shape fixtures, from live responses measured
 * 2026-12-23 (search bleach/shingeki answered in about a second
 * while Jikan timed out). These pin the parser, the MAL-id mapping
 * and the score/type/status conversions the screens rely on.
 */
class MalParsingTest {

    private val mapper = ObjectMapper()

    private fun included(json: String) =
        mapper.readTree(json).path("included").associateBy {
            "${it.path("type").asText()}:${it.path("id").asText()}"
        }

    @Test
    fun `anime parses with MAL id from mappings and every screen field`() {
        val root = mapper.readTree(
            """
            {
              "data": [{
                "id": "7442", "type": "anime",
                "attributes": {
                  "canonicalTitle": "Attack on Titan",
                  "titles": {"en": "Attack on Titan",
                             "en_jp": "Shingeki no Kyojin",
                             "ja_jp": "進撃の巨人"},
                  "abbreviatedTitles": ["AoT", "SnK"],
                  "synopsis": "Centuries ago, mankind was slaughtered...",
                  "averageRating": "85.4",
                  "subtype": "TV",
                  "episodeCount": 25,
                  "episodeLength": 24,
                  "startDate": "2013-04-07",
                  "status": "finished",
                  "posterImage": {
                    "medium": "https://media.example/medium.jpg",
                    "large": "https://media.example/large.jpg"
                  }
                },
                "relationships": {
                  "mappings": {"data": [{"type": "mappings", "id": "10"},
                                        {"type": "mappings", "id": "11"}]},
                  "categories": {"data": [{"type": "categories", "id": "20"}]}
                }
              }],
              "included": [
                {"id": "10", "type": "mappings", "attributes":
                  {"externalSite": "anilist/anime", "externalId": "16498"}},
                {"id": "11", "type": "mappings", "attributes":
                  {"externalSite": "myanimelist/anime", "externalId": "16498"}},
                {"id": "20", "type": "categories", "attributes":
                  {"title": "Action"}}
              ]
            }
            """.trimIndent()
        )
        val anime = MalClient.parseAnime(
            root.path("data")[0], included(root.toString())
        )!!
        assertEquals(16498, anime.malId)
        assertEquals("Shingeki no Kyojin", anime.title)
        assertEquals("Attack on Titan", anime.titleEnglish)
        assertTrue(anime.synonyms.containsAll(listOf("AoT", "SnK")))
        assertEquals("https://media.example/large.jpg", anime.posterUrl)
        assertEquals(8.54, anime.score!!, 0.001)
        assertEquals("TV", anime.type)
        assertEquals(25, anime.episodes)
        assertEquals(2013, anime.year)
        assertEquals("spring", anime.season)
        assertEquals("Finished Airing", anime.status)
        assertEquals("24 min per ep", anime.duration)
        assertEquals(listOf("Action"), anime.genres)
        assertTrue(anime.matchTitles.contains("Attack on Titan"))
    }

    @Test
    fun `unmapped entry stays reachable under negative kitsu id`() {
        val node = mapper.readTree(
            """{"id": "999", "type": "anime", "attributes":
                {"canonicalTitle": "Obscure OVA", "subtype": "OVA",
                 "episodeCount": null, "averageRating": null,
                 "startDate": "1999-10-20", "status": "current"}}"""
        )
        val anime = MalClient.parseAnime(node)!!
        assertEquals(-999, anime.malId)
        assertEquals("Obscure OVA", anime.title)
        assertNull(anime.episodes)
        assertNull(anime.score)
        assertEquals(1999, anime.year)
        assertEquals("fall", anime.season)
        assertEquals("Currently Airing", anime.status)
        assertNull(anime.posterUrl)
    }

    @Test
    fun `movie subtype maps to the movie type screens check`() {
        val node = mapper.readTree(
            """{"id": "1515", "type": "anime", "attributes":
                {"canonicalTitle": "Bleach Movie 1", "subtype": "movie",
                 "episodeCount": 1}}"""
        )
        val anime = MalClient.parseAnime(node)!!
        assertEquals("Movie", anime.type)
        assertTrue(anime.isMovie)
    }

    @Test
    fun `entry without id or title is dropped`() {
        assertNull(
            MalClient.parseAnime(
                mapper.readTree(
                    """{"type": "anime", "attributes":
                        {"canonicalTitle": "X"}}"""
                )
            )
        )
        assertNull(
            MalClient.parseAnime(
                mapper.readTree(
                    """{"id": "5", "type": "anime", "attributes": {}}"""
                )
            )
        )
    }

    @Test
    fun `episode parses number title and airdate`() {
        val node = mapper.readTree(
            """
            {"id": "106778", "type": "episodes", "attributes":
              {"number": 1, "canonicalTitle": "The Day I Became a Shinigami",
               "airdate": "2004-10-05"}}
            """.trimIndent()
        )
        val episode = MalClient.parseEpisode(node)!!
        assertEquals(1, episode.number)
        assertEquals("The Day I Became a Shinigami", episode.title)
        assertEquals("2004-10-05", episode.aired)
    }
}
