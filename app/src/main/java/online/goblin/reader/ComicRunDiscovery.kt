package online.goblin.reader

/** A starter reading order is issue metadata, not an edition identity or a
 * claim that every tie-in is required. Order is editorial, never a live ranking. */
internal data class ComicRunGuide(val title: String, val characters: List<String>,
    val publisher: String, val kind: String, val note: String, val issues: List<String>)

internal object ComicRunDiscovery {
    private fun issues(series: String, year: Int, numbers: IntRange) =
        numbers.map { "$series #$it ($year)" }

    val guides = listOf(
        ComicRunGuide("Books of Doom", listOf("Doctor Doom", "Victor von Doom"), "Marvel", "Limited series",
            "Six-issue origin miniseries.", issues("Books of Doom", 2005, 1..6)),
        ComicRunGuide("Doomwar", listOf("Doctor Doom", "Black Panther", "T'Challa", "Shuri"), "Marvel", "Limited series",
            "Main six-issue event.", issues("Doomwar", 2010, 1..6)),
        ComicRunGuide("Infamous Iron Man", listOf("Doctor Doom", "Victor von Doom", "Iron Man"), "Marvel", "Series",
            "Twelve numbered issues.", issues("Infamous Iron Man", 2016, 1..12)),
        ComicRunGuide("Vision", listOf("Vision", "Avengers"), "Marvel", "Series",
            "Twelve numbered issues of the 2015 series.", issues("Vision", 2015, 1..12)),
        ComicRunGuide("Secret Wars (2015)", listOf("Doctor Doom", "Fantastic Four", "Avengers", "Reed Richards"), "Marvel", "Event",
            "Main event only; preceding stories and tie-ins are not included.", issues("Secret Wars", 2015, 1..9)),
        ComicRunGuide("Iron Man: Extremis", listOf("Iron Man", "Tony Stark"), "Marvel", "Story arc",
            "Opening six issues of the 2005 Iron Man series.", issues("Iron Man", 2005, 1..6)),
        ComicRunGuide("Daredevil: Born Again", listOf("Daredevil", "Matt Murdock", "Kingpin"), "Marvel", "Story arc",
            "Original seven-issue arc.", issues("Daredevil", 1964, 227..233)),
        ComicRunGuide("Hawkeye: Fraction and Aja era", listOf("Hawkeye", "Clint Barton", "Kate Bishop"), "Marvel", "Series",
            "Main numbered issues in publication order; annual and extras excluded.", issues("Hawkeye", 2012, 1..22)),
        ComicRunGuide("Batman: Year One", listOf("Batman", "Bruce Wayne", "Jim Gordon"), "DC", "Story arc",
            "Original four issues.", issues("Batman", 1940, 404..407)),
        ComicRunGuide("The Dark Knight Returns", listOf("Batman", "Bruce Wayne", "Superman"), "DC", "Limited series",
            "Original four-issue miniseries.", issues("Batman: The Dark Knight Returns", 1986, 1..4)),
        ComicRunGuide("All-Star Superman", listOf("Superman", "Clark Kent", "Lex Luthor"), "DC", "Limited series",
            "Original twelve issues.", issues("All-Star Superman", 2005, 1..12)),
        ComicRunGuide("Spider-Man: Kraven's Last Hunt", listOf("Spider-Man", "Peter Parker", "Kraven"), "Marvel", "Crossover",
            "Six chapters in story order.", listOf("Web of Spider-Man #31 (1985)",
                "The Amazing Spider-Man #293 (1963)", "Peter Parker, The Spectacular Spider-Man #131 (1976)",
                "Web of Spider-Man #32 (1985)", "The Amazing Spider-Man #294 (1963)",
                "Peter Parker, The Spectacular Spider-Man #132 (1976)"))
    )

    fun search(query: String, additional: List<ComicRunGuide> = emptyList()): List<ComicRunGuide> {
        val terms = query.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        return (guides + additional).distinctBy { it.title.lowercase(java.util.Locale.ROOT) }.filter { guide ->
            val haystack = (listOf(guide.title, guide.publisher, guide.kind) + guide.characters).joinToString(" ")
            terms.all { haystack.contains(it, ignoreCase = true) }
        }
    }

    /** Keep source assignment explicit. A candidate is not a verified copy. */
    fun importGuide(state: ComicRunState, guide: ComicRunGuide, assignments: Map<String, String> = emptyMap(),
                    remoteAssignments: Map<String, ComicRunRemote> = emptyMap()): ComicRunState {
        require(guide.issues.size in 1..ComicRunRules.MAX_SLOTS && guide.issues.distinct().size == guide.issues.size)
        require(guide.issues.all { ComicShelfRules.infer(it) != null })
        require(ComicRunRules.active(state).none { it.title.equals(guide.title, ignoreCase = true) }) {
            "A run with this name already exists"
        }
        require(assignments.keys.all { it in guide.issues })
        require(remoteAssignments.keys.all { it in guide.issues } && assignments.keys.intersect(remoteAssignments.keys).isEmpty())
        require(remoteAssignments.values.map { it.sourceId }.distinct().size == remoteAssignments.size)
        require(assignments.values.distinct().size == assignments.size)
        val created = ComicRunRules.create(state, guide.title)
        val id = created.runs.last().id
        return guide.issues.fold(created) { next, label ->
            val withSlot = ComicRunRules.placeholder(next, id, label)
            val source = assignments[label]
            val slotId = withSlot.runs.last().slots.last().id
            val remote = remoteAssignments[label]
            when {
                source != null -> ComicRunRules.assign(withSlot, id, slotId, source)
                remote != null -> ComicRunRules.assignRemote(withSlot, id, slotId, remote)
                else -> withSlot
            }
        }
    }
}
