package online.goblin.reader

import org.junit.Assert.*
import org.junit.Test

class ComicShelfRulesTest {
    private fun item(id: String, title: String, series: String = "", number: Double? = null,
                     volume: Int? = null, comic: Boolean = true, data: LibraryBookData? = null,
                     progress: Float? = null, recent: Long = 0) =
        LibraryItem(Publication(id, title, listOf("1.jpg"), comic = comic, series = series,
            seriesNumber = number, comicVolume = volume), data, progress, 0, recent)

    @Test fun recognizesFilenameIssuesWithoutGuessingYears() {
        assertEquals(ComicShelfRules.Guess("Doom", 3.0, "2025"), ComicShelfRules.infer("Doom 003 (2025) (digital) (Scanner).cbr"))
        assertEquals(ComicShelfRules.Guess("Doom", 10.5, null), ComicShelfRules.infer("Doom #10.5"))
        assertNull(ComicShelfRules.infer("Doom 2025"))
        assertNull(ComicShelfRules.infer("Doom 2"))
        assertNull(ComicShelfRules.infer("Doctor Doom"))
    }
    @Test fun explicitMetadataWins() {
        val original = item("a", "Doom 003", "Official", 7.0)
        assertEquals("Official", original.series)
        assertEquals(7.0, original.number!!, .001)
        val edited = original.copy(data = LibraryBookData("a", series = "", seriesNumberSet = true))
        assertEquals("", edited.series)
        assertNull(edited.number)
        assertNull(item("b", "Doom 003", "Other").number)
    }
    @Test fun shelvesExcludeEpubAndSeparateRuns() {
        val comics = listOf(item("a", "Doom 002 (2025)"), item("b", "doom 010 (2025)"),
            item("c", "Doom 001 (2019)"), item("d", "Unknown"), item("e", "Doom #4", comic = false),
            item("f", "Official 1", "Official", 1.0, 1), item("g", "Official 2", "Official", 2.0, 2))
        val groups = ComicShelfRules.groups(comics)
        assertEquals(5, groups.size)
        assertEquals(listOf("a", "b"), groups.getValue("Doom · 2025").map { it.book.id })
        assertEquals(6, groups.values.sumOf { it.size })
    }
    @Test fun nextIsNumericAndAvoidsDuplicateOrDifferentVolume() {
        val first = item("a", "Doom #2", "Doom", 2.0, 1)
        val tenth = item("b", "Doom #10", "Doom", 10.0, 1)
        val third = item("c", "Doom #3", "Doom", 3.0, 2)
        val unknown = item("d", "Special", "Doom", volume = 1)
        assertEquals("b", ComicShelfRules.next(listOf(first,tenth,third,unknown), "a")?.book?.id)
        assertNull(ComicShelfRules.next(listOf(first,tenth,tenth.copy(book = tenth.book.copy(id = "e"))), "a"))
        assertNull(ComicShelfRules.next(listOf(first,third), "a"))
        assertNull(ComicShelfRules.next(listOf(unknown,tenth), "d"))
        assertEquals(listOf("a","b","d"), ComicShelfRules.order(listOf(unknown,tenth,first)).map { it.book.id })
    }
    @Test fun resumePrefersReadingThenUnread() {
        val first = item("a", "Doom #1", progress = 1f)
        val second = item("b", "Doom #2")
        val third = item("c", "Doom #3", progress = .3f, recent = 9)
        assertEquals("c", ComicShelfRules.resume(listOf(first,second,third))?.book?.id)
        assertEquals("b", ComicShelfRules.resume(listOf(first,second))?.book?.id)
        assertNull(ComicShelfRules.resume(listOf(first)))
    }
}
