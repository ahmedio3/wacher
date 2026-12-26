package com.aria.stream.mal

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Watch-order chain fixtures from live MAL relations
 * (2026-12-24): Attack on Titan's seven-station main line with
 * recap films and a TV-special ending, and Bleach with its four
 * Sennen Kessen-hen parts and side-story films.
 */
class MalWatchOrderTest {

    private fun node(
        id: Int,
        title: String = "Title $id",
        type: String? = "TV",
        year: Int? = null,
    ) = MalRelatedNode(id, title, null, type, null, year, null)

    private fun entry(
        node: MalRelatedNode,
        vararg relations: Pair<String, MalRelatedNode>,
    ) = MalNodeRelations(
        node,
        relations.map { (relation, related) -> MalRelation(related, relation) },
    )

    private fun aotGraph(): Map<Int, MalNodeRelations> {
        val s1 = node(16498, "Shingeki no Kyojin", year = 2013)
        val s2 = node(25777, "Shingeki no Kyojin Season 2", year = 2017)
        val s3 = node(35760, "Shingeki no Kyojin Season 3", year = 2018)
        val s3p2 = node(38524, "Shingeki no Kyojin Season 3 Part 2", year = 2019)
        val fs = node(40028, "Shingeki no Kyojin: The Final Season", year = 2020)
        val fs2 = node(
            48583, "Shingeki no Kyojin: The Final Season Part 2", year = 2022
        )
        val end = node(
            51535,
            "Shingeki no Kyojin: The Final Season - Kanketsu-hen",
            type = "Special",
            year = 2023,
        )
        val recap = node(
            23775, "Shingeki no Kyojin Movie 1: Guren no Yumiya",
            type = "Movie", year = 2014,
        )
        val ova = node(18397, "Shingeki no Kyojin OVA", type = "OVA", year = 2013)
        return mapOf(
            s1.malId to entry(
                s1,
                "sequel" to s2,
                "summary" to recap,
                "side_story" to ova,
                "character" to node(49739, "CM", type = "Music"),
            ),
            s2.malId to entry(s2, "prequel" to s1, "sequel" to s3),
            s3.malId to entry(s3, "prequel" to s2, "sequel" to s3p2),
            s3p2.malId to entry(s3p2, "prequel" to s3, "sequel" to fs),
            fs.malId to entry(fs, "prequel" to s3p2, "sequel" to fs2),
            fs2.malId to entry(fs2, "prequel" to fs, "sequel" to end),
            end.malId to entry(end, "prequel" to fs2),
            recap.malId to entry(
                recap,
                "parent_story" to s1,
                "sequel" to node(23777, "Recap 2", type = "Movie"),
            ),
            ova.malId to entry(ova, "parent_story" to s1),
        )
    }

    @Test
    fun `attack on titan main line is seven stations from a late entry`() =
        runBlocking {
            val graph = aotGraph()
            val order = MalWatchOrderBuilder.build(38524) { graph[it] }!!
            assertEquals(MalOrderKind.MAIN, order.kind)
            assertEquals(
                listOf(16498, 25777, 35760, 38524, 40028, 48583, 51535),
                order.mainLine.map { it.malId },
            )
            assertEquals(3, order.currentIndex)
            assertEquals(listOf(23775), order.summary.map { it.malId })
            assertEquals(listOf(18397), order.side.map { it.malId })
        }

    @Test
    fun `recap film anchors to its parent and reads as summary`() =
        runBlocking {
            val graph = aotGraph()
            val order = MalWatchOrderBuilder.build(23775) { graph[it] }!!
            assertEquals(MalOrderKind.SUMMARY, order.kind)
            assertEquals(16498, order.mainLine.first().malId)
            assertEquals(-1, order.currentIndex)
            assertTrue(order.summary.any { it.malId == 23775 })
        }

    @Test
    fun `bleach parts group as one run and films stay side`() = runBlocking {
        val bleach = node(269, "Bleach", year = 2004)
        val p1 = node(41467, "Bleach: Sennen Kessen-hen", year = 2022)
        val p2 = node(
            53998, "Bleach: Sennen Kessen-hen - Ketsubetsu-tan", year = 2023
        )
        val p3 = node(
            56784, "Bleach: Sennen Kessen-hen - Soukoku-tan", year = 2024
        )
        val p4 = node(
            60636, "Bleach: Sennen Kessen-hen - Kashin-tan", year = 2026
        )
        val film = node(1686, "Bleach Movie 1", type = "Movie", year = 2006)
        val graph = mapOf(
            bleach.malId to entry(
                bleach, "sequel" to p1, "side_story" to film
            ),
            p1.malId to entry(p1, "prequel" to bleach, "sequel" to p2),
            p2.malId to entry(p2, "prequel" to p1, "sequel" to p3),
            p3.malId to entry(p3, "prequel" to p2, "sequel" to p4),
            p4.malId to entry(p4, "prequel" to p3),
        )
        val order = MalWatchOrderBuilder.build(60636) { graph[it] }!!
        assertEquals(
            listOf(269, 41467, 53998, 56784, 60636),
            order.mainLine.map { it.malId },
        )
        assertEquals(4, order.currentIndex)
        assertEquals(listOf(1686), order.side.map { it.malId })
        assertEquals(
            listOf(listOf(0), listOf(1, 2, 3, 4)),
            MalWatchOrderBuilder.groups(order.mainLine),
        )
    }

    @Test
    fun `several sequels stop the line and show as options`() = runBlocking {
        val start = node(1, "Start", year = 2000)
        val a = node(2, "Route A", year = 2001)
        val b = node(3, "Route B", year = 2002)
        val graph = mapOf(
            start.malId to entry(start, "sequel" to a, "sequel" to b),
        )
        val order = MalWatchOrderBuilder.build(1) { graph[it] }!!
        assertEquals(listOf(1), order.mainLine.map { it.malId })
        assertEquals(listOf(2, 3), order.branchAfter.map { it.malId })
    }

    @Test
    fun `a cycle never loops the walk`() = runBlocking {
        val a = node(1, "A")
        val b = node(2, "B")
        val graph = mapOf(
            a.malId to entry(a, "prequel" to b, "sequel" to b),
            b.malId to entry(b, "prequel" to a, "sequel" to a),
        )
        val order = MalWatchOrderBuilder.build(1) { graph[it] }!!
        assertEquals(listOf(2, 1), order.mainLine.map { it.malId })
    }
}
