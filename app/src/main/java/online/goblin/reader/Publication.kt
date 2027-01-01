package online.goblin.reader

import java.io.*
import com.goblinengine.security.ArchiveGuard
import com.goblinengine.security.ArchiveLimits
import java.net.URI
import java.security.MessageDigest
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element

data class Publication(val id: String, val title: String, val spine: List<String>, val author: String = "", val coverPath: String? = null, val identifiers: List<String> = emptyList(), val comic: Boolean = false, val genres: List<String> = emptyList(), val series: String = "", val seriesNumber: Double? = null, val comicRtl: Boolean = false, val comicSinglePages: Set<Int> = emptySet(), val comicVolume: Int? = null)
object Books {
    const val LIMIT = 128L * 1024 * 1024
    fun copyBounded(input: InputStream, output: OutputStream, limit: Long = LIMIT) {
        val buffer = ByteArray(16384)
        var total = 0L
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            total += n
            require(total <= limit) { "Book exceeds size limit" }
            output.write(buffer, 0, n)
        }
    }
    fun resolve(base: String, href: String): String {
        val uri = URI(base).resolve(href).normalize()
        require(!uri.isAbsolute && uri.rawAuthority == null)
        val path = uri.path
        require(!path.startsWith("/") && path.split('/').none { it == ".." || it.contains('\\') })
        return path
    }
    private fun xml(zip: ZipFile, path: String): Element {
        val entry = zip.getEntry(path) ?: error("Missing EPUB metadata")
        val bytes = ByteArrayOutputStream()
        zip.getInputStream(entry).use { copyBounded(it, bytes, 2L * 1024 * 1024) }
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = true
        // EPUB metadata does not require DTDs. Reject declarations before parsing,
        // including UTF-16/32 encodings, without relying on Xerces-only features.
        val raw = bytes.toByteArray()
        val declarationScan = raw.toString(Charsets.ISO_8859_1).replace("\u0000", "")
        require(!declarationScan.contains("<!DOCTYPE", ignoreCase = true)) { "DTD declarations are not supported in EPUB metadata" }
        val builder = factory.newDocumentBuilder()
        builder.setEntityResolver { _, _ -> throw org.xml.sax.SAXException("External XML entities are not allowed") }
        return builder.parse(ByteArrayInputStream(raw)).documentElement
    }
    private fun Element.elements(name: String): List<Element> {
        val nodes = getElementsByTagNameNS("*", name)
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }
    internal fun validateProtection(zip: ZipFile) {
        require(zip.getEntry("META-INF/license.lcpl") == null && zip.getEntry("META-INF/rights.xml") == null) {
            "EPUB contains a rights or license record; authorized DRM support is not available"
        }
        if (zip.getEntry("META-INF/encryption.xml") == null) return
        val root = xml(zip, "META-INF/encryption.xml")
        require(root.localName == "encryption") { "Invalid EPUB encryption metadata" }
        for (entry in root.elements("EncryptedData")) {
            val algorithm = entry.elements("EncryptionMethod").singleOrNull()?.getAttribute("Algorithm")
            val href = entry.elements("CipherReference").singleOrNull()?.getAttribute("URI")
            val path = href?.let { resolve("", it) } ?: error("Invalid encrypted resource reference")
            val font = path.substringAfterLast('.').lowercase() in setOf("otf", "ttf", "woff", "woff2")
            require(font && zip.getEntry(path) != null && algorithm in setOf(
                "http://www.idpf.org/2008/embedding",
                "http://ns.adobe.com/pdf/enc#RC"
            )) { "Unsupported encrypted EPUB resource: $path" }
        }
    }
    // Only staged inputs are scanned in full; existing library refreshes remain cheap.
    private val publicationLimits = ArchiveLimits(maxCompressedBytes = BackupArchive.MAX_BOOK)

    fun inspectStaged(file: File, id: String): Publication {
        ArchiveGuard.inspect(file.toPath(), publicationLimits)
        return inspect(file, id)
    }

    fun inspect(file: File, id: String): Publication {
        if (file.extension == "cbz") return inspectComic(file, id)
        return inspectEpub(file, id)
    }
    private fun inspectComic(file: File, id: String, title: String = "Comic " + id.take(8)): Publication {
        val pages = ComicArchive.pages(file)
        val info = runCatching { ZipFile(file).use { zip ->
            val entry = zip.getEntry("ComicInfo.xml") ?: return@use null
            xml(zip, entry.name)
        } }.getOrNull()
        fun field(name: String): String = info?.elements(name)?.firstOrNull()?.textContent?.trim().orEmpty()
        val number = field("Number").toDoubleOrNull()?.takeIf { it.isFinite() && it in 0.0..100000.0 }
        val pageNodes = info?.elements("Page").orEmpty()
        val singlePages = pageNodes.filter { it.getAttribute("DoublePage").equals("true", true) }
            .mapNotNull { it.getAttribute("Image").toIntOrNull() }.filter { it in pages.indices }.toSet()
        return Publication(id, field("Title").ifBlank { title }.take(500), pages, author = field("Writer").take(500),
            coverPath = pages.first(), comic = true,
            genres = field("Genre").split(',').map { it.trim().take(120) }.filter { it.isNotBlank() }.distinct().take(32),
            series = field("Series").take(200), seriesNumber = number,
            comicRtl = field("Manga").equals("YesAndRightToLeft", true), comicSinglePages = singlePages,
            comicVolume = field("Volume").toIntOrNull()?.takeIf { it in 1..9999 })
    }
    private fun inspectEpub(file: File, id: String): Publication = ZipFile(file).use { zip ->
        require(zip.size() <= 10000) { "Too many archive entries" }
        validateProtection(zip)
        val mime = zip.getEntry("mimetype") ?: error("Not an EPUB")
        val mimeBytes = ByteArrayOutputStream()
        zip.getInputStream(mime).use { copyBounded(it, mimeBytes, 64L) }
        require(mimeBytes.toString("UTF-8") == "application/epub+zip") { "Not an EPUB" }
        val opf = xml(zip, "META-INF/container.xml").elements("rootfile").first().getAttribute("full-path")
        val packageDoc = xml(zip, resolve("", opf))
        val manifest = packageDoc.elements("item").associate { it.getAttribute("id") to it.getAttribute("href") }
        val spine = packageDoc.elements("itemref").map { resolve(opf, manifest.getValue(it.getAttribute("idref"))) }
        require(spine.isNotEmpty() && spine.all { zip.getEntry(it) != null }) { "Invalid reading order" }
        val coverId = packageDoc.elements("meta").firstOrNull { it.getAttribute("name") == "cover" }?.getAttribute("content")
        val cover = packageDoc.elements("item").firstOrNull {
            it.getAttribute("properties").split(Regex("\\s+")).contains("cover-image") ||
                (coverId != null && it.getAttribute("id") == coverId)
        }?.let { runCatching { resolve(opf, it.getAttribute("href")) }.getOrNull() }
        val metadata = packageDoc.elements("metadata").firstOrNull() ?: packageDoc
        val metas = metadata.elements("meta")
        // EPUB 3 collection metadata and EPUB 2 Calibre series metadata.
        val collections = metas.filter { it.getAttribute("property") == "belongs-to-collection" }
        val collection = collections.firstOrNull { candidate ->
            val ref = "#" + candidate.getAttribute("id")
            metas.any { it.getAttribute("refines") == ref && it.getAttribute("property") == "collection-type" && it.textContent.trim() == "series" }
        }
        val calibreSeries = metas.firstOrNull { it.getAttribute("name") == "calibre:series" }?.getAttribute("content")
        val series = (collection?.textContent ?: calibreSeries.orEmpty()).trim().take(200)
        val seriesNumber = (collection?.let { candidate ->
            metas.firstOrNull { it.getAttribute("refines") == "#" + candidate.getAttribute("id") &&
                it.getAttribute("property") == "group-position" }?.textContent
        } ?: metas.firstOrNull { it.getAttribute("name") == "calibre:series_index" }?.getAttribute("content"))
            ?.trim()?.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 && it <= 100000 }
        val genres = metadata.elements("subject").map { it.textContent.trim().take(120) }.filter { it.isNotBlank() }.distinct().take(32)
        Publication(id, metadata.elements("title").firstOrNull()?.textContent ?: "Untitled", spine,
            metadata.elements("creator").joinToString(", ") { it.textContent }, cover,
            metadata.elements("identifier").map { it.textContent }.take(32), genres = genres, series = series, seriesNumber = seriesNumber)
    }
    fun import(input: InputStream, directory: File, allowComic: Boolean = false): Publication {
        directory.mkdirs()
        var tmp = File.createTempFile("import-", ".tmp", directory)
        try {
            input.use { source -> tmp.outputStream().use { copyBounded(source, it) } }
            if (allowComic && RarComic.version(tmp) != 0) {
                val converted = File.createTempFile("comic-", ".tmp", directory)
                try { RarComic.convert(tmp, converted); tmp.delete(); tmp = converted }
                catch (e: Exception) { converted.delete(); throw e }
            }
            // RAR conversion is independently bounded; validate its resulting ZIP too.
            // Validate before opening a ZipFile for format detection or parsing metadata.
            ArchiveGuard.inspect(tmp.toPath(), publicationLimits)
            val digest = MessageDigest.getInstance("SHA-256")
            tmp.inputStream().use { stream ->
                val buffer = ByteArray(16384)
                while (true) { val n = stream.read(buffer); if (n < 0) break; digest.update(buffer, 0, n) }
            }
            val id = digest.digest().joinToString("") { "%02x".format(it) }
            val isEpub = ZipFile(tmp).use { it.getEntry("mimetype") != null || it.getEntry("META-INF/container.xml") != null }
            val book = if (allowComic && !isEpub) inspectComic(tmp, id) else inspectEpub(tmp, id)
            val target = File(directory, "$id." + if (book.comic) "cbz" else "epub")
            if (!target.exists()) check(tmp.renameTo(target)) { "Unable to save book" }
            return book
        } finally { tmp.delete() }
    }
}
