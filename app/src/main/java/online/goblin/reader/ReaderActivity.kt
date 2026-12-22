package online.goblin.reader

import android.content.res.Configuration
import android.os.Bundle
import android.view.View
import android.view.MotionEvent
import android.view.ViewConfiguration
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
import org.readium.r2.navigator.preferences.Color as ReadiumColor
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
    private var focused = false
    private var centerTap = false
    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L

    private fun setFocused(value: Boolean) {
        focused = value
        controls.visibility = if (value) View.GONE else View.VISIBLE
        status.visibility = if (value) View.GONE else View.VISIBLE
        WindowInsetsControllerCompat(window, root).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (value) hide(WindowInsetsCompat.Type.systemBars()) else show(WindowInsetsCompat.Type.systemBars())
        }
        ViewCompat.requestApplyInsets(root)
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (!::container.isInitialized || navigator == null) return super.dispatchTouchEvent(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val location = IntArray(2)
                container.getLocationOnScreen(location)
                val x = event.rawX - location[0]
                val y = event.rawY - location[1]
                centerTap = x >= container.width * 0.30f && x <= container.width * 0.70f &&
                    y >= container.height * 0.25f && y <= container.height * 0.75f
                downX = event.rawX
                downY = event.rawY
                downTime = event.eventTime
            }
            MotionEvent.ACTION_MOVE -> {
                val slop = ViewConfiguration.get(this).scaledTouchSlop
                if (kotlin.math.abs(event.rawX - downX) > slop || kotlin.math.abs(event.rawY - downY) > slop) centerTap = false
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> centerTap = false
            MotionEvent.ACTION_UP -> {
                val toggle = centerTap && event.eventTime - downTime < ViewConfiguration.getLongPressTimeout()
                centerTap = false
                if (toggle) {
                    val cancel = MotionEvent.obtain(event)
                    cancel.action = MotionEvent.ACTION_CANCEL
                    try { super.dispatchTouchEvent(cancel) } finally { cancel.recycle() }
                    setFocused(!focused)
                    return true
                }
            }
        }
        return super.dispatchTouchEvent(event)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun applyChrome() {
        val theme = ReaderThemes[prefs.getInt("theme", 0)]
        root.foreground = android.graphics.drawable.ColorDrawable(theme.overlayColor)
        window.attributes = window.attributes.apply { screenBrightness = prefs.getInt("paperBrightness", -1).let { if (it < 0) -1f else it / 100f } }
        val bg = theme.chromeBackgroundColor
        val fg = theme.chromeForegroundColor
        root.setBackgroundColor(bg)
        status.setTextColor(fg)
        for (i in 0 until controls.childCount) (controls.getChildAt(i) as? Button)?.apply {
            setTextColor(fg)
            background = GradientDrawable().apply { setColor(Color.TRANSPARENT); cornerRadius = dp(12).toFloat() }
        }
        WindowInsetsControllerCompat(window, root).apply { isAppearanceLightStatusBars = !theme.darkChrome; isAppearanceLightNavigationBars = !theme.darkChrome }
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
        root.addView(controls)
        status = TextView(this).apply { text = "Opening book…"; textSize = 13f; setPadding(dp(16), dp(4), dp(16), dp(8)); maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END }
        root.addView(status)
        container = FrameLayout(this).apply { id = View.generateViewId() }
        root.addView(container, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(root)
        applyChrome()
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { if (focused) setFocused(false) else finish() }
        })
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
        val theme = ReaderThemes[prefs.getInt("theme", 0)]
        return EpubPreferences(
            scroll = false,
            publisherStyles = false,
            columnCount = if (twoPages) ColumnCount.TWO else ColumnCount.ONE,
            spread = if (twoPages) Spread.ALWAYS else Spread.NEVER,
            fontFamily = families[prefs.getInt("font", 0).coerceIn(families.indices)],
            fontSize = prefs.getInt("zoom", 100) / 100.0,
            lineHeight = prefs.getInt("spacing", 150) / 100.0,
            pageMargins = prefs.getInt("margin", 20) / 20.0,
            backgroundColor = theme.pageColor?.let(::ReadiumColor),
            textColor = theme.textColor?.let(::ReadiumColor),
            theme = when (theme.kind) {
                ReaderThemeKind.LIGHT -> Theme.LIGHT
                ReaderThemeKind.DARK -> Theme.DARK
                ReaderThemeKind.SEPIA -> Theme.SEPIA
            }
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
        choice("Theme", "theme", ReaderThemes.labels)
        slider("Screen brightness %", "paperBrightness", 50, 1, 100)
        layout.addView(Button(this).apply { text = "Use system brightness"; setOnClickListener { prefs.edit().remove("paperBrightness").apply(); applyChrome() } })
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
