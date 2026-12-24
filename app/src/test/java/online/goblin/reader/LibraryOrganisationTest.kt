package online.goblin.reader

import org.junit.Assert.*
import org.junit.Test

class LibraryOrganisationTest {
    private val a = "a".repeat(64)
    private val b = "b".repeat(64)
    private val c = "c".repeat(64)

    @Test fun nestedFoldersDoNotDuplicateOrDeleteBooks() {
        var state = LibraryRules.createFolder(LibraryOrganisation(), "Fantasy", null)
        val fantasy = state.folders.single().id
        state = LibraryRules.createFolder(state, "Series", fantasy)
        val series = state.folders.last().id
        state = LibraryRules.createFolder(state, "Favourites", null)
        val favourites = state.folders.last().id
        state = LibraryRules.assign(state, setOf(a, b), series, true)
        state = LibraryRules.assign(state, setOf(a), favourites, true)
        assertEquals(2, state.books.size)
        assertEquals(setOf(series, favourites), state.books.first { it.id == a }.folders)
        assertThrows(IllegalArgumentException::class.java) { LibraryRules.editFolder(state, fantasy, "Fantasy", series) }
        assertThrows(IllegalArgumentException::class.java) { LibraryRules.createFolder(state, "fantasy", null) }
        state = LibraryRules.deleteFolder(state, fantasy)
        assertEquals(listOf(favourites), LibraryRules.activeFolders(state).map { it.id })
        assertEquals(setOf(favourites), state.books.first { it.id == a }.folders)
        assertTrue(state.books.first { it.id == b }.folders.isEmpty())
        assertEquals(state, LibraryRules.decode(LibraryRules.encode(state)))
    }

    private fun item(id: String, title: String, author: String, number: Double?, progress: Float?, added: Long, recent: Long,
                     comic: Boolean = false, override: LibraryBookData? = null) =
        LibraryItem(Publication(id, title, listOf("page"), author, comic = comic, genres = listOf("Fantasy", "Adventure"),
            series = "Saga", seriesNumber = number), override, progress, added, recent)

    @Test fun smartGroupsAndSeriesOrderUseMetadataOverrides() {
        val one = item(a, "Zebra", "Author A", 1.0, null, 10, 0)
        val two = item(b, "Alpha", "Author B", 10.0, .3f, 20, 100,
            override = LibraryBookData(b, title = "Corrected", genres = listOf("fantasy", "Magic"), seriesNumber = 2.0, seriesNumberSet = true))
        val three = item(c, "Beta", "Author A", 1.5, 1f, 30, 200, comic = true)
        val books = listOf(one, two, three)
        assertEquals(listOf(a, c, b), LibraryRules.sort(books, LibrarySort.SERIES, true).map { it.book.id })
        assertEquals(listOf(c, b, a), LibraryRules.sort(books, LibrarySort.RECENT, false).map { it.book.id })
        assertEquals(listOf(c, b, a), LibraryRules.sort(books, LibrarySort.ADDED, false).map { it.book.id })
        assertEquals(listOf(b), LibraryRules.filter(books, "corrected magic", LibraryFilter.READING, LibraryFormat.EPUB).map { it.book.id })
        assertEquals(listOf(a), LibraryRules.filter(books, "", LibraryFilter.UNREAD, LibraryFormat.ALL).map { it.book.id })
        assertEquals(listOf(c), LibraryRules.filter(books, "", LibraryFilter.FINISHED, LibraryFormat.COMIC).map { it.book.id })
        assertEquals(3, LibraryRules.groups(books, LibraryGroup.GENRES).getValue("Fantasy").size)
        assertEquals(3, LibraryRules.groups(books, LibraryGroup.SERIES).getValue("Saga").size)
        assertEquals(2, LibraryRules.groups(books, LibraryGroup.AUTHORS).getValue("Author A").size)
        val manual = one.copy(data = LibraryBookData(a, status = "finished"))
        assertEquals("finished", manual.status)
    }

    @Test fun backupPreservesFolderDeletionAndNewestMetadata() {
        var initial = LibraryRules.createFolder(LibraryOrganisation(), "Original", null)
        val folder = initial.folders.single().id
        initial = LibraryRules.assign(initial, setOf(a), folder, true)
        val oldBook = initial.books.single()
        val latest = LibraryRules.updateBook(initial, oldBook.copy(title = "Fixed title", series = "Trilogy", seriesNumber = 2.0, seriesNumberSet = true))
        val deleted = LibraryRules.deleteFolder(latest, folder)
        val restored = LibraryRules.decode(LibraryRules.mergeBackup(LibraryRules.encode(deleted), LibraryRules.encode(initial)))
        assertTrue(LibraryRules.activeFolders(restored).isEmpty())
        assertEquals("Fixed title", restored.books.single().title)
        assertTrue(restored.books.single().folders.isEmpty())
    }

    @Test fun conflictingFolderTreesAreDetachedInsteadOfLosingBooks() {
        var state = LibraryRules.createFolder(LibraryOrganisation(), "A", null)
        state = LibraryRules.createFolder(state, "B", null)
        val first = state.folders[0].id
        val second = state.folders[1].id
        state = LibraryRules.assign(state, setOf(a), first, true)
        val local = LibraryRules.editFolder(state, first, "A", second)
        val remote = LibraryRules.editFolder(state, second, "B", first)
        val merged = LibraryRules.merge(local, remote)
        assertEquals(2, LibraryRules.activeFolders(merged).size)
        assertTrue(merged.folders.all { it.parent == null })
        assertEquals(setOf(first), merged.books.single().folders)
    }
}
