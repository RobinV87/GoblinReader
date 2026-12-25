package online.goblin.reader

import java.util.Locale

/** Directly asserted clauses only. No pronoun resolution, guesses, or inferred alliances. */
internal data class CodexAssertion(
    val subject: String,
    val kind: BrainFactKind,
    val statement: String,
    val target: String? = null,
    val detail: String = "",
    val reciprocal: Boolean = false,
)

internal class CodexIntelligence(names: String) {
    private val flags = RegexOption.IGNORE_CASE
    private val name = """(?<![\p{L}\p{N}'’])($names)(?![\p{L}\p{N}'’])"""
    private val possessiveName = """(?<![\p{L}\p{N}'’])($names)(?:['’]s)\b"""
    private val end = """(?=\s*(?:[.!?,;:]|$|["”]))"""
    private val roles = "wife|husband|spouse|sister|brother|sibling|mother|father|parent|daughter|son|child|friend|best friend|partner|mentor|student|servant|secretary|assistant|enemy|rival|ally|commander|protege|protégé"
    private val possessive = Regex("""$name\s+(is|was)\s+$possessiveName\s+($roles)$end""", flags)
    private val reversedPossessive = Regex("""$possessiveName\s+($roles)\s+(is|was)\s+$name$end""", flags)
    private val relation = Regex("""$name\s+(is|was)\s+(?:a|an|the)\s+($roles)\s+of\s+$name$end""", flags)
    private val allied = Regex("""$name\s+(allied with|became allies with|befriended|married|divorced|betrayed|became enemies with)\s+$name$end""", flags)
    private val affiliation = Regex("""$name\s+(joined|left|defected from|resigned from|was expelled from|was recruited by|was promoted by)\s+$name$end""", flags)
    private val travel = Regex("""$name\s+(arrived at|arrived in|returned to|escaped from|fled from|departed from|travelled to|traveled to|moved to)\s+$name$end""", flags)
    private val action = Regex("""$name\s+(rescued|saved|captured|arrested|defeated|killed|met|discovered|inherited|lost|destroyed|founded|created)\s+$name$end""", flags)
    private val individual = Regex("""$name\s+(died|escaped|vanished|disappeared|returned|surrendered|resigned|was arrested|was captured|was injured|was killed|was crowned|was promoted)$end""", flags)
    private val roleChange = Regex("""$name\s+(became|was appointed|was crowned|was elected|was promoted to)\s+(?:the\s+|a\s+|an\s+)?(king|queen|captain|commander|leader|director|president|emperor|empress|heir|general|chief)(?:\s+of\s+$name)?$end""", flags)
    private val looks = Regex("""$name\s+(has|had)\s+((?:long|short|curly|straight|dark|light|blond|blonde|black|brown|red|white|grey|gray|silver|golden|green|blue|hazel|violet|amber)(?:\s+(?:long|short|curly|straight|dark|light|blond|blonde|black|brown|red|white|grey|gray|silver|golden|green|blue|hazel|violet|amber)){0,2}\s+(?:hair|eyes|fur|scales|skin))$end""", flags)
    private val age = Regex("""$name\s+(is|was)\s+([0-9]{1,3}|(?:[a-z]+-)?[a-z]+)\s+years old$end""", flags)
    private val ageApposition = Regex("""$name,\s+(?:aged\s+)?([0-9]{1,3}|(?:[a-z]+-)?[a-z]+)\s+years old\s*(?=,|[.;:]|$)""", flags)
    private val eyewear = Regex("""$name\s+(wore|wears|had)\s+((?:(?:round|thick|thin|wire-rimmed|black|large|small)\s+){0,2}(?:glasses|spectacles))$end""", flags)
    // Explicit, subject-bound narrative forms common in prose. Preserve
    // wording and tense rather than invent a character biography.
    private val kinship = "(?:mother|father|parents?|sister|brother|daughter|son|husband|wife|spouse|uncle|aunt|cousin|grandfather|grandmother|guardian)"
    private val office = "(?:emperor|empress|king|queen|prince|princess|heir|regent|duke|duchess|chancellor|minister|captain|commander|general|governor|mayor|president|ambassador)"
    private val namedKinApposition = Regex("""$possessiveName\s+($kinship),\s*$name\s*(?=,|[.;:]|$)""", flags)
    private val numberedKin = Regex("""$name\s+(?:is|was)\s+(?:the\s+)?(?:(?:first|second|third|fourth|fifth|sixth|eldest|oldest|youngest|only)\s+)?($kinship)\s+of\s+$name$end""", flags)
    private val kinOffice = Regex("""$possessiveName\s+($kinship)\s+(?:is|was)\s+(?:the\s+)?($office)$end""", flags)
    private val subjectOffice = Regex("""$name\s+(?:is|was|became)\s+(?:the\s+)?($office)$end""", flags)
    private val birth = Regex("""$name\s+was\s+born\s+(?:in|at)\s+$name$end""", flags)
    private val succession = Regex("""$name\s+succeeded\s+$name\s+as\s+(?:the\s+)?($office)$end""", flags)
    // Only a narrow, explicit identification parenthetical is accepted. Its
    // attribution is retained in the fact; claims inside it are never mined.
    private val regaliaAttribution = Regex("""(?<=\bwearing)\s+\(([\p{Lu}][\p{L}'’.-]*(?:\s+[\p{Lu}][\p{L}'’.-]*){0,3})\s+told\s+(?:him|her|them|me|us)(?:\s+in\s+(?:a|an)\s+(?:[\p{L}-]+\s+){0,2}(?:whisper|voice))?\)\s+""")
    private val regalia = Regex("""\b(?:wearing|wore|wears)\s+(?:the\s+)?(?:full\s+)?(ceremonial regalia|uniforms?)\s+of\s+(?:the\s+)?$name$end""", flags)

    fun regaliaEvidence(text: String): List<CodexAssertion> {
        val attribution = regaliaAttribution.findAll(text).toList()
        if (attribution.size > 1) return emptyList()
        val insertion = attribution.singleOrNull()
        val speaker = insertion?.groupValues?.get(1)
        val narrative = if (speaker != null) regaliaAttribution.replace(text, " ") else text
        if (!certain(narrative) || Regex("""(?<![\p{L}\p{N}])['‘]""").containsMatchIn(narrative)) return emptyList()
        return regalia.findAll(narrative).filter { m ->
            // Credit only the identification immediately following this
            // wearing verb, never a different outfit in the same sentence.
            insertion == null || m.range.first + "wearing".length == insertion.range.first
        }.map { m ->
            val equipment = m.groupValues[1].lowercase(Locale.ROOT)
            val group = m.groupValues[2]
            val credit = speaker?.let { " (identified by $it)" }.orEmpty()
            CodexAssertion(group, BrainFactKind.DESCRIPTION,
                "The passage describes $equipment of $group$credit", detail = equipment)
        }.toList()
    }

    // Reject contextual qualifications rather than turn guesses, conditions or speech reports into facts.
    private val eventCue = Regex("""\b(?:is|was|has|had|joined|left|defected|resigned|allied|became|befriended|married|divorced|betrayed|arrived|returned|escaped|fled|departed|travelled|traveled|moved|rescued|saved|captured|arrested|defeated|killed|met|discovered|inherited|lost|destroyed|founded|created|died|vanished|disappeared|surrendered)\b""", flags)
    companion object {
        private val directCue = Regex("""^\s+(?:(?:has|had)\s+(?:long|short|curly|straight|dark|light|blond|blonde|black|brown|red|white|grey|gray|silver|golden|green|blue|hazel|violet|amber)\b|(?:is|was)\s+(?:[0-9]{1,3}\s+years old|[\p{L}]+\s+years old|[\p{Lu}][\p{L}'’.-]*(?:['’]s)\s+)|(?:died|escaped|vanished|disappeared|returned|surrendered|resigned|joined|defected|became|befriended|married|divorced|betrayed|rescued|captured|arrested|defeated|killed|met|inherited|founded|created|arrived|fled)\b)""")
        fun directSubjectCue(afterName: String): Boolean = directCue.containsMatchIn(afterName)
        fun certain(text: String): Boolean {
            val lower = text.lowercase(Locale.ROOT)
            return !lower.contains('?') && !lower.contains('“') && !lower.contains('”') &&
                !lower.contains('"') && !text.trimStart().startsWith("‘") && !text.trimStart().startsWith("'") && !certaintyReject.containsMatchIn(text)
        }
        // Keep independent, certain leading clauses even when a later
        // semicolon-delimited clause is uncertain. Never cross a rejected
        // clause, quotation, question or conditional scope.
        fun narrativeClauses(text: String): List<String> {
            if (certain(text)) return listOf(text)
            if (';' !in text || text.any { it in charArrayOf('?', '"', '“', '”', '‘', '’') } ||
                text.trimStart().startsWith("'") ||
                Regex("""\b(?:if|unless|whether|provided that|as long as)\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)) {
                return emptyList()
            }
            return text.split(';').map { it.trim() }.takeWhile { it.isNotBlank() && certain(it) }
        }
        private val certaintyReject = Regex("""\b(?:if|unless|whether|perhaps|maybe|possibly|probably|apparently|allegedly|supposedly|rumou?r(?:ed|s)?|seemed|seems|pretended|claimed|claims|believed|believes|suspected|suspects|imagined|dreamed|thought|thinks|might|could|would|should|not|never|no longer|almost|nearly|wanted to|planned to|hoped to|was going to|according to|as though|as if|said|says|asked|asks|replied|whispered|shouted|told|insisted|suggested|wondered|heard)\b""", RegexOption.IGNORE_CASE)
    }

    fun extract(text: String): List<CodexAssertion> {
        if (!certain(text)) return emptyList()
        if (!eventCue.containsMatchIn(text) && !ageApposition.containsMatchIn(text) && !eyewear.containsMatchIn(text) && !namedKinApposition.containsMatchIn(text) && !succession.containsMatchIn(text)) return emptyList()
        val out = mutableListOf<CodexAssertion>()
        fun add(subject: String, kind: BrainFactKind, statement: String, target: String? = null, detail: String = "", reciprocal: Boolean = false) {
            if (target != null && BookBrain.normalize(subject) == BookBrain.normalize(target)) return
            out += CodexAssertion(subject, kind, statement.trim(), target, detail, reciprocal)
        }
        fun family(subject: String, tense: String, target: String, role: String) {
            add(subject, BrainFactKind.RELATIONSHIP, "$subject $tense $target's $role", target, role, true)
        }
        possessive.findAll(text).forEach { m ->
            family(m.groupValues[1], m.groupValues[2], m.groupValues[3], m.groupValues[4])
        }
        reversedPossessive.findAll(text).forEach { m ->
            family(m.groupValues[4], m.groupValues[3], m.groupValues[1], m.groupValues[2])
        }
        relation.findAll(text).forEach { m ->
            family(m.groupValues[1], m.groupValues[2], m.groupValues[4], m.groupValues[3])
        }
        allied.findAll(text).forEach { m ->
            add(m.groupValues[1], BrainFactKind.RELATIONSHIP, m.value, m.groupValues[3], m.groupValues[2], true)
            add(m.groupValues[1], BrainFactKind.EVENT, m.value, m.groupValues[3], m.groupValues[2], true)
        }
        affiliation.findAll(text).forEach { m ->
            add(m.groupValues[1], BrainFactKind.EVENT, m.value, m.groupValues[3], m.groupValues[2], true)
            if (m.groupValues[2].lowercase(Locale.ROOT) in setOf("joined", "left", "defected from", "resigned from", "was expelled from")) {
                add(m.groupValues[1], BrainFactKind.MEMBERSHIP, m.value, m.groupValues[3], m.groupValues[2], true)
            }
        }
        travel.findAll(text).forEach { m -> add(m.groupValues[1], BrainFactKind.EVENT, m.value, m.groupValues[3], m.groupValues[2]) }
        action.findAll(text).forEach { m -> add(m.groupValues[1], BrainFactKind.EVENT, m.value, m.groupValues[3], m.groupValues[2], true) }
        individual.findAll(text).forEach { m -> add(m.groupValues[1], BrainFactKind.EVENT, m.value, detail = m.groupValues[2]) }
        roleChange.findAll(text).forEach { m -> add(m.groupValues[1], BrainFactKind.EVENT, m.value, m.groupValues[4].takeIf { it.isNotBlank() }, m.groupValues[2]) }
        looks.findAll(text).forEach { m -> add(m.groupValues[1], BrainFactKind.DESCRIPTION, m.value, detail = m.groupValues[3]) }
        age.findAll(text).forEach { m -> add(m.groupValues[1], BrainFactKind.DESCRIPTION, m.value, detail = m.groupValues[3]) }
        ageApposition.findAll(text).forEach { m ->
            add(m.groupValues[1], BrainFactKind.DESCRIPTION, m.value, detail = m.groupValues[2] + " years old")
        }
        eyewear.findAll(text).forEach { m ->
            add(m.groupValues[1], BrainFactKind.DESCRIPTION, m.value, detail = m.groupValues[3])
        }
        namedKinApposition.findAll(text).forEach { m ->
            add(m.groupValues[1], BrainFactKind.RELATIONSHIP, m.value, m.groupValues[3], m.groupValues[2], true)
        }
        numberedKin.findAll(text).forEach { m ->
            add(m.groupValues[1], BrainFactKind.RELATIONSHIP, m.value, m.groupValues[3], m.groupValues[2], true)
        }
        kinOffice.findAll(text).forEach { m ->
            add(m.groupValues[1], BrainFactKind.RELATIONSHIP, m.value, detail = m.groupValues[2])
        }
        subjectOffice.findAll(text).forEach { m ->
            add(m.groupValues[1], BrainFactKind.ROLE, m.value, detail = m.groupValues[2])
        }
        birth.findAll(text).forEach { m ->
            add(m.groupValues[1], BrainFactKind.LOCATION, m.value, m.groupValues[2])
        }
        succession.findAll(text).forEach { m ->
            add(m.groupValues[1], BrainFactKind.EVENT, m.value, m.groupValues[2], m.groupValues[3])
        }
        return out.distinctBy { listOf(BookBrain.normalize(it.subject), it.kind.name, BookBrain.normalize(it.statement)) }
    }
}
