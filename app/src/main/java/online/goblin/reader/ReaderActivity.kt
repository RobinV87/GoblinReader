package online.goblin.reader

import android.content.res.Configuration
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.app.AlertDialog
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.commitNow
import androidx.lifecycle.lifecycleScope
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.readium.r2.navigator.epub.EpubNavigatorFactory
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.epub.EpubPreferences
import org.readium.r2.navigator.preferences.ColumnCount
import org.readium.r2.navigator.preferences.FontFamily
import org.readium.r2.navigator.preferences.Spread
import org.readium.r2.navigator.preferences.Theme
import org.readium.r2.navigator.util.DirectionalNavigationAdapter
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.services.isRestricted
import org.readium.r2.shared.publication.Publication as ReadiumPublication
import org.readium.r2.shared.util.asset.AssetRetriever
import org.readium.r2.shared.util.http.DefaultHttpClient
import org.readium.r2.shared.util.getOrElse
import org.readium.r2.shared.util.toUrl
import org.readium.r2.streamer.PublicationOpener
import org.readium.r2.streamer.parser.DefaultPublicationParser

@OptIn(ExperimentalReadiumApi::class)
class ReaderActivity : FragmentActivity() {
    private val prefs by lazy { getSharedPreferences("reader", MODE_PRIVATE) }
    private lateinit var id: String
    private var publication: ReadiumPublication? = null
    private var navigator: EpubNavigatorFragment? = null
    private lateinit var container: FrameLayout
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        // The navigator requires a publication-backed factory, which is created asynchronously.
        // Restore its semantic locator ourselves rather than restoring a stale fragment instance.
        super.onCreate(null)
        id = intent.getStringExtra("book_id").orEmpty()
        if (!id.matches(Regex("[a-f0-9]{64}"))) { finish(); return }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val controls = LinearLayout(this)
        fun button(label: String, action: () -> Unit) {
            controls.addView(Button(this).apply { text = label; setOnClickListener { action() } })
        }
        button("Library") { finish() }
        button("Contents") { showContents() }
        button("Settings") { showSettings() }
        root.addView(controls)
        status = TextView(this).apply { text = "Opening book…" }
        root.addView(status)
        container = FrameLayout(this).apply { id = View.generateViewId() }
        root.addView(container, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        lifecycleScope.launch {
            try {
                val http = DefaultHttpClient()
                val retriever = AssetRetriever(contentResolver, http)
                val opener = PublicationOpener(DefaultPublicationParser(this@ReaderActivity, http, retriever, null))
                val asset = retriever.retrieve(File(filesDir, "books/$id.epub").toUrl()).getOrElse { error("Unable to open EPUB: $it") }
                val book = opener.open(asset, allowUserInteraction = false).getOrElse { error("Unable to parse EPUB: $it") }
                publication = book
                check(!book.isRestricted) { "This EPUB is protected and cannot be opened" }
                val saved = prefs.getString("locator:$id", null)?.let { runCatching { Locator.fromJSON(JSONObject(it)) }.getOrNull() }
                val legacyChapter = prefs.getInt(id, 0).coerceIn(0, book.readingOrder.lastIndex.coerceAtLeast(0))
                val initial = saved ?: book.readingOrder.getOrNull(legacyChapter)?.let { book.locatorFromLink(it) }
                supportFragmentManager.fragmentFactory = EpubNavigatorFactory(book).createFragmentFactory(initial, initialPreferences = preferences())
                supportFragmentManager.commitNow { add(container.id, EpubNavigatorFragment::class.java, null, "navigator") }
                val nav = supportFragmentManager.findFragmentByTag("navigator") as EpubNavigatorFragment
                navigator = nav
                nav.addInputListener(DirectionalNavigationAdapter(nav))
                status.text = book.metadata.title ?: "Reading"
                nav.currentLocator.collect { locator ->
                    prefs.edit().putString("locator:$id", locator.toJSON().toString()).apply()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                status.text = e.message ?: "Unable to open EPUB"
            }
        }
    }

    private fun preferences(): EpubPreferences {
        val twoPages = prefs.getBoolean("two_pages", false) && resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val families = listOf(FontFamily.SERIF, FontFamily.SANS_SERIF, FontFamily.OPEN_DYSLEXIC)
        return EpubPreferences(
            scroll = false,
            publisherStyles = false,
            columnCount = if (twoPages) ColumnCount.TWO else ColumnCount.ONE,
            spread = if (twoPages) Spread.ALWAYS else Spread.NEVER,
            fontFamily = families[prefs.getInt("font", 0).coerceIn(families.indices)],
            fontSize = prefs.getInt("zoom", 100) / 100.0,
            lineHeight = prefs.getInt("spacing", 150) / 100.0,
            pageMargins = prefs.getInt("margin", 20) / 20.0,
            theme = listOf(Theme.LIGHT, Theme.DARK, Theme.SEPIA)[prefs.getInt("theme", 0).coerceIn(0, 2)]
        )
    }

    private fun showContents() {
        val links = mutableListOf<Pair<Int, Link>>()
        fun visit(items: List<Link>, depth: Int) { items.forEach { links.add(depth to it); visit(it.children, depth + 1) } }
        visit(publication?.tableOfContents.orEmpty(), 0)
        if (links.isEmpty()) { AlertDialog.Builder(this).setMessage("This book has no table of contents.").setPositiveButton("Close", null).show(); return }
        AlertDialog.Builder(this).setTitle("Contents").setItems(links.map { (depth, link) -> "  ".repeat(depth) + (link.title ?: link.href.toString()) }.toTypedArray()) { _, index -> navigator?.go(links[index].second) }.setNegativeButton("Close", null).show()
    }

    private fun showSettings() {
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(32, 0, 32, 0) }
        fun choice(label: String, key: String, names: List<String>) {
            layout.addView(Button(this).apply {
                fun update() { text = "$label: ${names[prefs.getInt(key, 0).coerceIn(names.indices)]}" }
                update()
                setOnClickListener { prefs.edit().putInt(key, (prefs.getInt(key, 0) + 1) % names.size).apply(); update(); navigator?.submitPreferences(preferences()) }
            })
        }
        fun slider(label: String, key: String, default: Int, min: Int, max: Int) {
            val caption = TextView(this)
            layout.addView(caption)
            layout.addView(SeekBar(this).apply {
                this.max = max - min
                progress = prefs.getInt(key, default).coerceIn(min, max) - min
                caption.text = "$label: ${progress + min}"
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                        if (fromUser) { prefs.edit().putInt(key, value + min).apply(); caption.text = "$label: ${value + min}"; navigator?.submitPreferences(preferences()) }
                    }
                    override fun onStartTrackingTouch(bar: SeekBar) {}
                    override fun onStopTrackingTouch(bar: SeekBar) {}
                })
            })
        }
        choice("Theme", "theme", listOf("Light", "Dark", "Sepia"))
        choice("Font", "font", listOf("Serif", "Sans serif", "OpenDyslexic"))
        layout.addView(Button(this).apply {
            fun update() { text = "Two pages in landscape: ${if (prefs.getBoolean("two_pages", false)) "On" else "Off"}" }
            update(); setOnClickListener { prefs.edit().putBoolean("two_pages", !prefs.getBoolean("two_pages", false)).apply(); update(); navigator?.submitPreferences(preferences()) }
        })
        slider("Font size %", "zoom", 100, 70, 220)
        slider("Margins", "margin", 20, 8, 48)
        slider("Line spacing %", "spacing", 150, 110, 200)
        AlertDialog.Builder(this).setTitle("Reading settings").setView(layout).setPositiveButton("Done", null).show()
    }

    override fun onDestroy() {
        navigator?.let { supportFragmentManager.commitNow(allowStateLoss = true) { remove(it) } }
        publication?.close()
        super.onDestroy()
    }
}
