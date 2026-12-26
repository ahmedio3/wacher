package com.aria.stream.mal

/**
 * Watch order for one MAL entry, built from MAL's own
 * `related_anime` relations. MAL splits one story into many
 * entries (seasons, parts, recap films, side stories) with near
 * identical names, so a search page alone never says where to
 * start. The relations do: `prequel`/`sequel` form the main
 * line, and everything else is classified beside it.
 *
 * The order is "by MyAnimeList relations", never an official
 * order: MAL gives no filler/canon verdict and no position
 * inside a season, so none is claimed here.
 */

/** One entry as a relation node: enough to draw and open it. */
data class MalRelatedNode(
    val malId: Int,
    val title: String,
    val posterUrl: String?,
    /** "TV", "Movie", "OVA", "ONA", "Special", "Music", ... */
    val type: String?,
    val episodes: Int?,
    val year: Int?,
    val score: Double?,
) {
    val isMovie: Boolean get() = type.equals("Movie", ignoreCase = true)
}

/** One typed relation from an entry to [node]. */
data class MalRelation(
    val node: MalRelatedNode,
    /** Raw MAL relation type: sequel, prequel, side_story, ... */
    val relation: String,
)

/** An entry together with every relation MAL lists for it. */
data class MalNodeRelations(
    val node: MalRelatedNode,
    val relations: List<MalRelation>,
) {
    fun related(relation: String): List<MalRelatedNode> =
        relations.filter { it.relation == relation }.map { it.node }
}

/** Where the opened entry sits relative to the main line. */
enum class MalOrderKind { MAIN, SIDE, SUMMARY, ALTERNATIVE }

/**
 * The resolved order around one opened entry.
 *
 * [mainLine] runs start to end through the anchor entry (the
 * opened entry itself, or its parent story when the opened entry
 * is a recap or side work). [branchOptions] holds, per main-line
 * entry, the other sequels MAL lists beside the one the line
 * follows, and [branchAfter]/[branchBefore] hold the options
 * where the line stops because MAL lists several sequels or
 * prequels and choosing one silently would be a guess.
 */
data class MalWatchOrder(
    val currentId: Int,
    val kind: MalOrderKind,
    val mainLine: List<MalRelatedNode>,
    /** Index of the opened entry in [mainLine], -1 when beside it. */
    val currentIndex: Int,
    val branchOptions: Map<Int, List<MalRelatedNode>> = emptyMap(),
    val branchAfter: List<MalRelatedNode> = emptyList(),
    val branchBefore: List<MalRelatedNode> = emptyList(),
    val side: List<MalRelatedNode> = emptyList(),
    val summary: List<MalRelatedNode> = emptyList(),
    val alternative: List<MalRelatedNode> = emptyList(),
) {
    /** True when there is anything worth showing beside the title. */
    val hasOrder: Boolean
        get() = mainLine.size > 1 || kind != MalOrderKind.MAIN ||
            side.isNotEmpty() || summary.isNotEmpty() ||
            alternative.isNotEmpty() || branchAfter.isNotEmpty() ||
            branchBefore.isNotEmpty()
}

/**
 * Pure chain builder over already-fetched relations, so the walk
 * is unit-testable without the network. [fetch] supplies one
 * entry's relations (the client caches and caps it); returning
 * null stops the walk there instead of failing the whole order.
 */
object MalWatchOrderBuilder {

    /** Hard cap on entries fetched for one order. */
    const val MAX_NODES = 40

    private val noiseTypes = setOf("music", "pv", "cm")

    suspend fun build(
        currentId: Int,
        fetch: suspend (Int) -> MalNodeRelations?,
    ): MalWatchOrder? {
        val fetched = LinkedHashMap<Int, MalNodeRelations>()
        suspend fun relationsOf(id: Int): MalNodeRelations? {
            fetched[id]?.let { return it }
            if (fetched.size >= MAX_NODES) return null
            val loaded = fetch(id) ?: return null
            fetched[id] = loaded
            return loaded
        }

        val current = relationsOf(currentId) ?: return null

        // A recap or side work points at its parent story; the
        // main line belongs to the parent, and the opened entry
        // is classified by how the parent lists it. Walking the
        // recap's own sequel chain would order recaps, not story.
        var kind = MalOrderKind.MAIN
        var anchor = current
        val parent = current.related("parent_story").firstOrNull()
            ?: current.related("full_story").firstOrNull()
        if (parent != null) {
            val parentRelations = relationsOf(parent.malId)
            if (parentRelations != null) {
                val listedAs = parentRelations.relations
                    .firstOrNull { it.node.malId == currentId }?.relation
                kind = when (listedAs) {
                    "summary" -> MalOrderKind.SUMMARY
                    "alternative_version", "alternative_setting" ->
                        MalOrderKind.ALTERNATIVE
                    // side_story, spin_off, or unlisted: beside
                    // the main line either way.
                    else -> MalOrderKind.SIDE
                }
                anchor = parentRelations
            }
        }

        val branchOptions = LinkedHashMap<Int, MutableList<MalRelatedNode>>()
        fun noteBranch(fromId: Int, options: List<MalRelatedNode>) {
            if (options.isEmpty()) return
            val list = branchOptions.getOrPut(fromId) { mutableListOf() }
            options.forEach { option ->
                if (list.none { it.malId == option.malId }) list += option
            }
        }

        // Backwards to the start. Several prequels is a branch,
        // not a choice to make silently: stop and show them.
        val before = mutableListOf<MalRelatedNode>()
        var branchBefore = emptyList<MalRelatedNode>()
        var cursor = anchor
        val seenBack = mutableSetOf(anchor.node.malId)
        while (true) {
            val prequels = cursor.related("prequel")
                .filter { it.malId !in seenBack }
            if (prequels.isEmpty()) break
            if (prequels.size > 1) {
                branchBefore = prequels.sortedBy { it.year ?: Int.MAX_VALUE }
                break
            }
            val previous = relationsOf(prequels.first().malId) ?: break
            // Other sequels of the previous entry are the road not
            // taken at that point; they stay visible as options.
            noteBranch(
                previous.node.malId,
                previous.related("sequel")
                    .filter { it.malId != cursor.node.malId },
            )
            before += previous.node
            seenBack += previous.node.malId
            cursor = previous
        }

        // Forwards to the end, same branch rule.
        val after = mutableListOf<MalRelatedNode>()
        var branchAfter = emptyList<MalRelatedNode>()
        cursor = anchor
        val seenForward = (mutableSetOf(anchor.node.malId) +
            before.map { it.malId }).toMutableSet()
        while (true) {
            val sequels = cursor.related("sequel")
                .filter { it.malId !in seenForward }
            if (sequels.isEmpty()) break
            if (sequels.size > 1) {
                branchAfter = sequels.sortedBy { it.year ?: Int.MAX_VALUE }
                break
            }
            val next = relationsOf(sequels.first().malId) ?: break
            after += next.node
            seenForward += next.node.malId
            cursor = next
        }

        val mainLine = before.asReversed() + anchor.node + after
        val mainIds = mainLine.map { it.malId }.toSet()

        // Beside the line: collected from every main-line entry
        // fetched, deduplicated, noise relations and noise media
        // types (music videos, promos, commercials) hidden.
        val side = LinkedHashMap<Int, MalRelatedNode>()
        val summary = LinkedHashMap<Int, MalRelatedNode>()
        val alternative = LinkedHashMap<Int, MalRelatedNode>()
        for (entry in mainLine) {
            val relations = fetched[entry.malId]?.relations ?: continue
            for (relation in relations) {
                val node = relation.node
                if (node.malId in mainIds || node.malId == currentId) continue
                if (node.type?.lowercase() in noiseTypes) continue
                when (relation.relation) {
                    "side_story", "spin_off" -> side[node.malId] = node
                    "summary" -> summary[node.malId] = node
                    "alternative_version", "alternative_setting" ->
                        alternative[node.malId] = node
                    // sequel/prequel are the line itself; other and
                    // character are noise and stay hidden.
                }
            }
        }
        // The opened entry beside the line belongs in its own
        // section too, marked as the current one by the screen.
        if (kind != MalOrderKind.MAIN) {
            when (kind) {
                MalOrderKind.SIDE -> side[currentId] = current.node
                MalOrderKind.SUMMARY -> summary[currentId] = current.node
                MalOrderKind.ALTERNATIVE ->
                    alternative[currentId] = current.node
                MalOrderKind.MAIN -> Unit
            }
        }

        val byYear = compareBy<MalRelatedNode> { it.year ?: Int.MAX_VALUE }
            .thenBy { it.title }
        return MalWatchOrder(
            currentId = currentId,
            kind = kind,
            mainLine = mainLine,
            currentIndex = mainLine.indexOfFirst { it.malId == currentId },
            branchOptions = branchOptions
                .filterValues { it.isNotEmpty() }
                .mapValues { (_, options) -> options.sortedWith(byYear) },
            branchAfter = branchAfter,
            branchBefore = branchBefore,
            side = side.values.sortedWith(byYear),
            summary = summary.values.sortedWith(byYear),
            alternative = alternative.values.sortedWith(byYear),
        )
    }

    /**
     * Consecutive main-line entries that are parts of one run,
     * grouped for display: they share the title before " - "
     * (Bleach: Sennen Kessen-hen and its -tan parts). Returns
     * groups of indices into [mainLine]; a group of one is a
     * plain station. Grouping needs at least two in a row, so a
     * lone suffixed title never becomes a container of itself.
     */
    fun groups(mainLine: List<MalRelatedNode>): List<List<Int>> {
        fun base(title: String): String =
            title.substringBefore(" - ").trim().lowercase()
        val result = mutableListOf<List<Int>>()
        var index = 0
        while (index < mainLine.size) {
            val shared = base(mainLine[index].title)
            var end = index + 1
            while (end < mainLine.size &&
                shared.isNotBlank() &&
                base(mainLine[end].title) == shared &&
                mainLine[end].title.contains(" - ")
            ) {
                end++
            }
            // The first entry of a run often carries no suffix at
            // all (the run's own name); it joins when the next
            // entries extend it.
            if (end - index >= 2 ||
                (end - index == 1 && index + 1 < mainLine.size &&
                    base(mainLine[index + 1].title) == shared &&
                    mainLine[index + 1].title.contains(" - "))
            ) {
                result += (index until end).toList()
                index = end
            } else {
                result += listOf(index)
                index++
            }
        }
        return result
    }
}
