package com.aria.stream.mal

import com.fasterxml.jackson.databind.ObjectMapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Catalog shape fixtures: official MAL API v2 nodes (live-measured
 * 2026-12-23, search about 1.3-1.5 s) and Kitsu JSON:API, the
 * silent fallback for episode titles and MAL outages. These pin
 * the parsers and the score/type/status conversions screens rely on.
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
    fun `episode parses number title airdate and thumbnail`() {
        // Shape verified live on Attack on Titan (MAL 16498, Kitsu
        // 7442): thumbnail.original is the episode's real still.
        val node = mapper.readTree(
            """
            {"id": "104938", "type": "episodes", "attributes":
              {"number": 1,
               "canonicalTitle": "To You Two Thousand Years Later",
               "airdate": "2013-04-06",
               "thumbnail": {
                 "original":
                   "https://media.kitsu.app/episodes/thumbnails/104938/original.jpg",
                 "meta": {"dimensions": {}}}}}
            """.trimIndent()
        )
        val episode = MalClient.parseEpisode(node)!!
        assertEquals(1, episode.number)
        assertEquals("To You Two Thousand Years Later", episode.title)
        assertEquals("2013-04-06", episode.aired)
        assertEquals(
            "https://media.kitsu.app/episodes/thumbnails/104938/original.jpg",
            episode.thumbnailUrl
        )
    }

    @Test
    fun `episode without a thumbnail keeps it null for the placeholder`() {
        val missing = MalClient.parseEpisode(
            mapper.readTree(
                """{"id": "1", "type": "episodes", "attributes":
                    {"number": 2, "canonicalTitle": "That Day"}}"""
            )
        )!!
        assertNull(missing.thumbnailUrl)
        val nullThumbnail = MalClient.parseEpisode(
            mapper.readTree(
                """{"id": "2", "type": "episodes", "attributes":
                    {"number": 3, "thumbnail": null}}"""
            )
        )!!
        assertNull(nullThumbnail.thumbnailUrl)
    }

    @Test
    fun `official MAL node parses with real score studio and status`() {
        val node = mapper.readTree(
            """
            {"id": 16498, "title": "Shingeki no Kyojin",
             "main_picture": {"medium": "https://cdn.example/m.jpg",
                              "large": "https://cdn.example/l.jpg"},
             "alternative_titles": {"synonyms": ["AoT", "SnK"],
               "en": "Attack on Titan", "ja": "進撃の巨人"},
             "start_date": "2013-04-07", "mean": 8.58,
             "media_type": "tv", "status": "finished_airing",
             "genres": [{"id": 1, "name": "Action"}],
             "num_episodes": 25,
             "start_season": {"year": 2013, "season": "spring"},
             "studios": [{"id": 858, "name": "Wit Studio"}],
             "average_episode_duration": 1440,
             "synopsis": "Centuries ago..."}
            """.trimIndent()
        )
        val anime = MalClient.parseMalAnime(node)!!
        assertEquals(16498, anime.malId)
        assertEquals("Shingeki no Kyojin", anime.title)
        assertEquals("Attack on Titan", anime.titleEnglish)
        assertEquals(8.58, anime.score!!, 0.001)
        assertEquals("TV", anime.type)
        assertEquals(25, anime.episodes)
        assertEquals(2013, anime.year)
        assertEquals("spring", anime.season)
        assertEquals("Finished Airing", anime.status)
        assertEquals(listOf("Wit Studio"), anime.studios)
        assertEquals("24 min per ep", anime.duration)
        assertEquals("https://cdn.example/l.jpg", anime.posterUrl)
    }

    @Test
    fun `official MAL zero episodes means unannounced`() {
        val node = mapper.readTree(
            """{"id": 58934, "title": "Mashle 3", "media_type": "tv",
                "status": "not_yet_aired", "num_episodes": 0}"""
        )
        val anime = MalClient.parseMalAnime(node)!!
        assertNull(anime.episodes)
        assertNull(anime.score)
        assertEquals("Not yet aired", anime.status)
    }
}
