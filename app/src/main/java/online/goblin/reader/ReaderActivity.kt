package online.goblin.reader

import android.content.res.Configuration
import android.os.Bundle
import android.view.View
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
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
    private var sessions: ReadingSessions? = null
    private var publication: ReadiumPublication? = null
    private var navigator: EpubNavigatorFragment? = null
    private lateinit var container: FrameLayout
    private lateinit var status: TextView
    private lateinit var root: LinearLayout
    private lateinit var controls: LinearLayout
    private lateinit var footer: TextView
    private var currentLocation: Locator? = null
    private var immersive = false
    private val marks by lazy { ReaderMarks(prefs, id) }
    private fun toggleImmersive() {
        immersive = !immersive
        controls.visibility = if (immersive) View.GONE else View.VISIBLE
        status.visibility = if (immersive) View.GONE else View.VISIBLE
        footer.contentDescription = if (immersive) "Show reading controls" else "Hide reading controls"
        val controller = WindowInsetsControllerCompat(window, root)
        if (immersive) {
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else controller.show(WindowInsetsCompat.Type.systemBars())
    }
    private fun saveMark() {
        val location = currentLocation ?: return
        val input = android.widget.EditText(this).apply { hint = "Optional note"; maxLines = 4 }
        AlertDialog.Builder(this).setTitle("Bookmark this location").setView(input)
            .setPositiveButton("Save") { _, _ ->
                runCatching { marks.add(location.toJSON(), input.text.toString()) }
                    .onSuccess { android.widget.Toast.makeText(this, "Bookmark saved", android.widget.Toast.LENGTH_SHORT).show() }
                    .onFailure { android.widget.Toast.makeText(this, it.message ?: "Cannot save bookmark", android.widget.Toast.LENGTH_LONG).show() }
            }.setNegativeButton("Cancel", null).show()
    }
    private fun showMarks() {
        val rows = marks.list()
        if (rows.isEmpty()) {
            AlertDialog.Builder(this).setMessage("No bookmarks yet. Hold the footer to save your place.").setPositiveButton("Close", null).show()
            return
        }
        AlertDialog.Builder(this).setTitle("Bookmarks & notes")
            .setItems(rows.map { row ->
                val location = row.getJSONObject("locator")
                val progress = location.optJSONObject("locations")?.optDouble("totalProgression")
                val label = if (progress != null && progress.isFinite()) "${(progress * 100).toInt()}%" else location.optString("title", "Saved location")
                label + " · " + row.optString("note").ifBlank { "Bookmark" }
            }.toTypedArray()) { _, index ->
                val row = rows[index]
                AlertDialog.Builder(this).setTitle("Saved location").setMessage(row.optString("note").ifBlank { "Bookmark" })
                    .setPositiveButton("Go to") { _, _ -> Locator.fromJSON(row.getJSONObject("locator"))?.let { navigator?.go(it) } }
                    .setNeutralButton("Edit note") { _, _ ->
                        val input = android.widget.EditText(this).apply { setText(row.optString("note")); maxLines = 4 }
                        AlertDialog.Builder(this).setTitle("Edit note").setView(input)
                            .setPositiveButton("Save") { _, _ -> marks.update(row.getString("id"), input.text.toString()) }
                            .setNegativeButton("Cancel", null).show()
                    }.setNegativeButton("Delete") { _, _ ->
                        AlertDialog.Builder(this).setMessage("Delete this bookmark?").setPositiveButton("Delete") { _, _ -> marks.remove(row.getString("id")) }.setNegativeButton("Cancel", null).show()
                    }.show()
            }.setNegativeButton("Close", null).show()
    }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun applyChrome() {
        val theme = prefs.getInt("theme", 0).coerceIn(0, 2)
        val bg = Color.parseColor(listOf("#FAFAF8", "#171717", "#F4ECD8")[theme])
        val fg = Color.parseColor(listOf("#252525", "#E8E8E8", "#403322")[theme])
        root.setBackgroundColor(bg)
        status.setTextColor(fg)
        footer.setTextColor(fg)
        for (i in 0 until controls.childCount) (controls.getChildAt(i) as? Button)?.apply {
            setTextColor(fg)
            background = GradientDrawable().apply { setColor(Color.TRANSPARENT); cornerRadius = dp(12).toFloat() }
        }
        WindowInsetsControllerCompat(window, root).apply { isAppearanceLightStatusBars = theme != 1; isAppearanceLightNavigationBars = theme != 1 }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // The navigator requires a publication-backed factory, which is created asynchronously.
        // Restore its semantic locator ourselves rather than restoring a stale fragment instance.
        super.onCreate(null)
        id = intent.getStringExtra("book_id").orEmpty()
        if (!id.matches(Regex("[a-f0-9]{64}"))) { finish(); return }
        sessions = ReadingSessions(this, id)
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        controls = LinearLayout(this).apply { setPadding(dp(8), dp(4), dp(8), dp(4)) }
        fun button(label: String, action: () -> Unit) {
            controls.addView(Button(this).apply { text = label; isAllCaps = false; textSize = 14f; elevation = 0f; minHeight = dp(48); setOnClickListener { action() } }, LinearLayout.LayoutParams(0, dp(48), 1f))
        }
        button("Library") { finish() }
        button("Contents") { showContents() }
        button("Settings") { showSettings() }
        button("Marks") { showMarks() }
        root.addView(controls)
        status = TextView(this).apply { text = "Opening book…"; textSize = 13f; setPadding(dp(16), dp(4), dp(16), dp(8)); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        root.addView(status)
        container = FrameLayout(this).apply { id = View.generateViewId() }
        root.addView(container, LinearLayout.LayoutParams(-1, 0, 1f))
        footer = TextView(this).apply {
            text = "Reading · Tap for focus mode"
            textSize = 12f
            gravity = android.view.Gravity.CENTER
            setPadding(dp(8), dp(10), dp(8), dp(10))
            setOnClickListener { toggleImmersive() }
            setOnLongClickListener { saveMark(); true }
        }
        root.addView(footer)
        status.setOnClickListener { saveMark() }
        status.contentDescription = "Book title. Tap to add bookmark"

        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(root)
        applyChrome()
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
                    currentLocation = locator
                    val fraction = locator.toJSON().optJSONObject("locations")?.optDouble("totalProgression")
                    footer.text = if (fraction != null && fraction.isFinite()) String.format(java.util.Locale.getDefault(), "%.1f%% · Focus · Hold to bookmark", fraction * 100) else "Focus · Hold to bookmark"
                    prefs.edit().putString("locator:$id", locator.toJSON().toString()).apply()
                    sessions?.locator(runCatching { locator.toJSON().getJSONObject("locations").getDouble("totalProgression") }.getOrNull())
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
                setOnClickListener { prefs.edit().putInt(key, (prefs.getInt(key, 0) + 1) % names.size).apply(); update(); navigator?.submitPreferences(preferences()); applyChrome() }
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
                        if (fromUser) { prefs.edit().putInt(key, value + min).apply(); caption.text = "$label: ${value + min}"; navigator?.submitPreferences(preferences()); applyChrome() }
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
            update(); setOnClickListener { prefs.edit().putBoolean("two_pages", !prefs.getBoolean("two_pages", false)).apply(); update(); navigator?.submitPreferences(preferences()); applyChrome() }
        })
        slider("Font size %", "zoom", 100, 70, 220)
        slider("Margins", "margin", 20, 8, 48)
        slider("Line spacing %", "spacing", 150, 110, 200)
        AlertDialog.Builder(this).setTitle("Reading settings").setView(layout).setPositiveButton("Done", null).show()
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        sessions?.interaction()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) sessions?.resume()
        else if (!hasFocus) sessions?.pause()
    }

    override fun onResume() { super.onResume(); sessions?.resume() }
    override fun onPause() { sessions?.pause(); super.onPause() }

    override fun onDestroy() {
        navigator?.let { supportFragmentManager.commitNow(allowStateLoss = true) { remove(it) } }
        publication?.close()
        super.onDestroy()
    }
}
