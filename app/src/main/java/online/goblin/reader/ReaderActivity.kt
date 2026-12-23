package online.goblin.reader

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.view.ActionMode
import android.view.Gravity
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import android.app.AlertDialog
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.commitNow
import androidx.lifecycle.lifecycleScope
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
import org.readium.r2.shared.publication.html.cssSelector
import org.readium.r2.shared.publication.services.content.Content
import org.readium.r2.shared.publication.services.content.content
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
    private lateinit var returnBar: LinearLayout
    private var currentLocator: Locator? = null
    private var returnLocator: Locator? = null
    private var indexedElements: List<IndexedTextElement>? = null
    private var indexedLocators: Map<Int, Locator> = emptyMap()
    private var focused = false
    private var centerTap = false
    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L

    private fun setFocused(value: Boolean) {
        focused = value
        controls.visibility = if (value) View.GONE else View.VISIBLE
        status.visibility = if (value) View.GONE else View.VISIBLE
        if (::returnBar.isInitialized) {
            returnBar.visibility = if (!value && returnLocator != null) View.VISIBLE else View.GONE
        }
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
        if (::returnBar.isInitialized) {
            for (i in 0 until returnBar.childCount) (returnBar.getChildAt(i) as? Button)?.apply {
                setTextColor(fg)
                background = GradientDrawable().apply { setColor(Color.TRANSPARENT); cornerRadius = dp(12).toFloat() }
            }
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
        button("Search") { showSearch() }
        button("Settings") { showSettings() }
        root.addView(controls)
        returnBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(8), 0, dp(8), dp(4))
            visibility = View.GONE
            addView(Button(this@ReaderActivity).apply {
                text = "Back to reading position"
                isAllCaps = false
                textSize = 14f
                elevation = 0f
                minHeight = dp(48)
                setOnClickListener { goBackToReadingPosition() }
            }, LinearLayout.LayoutParams(0, dp(48), 1f))
            addView(Button(this@ReaderActivity).apply {
                text = "Dismiss"
                isAllCaps = false
                textSize = 14f
                elevation = 0f
                minHeight = dp(48)
                setOnClickListener {
                    returnLocator = null
                    returnBar.visibility = View.GONE
                }
            }, LinearLayout.LayoutParams(dp(96), dp(48)))
        }
        root.addView(returnBar)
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
            override fun handleOnBackPressed() {
                when {
                    focused -> setFocused(false)
                    returnLocator != null -> goBackToReadingPosition()
                    else -> finish()
                }
            }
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
                currentLocator = initial
                supportFragmentManager.fragmentFactory = EpubNavigatorFactory(book).createFragmentFactory(
                    initial,
                    initialPreferences = preferences(),
                    configuration = EpubNavigatorFragment.Configuration(
                        selectionActionModeCallback = selectionActionModeCallback(),
                    ),
                )
                supportFragmentManager.commitNow { add(container.id, EpubNavigatorFragment::class.java, null, "navigator") }
                val nav = supportFragmentManager.findFragmentByTag("navigator") as EpubNavigatorFragment
                navigator = nav
                nav.addInputListener(DirectionalNavigationAdapter(nav))
                status.text = book.metadata.title ?: "Reading"
                nav.currentLocator.collect { locator ->
                    currentLocator = locator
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

    private fun selectionActionModeCallback(): ActionMode.Callback =
        object : ActionMode.Callback {
            private var pendingText: String = ""
            private var pendingAnchor: Locator? = null

            override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
                pendingText = ""
                pendingAnchor = currentLocator
                lifecycleScope.launch {
                    val selection = navigator?.currentSelection()
                    pendingText = selection?.locator?.text?.highlight?.trim().orEmpty()
                    pendingAnchor = selection?.locator ?: pendingAnchor
                }
                menu.add(0, MENU_CONTEXT, 0, "Who / What is this?")
                    .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
                menu.add(0, MENU_SEARCH, 1, "Search in book")
                    .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
                menu.add(0, MENU_COPY, 2, "Copy")
                    .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
                menu.add(0, MENU_SHARE, 3, "Share")
                    .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
                return true
            }

            override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean = false

            override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
                if (item.itemId !in listOf(MENU_CONTEXT, MENU_SEARCH, MENU_COPY, MENU_SHARE)) {
                    return false
                }
                lifecycleScope.launch {
                    val selection = if (pendingText.isBlank()) navigator?.currentSelection() else null
                    val selectedText = pendingText.ifBlank {
                        selection?.locator?.text?.highlight?.trim().orEmpty()
                    }
                    val anchor = pendingAnchor ?: selection?.locator ?: currentLocator
                    mode.finish()
                    if (selectedText.isBlank()) {
                        Toast.makeText(
                            this@ReaderActivity,
                            "Select a name or word first",
                            Toast.LENGTH_SHORT,
                        ).show()
                        return@launch
                    }
                    when (item.itemId) {
                        MENU_CONTEXT -> showContext(selectedText, anchor, selectedText)
                        MENU_SEARCH -> showSearch(selectedText, anchor, selectedText)
                        MENU_COPY -> {
                            val clipboard = getSystemService(ClipboardManager::class.java)
                            clipboard.setPrimaryClip(ClipData.newPlainText("GoblinReader selection", selectedText))
                            Toast.makeText(this@ReaderActivity, "Copied", Toast.LENGTH_SHORT).show()
                        }
                        MENU_SHARE -> startActivity(
                            Intent.createChooser(
                                Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, selectedText)
                                },
                                "Share selection",
                            ),
                        )
                    }
                    navigator?.clearSelection()
                }
                return true
            }

            override fun onDestroyActionMode(mode: ActionMode) = Unit
        }

    private suspend fun ensureIndex(): List<IndexedTextElement> {
        indexedElements?.let { return it }
        val book = publication ?: error("Book is still opening")
        val built = withContext(Dispatchers.Default) {
            val content = book.content() ?: error("This EPUB does not expose searchable text")
            val tocTitleByHref = mutableMapOf<String, String>()
            fun collectToc(links: List<Link>) {
                links.forEach { link ->
                    val title = link.title?.trim().orEmpty()
                    if (title.isNotEmpty()) {
                        tocTitleByHref.putIfAbsent(ReaderSearch.hrefKey(link.href.toString()), title)
                    }
                    collectToc(link.children)
                }
            }
            collectToc(book.tableOfContents)
            val resourceIndexByHref = book.readingOrder.withIndex().associate { (index, link) ->
                ReaderSearch.hrefKey(link.href.toString()) to index
            }
            val resourceTitleByHref = book.readingOrder.associate { link ->
                ReaderSearch.hrefKey(link.href.toString()) to link.title?.trim().orEmpty()
            }

            val elements = mutableListOf<IndexedTextElement>()
            val locators = mutableMapOf<Int, Locator>()
            var currentHeading: String? = null
            var headingHref: String? = null
            for (element in content.elements()) {
                val textElement = element as? Content.TextElement ?: continue
                val text = textElement.text
                    .replace('\u00A0', ' ')
                    .replace(Regex("[ \\t]+"), " ")
                    .trim()
                if (text.isBlank()) continue
                val href = element.locator.href.toString()
                val hrefKey = ReaderSearch.hrefKey(href)
                if (textElement.role is Content.TextElement.Role.Heading && text.length <= 160) {
                    currentHeading = text
                    headingHref = hrefKey
                }
                val resourceIndex = resourceIndexByHref[hrefKey] ?: elements.lastOrNull()?.resourceIndex ?: 0
                val chapter = when {
                    headingHref == hrefKey && !currentHeading.isNullOrBlank() -> currentHeading!!
                    !tocTitleByHref[hrefKey].isNullOrBlank() -> tocTitleByHref.getValue(hrefKey)
                    !element.locator.title.isNullOrBlank() -> element.locator.title!!
                    !resourceTitleByHref[hrefKey].isNullOrBlank() -> resourceTitleByHref.getValue(hrefKey)
                    else -> "Section ${resourceIndex + 1}"
                }
                val ordinal = elements.size
                elements += IndexedTextElement(
                    ordinal = ordinal,
                    resourceIndex = resourceIndex,
                    href = href,
                    chapter = chapter,
                    text = text,
                    progression = element.locator.locations.progression,
                    totalProgression = element.locator.locations.totalProgression,
                    cssSelector = element.locator.locations.cssSelector,
                )
                locators[ordinal] = element.locator.copy(title = chapter)
            }
            if (elements.isEmpty()) error("No readable text found in this EPUB")
            elements to locators
        }
        indexedElements = built.first
        indexedLocators = built.second
        return built.first
    }

    private suspend fun currentCutoff(
        elements: List<IndexedTextElement>,
        anchorLocator: Locator?,
        selectedText: String?,
    ): ReadingCutoff? {
        val anchor = anchorLocator ?: currentLocator ?: return null
        val firstVisible = runCatching { navigator?.firstVisibleElementLocator() }.getOrNull()
        return ReaderSearch.resolveCutoff(
            elements = elements,
            href = (firstVisible?.href ?: anchor.href).toString(),
            progression = anchor.locations.progression,
            totalProgression = anchor.locations.totalProgression,
            cssSelector = firstVisible?.locations?.cssSelector,
            selectedText = selectedText,
        )
    }

    private fun jumpToOccurrence(occurrence: SearchOccurrence) {
        val base = indexedLocators[occurrence.element.ordinal] ?: return
        if (returnLocator == null) {
            returnLocator = currentLocator
            if (!focused) returnBar.visibility = View.VISIBLE
        }
        navigator?.go(
            base.copy(
                title = occurrence.element.chapter,
                text = Locator.Text(
                    before = occurrence.snippetBefore.removePrefix("…"),
                    highlight = occurrence.snippetMatch,
                    after = occurrence.snippetAfter.removeSuffix("…"),
                ),
            ),
        )
    }

    private fun goBackToReadingPosition() {
        val target = returnLocator ?: return
        returnLocator = null
        returnBar.visibility = View.GONE
        navigator?.go(target)
    }

    private fun dialogText(text: String, size: Float = 15f, bold: Boolean = false): TextView =
        TextView(this).apply {
            this.text = text
            textSize = size
            setPadding(0, dp(6), 0, dp(6))
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        }

    private fun passageButton(label: String, occurrence: SearchOccurrence, dismiss: () -> Unit): Button =
        Button(this).apply {
            text = "$label\n${occurrence.element.chapter}\n${occurrence.snippet}"
            isAllCaps = false
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            minHeight = dp(56)
            setOnClickListener {
                dismiss()
                jumpToOccurrence(occurrence)
            }
        }

    private fun showSearch(
        prefill: String = "",
        anchorLocator: Locator? = currentLocator,
        selectedText: String? = null,
    ) {
        if (publication == null || navigator == null) {
            Toast.makeText(this, "Book is still opening", Toast.LENGTH_SHORT).show()
            return
        }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }
        val queryInput = EditText(this).apply {
            hint = "Word or phrase"
            setText(prefill)
            setSelection(text.length)
            isSingleLine = true
        }
        val wholeWord = CheckBox(this).apply {
            text = "Whole word"
            isChecked = true
        }
        val wholeBook = CheckBox(this).apply {
            text = "Search whole book (includes future spoilers)"
            isChecked = false
        }
        val scopeNote = dialogText(
            "Spoiler shield on: only text up to your current page is searched or counted.",
            13f,
        )
        wholeBook.setOnCheckedChangeListener { _, checked ->
            scopeNote.text = if (checked) {
                "Whole-book search is on. Results and counts may reveal future events."
            } else {
                "Spoiler shield on: only text up to your current page is searched or counted."
            }
        }
        val resultStatus = dialogText("", 14f, bold = true)
        val results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val actionRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val searchButton = Button(this).apply {
            text = "Search"
            isAllCaps = false
        }
        val contextButton = Button(this).apply {
            text = "Who / What is this?"
            isAllCaps = false
        }
        actionRow.addView(searchButton, LinearLayout.LayoutParams(0, dp(52), 1f))
        actionRow.addView(contextButton, LinearLayout.LayoutParams(0, dp(52), 1f))
        layout.addView(queryInput)
        layout.addView(wholeWord)
        layout.addView(wholeBook)
        layout.addView(scopeNote)
        layout.addView(actionRow)
        layout.addView(resultStatus)
        layout.addView(results)

        val dialog = AlertDialog.Builder(this)
            .setTitle("Search in book")
            .setView(ScrollView(this).apply { addView(layout) })
            .setNegativeButton("Close", null)
            .create()

        fun runSearch() {
            val query = queryInput.text.toString().trim()
            if (query.isBlank()) {
                Toast.makeText(this, "Type a word or phrase", Toast.LENGTH_SHORT).show()
                return
            }
            searchButton.isEnabled = false
            contextButton.isEnabled = false
            results.removeAllViews()
            resultStatus.text = "Indexing book locally…"
            lifecycleScope.launch {
                try {
                    val elements = ensureIndex()
                    val cutoff = currentCutoff(elements, anchorLocator, selectedText)
                    val outcome = withContext(Dispatchers.Default) {
                        ReaderSearch.search(
                            elements = elements,
                            query = query,
                            cutoff = cutoff,
                            wholeBook = wholeBook.isChecked,
                            wholeWord = wholeWord.isChecked,
                            limit = 200,
                        )
                    }
                    val scope = if (wholeBook.isChecked) "in the whole book" else "up to your current page"
                    resultStatus.text = when {
                        outcome.totalCount == 0 -> "No results $scope."
                        outcome.totalCount == 1 -> "1 result $scope."
                        outcome.totalCount > outcome.occurrences.size ->
                            "${outcome.totalCount} results $scope. Showing first ${outcome.occurrences.size}."
                        else -> "${outcome.totalCount} results $scope."
                    }
                    outcome.occurrences.forEach { occurrence ->
                        results.addView(
                            passageButton("Result", occurrence) { dialog.dismiss() },
                            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) },
                        )
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    resultStatus.text = e.message ?: "Search failed"
                } finally {
                    searchButton.isEnabled = true
                    contextButton.isEnabled = true
                }
            }
        }
        searchButton.setOnClickListener { runSearch() }
        contextButton.setOnClickListener {
            val query = queryInput.text.toString().trim()
            if (query.isBlank()) {
                Toast.makeText(this, "Type a name or term", Toast.LENGTH_SHORT).show()
            } else {
                dialog.dismiss()
                showContext(query, anchorLocator, selectedText?.takeIf { it == query })
            }
        }
        dialog.show()
        if (prefill.isNotBlank()) runSearch()
    }

    private fun showContext(
        query: String,
        anchorLocator: Locator? = currentLocator,
        selectedText: String? = null,
        preservedCutoff: ReadingCutoff? = null,
    ) {
        if (publication == null || navigator == null) {
            Toast.makeText(this, "Book is still opening", Toast.LENGTH_SHORT).show()
            return
        }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }
        layout.addView(dialogText("Building spoiler-safe context locally…"))
        val dialog = AlertDialog.Builder(this)
            .setTitle("Who / What is this?")
            .setView(ScrollView(this).apply { addView(layout) })
            .setNegativeButton("Close", null)
            .create()
        dialog.show()

        lifecycleScope.launch {
            try {
                val elements = ensureIndex()
                val cutoff = preservedCutoff ?: currentCutoff(elements, anchorLocator, selectedText)
                val summary = withContext(Dispatchers.Default) {
                    ReaderSearch.context(elements, query, cutoff)
                }
                layout.removeAllViews()
                layout.addView(dialogText(summary.query, 20f, bold = true))
                layout.addView(
                    dialogText(
                        "Spoiler shield on. Evidence below comes only from text up to your current page. " +
                            "This is not a generated biography; it is what the book has shown so far.",
                        13f,
                    ),
                )
                if (summary.totalCount == 0) {
                    layout.addView(
                        dialogText(
                            "No exact whole-word mention found up to here. The selected spelling may differ, " +
                                "or this may be its first appearance.",
                        ),
                    )
                    return@launch
                }
                layout.addView(
                    dialogText(
                        "${summary.totalCount} mention${if (summary.totalCount == 1) "" else "s"} up to here.",
                        15f,
                        bold = true,
                    ),
                )
                summary.first?.let { first ->
                    layout.addView(passageButton("First mention", first) { dialog.dismiss() })
                }
                summary.latest?.takeIf { it != summary.first }?.let { latest ->
                    layout.addView(passageButton("Latest mention before here", latest) { dialog.dismiss() })
                }
                if (summary.chapterCounts.isNotEmpty()) {
                    layout.addView(dialogText("Chapters so far", 16f, bold = true))
                    layout.addView(
                        dialogText(
                            summary.chapterCounts.joinToString("\n") { (chapter, count) ->
                                "$chapter — $count"
                            },
                        ),
                    )
                }
                if (summary.coOccurringTerms.isNotEmpty()) {
                    layout.addView(dialogText("Often appears near", 16f, bold = true))
                    layout.addView(
                        dialogText(
                            "Capitalized names/terms in the same passages. Heuristic only; tap one to inspect it with the same spoiler cutoff.",
                            13f,
                        ),
                    )
                    summary.coOccurringTerms.forEach { (term, count) ->
                        layout.addView(Button(this@ReaderActivity).apply {
                            text = "$term · $count passage${if (count == 1) "" else "s"}"
                            isAllCaps = false
                            gravity = Gravity.START or Gravity.CENTER_VERTICAL
                            setOnClickListener {
                                dialog.dismiss()
                                showContext(term, anchorLocator, selectedText = null, preservedCutoff = cutoff)
                            }
                        })
                    }
                }
                if (summary.possibleShorterForms.isNotEmpty()) {
                    layout.addView(dialogText("Possible shorter forms", 16f, bold = true))
                    layout.addView(
                        dialogText(
                            summary.possibleShorterForms.joinToString("\n") { (form, count) ->
                                "$form — $count mention${if (count == 1) "" else "s"} up to here"
                            } + "\nThese are not merged automatically; a first or last name may belong to someone else.",
                        ),
                    )
                }
                layout.addView(dialogText("Evidence passages", 16f, bold = true))
                summary.passages.forEach { occurrence ->
                    layout.addView(
                        passageButton("Passage", occurrence) { dialog.dismiss() },
                        LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) },
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                layout.removeAllViews()
                layout.addView(dialogText(e.message ?: "Context lookup failed"))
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

    private companion object {
        const val MENU_CONTEXT = 7101
        const val MENU_SEARCH = 7102
        const val MENU_COPY = 7103
        const val MENU_SHARE = 7104
    }
}
