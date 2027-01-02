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
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.readium.r2.navigator.Decoration
import org.readium.r2.navigator.DecorableNavigator
import org.readium.r2.navigator.epub.EpubNavigatorFactory
import org.readium.r2.navigator.epub.EpubNavigatorFragment
import org.readium.r2.navigator.epub.EpubPreferences
import org.readium.r2.navigator.preferences.Color as ReadiumColor
import org.readium.r2.navigator.preferences.ColumnCount
import org.readium.r2.navigator.preferences.FontFamily
import org.readium.r2.navigator.preferences.Spread
import org.readium.r2.navigator.preferences.Theme
import org.readium.r2.navigator.util.DirectionalNavigationAdapter
import org.readium.r2.navigator.input.InputListener
import org.readium.r2.navigator.input.TapEvent
import org.readium.r2.navigator.input.KeyEvent as ReadiumKeyEvent
import org.readium.r2.shared.ExperimentalReadiumApi
import org.readium.r2.shared.publication.Link
import org.readium.r2.shared.publication.Locator
import org.readium.r2.shared.publication.epub.landmarks
import org.readium.r2.shared.publication.epub.pageList
import org.readium.r2.shared.publication.services.positions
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
    private var smbCacheTicket: String? = null

    private fun bookFile(): File {
        val local = File(filesDir, "books/$id.epub")
        val ticket = smbCacheTicket ?: return local
        return SmbEpubCache.claim(cacheDir, ticket, id) ?: local.takeIf { it.isFile }
            ?: error("Temporary network book is unavailable. Reopen it from Sources.")
    }
    private var sessions: ReadingSessions? = null
    private val sense by lazy { GoblinSense(this) }
    private val senseDiscovery by lazy { SenseDiscovery(this) }
    private lateinit var memoryBanner: TextView
    private var memoryReturnDays: Long? = null
    private var memoryOpeningAnchor: Locator? = null
    private var memoryFirstLocator: Locator? = null

    private fun updateMemoryBanner() {
        if (!::memoryBanner.isInitialized) return
        val days = memoryReturnDays
        val visible = days != null && sense.memoryPrompt && !focused && returnLocator == null
        memoryBanner.visibility = if (visible) View.VISIBLE else View.GONE
        status.visibility = if (visible) View.GONE else View.VISIBLE
        if (days != null) memoryBanner.text = "Welcome back · $days days · Refresh story"
    }

    private fun clearMemoryBanner() {
        memoryReturnDays = null
        memoryOpeningAnchor = null
        updateMemoryBanner()
    }

    private fun recordMemoryCheckpoint(token: String?) {
        val anchor = durableLocator ?: return
        if (returnLocator != null || anchor != currentLocator || !validBookLocator(anchor)) return
        val raw = anchor.toJSON().toString()
        if (prefs.getString("locator:$id", null) != raw) return
        sense.recordMemory(token, id, raw)
    }

    private fun showMemoryRecap(requestedDepth: MemoryDepth? = null, returnDays: Long? = null) {
        if (!sense.memoryEnabled || returnLocator != null) {
            Toast.makeText(this, "Enable Memory and return to your normal reading position first.", Toast.LENGTH_SHORT).show()
            return
        }
        val anchor = durableLocator?.takeIf { it == currentLocator && validBookLocator(it) && prefs.getString("locator:$id", null) == it.toJSON().toString() }
        if (anchor == null) {
            Toast.makeText(this, "Your reading position is not ready yet.", Toast.LENGTH_SHORT).show()
            return
        }
        val token = sense.memoryToken() ?: return
        val days = returnDays ?: sense.memoryAbsence(id, anchor.toJSON().toString())
        val depth = requestedDepth ?: MemoryRules.depth(days ?: 0L)
        clearMemoryBanner()
        val layout = lexiconLayout()
        layout.addView(codexText("SPOILER SHIELD ON · Earlier text only", 13f).apply { tag = "codex-accent" })
        if (days != null && days >= 2L) layout.addView(codexText("Welcome back · $days days since your last recorded reading interval.", 14f))
        layout.addView(codexText("Source-based refresher, not an AI plot summary. It never uses the whole-book graph or the resume paragraph.", 13f, muted = true))
        val choose = Button(readerUiContext()).apply { text = depth.label + " · Change depth" }
        layout.addView(choose)
        val progress = CodexProgressPanel(layout)
        val results = LinearLayout(readerUiContext()).apply { orientation = LinearLayout.VERTICAL }
        layout.addView(results)
        results.addView(codexText("Preparing local reading context…", 14f))
        val dialog = readerDialog().setCustomTitle(brainDialogTitle("GoblinSense Memory"))
            .setView(ScrollView(readerUiContext()).apply { addView(layout) })
            .setPositiveButton("Continue reading", null).create()
        showBrainDialog(dialog, layout)
        choose.setOnClickListener {
            readerDialog().setTitle("Recap depth").setItems(MemoryDepth.entries.map { it.label }.toTypedArray()) { _, index ->
                dialog.dismiss(); showMemoryRecap(MemoryDepth.entries[index], days)
            }.show()
        }
        val tracker = CodexProgressTracker()
        val job = lifecycleScope.launch {
            val ticker = launch {
                while (dialog.isShowing) {
                    progress.show(tracker.value ?: textIndexProgress.value ?: CodexProgress(CodexStage.CHECK))
                    kotlinx.coroutines.delay(200)
                }
            }
            try {
                val snapshot = ensureBrainIndex()
                val pair = withContext(Dispatchers.Default) {
                    val work = kotlinx.coroutines.currentCoroutineContext()
                    val scope = MemoryRules.scope(snapshot.elements, snapshot.descriptors, anchor.href.toString(), anchor.locations.cssSelector)
                    scope?.let { it to MemoryRules.recap(it, depth, snapshot.bookKey, snapshot.fileHash) { value ->
                        work.ensureActive(); tracker.report(value)
                    } }
                }
                if (!dialog.isShowing || token != sense.memoryToken()) return@launch
                results.removeAllViews()
                if (pair == null || pair.second.passages.isEmpty()) {
                    results.addView(codexText("No safely identifiable earlier text yet. Continue reading; Memory will never guess your spoiler boundary.", 14f))
                } else {
                    val (scope, recap) = pair
                    results.addView(codexText(if (scope.sameResource) "Up to, but not including, your resume paragraph." else
                        "Only earlier EPUB sections. The exact paragraph could not be verified.", 12f, muted = true))
                    val position = pacePosition(anchor)
                    val rate = paceRate
                    if (position != null && rate != null) {
                        val minutes = PaceRules.minutes(position.sectionEnd - position.words, rate)
                        results.addView(codexText("At your usual pace: ~${PaceRules.label(minutes)} remaining in this ${chapterPageLabel(anchor).lowercase()}.", 13f))
                    }
                    codexSection(results, "Recent story passages")
                    recap.passages.forEach { passage -> results.addView(codexText("“${passage.text}”", 14f)) }
                    if (recap.entities.isNotEmpty()) {
                        codexSection(results, "People, places and groups")
                        results.addView(codexText("Suggested names and their latest matching passage in this recap window, not inferred relationships.", 12f, muted = true))
                        recap.entities.forEach { entity ->
                            codexSection(results, "${entity.name} · ${entity.type.label}")
                            results.addView(codexText("“${entity.passage.text}”", 14f))
                        }
                    }
                }
                styleBrainContent(results)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                if (dialog.isShowing) {
                    results.removeAllViews()
                    results.addView(codexText("Unable to prepare a safe refresher. Your reading position is unchanged.", 14f))
                    styleBrainContent(results)
                }
            } finally { ticker.cancel() }
        }
        dialog.setOnDismissListener { job.cancel() }
    }

    private val envManager by lazy { getSystemService(android.content.Context.SENSOR_SERVICE) as android.hardware.SensorManager }
    private val envLight by lazy { envManager.getDefaultSensor(android.hardware.Sensor.TYPE_LIGHT) }
    private val envProximity by lazy { envManager.getDefaultSensor(android.hardware.Sensor.TYPE_PROXIMITY) }
    private val envStability = LightStability()
    private val envHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var envRunning = false
    private var envCovered = false
    private var envForeground = false
    private var envManual = false
    private var envBrightness: Float? = null
    private var envContext: Triple<LightBand, SensePeriod, Boolean>? = null
    private var envResolvedAt = 0L
    private var envTarget: Int? = null
    private var envAppliedContext: Triple<LightBand, SensePeriod, Boolean>? = null
    private val envListener = object : android.hardware.SensorEventListener {
        override fun onAccuracyChanged(sensor: android.hardware.Sensor?, accuracy: Int) = Unit
        override fun onSensorChanged(event: android.hardware.SensorEvent) {
            if (!envRunning || !sense.environmentEnabled) return
            val value = event.values.firstOrNull() ?: return
            when (event.sensor.type) {
                android.hardware.Sensor.TYPE_LIGHT -> envStability.accept(value, android.os.SystemClock.elapsedRealtime())
                android.hardware.Sensor.TYPE_PROXIMITY -> {
                    if (!value.isFinite() || value < 0f) return
                    val near = value < event.sensor.maximumRange
                    val uncovered = envCovered && !near
                    envCovered = near
                    envStability.proximity(near)
                    // Request a fresh on-change light reading after removing an obstruction.
                    if (uncovered) envLight?.let {
                        envManager.unregisterListener(this, it)
                        if (!envManager.registerListener(this, it, 500000)) {
                            stopEnvironment()
                            clearEnvironmentBrightness()
                        }
                    }
                }
            }
        }
    }
    private val envTick = object : Runnable {
        override fun run() {
            if (!envRunning) return
            if (hasWindowFocus() && ::root.isInitialized && navigator != null && returnLocator == null) updateEnvironment()
            envHandler.postDelayed(this, 1000L)
        }
    }
    private fun stableEnvironment(): LightBand? =
        if (envRunning && sense.environmentEnabled) envStability.current(android.os.SystemClock.elapsedRealtime()) else null

    private fun invalidateEnvironment() {
        envContext = null
        envResolvedAt = 0L
        envTarget = null
    }
    private fun clearEnvironmentBrightness() {
        envBrightness = null
        envAppliedContext = null
        invalidateEnvironment()
        if (::root.isInitialized) window.attributes = window.attributes.apply { screenBrightness = baseReaderBrightness() }
    }
    private fun stopEnvironment() {
        envHandler.removeCallbacks(envTick)
        if (envRunning) envManager.unregisterListener(envListener)
        envRunning = false
        envCovered = false
        envStability.reset()
        invalidateEnvironment()
    }
    private fun syncEnvironment() {
        if (!sense.environmentEnabled || !envForeground) {
            stopEnvironment()
            if (!sense.environmentEnabled) clearEnvironmentBrightness()
            return
        }
        if (sense.mode != SenseMode.ADAPT || sense.paused || envManual) clearEnvironmentBrightness()
        if (envRunning) { invalidateEnvironment(); return }
        val sensor = envLight ?: run { clearEnvironmentBrightness(); return }
        envStability.reset()
        envRunning = envManager.registerListener(envListener, sensor, 500000)
        if (!envRunning) { clearEnvironmentBrightness(); return }
        envProximity?.let { envManager.registerListener(envListener, it, android.hardware.SensorManager.SENSOR_DELAY_NORMAL) }
        envHandler.removeCallbacks(envTick)
        envHandler.postDelayed(envTick, 1000L)
    }
    private fun platformBrightness(): Float? = runCatching {
        android.provider.Settings.System.getInt(contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS)
            .takeIf { it in 0..255 }?.div(255f)
    }.getOrNull()
    private fun updateEnvironment() {
        if (!sense.environmentEnabled || sense.mode != SenseMode.ADAPT || sense.paused || envManual) {
            if (envBrightness != null) clearEnvironmentBrightness()
            return
        }
        val band = stableEnvironment() ?: return // hold during transient obstructions / unstable light
        val now = android.os.SystemClock.elapsedRealtime()
        val context = Triple(band, sense.period(), midnightActive)
        if (context != envContext || now - envResolvedAt >= 30000L) {
            envContext = context
            envResolvedAt = now
            envTarget = sense.environmentTarget(band, midnightActive, envManual)
        }
        val target = envTarget
        val base = baseReaderBrightness()
        if (target == null && envBrightness == null) return
        val fallback = if (base in 0f..1f) base else platformBrightness()
        val destination = target ?: fallback?.let { (it * 100).toInt().coerceIn(1, 100) }
        if (destination == null) { clearEnvironmentBrightness(); return }
        val current = envBrightness ?: fallback ?: return
        val next = EnvironmentRules.step(current, destination)
        if (target != null) envAppliedContext = context
        if (target == null && kotlin.math.abs(next - destination / 100f) < 0.0001f) {
            clearEnvironmentBrightness()
        } else if (envBrightness == null || kotlin.math.abs(next - current) > 0.0001f) {
            envBrightness = next
            window.attributes = window.attributes.apply { screenBrightness = next }
        }
    }
    private fun manualEnvironmentValue(key: String, value: Int) {
        val setting = EnvironmentSetting.entries.firstOrNull { it.key == key && it.automatic } ?: return
        if (!sense.environmentEnabled) return
        envAppliedContext?.let { (band, period, midnight) ->
            if ((setting == EnvironmentSetting.MIDNIGHT_BRIGHTNESS) == midnight &&
                sense.environmentApproved(setting, band, period)?.let { it != value } == true)
                sense.revokeEnvironment(setting, band, period)
        }
        envManual = true
        clearEnvironmentBrightness()
    }
    private fun observeEnvironmentValue(key: String, value: Int) {
        // Normal controls are not previewed while Midnight is active.
        if (midnightActive && (key == "paperBrightness" || key == "theme")) return
        sense.observeEnvironment(key, value, stableEnvironment())
        invalidateEnvironment()
    }

    private var paceIndex: PaceIndex? = null
    private var paceRate: PaceRate? = null
    private val paceTracker = PaceTracker()
    private var paceBuildJob: Job? = null
    private var paceGestureAt = 0L
    private var paceDown = false
    private lateinit var paceFooterView: TextView

    private fun resetPaceTracking() {
        paceTracker.reset()
        paceGestureAt = 0L
        paceDown = false
    }

    private fun pacePosition(locator: Locator?): PacePosition? =
        if (locator == null || !sense.paceEnabled) null
        else paceIndex?.position(locator.href.toString(), locator.locations.progression)

    private fun preparePaceIndex(snapshot: BookBrainData) {
        val token = sense.paceToken() ?: return
        paceBuildJob?.cancel()
        paceBuildJob = lifecycleScope.launch {
            val result = withContext(Dispatchers.Default) { PaceIndex.build(snapshot.elements, snapshot.descriptors) }
            if (token != sense.paceToken()) return@launch
            paceIndex = result
            paceRate = sense.paceRate(id)
            resetPaceTracking()
            updatePaceFooter(currentLocator)
        }
    }

    private fun refreshPaceConsent() {
        paceBuildJob?.cancel()
        paceIndex = null
        paceRate = if (sense.paceEnabled) sense.paceRate(id) else null
        resetPaceTracking()
        if (sense.paceEnabled) brainData?.let { preparePaceIndex(it) }
        updatePaceFooter(currentLocator)
    }

    private fun observePace(locator: Locator) {
        val token = sense.paceToken()
        if (token == null || returnLocator != null || !hasWindowFocus() ||
            !lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
            resetPaceTracking()
            return
        }
        val now = android.os.SystemClock.elapsedRealtime()
        val gesture = paceGestureAt > 0L && now - paceGestureAt in 0L..2500L
        paceGestureAt = 0L
        paceTracker.advance(pacePosition(locator), now, gesture)?.let {
            sense.recordPace(token, id, it)
            paceRate = sense.paceRate(id)
        }
    }

    private fun updatePaceFooter(locator: Locator?) {
        if (!::paceFooterView.isInitialized) return
        paceFooterView.visibility = if (sense.paceFooter && returnLocator == null) View.VISIBLE else View.GONE
        if (!sense.paceFooter) return
        val position = pacePosition(locator)
        val rate = paceRate
        paceFooterView.text = when {
            paceIndex == null -> "Pace · preparing text index"
            position == null -> "Pace · estimate unavailable here"
            rate == null -> "Pace · learning your reading speed"
            else -> {
                val section = PaceRules.label(PaceRules.minutes(position.sectionEnd - position.words, rate))
                val book = PaceRules.label(PaceRules.minutes(position.bookEnd - position.words, rate))
                "~$section left in ${chapterPageLabel(locator).lowercase()} · ~$book in book"
            }
        }
    }

    // Snapshot once at reader entry. No automatic reflow mid-book, no writes to manual defaults.
    private val senseOverrides = mutableMapOf<String, Int>()
    private var senseOpeningPeriod: SensePeriod? = null
    private fun senseInt(key: String, default: Int): Int = senseOverrides[key] ?: prefs.getInt(key, default)
    private fun prepareSense(saved: Bundle?) {
        senseOpeningPeriod = saved?.getString("sensePeriod")?.let { name -> SensePeriod.entries.firstOrNull { it.name == name } }
            ?: sense.period()
        if (!sense.enabled || sense.mode != SenseMode.ADAPT || sense.paused) return
        if (saved == null) {
            senseOverrides.putAll(sense.adaptiveValues(senseOpeningPeriod!!))
        } else if (saved.getString("senseToken") == sense.token()) {
            val values = saved.getBundle("senseValues")
            SenseSetting.entries.forEach { setting ->
                if (values?.containsKey(setting.key) == true) {
                    val value = values.getInt(setting.key)
                    if (value in setting.min..setting.max) senseOverrides[setting.key] = value
                }
            }
        }
    }
    private fun manualSenseValue(key: String, value: Int) {
        manualEnvironmentValue(key, value)
        val automatic = senseOverrides.remove(key)
        if (automatic != null && automatic != value) senseOpeningPeriod?.let { sense.revoke(key, it) }
    }
    private fun clearSenseOverrides() {
        if (senseOverrides.isEmpty()) return
        senseOverrides.clear()
        refreshMidnight(force = true)
    }
    private var publication: ReadiumPublication? = null
    private var navigator: EpubNavigatorFragment? = null
    private lateinit var container: FrameLayout
    private lateinit var status: TextView
    private lateinit var root: LinearLayout
    private lateinit var controls: LinearLayout
    private lateinit var header: LinearLayout
    private lateinit var progressLabel: TextView
    private lateinit var pageDetails: TextView
    private var digitalTotal = 0
    private var screenPage: ReaderPageProgress.Count? = null
    private var screenHref: String? = null
    private data class PrintMarker(val resource: String, val fragment: String, val label: String)
    private var printMarkers = emptyList<PrintMarker>()
    private var printMarkerTotal: Int? = null
    private var publisherLabel: String? = null
    private var publisherJob: Job? = null
    private lateinit var pageFrame: FrameLayout
    private lateinit var toolbarRule: View
    private lateinit var returnBar: LinearLayout
    private lateinit var readingProgress: android.widget.ProgressBar
    private var highlightJob: Job? = null
    private var markDraft: Bundle? = null
    private var currentLocator: Locator? = null
    private var returnLocator: Locator? = null
    private var durableLocator: Locator? = null

    private fun validBookLocator(locator: Locator): Boolean = publication?.readingOrder?.any {
        it.url().toString().substringBefore('#') == locator.href.toString().substringBefore('#')
    } == true && BackupPreferences.validLocator(locator.toJSON().toString())

    private fun persistReadingPosition(locator: Locator, sync: Boolean = false) {
        if (!::id.isInitialized || !validBookLocator(locator)) return
        durableLocator = locator
        val raw = locator.toJSON().toString()
        if (!sync && prefs.getString("locator:$id", null) == raw) return
        val edit = prefs.edit().putString("locator:$id", raw)
        if (sync) {
            if (!edit.commit()) Toast.makeText(this, "Could not save reading position", Toast.LENGTH_SHORT).show()
        } else edit.apply()
    }
    private var indexedElements: List<IndexedTextElement>? = null
    private var indexedLocators: Map<Int, Locator> = emptyMap()
    private var premiseSources: List<PremiseSource> = emptyList()
    private var resourceDescriptors: List<ResourceDescriptor> = emptyList()
    private val brainStore by lazy { BookBrainStore(this) }
    private var brainData: BookBrainData? = null
    private var brainDeferred: Deferred<BookBrainData>? = null
    private var brainJob: Job? = null
    private var fullBrainDeferred: Deferred<BookBrainData>? = null
    @Volatile private var brainStatusText: String = "Book Brain not indexed yet"
    private val textIndexProgress = CodexProgressTracker(CodexProgress(CodexStage.CHECK))
    private val fullIndexProgress = CodexProgressTracker(CodexProgress(CodexStage.NAMES))
    private val brainSummaryProvider: BookBrainSummaryProvider =
        DeterministicBookBrainSummaryProvider
    private var midnightActive = false
    private val midnightHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private var midnightForeground = false
    private val midnightCheck = object : Runnable {
        override fun run() {
            if (!midnightForeground) return
            // Do not change the palette behind an open dialog or a floating selection toolbar.
            // Re-evaluate immediately when the reader regains focus.
            if (hasWindowFocus()) refreshMidnight()
            midnightHandler.postDelayed(this, 15_000L)
        }
    }

    private fun midnightPolicy() = MidnightMode.policy(prefs.getString("midnightPolicy", null))
    private fun shouldUseMidnight(): Boolean {
        val now = java.time.LocalTime.now()
        return MidnightMode.active(midnightPolicy(), now.hour * 60 + now.minute,
            prefs.getInt("midnightStart", MidnightMode.DEFAULT_START),
            prefs.getInt("midnightEnd", MidnightMode.DEFAULT_END))
    }

    private fun refreshMidnight(force: Boolean = false) {
        val next = shouldUseMidnight()
        if (!force && next == midnightActive) return
        if (midnightActive != next) {
            envBrightness = null
            envAppliedContext = null
            invalidateEnvironment()
        }
        midnightActive = next
        if (!::root.isInitialized || !::controls.isInitialized) return
        // Changing colours does not navigate or write a new reading locator.
        applyChrome()
        navigator?.submitPreferences(preferences())
        refreshHighlights()
    }

    private fun readerBrightness(): Float =
        envBrightness?.takeIf { sense.environmentEnabled && sense.mode == SenseMode.ADAPT && !sense.paused && !envManual }
            ?: baseReaderBrightness()

    private fun baseReaderBrightness(): Float = if (midnightActive) {
        MidnightMode.brightness(senseInt("midnightBrightness", MidnightMode.DEFAULT_BRIGHTNESS))
    } else senseInt("paperBrightness", -1).let { if (it < 0) -1f else it.coerceIn(1, 100) / 100f }

    private val midnightUiContext by lazy { android.view.ContextThemeWrapper(this, R.style.MidnightAlertDialog) }
    private fun readerUiContext(): android.content.Context = if (midnightActive) midnightUiContext else this

    // All reader dialogs use a dark Android theme when Midnight is active. Their
    // separate windows also receive the same brightness and extra-dim overlay.
    private fun readerDialog(): AlertDialog.Builder {
        if (!midnightActive) return AlertDialog.Builder(this)
        return object : AlertDialog.Builder(this, R.style.MidnightAlertDialog) {
            override fun create(): AlertDialog {
                return super.create().also { dialog ->
                    dialog.setOnShowListener {
                        dialog.window?.apply {
                            attributes = attributes.apply { screenBrightness = readerBrightness() }
                            decorView.foreground = android.graphics.drawable.ColorDrawable(brainTheme().overlayColor)
                        }
                    }
                }
            }
        }
    }

    private fun exitMidnight() {
        prefs.edit().putString("midnightPolicy", MidnightPolicy.OFF.name).apply()
        refreshMidnight(force = true)
    }

    private var focused = false
    private var centerTap = false
    private var pendingFocusToggle: Runnable? = null
    private fun cancelFocusToggle() {
        pendingFocusToggle?.let { root.removeCallbacks(it) }
        pendingFocusToggle = null
    }
    private var downX = 0f
    private var downY = 0f
    private var downTime = 0L
    private var pageTurnGestureAt = 0L
    private var lastTurnPage: Pair<String, Int>? = null

    private fun setFocused(value: Boolean) {
        resetPaceTracking()
        focused = value
        controls.visibility = if (value) View.GONE else View.VISIBLE
        header.visibility = if (value) View.GONE else View.VISIBLE
        updateMemoryBanner()
        updateReaderProgress(currentLocator)
        toolbarRule.visibility = if (value) View.GONE else View.VISIBLE
        readingProgress.visibility = if (!value && progressLabel.visibility == View.VISIBLE) View.VISIBLE else View.GONE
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
                cancelFocusToggle()
                val location = IntArray(2)
                container.getLocationOnScreen(location)
                val x = event.rawX - location[0]
                val y = event.rawY - location[1]
                centerTap = x >= container.width * 0.30f && x <= container.width * 0.70f &&
                    y >= container.height * 0.25f && y <= container.height * 0.75f
                paceDown = x >= 0 && x <= container.width && y >= 0 && y <= container.height
                paceGestureAt = 0L
                pageTurnGestureAt = 0L
                downX = event.rawX
                downY = event.rawY
                downTime = event.eventTime
            }
            MotionEvent.ACTION_MOVE -> {
                val slop = ViewConfiguration.get(this).scaledTouchSlop
                if (kotlin.math.abs(event.rawX - downX) > slop || kotlin.math.abs(event.rawY - downY) > slop) centerTap = false
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> {
                centerTap = false
                paceDown = false
                paceGestureAt = 0L
                pageTurnGestureAt = 0L
            }
            MotionEvent.ACTION_UP -> {
                val toggle = centerTap && event.eventTime - downTime < ViewConfiguration.getLongPressTimeout()
                val horizontal = kotlin.math.abs(event.rawX - downX) > dp(24) &&
                    kotlin.math.abs(event.rawX - downX) > kotlin.math.abs(event.rawY - downY)
                val location = IntArray(2)
                container.getLocationOnScreen(location)
                val x = event.rawX - location[0]
                val edgeTap = !toggle && event.eventTime - downTime < ViewConfiguration.getLongPressTimeout() &&
                    kotlin.math.abs(event.rawX - downX) < dp(16) && kotlin.math.abs(event.rawY - downY) < dp(16) &&
                    (x <= container.width * 0.30f || x >= container.width * 0.70f)
                if (paceDown && !toggle && (horizontal || edgeTap)) {
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (sense.paceEnabled) paceGestureAt = now
                    if (prefs.getBoolean("epubPageTurnHaptics", false)) pageTurnGestureAt = now
                }
                paceDown = false
                centerTap = false
                if (toggle) {
                    // Allow Readium to receive the tap first (including highlight activation).
                    val toggleAction = Runnable { pendingFocusToggle = null; setFocused(!focused) }
                    pendingFocusToggle = toggleAction
                    root.postDelayed(toggleAction, 300L)
                    return super.dispatchTouchEvent(event)
                }
            }
        }
        return super.dispatchTouchEvent(event)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun twoPageLayout(): Boolean =
        prefs.getBoolean("two_pages", false) &&
            resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    private fun adaptiveChrome() {
        val widthPx = (root.width - root.paddingLeft - root.paddingRight).takeIf { it > 0 }
            ?: dp(resources.configuration.screenWidthDp)
        val width = (widthPx / resources.displayMetrics.density).toInt()
        val pageInset = dp(ReaderChromeLayout.pageInset(width, twoPageLayout()))
        pageFrame.setPadding(pageInset, 0, pageInset, 0)
        val toolbarInset = dp(ReaderChromeLayout.toolbarInset(width))
        controls.setPadding(toolbarInset + dp(4), dp(3), toolbarInset + dp(4), dp(3))
        returnBar.setPadding(toolbarInset + dp(8), dp(4), toolbarInset + dp(8), dp(4))
        header.setPadding(pageInset + dp(16), dp(8), pageInset + dp(16), dp(8))
        val senseVisible = ReaderChromeLayout.showSenseShortcut(width, senseDiscovery.readerShortcut)
        for (i in 0 until controls.childCount) {
            (controls.getChildAt(i) as? Button)?.apply {
                textSize = ReaderChromeLayout.toolbarTextSize(width)
                val tool = tag as ReaderTool
                if (tool == ReaderTool.SENSE) visibility = if (senseVisible) View.VISIBLE else View.GONE
                text = if (ReaderChromeLayout.showToolLabels(width, resources.configuration.fontScale) &&
                    (!senseVisible || width >= 420)) tool.label else ""
            }
        }
    }

    private fun applyChrome() {
        val theme = brainTheme()
        root.foreground = android.graphics.drawable.ColorDrawable(theme.overlayColor)
        window.attributes = window.attributes.apply { screenBrightness = readerBrightness() }
        val bg = theme.chromeBackgroundColor
        val fg = theme.chromeForegroundColor
        val muted = androidx.core.graphics.ColorUtils.blendARGB(fg, bg, 0.30f)
        root.setBackgroundColor(bg)
        pageFrame.setBackgroundColor(bg)
        container.setBackgroundColor(bg)
        status.setTextColor(fg)
        progressLabel.setTextColor(muted)
        pageDetails.setTextColor(muted)
        paceFooterView.setTextColor(muted)
        memoryBanner.setTextColor(brainAccent())
        memoryBanner.background = null
        readingProgress.progressTintList = android.content.res.ColorStateList.valueOf(brainAccent())
        readingProgress.progressBackgroundTintList = android.content.res.ColorStateList.valueOf(androidx.core.graphics.ColorUtils.blendARGB(bg, fg, 0.12f))
        toolbarRule.setBackgroundColor(androidx.core.graphics.ColorUtils.blendARGB(bg, fg, 0.13f))
        controls.setBackgroundColor(androidx.core.graphics.ColorUtils.blendARGB(bg, fg, 0.035f))
        for (i in 0 until controls.childCount) (controls.getChildAt(i) as? Button)?.apply {
            val tool = tag as ReaderTool
            contentDescription = if (tool == ReaderTool.SETTINGS && midnightActive) "Reading settings. Long press to exit Midnight mode" else tool.accessibilityLabel
            val color = if (tool == ReaderTool.CODEX || tool == ReaderTool.SENSE) brainAccent() else fg
            setTextColor(color)
            setCompoundDrawablesWithIntrinsicBounds(null, ReaderToolIcon(tool, color, dp(22)), null, null)
            backgroundTintList = null
            background = android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(
                    androidx.core.graphics.ColorUtils.setAlphaComponent(color, 32)
                ),
                null,
                GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dp(12).toFloat() },
            )
        }
        returnBar.background = GradientDrawable().apply {
            setColor(androidx.core.graphics.ColorUtils.blendARGB(bg, brainAccent(), 0.10f))
        }
        for (i in 0 until returnBar.childCount) (returnBar.getChildAt(i) as? Button)?.apply {
            setTextColor(if (i == 0) brainAccent() else fg)
            backgroundTintList = null
            background = GradientDrawable().apply { setColor(Color.TRANSPARENT); cornerRadius = dp(12).toFloat() }
        }
        @Suppress("DEPRECATION")
        window.statusBarColor = Color.TRANSPARENT
        @Suppress("DEPRECATION")
        window.navigationBarColor = Color.TRANSPARENT
        if (android.os.Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        WindowInsetsControllerCompat(window, root).apply { isAppearanceLightStatusBars = !theme.darkChrome; isAppearanceLightNavigationBars = !theme.darkChrome }
        adaptiveChrome()
    }

    private fun updateReaderProgress(locator: Locator?) {
        val progression = locator?.locations?.totalProgression
        val mode = prefs.getInt("readerProgressMode", ReaderPageProgress.AUTO)
        val fields = ReaderPageProgress.fields(
            if (prefs.contains("readerProgressFields")) prefs.getInt("readerProgressFields", 3) else null, mode)
        val showPercent = fields and ReaderPageProgress.SHOW_PERCENT != 0
        val percent = ReaderPageProgress.percent(progression)
        progressLabel.text = percent?.let { "$it%" }.orEmpty()
        progressLabel.visibility = if (showPercent && percent != null) View.VISIBLE else View.GONE
        readingProgress.progress = percent ?: 0
        readingProgress.visibility = if (!focused && showPercent && percent != null) View.VISIBLE else View.GONE

        val remaining = prefs.getBoolean("readerProgressRemaining", true)
        val physicalCount = prefs.getInt("editionPages:$id", 0)
        val bookLine = if (fields and ReaderPageProgress.SHOW_BOOK != 0)
            ReaderPageProgress.compactBook(mode, progression, publisherLabel, printMarkerTotal,
                physicalCount, locator?.locations?.position, digitalTotal, remaining) else null
        val pages = screenPage?.takeIf { screenHref == locator?.href?.toString() }
        val chapterLine = if (fields and ReaderPageProgress.SHOW_CHAPTER != 0)
            pages?.let { ReaderPageProgress.compactCount(chapterPageLabel(locator), it, remaining) } else null
        pageDetails.text = listOfNotNull(chapterLine, bookLine).joinToString(" · ")
        pageDetails.visibility = if (!focused && pageDetails.text.isNotBlank()) View.VISIBLE else View.GONE
        updatePaceFooter(locator)
    }

    private fun chapterPageLabel(locator: Locator?): String {
        val href = locator?.href?.toString()?.substringBefore('#') ?: return "Section"
        fun flatten(links: List<Link>): List<Link> = links.flatMap { listOf(it) + flatten(it.children) }
        val entries = flatten(publication?.tableOfContents.orEmpty())
            .filter { it.url().toString().substringBefore('#') == href }
            .distinctBy { it.url().toString() }
        return if (entries.size == 1 && !entries.single().url().toString().contains('#')) "Chapter" else "Section"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // The navigator requires a publication-backed factory, which is created asynchronously.
        // Restore its semantic locator ourselves rather than restoring a stale fragment instance.
        super.onCreate(null)
        id = intent.getStringExtra("book_id").orEmpty()
        if (!id.matches(Regex("[a-f0-9]{64}"))) { finish(); return }
        smbCacheTicket = intent.getStringExtra(SmbEpubCache.TICKET_EXTRA)
        if (smbCacheTicket?.let { !SmbEpubCache.validTicket(it) } == true) { finish(); return }
        sessions = ReadingSessions(this, id, sense, ::recordMemoryCheckpoint)
        prepareSense(savedInstanceState)
        envManual = savedInstanceState?.getBoolean("environmentManual", false) ?: false
        midnightActive = shouldUseMidnight()
        if (midnightActive) window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.BLACK))
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        status = TextView(readerUiContext()).apply {
            text = "Opening book…"
            textSize = 14f
            setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        progressLabel = TextView(readerUiContext()).apply {
            textSize = 12f
            visibility = View.GONE
            setPadding(dp(12), 0, 0, 0)
        }
        header.addView(status, LinearLayout.LayoutParams(0, -2, 1f))
        header.addView(progressLabel, LinearLayout.LayoutParams(-2, -2))
        root.addView(header, LinearLayout.LayoutParams(-1, -2))
        memoryBanner = TextView(readerUiContext()).apply {
            textSize = 14f
            setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            isFocusable = true
            visibility = View.GONE
            setOnClickListener {
                val days = memoryReturnDays
                val opening = memoryOpeningAnchor
                // The saved anchor must still correspond to the current reading resource.
                if (opening != null && currentLocator?.href == opening.href) showMemoryRecap(returnDays = days)
                else clearMemoryBanner()
            }
            setOnLongClickListener { clearMemoryBanner(); true }
        }
        header.addView(memoryBanner, 0, LinearLayout.LayoutParams(0, -2, 1f))
        readingProgress = android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = View.GONE
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        root.addView(readingProgress, LinearLayout.LayoutParams(-1, dp(2)))
        pageDetails = TextView(readerUiContext()).apply {
            textSize = 11f
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(3), dp(12), dp(4))
            visibility = View.GONE
            setOnClickListener { showProgressSettings() }
            isFocusable = true
        }

        paceFooterView = TextView(readerUiContext()).apply {
            textSize = 11f
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(3), dp(12), dp(3))
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            visibility = if (sense.paceFooter) View.VISIBLE else View.GONE
            text = "Pace · preparing text index"
        }
        pageFrame = FrameLayout(this)
        container = FrameLayout(this).apply { id = View.generateViewId() }
        pageFrame.addView(container, FrameLayout.LayoutParams(-1, -1))
        root.addView(pageFrame, LinearLayout.LayoutParams(-1, 0, 1f))

        returnBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            visibility = View.GONE
            addView(Button(readerUiContext()).apply {
                text = "‹  Return to reading"
                isAllCaps = false
                textSize = 13f
                minWidth = 0
                minimumWidth = 0
                setPadding(dp(8), 0, dp(8), 0)
                elevation = 0f
                stateListAnimator = null
                setOnClickListener { goBackToReadingPosition() }
            }, LinearLayout.LayoutParams(0, -2, 1f))
            addView(Button(readerUiContext()).apply {
                text = "Stay here"
                contentDescription = "Use this passage as my reading position"
                isAllCaps = false
                textSize = 12f
                minWidth = 0
                minimumWidth = 0
                setPadding(dp(8), 0, dp(8), 0)
                elevation = 0f
                stateListAnimator = null
                setOnClickListener {
                    returnLocator = null
                    currentLocator?.let { persistReadingPosition(it) }
                    returnBar.visibility = View.GONE
                }
            }, LinearLayout.LayoutParams(-2, -2))
        }
        root.addView(returnBar, LinearLayout.LayoutParams(-1, -2))
        toolbarRule = View(this)
        root.addView(toolbarRule, LinearLayout.LayoutParams(-1, dp(1)))
        controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun button(tool: ReaderTool, action: () -> Unit) {
            controls.addView(Button(readerUiContext()).apply {
                tag = tool
                text = tool.label
                contentDescription = tool.accessibilityLabel
                isAllCaps = false
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                minWidth = 0
                minimumWidth = 0
                minHeight = dp(52)
                minimumHeight = dp(52)
                setPadding(dp(1), dp(5), dp(1), dp(5))
                compoundDrawablePadding = dp(3)
                elevation = 0f
                stateListAnimator = null
                setOnClickListener { action() }
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        button(ReaderTool.LIBRARY) { finish() }
        button(ReaderTool.CONTENTS) { showContents() }
        button(ReaderTool.SEARCH) { showSearch() }
        button(ReaderTool.CODEX) { showBookBrain() }
        button(ReaderTool.NOTES) { showMarks() }
        button(ReaderTool.SETTINGS) { showSettings() }
        controls.getChildAt(controls.childCount - 1).setOnLongClickListener {
            if (midnightActive) { exitMidnight(); Toast.makeText(this, "Midnight off", Toast.LENGTH_SHORT).show(); true } else false
        }
        button(ReaderTool.SENSE) { showGoblinSense() }
        controls.getChildAt(controls.childCount - 1).visibility = View.GONE
        root.addView(pageDetails, LinearLayout.LayoutParams(-1, -2))
        root.addView(paceFooterView, LinearLayout.LayoutParams(-1, -2))
        root.addView(controls, LinearLayout.LayoutParams(-1, -2))
        setContentView(root)
        root.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (right - left != oldRight - oldLeft) adaptiveChrome()
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            adaptiveChrome()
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
                val asset = retriever.retrieve(bookFile().toUrl()).getOrElse { error("Unable to open EPUB: $it") }
                val book = opener.open(asset, allowUserInteraction = false).getOrElse { error("Unable to parse EPUB: $it") }
                publication = book
                printMarkers = book.pageList.mapNotNull { link ->
                    val label = link.title?.trim()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    val href = link.url().toString()
                    PrintMarker(href.substringBefore('#'), android.net.Uri.decode(href.substringAfter('#', "")), label.take(40))
                }
                printMarkerTotal = ReaderPageProgress.contiguousPublisherTotal(printMarkers.map { it.label })
                check(!book.isRestricted) { "This EPUB is protected and cannot be opened" }
                fun parseSaved(raw: String?): Locator? = raw?.takeIf(BackupPreferences::validLocator)
                    ?.let { runCatching { Locator.fromJSON(JSONObject(it)) }.getOrNull() }
                    ?.takeIf(::validBookLocator)
                val saved = parseSaved(prefs.getString("locator:$id", null))
                val legacyChapter = prefs.getInt(id, 0).coerceIn(0, book.readingOrder.lastIndex.coerceAtLeast(0))
                val resume = saved ?: book.readingOrder.getOrNull(legacyChapter)?.let { book.locatorFromLink(it) }
                val restoredReturn = parseSaved(savedInstanceState?.getString("readerReturnLocator"))
                val restoredPreview = parseSaved(savedInstanceState?.getString("readerPreviewLocator")).takeIf { restoredReturn != null }
                val requested = if (savedInstanceState == null) parseSaved(intent.getStringExtra("vocabulary_locator")) else restoredPreview
                val initial = requested ?: resume
                val anchor = restoredReturn ?: resume
                durableLocator = anchor
                if (requested != null && anchor != null && requested != anchor) {
                    returnLocator = anchor
                    if (!focused) returnBar.visibility = View.VISIBLE
                }
                currentLocator = initial
                if (savedInstanceState == null && saved != null && requested == null && restoredReturn == null &&
                    !intent.getBooleanExtra("open_codex", false) && !intent.getBooleanExtra("open_sense", false) && sense.memoryPrompt) {
                    val absence = sense.memoryAbsence(id, saved.toJSON().toString())
                    if (absence != null && absence >= 2L) {
                        memoryReturnDays = absence
                        memoryOpeningAnchor = saved
                    }
                }
                updateMemoryBanner()
                updateReaderProgress(initial)
                supportFragmentManager.fragmentFactory = EpubNavigatorFactory(book).createFragmentFactory(
                    initial,
                    initialPreferences = preferences(),
                    paginationListener = object : EpubNavigatorFragment.PaginationListener {
                        override fun onPageChanged(pageIndex: Int, totalPages: Int, locator: Locator) {
                            val pageKey = locator.href.toString().substringBefore('#') to pageIndex
                            val previous = lastTurnPage
                            lastTurnPage = pageKey
                            if (previous != null && previous != pageKey) {
                                if (prefs.getBoolean("epubPageTurnHaptics", false) &&
                                    PageTurnRules.recentTouch(pageTurnGestureAt, android.os.SystemClock.elapsedRealtime())) {
                                    container.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                                }
                                pageTurnGestureAt = 0L
                            }
                            screenHref = locator.href.toString()
                            screenPage = ReaderPageProgress.screenPage(pageIndex, totalPages)
                            if (currentLocator?.href == locator.href) updateReaderProgress(currentLocator)
                        }
                    },
                    configuration = EpubNavigatorFragment.Configuration(
                        selectionActionModeCallback = selectionActionModeCallback(),
                    ),
                )
                supportFragmentManager.commitNow { add(container.id, EpubNavigatorFragment::class.java, null, "navigator") }
                val nav = supportFragmentManager.findFragmentByTag("navigator") as EpubNavigatorFragment
                navigator = nav
                // Use Readium's own navigation, direction and link handling; never overlay
                // a second gesture detector or animate a WebView snapshot.
                val smoothTurns = DirectionalNavigationAdapter(nav, animatedTransition = true)
                val instantTurns = DirectionalNavigationAdapter(nav, animatedTransition = false)
                nav.addInputListener(object : InputListener {
                    private fun adapter() = if (prefs.getBoolean("epubPageTurnMotion", true) &&
                        android.animation.ValueAnimator.areAnimatorsEnabled()) smoothTurns else instantTurns
                    override fun onTap(event: TapEvent): Boolean = adapter().onTap(event)
                    override fun onKey(event: ReadiumKeyEvent): Boolean = adapter().onKey(event)
                })
                nav.addDecorationListener(HIGHLIGHT_GROUP, object : DecorableNavigator.Listener {
                    override fun onDecorationActivated(event: DecorableNavigator.OnActivatedEvent): Boolean {
                        val mark = runCatching { marks().list().firstOrNull { it.id == event.decoration.id && !it.deleted } }.getOrNull() ?: return false
                        cancelFocusToggle()
                        showMarkEditor(MarkRules.HIGHLIGHT, existing = mark)
                        return true
                    }
                })
                refreshHighlights()
                lifecycleScope.launch {
                    try { digitalTotal = book.positions().size; updateReaderProgress(currentLocator) }
                    catch (e: CancellationException) { throw e }
                    catch (_: Exception) { /* Percentage remains available. */ }
                }
                status.text = book.metadata.title ?: "Reading"
                brainJob = lifecycleScope.launch {
                    runCatching { ensureBrainIndex() }
                        .onSuccess { snapshot ->
                            brainStatusText = "Book Brain text ready"
                            if (sense.paceEnabled) preparePaceIndex(snapshot)
                        }
                        .onFailure { error ->
                            if (error !is CancellationException) {
                                brainStatusText = "Book Brain indexing failed: ${error.message ?: "unknown error"}"
                            }
                        }
                }
                savedInstanceState?.getBundle("readerMarkDraft")?.let { restoreMarkDraft(it) }
                var openCodexRequested = savedInstanceState == null && intent.getBooleanExtra("open_codex", false)
                var openSenseRequested = savedInstanceState == null && intent.getBooleanExtra("open_sense", false)
                nav.currentLocator.collect { locator ->
                    if (memoryReturnDays != null) {
                        val first = memoryFirstLocator
                        if (first == null) {
                            memoryFirstLocator = locator
                            if (locator.href != memoryOpeningAnchor?.href) clearMemoryBanner()
                        } else if (first.href != locator.href || first.locations.progression != locator.locations.progression ||
                            first.locations.cssSelector != locator.locations.cssSelector) clearMemoryBanner()
                    }
                    if (currentLocator != locator) {
                        publisherLabel = null
                        observePace(locator)
                    }
                    currentLocator = locator
                    updateReaderProgress(locator)
                    resolvePublisherPage(locator)
                    // Looking up a passage is temporary until the user explicitly
                    // chooses to stay there. Do not lose their normal reading anchor.
                    if (returnLocator == null && validBookLocator(locator)) {
                        persistReadingPosition(locator)
                        val progress = runCatching { locator.toJSON().getJSONObject("locations").getDouble("totalProgression") }.getOrNull()
                        sessions?.locator(progress)
                        if (openCodexRequested) {
                            openCodexRequested = false
                            showBookBrain()
                        } else if (openSenseRequested) {
                            openSenseRequested = false
                            showGoblinSense()
                        }
                    }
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
                cancelFocusToggle()
                pendingText = ""
                pendingAnchor = null
                lifecycleScope.launch {
                    val selection = navigator?.currentSelection()
                    pendingText = selection?.locator?.text?.highlight?.trim().orEmpty()
                    pendingAnchor = selection?.locator ?: pendingAnchor
                }
                menu.add(0, MENU_DICTIONARY, 0, "Dictionary")
                    .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
                menu.add(0, MENU_TRANSLATE, 1, "Translate")
                    .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
                menu.add(0, MENU_CONTEXT, 2, "Living Codex")
                    .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
                menu.add(0, MENU_SEARCH, 3, "Search in book")
                    .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
                menu.add(0, MENU_COPY, 4, "Copy")
                    .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
                menu.add(0, MENU_NOTE, 5, "Add note")
                    .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
                menu.add(0, MENU_HIGHLIGHT, 6, "Highlight")
                    .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
                menu.add(0, MENU_UNHIGHLIGHT, 7, "Remove highlight")
                    .setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
                menu.add(0, MENU_CODEX_ATTACH, 8, "Add to Codex")
                    .setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
                menu.add(0, MENU_SHARE, 9, "Share")
                    .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
                return true
            }

            override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean = false

            override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
                if (item.itemId !in listOf(MENU_CONTEXT, MENU_SEARCH, MENU_COPY, MENU_SHARE, MENU_DICTIONARY, MENU_TRANSLATE, MENU_NOTE, MENU_HIGHLIGHT, MENU_UNHIGHLIGHT, MENU_CODEX_ATTACH)) {
                    return false
                }
                lifecycleScope.launch {
                    val selection = navigator?.currentSelection()
                    val selectedText = selection?.locator?.text?.highlight?.trim().orEmpty().ifBlank { pendingText }
                    val anchor = selection?.locator ?: pendingAnchor ?: currentLocator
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
                        MENU_UNHIGHLIGHT -> {
                            val range = selection?.locator ?: pendingAnchor
                            if (range == null) Toast.makeText(this@ReaderActivity, "Select highlighted text", Toast.LENGTH_SHORT).show()
                            else showUnhighlightSelection(range)
                        }
                        MENU_HIGHLIGHT -> {
                            val range = selection?.locator ?: pendingAnchor
                            if (range?.text?.highlight.isNullOrBlank()) {
                                Toast.makeText(this@ReaderActivity, "Select a text passage to highlight", Toast.LENGTH_SHORT).show()
                            } else showHighlightPicker(range!!, selectedText)
                        }
                        MENU_NOTE -> showMarkEditor(MarkRules.NOTE, anchor, selectedText)
                        MENU_DICTIONARY -> showLexicon(selectedText, anchor)
                        MENU_TRANSLATE -> showTranslation(selectedText, anchor)
                        MENU_CONTEXT -> showContext(selectedText, anchor, selectedText)
                        MENU_CODEX_ATTACH -> {
                            val range = selection?.locator ?: pendingAnchor
                            if (range == null) Toast.makeText(this@ReaderActivity, "Select a passage first", Toast.LENGTH_SHORT).show()
                            else showCodexAttachmentPicker(range)
                        }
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
        ensureBrainIndex()
        return indexedElements ?: error("Book Brain index unavailable")
    }

    // Safe lookups and ordinary search need extracted text only. Do not make
    // them wait for an expensive graph of unread chapters.
    private suspend fun ensureBrainIndex(forceRebuild: Boolean = false): BookBrainData {
        if (forceRebuild) {
            fullBrainDeferred?.cancel()
            fullBrainDeferred = null
            brainDeferred?.cancel()
            brainDeferred = null
            brainData = null
        }
        brainData?.let { return it }
        brainDeferred?.let { return it.await() }
        val deferred = lifecycleScope.async(Dispatchers.Default) {
            textIndexProgress.report(CodexProgress(CodexStage.CHECK, detail = "Checking book fingerprint and stored text"))
            val bookFile = bookFile()
            val fileHash = withContext(Dispatchers.IO) { brainStore.fileHash(bookFile) }
            if (forceRebuild) withContext(Dispatchers.IO) { brainStore.clearPrefixes(id) }
            val stored = if (forceRebuild) null else withContext(Dispatchers.IO) {
                brainStore.load(id, fileHash, includeGraph = false)
            }
            if (stored != null) {
                indexedElements = stored.elements
                indexedLocators = stored.locators.mapNotNull { (ordinal, json) ->
                    Locator.fromJSON(JSONObject(json))?.let { ordinal to it }
                }.toMap()
                premiseSources = stored.premiseSources
                resourceDescriptors = stored.descriptors
            } else {
                brainStatusText = "Book Brain extracting book text…"
                textIndexProgress.report(CodexProgress(CodexStage.TEXT, detail = "Opening EPUB text"))
                val extracted = extractIndex()
                textIndexProgress.report(CodexProgress(CodexStage.SAVE, detail = "Organising extracted passages"))
                val structured = BookBrain.structureElements(extracted.first, extracted.third.second)
                val genuinePremise = extracted.third.first.filter {
                    it.type != PremiseSourceType.METADATA_TITLE_AUTHOR
                }
                textIndexProgress.report(CodexProgress(CodexStage.SAVE, detail = "Writing local text index"))
                withContext(Dispatchers.IO) {
                    brainStore.saveExtracted(
                        bookKey = id,
                        fileHash = fileHash,
                        elements = structured,
                        locatorJson = extracted.second.mapValues { it.value.toJSON().toString() },
                        descriptors = extracted.third.second,
                        premiseSources = genuinePremise,
                    )
                }
                indexedElements = structured
                indexedLocators = extracted.second
                premiseSources = genuinePremise
                resourceDescriptors = extracted.third.second
            }
            val snapshot = BookBrainData(
                bookKey = id,
                fileHash = fileHash,
                indexVersion = BookBrain.INDEX_VERSION,
                elements = indexedElements.orEmpty(),
                descriptors = resourceDescriptors,
                premiseSources = premiseSources,
                entities = emptyList(),
                mentions = emptyList(),
                facts = emptyList(),
                edges = emptyList(),
                journalOnly = true,
                prefixCache = brainStore,
            )
            brainData = snapshot
            textIndexProgress.report(CodexProgress(CodexStage.SAVE, 1, 1, "index", "Text index ready"))
            brainStatusText = "Book Brain text ready"
            snapshot
        }
        brainDeferred = deferred
        return try {
            deferred.await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (brainDeferred === deferred) brainDeferred = null
            brainStatusText = "Book Brain indexing failed: ${e.message ?: "unknown error"}"
            throw e
        }
    }

    // Only explicit whole-book context loads or creates the full graph.
    private suspend fun ensureFullBrainIndex(): BookBrainData {
        val snapshot = ensureBrainIndex()
        fullBrainDeferred?.let { return it.await() }
        fullIndexProgress.report(CodexProgress(CodexStage.NAMES, detail = "Checking saved whole-book graph"))
        val deferred = lifecycleScope.async(Dispatchers.Default) {
            val workContext = kotlinx.coroutines.currentCoroutineContext()
            val stored = withContext(Dispatchers.IO) {
                brainStore.load(id, snapshot.fileHash)
            }
            stored?.data ?: BookBrain.build(
                bookKey = snapshot.bookKey,
                fileHash = snapshot.fileHash,
                elements = snapshot.elements,
                descriptors = snapshot.descriptors,
                premiseSources = snapshot.premiseSources,
                onProgress = { workContext.ensureActive(); fullIndexProgress.report(it) },
                journalOnly = true,
            ).also { graph ->
                fullIndexProgress.report(CodexProgress(CodexStage.RESULTS, detail = "Saving whole-book graph locally"))
                withContext(Dispatchers.IO) { brainStore.saveBrain(graph) }
            }.also { fullIndexProgress.report(CodexProgress(CodexStage.RESULTS, detail = "Whole-book graph ready")) }
        }
        fullBrainDeferred = deferred
        return try {
            deferred.await()
        } catch (e: Exception) {
            if (fullBrainDeferred === deferred) fullBrainDeferred = null
            throw e
        }
    }

    private suspend fun extractIndex():
        Triple<List<IndexedTextElement>, Map<Int, Locator>, Pair<List<PremiseSource>, List<ResourceDescriptor>>> {
        val book = publication ?: error("Book is still opening")
        val built = withContext(Dispatchers.Default) {
            val content = book.content() ?: error("This EPUB does not expose searchable text")
            val tocLinks = mutableListOf<Link>()
            fun collectToc(links: List<Link>) {
                links.forEach { link ->
                    tocLinks += link
                    collectToc(link.children)
                }
            }
            collectToc(book.tableOfContents)
            val landmarks = runCatching { book.landmarks }.getOrDefault(emptyList())
            val descriptors = book.readingOrder.withIndex().map { (index, link) ->
                val href = link.href.toString()
                val tocTitle = tocLinks.firstOrNull {
                    ReaderSearch.hrefMatches(it.href.toString(), href) && !it.title.isNullOrBlank()
                }?.title?.trim().orEmpty()
                val landmarkRels = landmarks
                    .filter { ReaderSearch.hrefMatches(it.href.toString(), href) }
                    .flatMap { it.rels }
                    .toSet()
                ResourceDescriptor(
                    index = index,
                    href = href,
                    title = link.title?.trim().orEmpty(),
                    rels = link.rels + landmarkRels,
                    chapter = tocTitle,
                )
            }
            val premiseResourceIndexes = ReaderSearch.classifyPremiseResources(descriptors)

            val elements = mutableListOf<IndexedTextElement>()
            val locators = mutableMapOf<Int, Locator>()
            var currentHeading: String? = null
            var headingResourceIndex: Int? = null
            val visitedResources = mutableSetOf<Int>()
            val workContext = kotlinx.coroutines.currentCoroutineContext()
            for (element in content.elements()) {
                workContext.ensureActive()
                val textual = element as? Content.TextualElement ?: continue
                val text = (textual.text ?: textual.accessibilityLabel).orEmpty()
                    .replace('\u00A0', ' ')
                    .replace(Regex("[ \\t]+"), " ")
                    .trim()
                if (text.isBlank()) continue
                val href = element.locator.href.toString()
                val resourceIndex = ReaderSearch.resourceIndexForHref(descriptors, href)
                    ?: elements.lastOrNull()?.resourceIndex
                    ?: 0
                val descriptor = descriptors.getOrNull(resourceIndex)
                val role = when (element) {
                    is Content.TextElement -> when (element.role) {
                        is Content.TextElement.Role.Heading -> "heading"
                        is Content.TextElement.Role.Footnote -> "footnote"
                        is Content.TextElement.Role.Quote -> "quote"
                        else -> "body"
                    }
                    is Content.ImageElement -> "image caption / accessibility text"
                    is Content.AudioElement -> "audio accessibility text"
                    is Content.VideoElement -> "video accessibility text"
                    else -> "text"
                }
                val headingKind = if (role == "heading") {
                    BookBrain.headingKind(text, role)
                } else {
                    HeadingKind.OTHER
                }
                if (headingKind == HeadingKind.STRUCTURAL && text.length <= 160) {
                    currentHeading = text
                    headingResourceIndex = resourceIndex
                }
                val chapter = when {
                    headingResourceIndex == resourceIndex && !currentHeading.isNullOrBlank() -> currentHeading!!
                    !descriptor?.chapter.isNullOrBlank() -> descriptor!!.chapter
                    !element.locator.title.isNullOrBlank() -> element.locator.title!!
                    !descriptor?.title.isNullOrBlank() -> descriptor!!.title
                    else -> "Section ${resourceIndex + 1}"
                }
                val previous = elements.lastOrNull()
                if (previous != null && previous.resourceIndex == resourceIndex &&
                    previous.role == role && previous.text == text
                ) {
                    continue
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
                    role = role,
                    resourceTitle = descriptor?.title.orEmpty(),
                    rels = descriptor?.rels.orEmpty(),
                    sectionTitle = chapter,
                    headingKind = headingKind.name,
                )
                locators[ordinal] = element.locator.copy(title = chapter)
                val newResource = resourceIndex in descriptors.indices && visitedResources.add(resourceIndex)
                if (newResource || elements.size % 50 == 0) {
                    textIndexProgress.report(CodexProgress(CodexStage.TEXT,
                        visitedResources.size, descriptors.size, "sections with text", "${elements.size} passages extracted"))
                }
            }
            textIndexProgress.report(CodexProgress(CodexStage.SAVE, detail = "${elements.size} passages extracted · classifying metadata"))
            if (elements.isEmpty()) error("No readable text found in this EPUB")

            val sources = mutableListOf<PremiseSource>()
            fun addMetadata(type: PremiseSourceType, label: String, text: String?) {
                val clean = cleanMetadataText(text)
                if (clean.isNotBlank()) sources += PremiseSource(type, label, clean)
            }
            val metadata = book.metadata
            addMetadata(
                PremiseSourceType.METADATA_DESCRIPTION,
                "Book description / blurb metadata",
                metadata.description,
            )
            addMetadata(
                PremiseSourceType.METADATA_SUBTITLE,
                "Subtitle metadata",
                metadata.localizedSubtitle?.string,
            )
            addMetadata(
                PremiseSourceType.METADATA_SUBJECTS,
                "Subject metadata",
                metadata.subjects.map { it.name }.filter { it.isNotBlank() }
                    .joinToString(", ").takeIf { it.isNotBlank() },
            )
            addMetadata(
                PremiseSourceType.METADATA_SERIES,
                "Series metadata",
                metadata.belongsTo["series"].orEmpty().map { series ->
                    val position = series.position?.let { " (book $it)" }.orEmpty()
                    series.name + position
                }.filter { it.isNotBlank() }.joinToString(", ").takeIf { it.isNotBlank() },
            )
            elements.filter { it.resourceIndex in premiseResourceIndexes }.forEach { element ->
                val descriptor = descriptors.getOrNull(element.resourceIndex)
                val type = descriptor?.let { ReaderSearch.premiseSourceTypeFor(it) }
                    ?: PremiseSourceType.FRONT_MATTER
                sources += PremiseSource(
                    type = type,
                    label = "${type.label}: ${element.chapter}",
                    text = element.text,
                    elementOrdinal = element.ordinal,
                    href = element.href,
                    resourceIndex = element.resourceIndex,
                )
            }
            Triple(elements, locators, sources to descriptors)
        }
        return built
    }

    private fun cleanMetadataText(text: String?): String = text.orEmpty()
        .replace(Regex("(?i)<br\\s*/?>"), "\n")
        .replace(Regex("(?i)</p\\s*>"), "\n")
        .replace(Regex("<[^>]+>"), " ")
        .replace("&nbsp;", " ")
        .replace("&amp;", "&")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace("&apos;", "'")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace(Regex("[ \\t]+"), " ")
        .replace(Regex("\\n{3,}"), "\n\n")
        .trim()

    private suspend fun currentCutoff(
        elements: List<IndexedTextElement>,
        anchorLocator: Locator?,
        selectedText: String?,
    ): ReadingCutoff? {
        val anchor = anchorLocator ?: currentLocator ?: return null
        val firstVisible = runCatching { navigator?.firstVisibleElementLocator() }.getOrNull()
        val visibleEnd = runCatching { visiblePageEnd() }.getOrNull()
        val href = (firstVisible?.href ?: anchor.href).toString()
        val cutoff = ReaderSearch.resolveCutoff(
            elements = elements,
            href = href,
            progression = anchor.locations.progression,
            totalProgression = anchor.locations.totalProgression,
            cssSelector = firstVisible?.locations?.cssSelector,
            selectedText = selectedText,
            visibleEndCssSelector = visibleEnd?.first,
            visibleEndText = visibleEnd?.second,
            resourceIndexHint = ReaderSearch.resourceIndexForHref(resourceDescriptors, href),
        )
        // Only a live, ordinary reading page may authorize an offline bridge scope.
        // Never use a temporary passage preview or a selected-text lookup.
        val hash = brainData?.fileHash
        val raw = anchor.toJSON().toString()
        if (selectedText == null && cutoff != null && hash != null &&
            returnLocator == null && anchor == currentLocator && anchor == durableLocator &&
            prefs.getString("locator:$id", null) == raw) {
            val boundary = PersonalCodexRules.boundary(elements, cutoff)
            if (boundary != null) CodexBridgeScope.remember(this, id, hash, raw, cutoff)
        }
        return cutoff
    }

    /**
     * Readium exposes the first visible block but not the last. Inspect the
     * currently rendered resource's DOM geometry and return the last block
     * intersecting the viewport, which covers a page or two-page spread in
     * the current resource. Failure is non-fatal: resolveCutoff falls back
     * and labels that fallback in the UI.
     */
    private suspend fun visiblePageEnd(): Pair<String?, String?>? {
        val script = """
            (function() {
              var selector = 'p,h1,h2,h3,h4,h5,h6,li,blockquote,td,th,figcaption,aside,section,article,div';
              var nodes = Array.prototype.slice.call(document.querySelectorAll(selector));
              var visible = nodes.filter(function(el) {
                var text = (el.innerText || el.textContent || '').replace(/\s+/g, ' ').trim();
                if (!text) return false;
                var style = window.getComputedStyle(el);
                if (style.display === 'none' || style.visibility === 'hidden') return false;
                var r = el.getBoundingClientRect();
                return r.width > 0 && r.height > 0 && r.bottom > 0 && r.top < window.innerHeight &&
                  r.right > 0 && r.left < window.innerWidth;
              });
              if (!visible.length) return null;
              var el = visible[visible.length - 1];
              var text = (el.innerText || el.textContent || '').replace(/\s+/g, ' ').trim();
              return JSON.stringify({id: el.id ? ('#' + el.id) : null, text: text.substring(0, 240)});
            })()
        """.trimIndent()
        val raw = navigator?.evaluateJavascript(script)?.trim().orEmpty()
        if (raw.isBlank() || raw == "null") return null
        val jsonText = if (raw.startsWith("\"") && raw.endsWith("\"")) {
            runCatching { JSONObject("{\"value\":$raw}").getString("value") }.getOrDefault(raw)
        } else {
            raw
        }
        val json = runCatching { JSONObject(jsonText) }.getOrNull() ?: return null
        return json.optString("id").takeIf { it.isNotBlank() && it != "null" } to
            json.optString("text").takeIf { it.isNotBlank() }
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

    private fun jumpToEvidence(evidence: BrainEvidence) {
        val ordinal = evidence.elementOrdinal ?: return
        val base = indexedLocators[ordinal] ?: return
        val element = indexedElements?.firstOrNull { it.ordinal == ordinal }
        if (returnLocator == null) {
            returnLocator = currentLocator
            if (!focused) returnBar.visibility = View.VISIBLE
        }
        navigator?.go(
            base.copy(
                title = evidence.chapter,
                text = Locator.Text(
                    before = element?.text?.substring(
                        maxOf(0, evidence.start - 80),
                        evidence.start.coerceIn(0, element.text.length),
                    ).orEmpty(),
                    highlight = element?.text?.substring(
                        evidence.start.coerceIn(0, element.text.length),
                        evidence.end.coerceIn(0, element.text.length),
                    ).orEmpty().ifBlank { evidence.text.take(120) },
                    after = element?.text?.substring(
                        evidence.end.coerceIn(0, element.text.length),
                        minOf(element.text.length, evidence.end + 80),
                    ).orEmpty(),
                ),
            ),
        )
    }

    private fun evidenceButton(
        label: String,
        evidence: BrainEvidence,
        dismiss: () -> Unit,
    ): Button = Button(readerUiContext()).apply {
        text = "$label\n${evidence.chapter}\n${evidence.text}"
        isAllCaps = false
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        minHeight = dp(56)
        isEnabled = evidence.elementOrdinal != null &&
            indexedLocators.containsKey(evidence.elementOrdinal)
        setOnClickListener {
            dismiss()
            jumpToEvidence(evidence)
        }
    }

    private fun goBackToReadingPosition() {
        val target = returnLocator ?: return
        val nav = navigator ?: return
        persistReadingPosition(target)
        returnLocator = null
        returnBar.visibility = View.GONE
        nav.go(target)
    }

    private fun dialogText(text: String, size: Float = 15f, bold: Boolean = false): TextView =
        TextView(readerUiContext()).apply {
            this.text = text
            textSize = size
            setPadding(0, dp(6), 0, dp(6))
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        }

    private fun passageButton(label: String, occurrence: SearchOccurrence, dismiss: () -> Unit): Button =
        Button(readerUiContext()).apply {
            // Only label what the reader cannot already see: recovery match
            // kinds and non-body roles. "Spelling variant · body" is noise.
            val matchNote = when (occurrence.matchKind) {
                MatchKind.PARTIAL, MatchKind.FUZZY, MatchKind.ALIAS ->
                    " · ${occurrence.matchKind.label.lowercase()}"
                else -> ""
            }
            val roleNote = occurrence.element.role
                .takeIf { it.isNotBlank() && it != "body" && it != "heading" }
                ?.let { " · $it" }
                .orEmpty()
            text = "$label$matchNote$roleNote\n${occurrence.element.chapter}\n${occurrence.snippet}"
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
        val queryInput = EditText(readerUiContext()).apply {
            hint = "Word or phrase"
            setText(prefill)
            setSelection(text.length)
            isSingleLine = true
        }
        val wholeWord = CheckBox(readerUiContext()).apply {
            text = "Whole word (variants and known aliases still match)"
            isChecked = true
        }
        val wholeBook = CheckBox(readerUiContext()).apply {
            text = "Search whole book (includes future spoilers)"
            isChecked = false
        }
        val scopeNote = dialogText(
            "Spoiler shield on: only text up to the end of your visible page/spread is searched or counted.",
            13f,
        )
        wholeBook.setOnCheckedChangeListener { _, checked ->
            scopeNote.text = if (checked) {
                "Whole-book search is on. Results and counts may reveal future events."
            } else {
                "Spoiler shield on: only text up to the end of your visible page/spread is searched or counted."
            }
        }
        val resultStatus = dialogText("", 14f, bold = true)
        val results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val actionRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val searchButton = Button(readerUiContext()).apply {
            text = "Search"
            isAllCaps = false
        }
        val contextButton = Button(readerUiContext()).apply {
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

        val dialog = readerDialog()
            .setTitle("Search in book")
            .setView(ScrollView(this).apply { addView(layout) })
            .setNegativeButton("Close", null)
            .create()

        fun runSearch(includeRecovery: Boolean = false) {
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
                            premiseSources = premiseSources,
                            options = SearchOptions(
                                includePartial = includeRecovery,
                                includeFuzzy = includeRecovery,
                            ),
                        )
                    }
                    if (!wholeBook.isChecked) {
                        scopeNote.text = if (cutoff == null) {
                            "Spoiler shield on, but GoblinReader could not identify the current page exactly. " +
                                "No future text was searched; try again after turning a page."
                        } else {
                            "Spoiler shield on: searched up to ${cutoff.label} (${cutoff.diagnostic}). " +
                                "Future text was not searched or counted."
                        }
                    }
                    val scope = if (wholeBook.isChecked) "in the whole book" else "up to your current page"
                    val breakdown = outcome.matchBreakdown.joinToString(", ") { (kind, count) ->
                        "${kind.label.lowercase()}: $count"
                    }
                    val aliasNote = outcome.aliases.takeIf { it.isNotEmpty() }
                        ?.joinToString(", ", prefix = " Known alias/abbreviation: ", postfix = ".")
                        .orEmpty()
                    resultStatus.text = when {
                        outcome.totalCount == 0 && wholeBook.isChecked ->
                            "No results $scope.$aliasNote"
                        outcome.totalCount == 0 ->
                            "No results $scope. Cutoff: ${cutoff?.label ?: "unresolved"}. " +
                                "That says nothing about later chapters; future text was not checked.$aliasNote"
                        outcome.totalCount == 1 -> "1 result $scope ($breakdown).$aliasNote"
                        outcome.totalCount > outcome.occurrences.size ->
                            "${outcome.totalCount} results $scope ($breakdown). Showing first ${outcome.occurrences.size}.$aliasNote"
                        else -> "${outcome.totalCount} results $scope ($breakdown).$aliasNote"
                    }
                    outcome.occurrences.forEach { occurrence ->
                        results.addView(
                            passageButton("Result", occurrence) { dialog.dismiss() },
                            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) },
                        )
                    }
                    if (outcome.totalCount == 0) {
                        if (!includeRecovery) {
                            results.addView(Button(readerUiContext()).apply {
                                text = "Try partial / similar spellings up to here"
                                isAllCaps = false
                                setOnClickListener { runSearch(includeRecovery = true) }
                            }, LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(8) })
                        }
                        if (!wholeBook.isChecked) {
                            results.addView(Button(readerUiContext()).apply {
                                text = "Search whole book (future spoilers)"
                                isAllCaps = false
                                setOnClickListener {
                                    wholeBook.isChecked = true
                                    runSearch(includeRecovery = includeRecovery)
                                }
                            }, LinearLayout.LayoutParams(-1, dp(52)).apply { topMargin = dp(8) })
                        }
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

    private fun brainTheme() = if (midnightActive) MidnightMode.theme(
        senseInt("midnightInkColor", 0), senseInt("midnightInk", MidnightMode.DEFAULT_INK),
        senseInt("midnightDim", MidnightMode.DEFAULT_DIM)) else ReaderThemes[prefs.getInt("theme", 0)]

    private fun brainAccent(): Int = if (midnightActive) brainTheme().chromeForegroundColor else if (brainTheme().darkChrome) 0xFFA8D6A0.toInt() else 0xFF38653D.toInt()

    private fun brainSurface(selected: Boolean = false): GradientDrawable {
        val theme = brainTheme()
        val tint = if (selected) brainAccent() else theme.chromeForegroundColor
        val surface = androidx.core.graphics.ColorUtils.blendARGB(
            theme.chromeBackgroundColor, tint, if (selected) 0.20f else 0.07f,
        )
        return GradientDrawable().apply {
            setColor(surface)
            cornerRadius = dp(12).toFloat()
            setStroke(dp(1), androidx.core.graphics.ColorUtils.blendARGB(
                theme.chromeBackgroundColor, tint, if (selected) 0.65f else 0.14f,
            ))
        }
    }

    private fun styleBrainContent(view: View) {
        val theme = brainTheme()
        when (view) {
            is Button -> {
                val primary = view.tag == "codex-primary" || (view.tag == "codex-tab" && view.isSelected)
                view.setTextColor(if (primary) brainAccent() else theme.chromeForegroundColor)
                view.textSize = if (view.tag == "codex-source") 13f else 14f
                if (view.tag == "codex-source") view.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.NORMAL)
                view.isAllCaps = false
                view.minWidth = 0
                view.minimumWidth = 0
                view.minimumHeight = dp(44)
                view.minHeight = dp(44)
                view.setPadding(dp(12), dp(10), dp(12), dp(10))
                view.elevation = 0f
                view.stateListAnimator = null
                view.backgroundTintList = null
                view.background = android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(
                        androidx.core.graphics.ColorUtils.setAlphaComponent(brainAccent(), 40),
                    ),
                    if (view.tag == "codex-tab" && !view.isSelected) GradientDrawable().apply { setColor(Color.TRANSPARENT); cornerRadius = dp(12).toFloat() } else brainSurface(view.isSelected || primary), null,
                )
                view.alpha = if (view.isEnabled) 1f else 0.65f
            }
            is EditText -> {
                view.setTextColor(theme.chromeForegroundColor)
                view.setHintTextColor(androidx.core.graphics.ColorUtils.blendARGB(
                    theme.chromeForegroundColor, theme.chromeBackgroundColor, 0.38f,
                ))
                view.textSize = 15f
                view.background = brainSurface()
                view.setPadding(dp(14), dp(12), dp(14), dp(12))
            }
            is TextView -> view.setTextColor(when (view.tag) {
                "codex-accent" -> brainAccent()
                "codex-warning" -> if (midnightActive) theme.chromeForegroundColor else if (theme.darkChrome) 0xFFFFC08A.toInt() else 0xFF8A430A.toInt()
                "codex-muted" -> androidx.core.graphics.ColorUtils.blendARGB(
                    theme.chromeForegroundColor, theme.chromeBackgroundColor, 0.32f,
                )
                else -> theme.chromeForegroundColor
            })
        }
        if (view is android.view.ViewGroup) {
            for (i in 0 until view.childCount) styleBrainContent(view.getChildAt(i))
        }
    }

    private fun brainDialogTitle(title: String): TextView = dialogText(title, 23f, bold = true).apply {
        setTextColor(brainTheme().chromeForegroundColor)
        setPadding(dp(22), dp(20), dp(22), dp(8))
    }

    private fun showBrainDialog(dialog: AlertDialog, layout: LinearLayout) {
        dialog.show()
        dialog.window?.setBackgroundDrawable(GradientDrawable().apply {
            setColor(brainTheme().chromeBackgroundColor)
            cornerRadius = dp(22).toFloat()
        })
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(brainAccent())
        styleBrainContent(layout)
    }

    private inner class CodexProgressPanel(parent: LinearLayout) {
        private val box = LinearLayout(readerUiContext()).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(8), 0, dp(8))
            visibility = View.GONE
        }
        private val title = dialogText("", 14f, bold = true)
        private val detail = dialogText("", 12f)
        private val bar = android.widget.ProgressBar(readerUiContext(), null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            isIndeterminate = false
            progressTintList = android.content.res.ColorStateList.valueOf(brainAccent())
            contentDescription = "Estimated Codex indexing progress"
        }
        init {
            box.addView(title)
            box.addView(bar, LinearLayout.LayoutParams(-1, dp(12)))
            box.addView(detail)
            parent.addView(box)
        }
        private var shown: CodexProgress? = null
        fun show(value: CodexProgress) {
            if (box.visibility == View.VISIBLE && shown == value) return
            shown = value
            box.visibility = View.VISIBLE
            title.text = "${value.label} · ~${value.percent.coerceAtMost(99)}%"
            bar.progress = value.percent.coerceAtMost(99)
            detail.text = value.description.ifBlank { "Working locally…" } + "\nEstimated work progress · not reading position"
            styleBrainContent(box)
        }
        fun hide() { box.visibility = View.GONE }
    }

    private fun showBookBrain() = showPersonalCodexJournal()

    private fun showCodexSuggestions(preservedCutoff: ReadingCutoff? = null) {
        if (publication == null || navigator == null) {
            Toast.makeText(this, "Book is still opening", Toast.LENGTH_SHORT).show()
            return
        }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }
        val statusText = dialogText(brainStatusText, 13f)
        val searchInput = EditText(readerUiContext()).apply {
            hint = "Search your book…"
            isSingleLine = true
        }
        val filterRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        layout.addView(statusText)
        val progressPanel = CodexProgressPanel(layout)
        layout.addView(searchInput)
        val personalNotesButton = Button(readerUiContext()).apply { text = "Back to my wiki" }
        layout.addView(personalNotesButton)
        val createEntry = Button(readerUiContext()).apply { text = "+ Create Codex entry" }
        layout.addView(createEntry)
        layout.addView(android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(filterRow)
        })
        layout.addView(results)
        val dialog = readerDialog()
            .setCustomTitle(brainDialogTitle("Discover entities"))
            .setView(ScrollView(this).apply { addView(layout) })
            .setNegativeButton("Close", null)
            .create()
        showBrainDialog(dialog, layout)

        personalNotesButton.setOnClickListener { dialog.dismiss(); showPersonalCodexJournal(preservedCutoff = preservedCutoff) }
        createEntry.setOnClickListener {
            lifecycleScope.launch {
                try {
                    val snapshot = ensureBrainIndex()
                    val anchor = currentLocator
                    val cutoff = preservedCutoff ?: currentCutoff(snapshot.elements, anchor, null)
                    if (!dialog.isShowing) return@launch
                    showCodexEntityEditor(anchor, cutoff, false) { saved ->
                        dialog.dismiss()
                        showSavedCodexEntity(saved.id, anchor, cutoff, false)
                    }
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { Toast.makeText(this@ReaderActivity, e.message ?: "Unable to create entry", Toast.LENGTH_LONG).show() }
            }
        }
        var selectedType: BrainEntityType? = null
        var refreshJob: Job? = null
        var progressGeneration = 0
        fun refresh(debounce: Boolean = false, forceRebuild: Boolean = false) {
            refreshJob?.cancel()
            val generation = ++progressGeneration
            val query = searchInput.text.toString()
            val type = selectedType
            refreshJob = lifecycleScope.launch {
                if (debounce) kotlinx.coroutines.delay(180)
                val tracker = CodexProgressTracker()
                statusText.text = if (forceRebuild) "Rebuilding locally…" else "Checking saved Codex analysis…"
                results.removeAllViews()
                val ticker = launch {
                    while (dialog.isShowing && generation == progressGeneration) {
                        progressPanel.show(tracker.value ?: textIndexProgress.value ?: CodexProgress(CodexStage.CHECK))
                        kotlinx.coroutines.delay(150)
                    }
                }
                try {
                    val brain = ensureBrainIndex(forceRebuild)
                    tracker.report(CodexProgress(CodexStage.NAMES, detail = "Preparing spoiler-safe reading scope"))
                    val elements = indexedElements.orEmpty()
                    val cutoff = preservedCutoff ?: currentCutoff(elements, currentLocator, null)
                    val overrides = withContext(Dispatchers.IO) { brainStore.overrides(id) }
                    val entries = withContext(Dispatchers.Default) {
                        val workContext = kotlinx.coroutines.currentCoroutineContext()
                        BookBrain.browser(
                            brain, cutoff,
                            query = query,
                            type = type,
                            overrides = overrides,
                            onProgress = { workContext.ensureActive(); tracker.report(it) },
                        )
                    }
                    val savedEntities = withContext(Dispatchers.IO) {
                        PersonalCodexRules.visibleEntities(personalCodex().list(), elements, cutoff, false)
                    }
                    val suggestions = entries.filter { PersonalCodexRules.adoptedEntity(savedEntities, it.entity.id) == null }
                    if (!dialog.isShowing) return@launch
                    statusText.text = "Spoiler-safe up to ${cutoff?.label ?: "current page"} · ${suggestions.size} suggestions"
                    results.removeAllViews()
                    if (suggestions.isEmpty()) {
                        results.addView(dialogText("No matching suggestions in this reading scope. Your saved entries are in the wiki."))
                    }
                    if (suggestions.isNotEmpty()) codexSection(results, "Suggested entities")
                    suggestions.take(100).forEach { entry ->
                        results.addView(Button(readerUiContext()).apply {
                            text = buildString {
                                append(entry.entity.name)
                                append(" · ").append(entry.entity.type.label)
                                append(" · ").append(entry.mentionCount).append(" mentions")
                                append("\nFirst known: ").append(entry.firstChapter)

                            }
                            isAllCaps = false
                            gravity = Gravity.START or Gravity.CENTER_VERTICAL
                            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
                            minHeight = dp(64)
                            setOnClickListener {
                                dialog.dismiss()
                                showContext(
                                    entry.entity.name, currentLocator,
                                    selectedText = null, preservedCutoff = cutoff,
                                )
                            }
                        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
                    }
                    results.addView(Button(readerUiContext()).apply {
                        text = "Rebuild Book Brain"
                        isAllCaps = false
                        setOnClickListener {
                            isEnabled = false
                            statusText.text = "Rebuilding Book Brain locally…"
                            refresh(forceRebuild = true)
                        }
                    }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    if (generation == progressGeneration && dialog.isShowing) {
                        statusText.text = e.message ?: "Book Brain unavailable"
                        results.addView(Button(readerUiContext()).apply {
                            text = "Retry indexing"
                            setOnClickListener { refresh() }
                        })
                    }
                } finally {
                    ticker.cancel()
                    if (generation == progressGeneration && dialog.isShowing) {
                        progressPanel.hide()
                        styleBrainContent(layout)
                    }
                }
            }
        }
        listOf<Pair<String, BrainEntityType?>>(
            "All" to null,
            "Cast" to BrainEntityType.CHARACTER,
            "Places" to BrainEntityType.PLACE,
            "Groups" to BrainEntityType.ORGANISATION,
            "Factions" to BrainEntityType.FACTION,
            "Objects" to BrainEntityType.OBJECT,
            "Species" to BrainEntityType.SPECIES,
            "Concepts" to BrainEntityType.CONCEPT,
            "Other" to BrainEntityType.UNKNOWN,
        ).forEach { (label, type) ->
            filterRow.addView(Button(readerUiContext()).apply {
                text = label
                isAllCaps = false
                isSelected = type == selectedType
                gravity = Gravity.CENTER
                setOnClickListener {
                    selectedType = type
                    for (i in 0 until filterRow.childCount) filterRow.getChildAt(i).isSelected = filterRow.getChildAt(i) === this
                    styleBrainContent(filterRow)
                    refresh()
                }
            }, LinearLayout.LayoutParams(-2, -2).apply { setMargins(dp(2), dp(8), dp(2), dp(8)) })
        }
        searchInput.setOnEditorActionListener { _, _, _ ->
            refresh()
            true
        }
        searchInput.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { refresh(debounce = true) }
            override fun afterTextChanged(s: android.text.Editable?) = Unit
        })
        dialog.setOnDismissListener { refreshJob?.cancel() }
        styleBrainContent(layout)
        refresh()
    }

    private fun showBrainEntityEditor(
        entity: BrainEntity,
        anchorLocator: Locator?,
        cutoff: ReadingCutoff?,
        wholeBook: Boolean,
    ) {
        val actions = mutableListOf("Rename", "Hide entity")
        if (entity.aliases.isNotEmpty()) actions += "Split an alias"
        actions += "Merge into another entity"
        readerDialog()
            .setTitle("Edit ${entity.name}")
            .setItems(actions.toTypedArray()) { _, which ->
                when (actions[which]) {
                    "Rename" -> {
                        val input = EditText(readerUiContext()).apply {
                            setText(entity.name)
                            setSelection(text.length)
                            isSingleLine = true
                        }
                        readerDialog()
                            .setTitle("Rename entity")
                            .setView(input)
                            .setNegativeButton("Cancel", null)
                            .setPositiveButton("Save") { _, _ ->
                                val name = input.text.toString().trim()
                                if (name.isNotBlank()) {
                                    lifecycleScope.launch {
                                        withContext(Dispatchers.IO) {
                                            brainStore.addOverride(
                                                id, BrainOverride("rename", entity.id, value = name),
                                            )
                                        }
                                        showContext(
                                            name, anchorLocator, selectedText = null,
                                            preservedCutoff = cutoff, wholeBook = wholeBook,
                                        )
                                    }
                                }
                            }
                            .show()
                    }
                    "Hide entity" -> lifecycleScope.launch {
                        withContext(Dispatchers.IO) {
                            brainStore.addOverride(id, BrainOverride("hide", entity.id))
                        }
                        Toast.makeText(this@ReaderActivity, "Entity hidden", Toast.LENGTH_SHORT).show()
                        showBookBrain()
                    }
                    "Split an alias" -> {
                        val aliases = entity.aliases.map { it.name }.toTypedArray()
                        readerDialog()
                            .setTitle("Split alias")
                            .setItems(aliases) { _, aliasIndex ->
                                val alias = aliases[aliasIndex]
                                lifecycleScope.launch {
                                    withContext(Dispatchers.IO) {
                                        brainStore.addOverride(
                                            id, BrainOverride("split", entity.id, value = alias),
                                        )
                                    }
                                    showContext(
                                        alias, anchorLocator, selectedText = null,
                                        preservedCutoff = cutoff, wholeBook = wholeBook,
                                    )
                                }
                            }
                            .show()
                    }
                    "Merge into another entity" -> lifecycleScope.launch {
                        val brain = ensureBrainIndex()
                        val overrides = withContext(Dispatchers.IO) { brainStore.overrides(id) }
                        val candidates = withContext(Dispatchers.Default) {
                            BookBrain.browser(brain, cutoff, overrides = overrides)
                                .filter { it.entity.id != entity.id }
                                .take(50)
                        }
                        val names = candidates.map { it.entity.name }.toTypedArray()
                        readerDialog()
                            .setTitle("Merge ${entity.name} into")
                            .setItems(names) { _, candidateIndex ->
                                val target = candidates[candidateIndex].entity
                                lifecycleScope.launch {
                                    try {
                                        withContext(Dispatchers.IO) {
                                            brainStore.addOverride(
                                                id,
                                                BrainOverride("merge", entity.id, targetId = target.id),
                                            )
                                            personalCodex().move(entity.id, target.id, PersonalCodexRules.boundary(brain.elements, cutoff), wholeBook, brain.elements)
                                        }
                                        showContext(target.name, anchorLocator, selectedText = null,
                                            preservedCutoff = cutoff, wholeBook = wholeBook)
                                    } catch (e: CancellationException) { throw e }
                                    catch (e: Exception) {
                                        Toast.makeText(this@ReaderActivity, "Merge or note reassignment failed. Notes can be recovered in Personal Codex.", Toast.LENGTH_LONG).show()
                                    }
                                }
                            }
                            .show()
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun codexText(value: String, size: Float = 14f, muted: Boolean = false): TextView =
        dialogText(value, size).apply {
            if (muted) tag = "codex-muted"
            setLineSpacing(dp(2).toFloat(), 1.05f)
        }

    private fun codexSection(layout: LinearLayout, title: String) {
        layout.addView(View(this).apply {
            setBackgroundColor(androidx.core.graphics.ColorUtils.blendARGB(
                brainTheme().chromeBackgroundColor, brainTheme().chromeForegroundColor, 0.14f,
            ))
        }, LinearLayout.LayoutParams(-1, dp(1)).apply { topMargin = dp(15); bottomMargin = dp(8) })
        layout.addView(dialogText(title, 21f).apply { setTypeface(android.graphics.Typeface.SERIF, android.graphics.Typeface.NORMAL) })
    }

    private fun codexExpandable(layout: LinearLayout, label: String, fill: (LinearLayout) -> Unit) {
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        val toggle = Button(readerUiContext()).apply {
            text = "$label  ▾"
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setOnClickListener {
                val opening = content.visibility != View.VISIBLE
                content.visibility = if (opening) View.VISIBLE else View.GONE
                text = if (opening) "$label  ▴" else "$label  ▾"
            }
        }
        layout.addView(toggle, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        layout.addView(content)
        fill(content)
    }


    private fun personalCodex() = PersonalCodexStore(prefs, id)

    private fun codexCategory(type: BrainEntityType): String =
        if (type == BrainEntityType.PLACE) "Location" else if (type == BrainEntityType.UNKNOWN) "Other" else type.label

    private fun showCodexEntityEditor(anchor: Locator?, cutoff: ReadingCutoff?, wholeBook: Boolean,
                                      suggestion: BrainEntity? = null, existing: CodexNote? = null,
                                      prefill: String = "", saved: (CodexNote) -> Unit) {
        val elements = indexedElements.orEmpty()
        val boundary = PersonalCodexRules.boundary(elements, cutoff)
        if (!wholeBook && PersonalCodexRules.resolve(boundary, elements) == null) {
            Toast.makeText(this, "Open the Codex from a readable page to save an entry.", Toast.LENGTH_LONG).show()
            return
        }
        val layout = lexiconLayout()
        layout.addView(codexText(if (wholeBook) "Whole-book entry · hidden by the spoiler shield"
            else "Saved at this reading position · your own information", 13f, muted = true))
        val name = EditText(readerUiContext()).apply {
            hint = "Name"
            isSingleLine = true
            filters = arrayOf(android.text.InputFilter.LengthFilter(PersonalCodexRules.MAX_ENTITY_NAME))
            setText(existing?.entityName ?: suggestion?.name ?: prefill.take(PersonalCodexRules.MAX_ENTITY_NAME))
        }
        layout.addView(name)
        val category = EditText(readerUiContext()).apply {
            hint = "Category (or type your own)"
            isSingleLine = true
            filters = arrayOf(android.text.InputFilter.LengthFilter(PersonalCodexRules.MAX_LABEL))
            setText(existing?.label ?: suggestion?.let { codexCategory(it.type) }.orEmpty())
        }
        layout.addView(category)
        lexiconAction(layout, "Choose category") {
            val categories = PersonalCodexRules.entityCategories
            readerDialog().setTitle("Category").setItems(categories.toTypedArray()) { _, i ->
                category.setText(categories[i])
            }.setNegativeButton("Cancel", null).show()
        }
        val description = EditText(readerUiContext()).apply {
            hint = "My description (optional)"
            minLines = 3
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            filters = arrayOf(android.text.InputFilter.LengthFilter(PersonalCodexRules.MAX_TEXT))
        }
        if (existing == null) layout.addView(description)
        if (suggestion != null) layout.addView(codexText("Existing notes for this exact suggestion will move to the permanent entry. Their spoiler boundaries are preserved or advanced.", 13f, muted = true))
        val error = codexText("", 13f, muted = true)
        layout.addView(error)
        val editor = readerDialog().setCustomTitle(brainDialogTitle(if (existing != null) "Edit Codex entry" else "Create Codex entry"))
            .setView(ScrollView(this).apply { addView(layout) })
            .setPositiveButton("Save", null).setNegativeButton("Cancel", null).create()
        showBrainDialog(editor, layout)
        editor.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val n = name.text.toString().trim()
            val cat = category.text.toString().trim()
            val desc = description.text.toString().trim()
            if (n.isBlank() || cat.isBlank()) { error.text = "Enter a name and category."; return@setOnClickListener }
            editor.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = false
            editor.getButton(AlertDialog.BUTTON_NEGATIVE).isEnabled = false
            editor.setCancelable(false)
            lifecycleScope.launch {
                try {
                    val row = withContext(Dispatchers.IO) {
                        if (existing == null) personalCodex().createEntity(n, cat, suggestion?.id.orEmpty(), desc, boundary, wholeBook, elements)
                        else personalCodex().editEntity(existing.id, n, cat, boundary, wholeBook, elements)
                    }
                    editor.dismiss()
                    saved(row)
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    error.text = e.message ?: "Unable to save entry"
                    editor.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = true
                    editor.getButton(AlertDialog.BUTTON_NEGATIVE).isEnabled = true
                    editor.setCancelable(true)
                }
            }
        }
    }

    private fun showSavedCodexEntity(entityId: String, anchor: Locator?, cutoff: ReadingCutoff?, wholeBook: Boolean) {
        val layout = lexiconLayout()
        val dialog = lexiconDialog("Codex profile", layout)
        sizeCodexJournal(dialog)
        layout.addView(codexText("Opening saved entry…"))
        val job = lifecycleScope.launch {
            try {
                val snapshot = ensureBrainIndex()
                val saved = withContext(Dispatchers.IO) {
                    PersonalCodexRules.visibleEntities(personalCodex().list(), snapshot.elements, cutoff, wholeBook)
                        .singleOrNull { it.id == entityId }
                }
                if (!dialog.isShowing) return@launch
                layout.removeAllViews()
                if (saved == null) {
                    layout.addView(codexText("This entry is not available in the current reading scope."))
                    return@launch
                }
                layout.addView(dialogText(saved.entityName, 32f).apply { setTypeface(android.graphics.Typeface.SERIF, android.graphics.Typeface.NORMAL) })
                layout.addView(codexText(saved.label + " · My entry", 16f).apply { tag = "codex-accent" })
                layout.addView(codexText(if (wholeBook) "Whole book · future spoilers visible"
                    else "Spoiler shield active · ${cutoff?.label ?: "current page"}", 13f, muted = true))
                lexiconAction(layout, "Back to wiki") { dialog.dismiss(); showPersonalCodexJournal(wholeBook, cutoff, "Entries") }
                lexiconAction(layout, "Edit name or category") {
                    showCodexEntityEditor(anchor, cutoff, wholeBook, existing = saved) { row ->
                        dialog.dismiss()
                        showSavedCodexEntity(row.id, anchor, cutoff, wholeBook)
                    }
                }
                val entity = BrainEntity(saved.id, saved.entityName, BrainEntityType.UNKNOWN, 1.0)
                addPersonalCodexSection(layout, dialog, entity, anchor, cutoff, wholeBook)
                addCodexRelationships(layout, dialog, saved, anchor, cutoff, wholeBook, snapshot.elements)
                val matches = withContext(Dispatchers.Default) {
                    ReaderSearch.search(snapshot.elements, saved.entityName, cutoff, wholeBook, limit = 1000,
                        options = SearchOptions(includePartial = false, includeFuzzy = false, includeAliases = false))
                }
                if (!dialog.isShowing) return@launch
                codexSection(layout, "Mentions")
                layout.addView(codexText("${matches.totalCount} matching mentions of this name · not inferred facts", 13f, muted = true))
                if (matches.occurrences.isNotEmpty()) codexExpandable(layout, "Browse matching passages") { target ->
                    var offset = 0
                    fun appendPage() {
                        val page = matches.occurrences.drop(offset).take(20)
                        page.forEach { occurrence -> target.addView(passageButton("Open passage", occurrence) { dialog.dismiss() }) }
                        offset += page.size
                        if (offset < matches.occurrences.size) {
                            val more = Button(readerUiContext()).apply { text = "Show 20 more" }
                            target.addView(more)
                            more.setOnClickListener { target.removeView(more); appendPage(); styleBrainContent(target) }
                        }
                    }
                    appendPage()
                    if (matches.totalCount > matches.occurrences.size)
                        target.addView(codexText("First 1,000 matches shown.", 12f, muted = true))
                }
                styleBrainContent(layout)
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { if (dialog.isShowing) { layout.removeAllViews(); layout.addView(codexText(e.message ?: "Unable to open entry")) } }
        }
        dialog.setOnDismissListener { job.cancel() }
    }

    private fun addCodexRelationships(layout: LinearLayout, dialog: AlertDialog, entity: CodexNote,
                                      anchor: Locator?, cutoff: ReadingCutoff?, wholeBook: Boolean,
                                      elements: List<IndexedTextElement>) {
        codexSection(layout, "Relationships")
        layout.addView(codexText("Your own directed connections between saved entries. Nothing is inferred.", 13f, muted = true))
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        layout.addView(body)
        var refreshJob: Job? = null
        fun refresh() {
            refreshJob?.cancel()
            refreshJob = lifecycleScope.launch {
                try {
                    val links = withContext(Dispatchers.IO) {
                        PersonalCodexRules.visibleLinks(personalCodex().list(), elements, cutoff, wholeBook, entity.id)
                    }
                    if (!dialog.isShowing) return@launch
                    body.removeAllViews()
                    if (links.isEmpty()) body.addView(codexText("No connections visible at this reading position.", 14f, muted = true))
                    links.forEach { link ->
                        codexRelationshipCard(body, dialog, link, entity.id, anchor, cutoff, wholeBook, elements) { refresh() }
                    }
                    styleBrainContent(body)
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    if (dialog.isShowing) {
                        body.removeAllViews()
                        body.addView(codexText(e.message ?: "Unable to load relationships"))
                    }
                }
            }
        }
        lexiconAction(layout, "+ Add relationship") {
            lifecycleScope.launch {
                try {
                    val targets = withContext(Dispatchers.IO) {
                        PersonalCodexRules.visibleEntities(personalCodex().list(), elements, cutoff, wholeBook)
                            .filter { it.id != entity.id }
                    }
                    if (!dialog.isShowing) return@launch
                    if (targets.isEmpty()) {
                        readerDialog().setTitle("Save another Codex entry")
                            .setMessage("Connections need two saved entries in the current reading scope.")
                            .setNegativeButton("Cancel", null)
                            .setPositiveButton("Create entry") { _, _ ->
                                showCodexEntityEditor(anchor, cutoff, wholeBook) { target ->
                                    if (dialog.isShowing) showCodexLinkEditor(entity, target, null, elements, cutoff, wholeBook) { refresh() }
                                }
                            }.show()
                    } else {
                        showCodexLinkPicker(targets) { target ->
                            if (dialog.isShowing) showCodexLinkEditor(entity, target, null, elements, cutoff, wholeBook) { refresh() }
                        }
                    }
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { Toast.makeText(this@ReaderActivity, e.message ?: "Unable to choose an entry", Toast.LENGTH_LONG).show() }
            }
        }
        refresh()
    }

    private fun showCodexLinkPicker(entries: List<CodexNote>, selected: (CodexNote) -> Unit) {
        val layout = lexiconLayout()
        val search = EditText(readerUiContext()).apply { hint = "Search saved entries"; isSingleLine = true }
        layout.addView(search)
        val results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        layout.addView(results)
        val dialog = lexiconDialog("Connect to entry", layout)
        fun render() {
            results.removeAllViews()
            val q = BookBrain.normalize(search.text.toString())
            val matches = entries.filter { q.isBlank() || BookBrain.normalize(it.entityName).contains(q) ||
                BookBrain.normalize(it.label).contains(q) }
            if (matches.isEmpty()) results.addView(codexText("No matching saved entries.", 14f, muted = true))
            matches.take(100).forEach { entry ->
                lexiconAction(results, entry.entityName + " · " + entry.label) {
                    dialog.dismiss(); selected(entry)
                }
            }
            if (matches.size > 100) results.addView(codexText("Search to narrow down more entries.", 12f, muted = true))
            styleBrainContent(results)
        }
        search.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { render() }
            override fun afterTextChanged(s: android.text.Editable?) = Unit
        })
        render()
    }

    private fun showCodexLinkEditor(source: CodexNote, target: CodexNote, existing: CodexNote?,
                                    elements: List<IndexedTextElement>, cutoff: ReadingCutoff?, wholeBook: Boolean,
                                    saved: () -> Unit) {
        val layout = lexiconLayout()
        layout.addView(dialogText(source.entityName + " → " + target.entityName, 18f, bold = true))
        layout.addView(codexText(if (wholeBook) "Whole-book connection · hidden by the spoiler shield"
            else "Saved at this reading position. Both entries must remain visible.", 13f, muted = true))
        val label = EditText(readerUiContext()).apply {
            hint = "Relationship (e.g. serves, is sibling of)"
            isSingleLine = true
            filters = arrayOf(android.text.InputFilter.LengthFilter(PersonalCodexRules.MAX_LABEL))
            setText(existing?.label.orEmpty())
        }
        layout.addView(label)
        lexiconAction(layout, "Choose relationship type") {
            val choices = PersonalCodexRules.relationshipLabels
            readerDialog().setTitle("Relationship").setItems(choices.toTypedArray()) { _, index ->
                label.setText(choices[index])
            }.setNegativeButton("Cancel", null).show()
        }
        val detail = EditText(readerUiContext()).apply {
            hint = "Your explanation or observation (optional)"
            minLines = 3
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            filters = arrayOf(android.text.InputFilter.LengthFilter(PersonalCodexRules.MAX_TEXT))
            setText(existing?.text.orEmpty())
        }
        layout.addView(detail)
        val error = codexText("", 13f, muted = true)
        layout.addView(error)
        val editor = readerDialog().setCustomTitle(brainDialogTitle(if (existing == null) "New relationship" else "Edit relationship"))
            .setView(ScrollView(this).apply { addView(layout) })
            .setPositiveButton("Save", null).setNegativeButton("Cancel", null).create()
        showBrainDialog(editor, layout)
        editor.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val type = label.text.toString().trim()
            val note = detail.text.toString().trim()
            if (type.isBlank()) { error.text = "Enter a relationship type."; return@setOnClickListener }
            editor.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = false
            editor.getButton(AlertDialog.BUTTON_NEGATIVE).isEnabled = false
            editor.setCancelable(false)
            lifecycleScope.launch {
                try {
                    withContext(Dispatchers.IO) {
                        personalCodex().saveLink(existing?.id, source.id, target.id, type, note, elements, cutoff, wholeBook)
                    }
                    editor.dismiss(); saved()
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    error.text = e.message ?: "Unable to save relationship"
                    editor.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = true
                    editor.getButton(AlertDialog.BUTTON_NEGATIVE).isEnabled = true
                    editor.setCancelable(true)
                }
            }
        }
    }

    private fun codexRelationshipCard(parent: LinearLayout, dialog: AlertDialog, link: CodexLink,
                                      currentId: String?, anchor: Locator?, cutoff: ReadingCutoff?, wholeBook: Boolean,
                                      elements: List<IndexedTextElement>, refresh: () -> Unit) {
        val row = link.record
        val card = lexiconLayout().apply { background = brainSurface(); setPadding(dp(12), dp(10), dp(12), dp(8)) }
        card.addView(codexText(link.source.entityName + " → " + link.target.entityName, 12f, muted = true))
        card.addView(dialogText(link.source.entityName + " " + row.label + " " + link.target.entityName, 16f, bold = true))
        card.addView(codexText(if (row.wholeBookOnly) "Whole-book connection" else row.boundary?.chapter.orEmpty(), 12f, muted = true))
        if (row.text.isNotBlank()) card.addView(codexText(row.text, 14f))
        listOf(link.source, link.target).filter { it.id != currentId }.forEach { entry ->
            lexiconAction(card, "Open " + entry.entityName) {
                dialog.dismiss()
                showSavedCodexEntity(entry.id, anchor, cutoff, wholeBook)
            }
        }
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(Button(readerUiContext()).apply {
            text = "Edit"
            setOnClickListener { showCodexLinkEditor(link.source, link.target, row, elements, cutoff, wholeBook, refresh) }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        actions.addView(Button(readerUiContext()).apply {
            text = "Delete"
            setOnClickListener {
                readerDialog().setTitle("Delete relationship?")
                    .setMessage("Only this connection will be removed. Both saved entries and their notes remain.")
                    .setNegativeButton("Cancel", null).setPositiveButton("Delete") { _, _ ->
                        lifecycleScope.launch {
                            try {
                                withContext(Dispatchers.IO) { personalCodex().removeLink(row.id, elements, cutoff, wholeBook) }
                                refresh()
                            } catch (e: CancellationException) { throw e }
                            catch (e: Exception) { Toast.makeText(this@ReaderActivity, e.message ?: "Unable to delete relationship", Toast.LENGTH_LONG).show() }
                        }
                    }.show()
            }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(actions)
        parent.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
    }

    private fun showCodexAttachmentPicker(anchor: Locator) {
        lifecycleScope.launch {
            try {
                val snapshot = ensureBrainIndex()
                val cutoff = currentCutoff(snapshot.elements, anchor, anchor.text?.highlight)
                val raw = anchor.toJSON().toString()
                if (!PersonalCodexRules.passageVisible(raw, snapshot.elements, cutoff)) {
                    Toast.makeText(this@ReaderActivity, "Select a shorter, verifiable passage in the current reading scope.", Toast.LENGTH_LONG).show()
                    return@launch
                }
                val overrides = withContext(Dispatchers.IO) { brainStore.overrides(id) }
                val entries = withContext(Dispatchers.Default) { BookBrain.browser(snapshot, cutoff, overrides = overrides) }
                val savedEntries = withContext(Dispatchers.IO) {
                    PersonalCodexRules.visibleEntities(personalCodex().list(), snapshot.elements, cutoff, false)
                }
                val layout = lexiconLayout()
                val search = EditText(readerUiContext()).apply { hint = "Search saved or suggested entities"; isSingleLine = true }
                layout.addView(search)
                val matches = LinearLayout(this@ReaderActivity).apply { orientation = LinearLayout.VERTICAL }
                layout.addView(matches)
                val picker = lexiconDialog("Attach passage to Codex", layout)
                lexiconAction(layout, "+ Create entry and attach passage") {
                    showCodexEntityEditor(anchor, cutoff, false) { saved ->
                        picker.dismiss()
                        showCodexNoteEditor(saved.id, saved.entityName, anchor, cutoff, false, attachImmediately = true) {
                            Toast.makeText(this@ReaderActivity, "Added to your Codex", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                fun render() {
                    matches.removeAllViews()
                    val q = BookBrain.normalize(search.text.toString())
                    val savedMatches = savedEntries.filter { q.isBlank() || BookBrain.normalize(it.entityName).contains(q) }
                    savedMatches.forEach { saved ->
                        lexiconAction(matches, saved.entityName + " · " + saved.label + " · My entry") {
                            picker.dismiss()
                            showCodexNoteEditor(saved.id, saved.entityName, anchor, cutoff, false, attachImmediately = true) {
                                Toast.makeText(this@ReaderActivity, "Added to your Codex", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                    val filtered = entries.filter { PersonalCodexRules.adoptedEntity(savedEntries, it.entity.id) == null &&
                        (q.isBlank() || BookBrain.normalize(it.entity.name).contains(q) ||
                            it.entity.aliases.any { alias -> alias.normalized.contains(q) }) }
                    if (filtered.isEmpty() && savedMatches.isEmpty()) matches.addView(codexText("No matching entries. Try another name or create one.", 14f, muted = true))
                    filtered.take(100).forEach { entry ->
                        lexiconAction(matches, entry.entity.name + " · " + entry.entity.type.label) {
                            picker.dismiss()
                            showCodexNoteEditor(entry.entity.id, entry.entity.name, anchor, cutoff, false, attachImmediately = true) {
                                Toast.makeText(this@ReaderActivity, "Added to your Codex", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                    if (filtered.size > 100) matches.addView(codexText("Search to narrow down more matches.", 12f, muted = true))
                    styleBrainContent(matches)
                }
                search.addTextChangedListener(object : android.text.TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { render() }
                    override fun afterTextChanged(s: android.text.Editable?) = Unit
                })
                render()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { Toast.makeText(this@ReaderActivity, e.message ?: "Unable to attach passage", Toast.LENGTH_LONG).show() }
        }
    }

    private fun showCodexNoteEditor(entityId: String, entityName: String, anchor: Locator?,
                                    cutoff: ReadingCutoff?, wholeBook: Boolean, existing: CodexNote? = null,
                                    initialKind: String = PersonalCodexRules.NOTE, attachImmediately: Boolean = false,
                                    saved: () -> Unit) {
        val elements = indexedElements.orEmpty()
        val boundary = PersonalCodexRules.boundary(elements, cutoff)
        if (!wholeBook && PersonalCodexRules.resolve(boundary, elements) == null) {
            Toast.makeText(this, "Cannot verify the reading boundary. Open the Codex from a readable page.", Toast.LENGTH_LONG).show()
            return
        }
        val layout = lexiconLayout()
        layout.addView(dialogText(entityName, 18f, bold = true))
        layout.addView(codexText(if (wholeBook) "Whole-book note · hidden when the spoiler shield is active."
            else "Your own journal entry. Saved at this reading boundary.", 13f, muted = true))
        var kind = existing?.kind ?: initialKind
        var source = existing?.sourceLocator.orEmpty()
        var excerpt = existing?.excerpt.orEmpty()
        val type = Button(readerUiContext()).apply { text = PersonalCodexRules.kinds.getValue(kind) }
        layout.addView(type)
        val labelInput = EditText(readerUiContext()).apply {
            hint = "Attribute name (e.g. Occupation)"
            isSingleLine = true
            setText(existing?.label.orEmpty())
            filters = arrayOf(android.text.InputFilter.LengthFilter(PersonalCodexRules.MAX_LABEL))
            visibility = if (kind == PersonalCodexRules.ATTRIBUTE) View.VISIBLE else View.GONE
        }
        layout.addView(labelInput)
        type.setOnClickListener {
            val keys = PersonalCodexRules.kinds.keys.toList()
            readerDialog().setTitle("Entry type").setItems(keys.map { PersonalCodexRules.kinds.getValue(it) }.toTypedArray()) { _, index ->
                kind = keys[index]; type.text = PersonalCodexRules.kinds.getValue(kind)
                labelInput.visibility = if (kind == PersonalCodexRules.ATTRIBUTE) View.VISIBLE else View.GONE
            }.setNegativeButton("Cancel", null).show()
        }
        val input = EditText(readerUiContext()).apply {
            hint = "Your description, attribute value, note or theory"
            setText(existing?.text.orEmpty())
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            minLines = 4
            filters = arrayOf(android.text.InputFilter.LengthFilter(PersonalCodexRules.MAX_TEXT))
            gravity = Gravity.TOP
        }
        layout.addView(input)
        val quote = codexText("", 14f, muted = true)
        layout.addView(quote)
        fun updateQuote() { quote.text = if (excerpt.isBlank()) "No passage attached" else "Attached passage:\n“$excerpt”" }
        updateQuote()
        fun attach(raw: String) {
            val text = runCatching { JSONObject(raw).optJSONObject("text")?.optString("highlight").orEmpty() }.getOrDefault("")
            if (text.isBlank() || text.length > MarkRules.MAX_EXCERPT) {
                Toast.makeText(this, "Select a shorter passage", Toast.LENGTH_SHORT).show(); return
            }
            if (!wholeBook && !PersonalCodexRules.passageVisible(raw, elements, cutoff)) {
                Toast.makeText(this, "Passage cannot be verified within the current spoiler boundary", Toast.LENGTH_LONG).show()
                return
            }
            source = raw; excerpt = text; updateQuote()
        }
        if (attachImmediately && anchor != null) attach(anchor.toJSON().toString())
        if (!anchor?.text?.highlight.isNullOrBlank()) {
            lexiconAction(layout, "Attach current selection") { anchor?.let { attach(it.toJSON().toString()) } }
        }
        var editor: AlertDialog? = null
        lexiconAction(layout, "Attach saved highlight") {
            lifecycleScope.launch {
                try {
                    val highlights = withContext(Dispatchers.IO) {
                        marks().list().asSequence().filter { !it.deleted && it.kind == MarkRules.HIGHLIGHT && it.excerpt.isNotBlank() &&
                            (wholeBook || PersonalCodexRules.passageVisible(it.locator, elements, cutoff)) }.take(100).toList()
                    }
                    if (editor?.isShowing != true) return@launch
                    if (highlights.isEmpty()) Toast.makeText(this@ReaderActivity, "No verified highlights in this reading scope", Toast.LENGTH_SHORT).show()
                    else readerDialog().setTitle("Choose a highlighted passage")
                        .setItems(highlights.map { it.excerpt.take(160) }.toTypedArray()) { _, index -> attach(highlights[index].locator) }
                        .setNegativeButton("Cancel", null).show()
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { Toast.makeText(this@ReaderActivity, e.message ?: "Unable to load highlights", Toast.LENGTH_LONG).show() }
            }
        }
        lexiconAction(layout, "Detach passage") { source = ""; excerpt = ""; updateQuote() }
        val error = codexText("", 13f, muted = true)
        layout.addView(error)
        val sheet = readerDialog().setCustomTitle(brainDialogTitle(if (existing == null) "New Codex note" else "Edit Codex note"))
            .setView(ScrollView(this).apply { addView(layout) })
            .setPositiveButton("Save", null).setNegativeButton("Cancel", null).create()
        editor = sheet
        showBrainDialog(sheet, layout)
        sheet.getButton(AlertDialog.BUTTON_POSITIVE).apply {
            setTextColor(brainAccent())
            setOnClickListener {
                val text = input.text.toString().trim()
                if (text.isBlank() && excerpt.isBlank()) { error.text = "Write a note or attach a passage."; return@setOnClickListener }
                val label = if (kind == PersonalCodexRules.ATTRIBUTE) labelInput.text.toString().trim() else ""
                if (kind == PersonalCodexRules.ATTRIBUTE && (label.isBlank() || text.isBlank())) { error.text = "Enter an attribute name and value."; return@setOnClickListener }
                if (kind == PersonalCodexRules.DESCRIPTION && text.isBlank()) { error.text = "Write a description."; return@setOnClickListener }
                val now = System.currentTimeMillis()
                val base = CodexNote(existing?.id ?: java.util.UUID.randomUUID().toString(), entityId,
                    existing?.entityName ?: entityName, kind, text, boundary, wholeBook || existing?.wholeBookOnly == true,
                    source, excerpt, existing?.created ?: now, now, label = label)
                val entry = if (existing == null) base else {
                    val moved = PersonalCodexRules.moveScope(existing, entityId, boundary, wholeBook, elements)
                    base.copy(boundary = moved.boundary, wholeBookOnly = moved.wholeBookOnly)
                }
                isEnabled = false
                sheet.setCancelable(false)
                sheet.getButton(AlertDialog.BUTTON_NEGATIVE).isEnabled = false
                lifecycleScope.launch {
                    try {
                        withContext(Dispatchers.IO) { personalCodex().put(entry) }
                        sheet.dismiss(); saved()
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) {
                        error.text = e.message ?: "Unable to save note"
                        isEnabled = true; sheet.setCancelable(true)
                        sheet.getButton(AlertDialog.BUTTON_NEGATIVE).isEnabled = true
                    }
                }
            }
        }
    }

    private fun codexNoteCard(parent: LinearLayout, dialog: AlertDialog, row: CodexNote,
                              anchor: Locator?, cutoff: ReadingCutoff?, wholeBook: Boolean,
                              showEntity: Boolean, refresh: () -> Unit) {
        val card = lexiconLayout().apply { background = brainSurface(); setPadding(dp(12), dp(10), dp(12), dp(8)) }
        val kind = if (row.kind == PersonalCodexRules.ATTRIBUTE) row.label else PersonalCodexRules.kinds.getValue(row.kind)
        card.addView(codexText((if (showEntity) row.entityName + " · " else "") + kind, 15f).apply { tag = "codex-accent" })
        card.addView(codexText(if (row.wholeBookOnly) "Whole-book note" else row.boundary?.chapter?.ifBlank { "Reading position" }.orEmpty(), 12f, muted = true))
        if (row.text.isNotBlank()) card.addView(codexText(row.text, 16f))
        if (row.excerpt.isNotBlank()) card.addView(codexText("“${row.excerpt}”", 14f, muted = true))
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actions.addView(Button(readerUiContext()).apply {
            text = "Edit"
            setOnClickListener { showCodexNoteEditor(row.entityId, row.entityName, anchor, cutoff, wholeBook, row, saved = refresh) }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        actions.addView(Button(readerUiContext()).apply {
            text = "Delete"
            setOnClickListener {
                readerDialog().setTitle("Delete personal note?")
                    .setMessage("This does not change the book or highlights.")
                    .setNegativeButton("Cancel", null).setPositiveButton("Delete") { _, _ ->
                        lifecycleScope.launch {
                            try { withContext(Dispatchers.IO) { personalCodex().remove(row.id) }; refresh() }
                            catch (e: CancellationException) { throw e }
                            catch (e: Exception) { Toast.makeText(this@ReaderActivity, e.message ?: "Unable to delete note", Toast.LENGTH_LONG).show() }
                        }
                    }.show()
            }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(actions)
        if (row.sourceLocator.isNotBlank()) lexiconAction(card, "Open attached passage") {
            try {
                val locator = Locator.fromJSON(JSONObject(row.sourceLocator)) ?: error("Invalid passage")
                val nav = navigator ?: error("Book is still opening")
                if (returnLocator == null) {
                    returnLocator = currentLocator
                    if (!focused) returnBar.visibility = View.VISIBLE
                }
                dialog.dismiss(); nav.go(locator)
            } catch (e: Exception) { Toast.makeText(this, e.message ?: "Cannot open passage", Toast.LENGTH_LONG).show() }
        }
        parent.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
    }

    private fun addPersonalCodexSection(layout: LinearLayout, dialog: AlertDialog, entity: BrainEntity,
                                        anchor: Locator?, cutoff: ReadingCutoff?, wholeBook: Boolean) {
        codexSection(layout, "Personal Codex")
        layout.addView(codexText("Your profile, attributes, notes and theories. You decide what to record.", 13f, muted = true))
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        layout.addView(body)
        val elements = indexedElements.orEmpty()
        var refreshJob: Job? = null
        fun refresh() {
            refreshJob?.cancel()
            refreshJob = lifecycleScope.launch {
                try {
                    val rows = withContext(Dispatchers.IO) {
                        val shield = PersonalCodexRules.Shield(elements, cutoff, wholeBook)
                        personalCodex().list().filter { PersonalCodexRules.belongs(it, entity.id) && shield.visible(it) }
                            .sortedByDescending { it.modified }
                    }
                    if (!dialog.isShowing) return@launch
                    body.removeAllViews()
                    if (rows.isEmpty()) body.addView(codexText("Start your profile with a description, an attribute or a note.", 14f, muted = true))
                    for ((kind, title) in listOf(PersonalCodexRules.DESCRIPTION to "My description", PersonalCodexRules.ATTRIBUTE to "My attributes", PersonalCodexRules.NOTE to "My notes", PersonalCodexRules.OBSERVATION to "My observations", PersonalCodexRules.THEORY to "My theories")) {
                        val group = rows.filter { it.kind == kind }
                        if (group.isNotEmpty()) {
                            body.addView(dialogText(title, 16f, bold = true))
                            group.forEach { codexNoteCard(body, dialog, it, anchor, cutoff, wholeBook, false) { refresh() } }
                        }
                    }
                    styleBrainContent(body)
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { if (dialog.isShowing) { body.removeAllViews(); body.addView(codexText(e.message ?: "Unable to load notes")); styleBrainContent(body) } }
            }
        }
        lexiconAction(layout, "+ Add description") {
            showCodexNoteEditor(entity.id, entity.name, anchor, cutoff, wholeBook, initialKind = PersonalCodexRules.DESCRIPTION) { refresh() }
        }
        lexiconAction(layout, "+ Add attribute") {
            showCodexNoteEditor(entity.id, entity.name, anchor, cutoff, wholeBook, initialKind = PersonalCodexRules.ATTRIBUTE) { refresh() }
        }
        lexiconAction(layout, "+ Add personal note") {
            showCodexNoteEditor(entity.id, entity.name, anchor, cutoff, wholeBook) { refresh() }
        }
        lexiconAction(layout, "Attach existing Codex note") {
            lifecycleScope.launch {
                try {
                    val candidates = withContext(Dispatchers.IO) {
                        val shield = PersonalCodexRules.Shield(elements, cutoff, wholeBook)
                        personalCodex().list().filter { it.kind in PersonalCodexRules.kinds && it.entityId != entity.id && shield.visible(it) }.sortedByDescending { it.modified }.take(100)
                    }
                    if (!dialog.isShowing) return@launch
                    if (candidates.isEmpty()) Toast.makeText(this@ReaderActivity, "No other visible notes to reassign", Toast.LENGTH_SHORT).show()
                    else readerDialog().setTitle("Move a note to ${entity.name}")
                        .setItems(candidates.map { it.entityName + " · " + it.text.ifBlank { it.excerpt }.take(100) }.toTypedArray()) { _, index ->
                            readerDialog().setTitle("Reassign note?")
                                .setMessage("Move this note to ${entity.name}? Its original label is kept and its spoiler boundary is preserved or advanced.")
                                .setNegativeButton("Cancel", null).setPositiveButton("Move") { _, _ ->
                                    lifecycleScope.launch {
                                        try {
                                            withContext(Dispatchers.IO) {
                                                personalCodex().reassign(candidates[index].id, entity.id, PersonalCodexRules.boundary(elements, cutoff), wholeBook, elements)
                                            }; refresh()
                                        } catch (e: CancellationException) { throw e }
                                        catch (e: Exception) { Toast.makeText(this@ReaderActivity, e.message ?: "Unable to move note", Toast.LENGTH_LONG).show() }
                                    }
                                }.show()
                        }.setNegativeButton("Cancel", null).show()
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { Toast.makeText(this@ReaderActivity, e.message ?: "Unable to load notes", Toast.LENGTH_LONG).show() }
            }
        }
        refresh()
    }

    private fun sizeCodexJournal(dialog: AlertDialog) {
        dialog.window?.apply {
            val width = (root.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels) - dp(16)
            val height = (root.height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels) - dp(16)
            setLayout(width.coerceAtMost(dp(820)).coerceAtLeast(dp(240)), height.coerceAtMost(dp(900)).coerceAtLeast(dp(180)))
            setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        }
    }

    private fun showPersonalCodexJournal(wholeBook: Boolean = false, preservedCutoff: ReadingCutoff? = null,
                                        initialTab: String = "Overview") {
        if (publication == null || navigator == null) {
            Toast.makeText(this, "Book is still opening", Toast.LENGTH_SHORT).show()
            return
        }
        val anchor = currentLocator
        val layout = lexiconLayout()
        val shell = LinearLayout(readerUiContext()).apply {
            orientation = LinearLayout.VERTICAL
            isFocusableInTouchMode = true
            setPadding(0, dp(12), 0, 0)
        }
        val masthead = LinearLayout(readerUiContext()).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), 0, dp(20), dp(10))
        }
        shell.addView(masthead)
        masthead.addView(codexText("LIVING CODEX", 12f).apply {
            tag = "codex-accent"; letterSpacing = 0.18f
            setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
        })
        val header = dialogText(publication?.metadata?.title?.takeIf { it.isNotBlank() } ?: "Your book wiki", 28f).apply {
            setTypeface(android.graphics.Typeface.SERIF, android.graphics.Typeface.NORMAL)
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
        }
        masthead.addView(header)
        val scope = codexText(if (wholeBook) "SHIELD OFF · future spoilers visible" else "SHIELD ON · preparing reading scope…", 13f).apply {
            tag = if (wholeBook) "codex-warning" else "codex-accent"
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = brainSurface(true)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        masthead.addView(scope)
        val scroll = ScrollView(readerUiContext()).apply { isFillViewport = true }
        val short = resources.configuration.screenHeightDp < 480 || resources.configuration.fontScale > 1.5f
        if (short) {
            shell.removeView(masthead)
            layout.addView(masthead)
            scroll.addView(layout)
            shell.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        } else {
            scroll.addView(layout)
            shell.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        }
        val dialog = readerDialog().setView(shell).setNegativeButton("Return to reading", null).create()
        showBrainDialog(dialog, shell)
        sizeCodexJournal(dialog)
        shell.requestFocus()
        val progressPanel = CodexProgressPanel(layout)
        val summary = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        layout.addView(summary)
        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        layout.addView(actions)
        val create = Button(readerUiContext()).apply { text = "+ Create entry"; isEnabled = false; tag = "codex-primary" }
        actions.addView(create, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(4) })
        val discover = Button(readerUiContext()).apply { text = "Discover entities"; isEnabled = false }
        actions.addView(discover, LinearLayout.LayoutParams(0, -2, 1f))
        if (!wholeBook && sense.memoryEnabled && returnLocator == null) {
            lexiconAction(layout, "GoblinSense · Refresh story") { dialog.dismiss(); showMemoryRecap() }
        }
        if (wholeBook) {
            lexiconAction(layout, "Return to spoiler-safe wiki") {
                dialog.dismiss(); showPersonalCodexJournal()
            }
        } else {
            lexiconAction(layout, "Spoiler settings · reveal whole book…") {
                readerDialog().setTitle("Reveal future entries?")
                    .setMessage("Your later entries, connections, notes and passages may contain spoilers.")
                    .setNegativeButton("Keep shield on", null)
                    .setPositiveButton("Reveal") { _, _ ->
                        dialog.dismiss(); showPersonalCodexJournal(true, preservedCutoff, initialTab)
                    }.show()
            }
        }

        val tabs = listOf("Overview", "Entries", "Relationships", "Journal")
        var tab = initialTab.takeIf { it in tabs } ?: "Overview"
        var category: String? = null
        var limit = 30
        var data: CodexWikiSnapshot? = null
        var elements: List<IndexedTextElement> = emptyList()
        var cutoff: ReadingCutoff? = preservedCutoff
        var scopeResolved = preservedCutoff != null
        discover.setOnClickListener {
            dialog.dismiss()
            showCodexSuggestions(if (wholeBook) null else cutoff)
        }
        val tabRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        layout.addView(android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false; addView(tabRow)
        })
        val search = EditText(readerUiContext()).apply {
            hint = "Find someone or something…"
            isSingleLine = true
        }
        layout.addView(search)
        val categoryRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val categoryScroll = android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(categoryRow)
        }
        layout.addView(categoryScroll)
        val results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        layout.addView(results)
        var refreshJob: Job? = null

        fun openEntry(row: CodexNote) {
            dialog.dismiss()
            showSavedCodexEntity(row.id, anchor, cutoff, wholeBook)
        }
        fun entryCard(row: CodexNote, wiki: CodexWikiSnapshot) {
            val card = LinearLayout(readerUiContext()).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(76)
                setPadding(dp(14), dp(10), dp(14), dp(10))
                background = android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(androidx.core.graphics.ColorUtils.setAlphaComponent(brainAccent(), 40)),
                    brainSurface(), null)
                isFocusable = true
                isClickable = true
                contentDescription = row.entityName + ", " + row.label + ", " + wiki.noteCount(row.id) + " notes, " + wiki.linkCount(row.id) + " connections"
                setOnClickListener { openEntry(row) }
            }
            val monogram = dialogText(row.entityName.trim().take(1).uppercase().ifBlank { "?" }, 22f).apply {
                tag = "codex-accent"
                gravity = Gravity.CENTER
                setTypeface(android.graphics.Typeface.SERIF, android.graphics.Typeface.NORMAL)
                background = brainSurface(true)
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
            card.addView(monogram, LinearLayout.LayoutParams(dp(46), dp(46)).apply { marginEnd = dp(12) })
            val detail = LinearLayout(readerUiContext()).apply {
                orientation = LinearLayout.VERTICAL
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            }
            detail.addView(codexText(row.label.uppercase(), 11f).apply { tag = "codex-accent"; letterSpacing = 0.08f; setPadding(0,0,0,0) })
            detail.addView(dialogText(row.entityName, 19f).apply {
                setTypeface(android.graphics.Typeface.SERIF, android.graphics.Typeface.NORMAL)
                setPadding(0, dp(2), 0, dp(2))
            })
            detail.addView(codexText("${wiki.noteCount(row.id)} notes · ${wiki.linkCount(row.id)} connections", 12f, muted = true).apply { setPadding(0,0,0,0) })
            card.addView(detail, LinearLayout.LayoutParams(0, -2, 1f))
            card.addView(codexText("›", 22f).apply { tag = "codex-accent"; importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO })
            results.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        }

        lateinit var render: () -> Unit
        lateinit var refresh: () -> Unit
        fun changeTab(next: String, selectedCategory: String? = null) {
            tab = next
            category = selectedCategory
            limit = 30
            render()
        }
        fun more(count: Int) {
            if (count > limit) lexiconAction(results, "Show more (${count - limit} remaining)") {
                limit += 30
                render()
            }
        }
        render = render@{
            if (!dialog.isShowing) return@render
            val wiki = data ?: return@render
            val q = search.text.toString()
            summary.removeAllViews()
            summary.addView(codexText("${wiki.entries.size} entries  ·  ${wiki.links.size} connections  ·  ${wiki.notes.size} notes", 13f, muted = true))
            for (i in 0 until tabRow.childCount) {
                val button = tabRow.getChildAt(i) as Button
                button.isSelected = button.text.toString() == tab
            }
            categoryRow.removeAllViews()
            categoryScroll.visibility = if (tab == "Entries") View.VISIBLE else View.GONE
            if (tab == "Entries") {
                val categories = listOf<Pair<String?, String>>(null to "All") + wiki.categories.map { it.first to "${it.first} (${it.second})" }
                categories.forEach { (value, label) ->
                    categoryRow.addView(Button(readerUiContext()).apply {
                        text = label
                        isSelected = value == category
                        setOnClickListener { changeTab("Entries", value) }
                    }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(4) })
                }
            }
            results.removeAllViews()
            when (tab) {
                "Overview" -> {
                    if (q.isBlank()) {
                        codexSection(results, "World index")
                        if (wiki.categories.isEmpty()) {
                            results.addView(dialogText("Every world begins with a name.", 22f).apply {
                                setTypeface(android.graphics.Typeface.SERIF, android.graphics.Typeface.NORMAL)
                            })
                            results.addView(codexText("Save a character, place or faction. Your journal grows as you read, without revealing what comes next.", 15f))
                            lexiconAction(results, "Create my first entry") { create.performClick() }
                            lexiconAction(results, "Discover names from the story") { discover.performClick() }
                        } else {
                            // Two columns: compact, readable on phones and tablets.
                            wiki.categories.chunked(2).forEach { group ->
                                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                                results.addView(row)
                                group.forEach { (name, count) ->
                                    row.addView(Button(readerUiContext()).apply {
                                        text = "$name\n$count saved"
                                        gravity = Gravity.START or Gravity.CENTER_VERTICAL
                                        setOnClickListener { changeTab("Entries", name) }
                                    }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(4); topMargin = dp(4) })
                                }
                                if (group.size == 1) row.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
                            }
                        }
                        if (wiki.entries.isNotEmpty()) {
                            codexSection(results, "Recently saved or edited entries")
                            wiki.recentEntries().forEach { entryCard(it, wiki) }
                        }
                        if (wiki.notes.isNotEmpty()) {
                            codexSection(results, "Recent journal entries")
                            wiki.notes.take(3).forEach { note ->
                                val preview = note.text.ifBlank { note.excerpt }.take(160)
                                lexiconAction(results, wiki.ownerName(note) + "\n" + preview) { changeTab("Journal") }
                            }
                        }
                        if (wiki.links.isNotEmpty()) {
                            codexSection(results, "Connections")
                            lexiconAction(results, "Explore ${wiki.links.size} saved relationships") { changeTab("Relationships") }
                        }
                    } else {
                        val entries = wiki.findEntries(q)
                        val links = wiki.findLinks(q)
                        val notes = wiki.findNotes(q)
                        if (entries.isEmpty() && links.isEmpty() && notes.isEmpty()) results.addView(codexText("No matching saved content in this reading scope."))
                        if (entries.isNotEmpty()) {
                            codexSection(results, "Matching entries (${entries.size})")
                            entries.take(5).forEach { entryCard(it, wiki) }
                            lexiconAction(results, "View entry results") { changeTab("Entries") }
                        }
                        if (links.isNotEmpty()) {
                            codexSection(results, "Matching relationships (${links.size})")
                            links.take(3).forEach { link ->
                                codexRelationshipCard(results, dialog, link, null, anchor, cutoff, wholeBook, elements) { refresh() }
                            }
                            lexiconAction(results, "View relationship results") { changeTab("Relationships") }
                        }
                        if (notes.isNotEmpty()) {
                            codexSection(results, "Matching journal entries (${notes.size})")
                            notes.take(3).forEach { note ->
                                codexNoteCard(results, dialog, note, anchor, cutoff, wholeBook, true) { refresh() }
                            }
                            lexiconAction(results, "View journal results") { changeTab("Journal") }
                        }
                    }
                }
                "Entries" -> {
                    val entries = wiki.findEntries(q, category)
                    codexSection(results, "${category ?: "Saved entries"} (${entries.size})")
                    if (entries.isEmpty()) results.addView(codexText("No matching saved entries. Create one or discover suggestions."))
                    entries.take(limit).forEach { entryCard(it, wiki) }
                    more(entries.size)
                }
                "Relationships" -> {
                    val links = wiki.findLinks(q)
                    codexSection(results, "Your connections (${links.size})")
                    if (links.isEmpty()) results.addView(codexText("No matching relationships. Open a saved entry to connect it to another."))
                    links.take(limit).forEach { link ->
                        codexRelationshipCard(results, dialog, link, null, anchor, cutoff, wholeBook, elements) { refresh() }
                    }
                    more(links.size)
                }
                "Journal" -> {
                    val notes = wiki.findNotes(q)
                    codexSection(results, "Your journal (${notes.size})")
                    if (notes.isEmpty()) results.addView(codexText("No matching journal entries. Add a description, attribute, observation or theory to a profile."))
                    notes.take(limit).forEach { note ->
                        codexNoteCard(results, dialog, note, anchor, cutoff, wholeBook, true) { refresh() }
                        wiki.entries.firstOrNull { it.id == note.entityId }?.let { owner ->
                            lexiconAction(results, "Open " + owner.entityName) { openEntry(owner) }
                        }
                    }
                    more(notes.size)
                }
            }
            styleBrainContent(layout)
        }
        refresh = {
            refreshJob?.cancel()
            refreshJob = lifecycleScope.launch {
                val ticker = launch {
                    while (dialog.isShowing && data == null) {
                        progressPanel.show(textIndexProgress.value ?: CodexProgress(CodexStage.CHECK))
                        kotlinx.coroutines.delay(150)
                    }
                }
                try {
                    val snapshot = ensureBrainIndex()
                    elements = snapshot.elements
                    if (!scopeResolved) {
                        cutoff = currentCutoff(elements, anchor, null)
                        scopeResolved = true
                    }
                    val wiki = withContext(Dispatchers.IO) {
                        PersonalCodexRules.wikiSnapshot(personalCodex().list(), elements, cutoff, wholeBook)
                    }
                    if (!dialog.isShowing) return@launch
                    data = wiki
                    if (category != null && wiki.categories.none { it.first.equals(category, true) }) category = null
                    scope.text = if (wholeBook) "SHIELD OFF · future spoilers visible"
                        else if (cutoff == null) "SHIELD ON · reading position unavailable"
                        else "SHIELD ON · ${cutoff?.label}"
                    scope.tag = if (wholeBook) "codex-warning" else "codex-accent"
                    scope.background = brainSurface(!wholeBook)
                    styleBrainContent(scope)
                    create.isEnabled = wholeBook || cutoff != null
                    discover.isEnabled = wholeBook || cutoff != null
                    render()
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    data = null
                    create.isEnabled = false
                    discover.isEnabled = false
                    if (dialog.isShowing) {
                        results.removeAllViews()
                        summary.removeAllViews()
                        categoryRow.removeAllViews()
                        scope.text = "Unable to load journal · try again"
                        results.addView(codexText(e.message ?: "Unable to read saved entries"))
                        lexiconAction(results, "Retry") { refresh() }
                        styleBrainContent(layout)
                    }
                } finally {
                    ticker.cancel()
                    if (dialog.isShowing) progressPanel.hide()
                }
            }
        }
        tabs.forEach { name ->
            tabRow.addView(Button(readerUiContext()).apply {
                text = name
                tag = "codex-tab"
                setOnClickListener { changeTab(name) }
            }, LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(4) })
        }
        search.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) { limit = 30; render() }
            override fun afterTextChanged(s: android.text.Editable?) = Unit
        })
        create.setOnClickListener {
            showCodexEntityEditor(anchor, cutoff, wholeBook) { saved ->
                dialog.dismiss(); showSavedCodexEntity(saved.id, anchor, cutoff, wholeBook)
            }
        }
        dialog.setOnDismissListener { refreshJob?.cancel() }
        styleBrainContent(layout)
        refresh()
    }

    private suspend fun renderBrainCard(
        layout: LinearLayout,
        dialog: AlertDialog,
        card: BrainCard,
        anchorLocator: Locator?,
        cutoff: ReadingCutoff?,
        wholeBook: Boolean,
    ) {
        val entity = card.entity ?: return
        layout.removeAllViews()
        layout.addView(dialogText(entity.name, 28f, bold = true))
        layout.addView(codexText("${entity.type.label} · suggested", 16f).apply { tag = "codex-accent" })
        val introduced = card.firstIntroduced?.chapter?.let { " · Introduced in $it" }.orEmpty()
        layout.addView(codexText("${card.mentionCount} mentions$introduced", 12f, muted = true))
        layout.addView(codexText(
            if (wholeBook) "Whole book · future spoilers visible"
            else "Spoiler shield active · ${cutoff?.label ?: "current page"}",
            13f,
        ).apply { if (!wholeBook) tag = "codex-accent" })

        lexiconAction(layout, "Save as permanent Codex entry") {
            showCodexEntityEditor(anchorLocator, cutoff, wholeBook, suggestion = entity) { row ->
                dialog.dismiss()
                showSavedCodexEntity(row.id, anchorLocator, cutoff, wholeBook)
            }
        }
        addPersonalCodexSection(layout, dialog, entity, anchorLocator, cutoff, wholeBook)
        if (card.aliases.isNotEmpty()) {
            codexExpandable(layout, "Suggested names (${card.aliases.size})") { target ->
                card.aliases.forEach { alias -> target.addView(codexText(alias)) }
            }
        }
        if (card.mentionPassages.isNotEmpty()) {
            codexSection(layout, "Mentions in the book")
            layout.addView(codexText("Source passages, not interpretations. Select a passage to return to the book.", 13f, muted = true))
            codexExpandable(layout, "Browse mentions (${card.mentionPassages.size} passages)") { target ->
                var offset = 0
                fun appendPage() {
                    val page = card.mentionPassages.drop(offset).take(20)
                    page.forEach { evidence ->
                        target.addView(evidenceButton("Open passage", evidence) { dialog.dismiss() },
                            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
                    }
                    offset += page.size
                    if (offset < card.mentionPassages.size) {
                        val more = Button(readerUiContext()).apply { text = "Show 20 more" }
                        target.addView(more)
                        more.setOnClickListener { target.removeView(more); appendPage(); styleBrainContent(target) }
                    }
                }
                appendPage()
            }
        }

        codexSection(layout, "Codex tools")
        layout.addView(Button(readerUiContext()).apply {
            text = "Edit entity"
            setOnClickListener {
                dialog.dismiss()
                showBrainEntityEditor(entity, anchorLocator, cutoff, wholeBook)
            }
        }, LinearLayout.LayoutParams(-1, -2))
        card.narrowerQuerySuggestion?.let { suggestion ->
            layout.addView(Button(readerUiContext()).apply {
                text = "Try '$suggestion'"
                setOnClickListener {
                    dialog.dismiss()
                    showContext(suggestion, anchorLocator, selectedText = null,
                        preservedCutoff = cutoff, wholeBook = wholeBook)
                }
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        }
        if (!wholeBook) {
            layout.addView(Button(readerUiContext()).apply {
                text = "Reveal whole-book context…"
                setOnClickListener {
                    readerDialog()
                        .setTitle("Reveal future spoilers?")
                        .setMessage("This lookup will include unread chapters, names and events.")
                        .setNegativeButton("Keep shield on", null)
                        .setPositiveButton("Reveal") { _, _ ->
                            dialog.dismiss()
                            showContext(card.query, anchorLocator, selectedText = null,
                                preservedCutoff = cutoff, wholeBook = true)
                        }.show()
                }
            }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        }
        layout.addView(codexText("Processed locally · no external AI", 12f, muted = true))
        styleBrainContent(layout)
    }

    private fun showContext(
        query: String,
        anchorLocator: Locator? = currentLocator,
        selectedText: String? = null,
        preservedCutoff: ReadingCutoff? = null,
        wholeBook: Boolean = false,
    ) {
        if (publication == null || navigator == null) {
            Toast.makeText(this, "Book is still opening", Toast.LENGTH_SHORT).show()
            return
        }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
        }
        val loadingText = dialogText("Preparing local book text…")
        layout.addView(loadingText)
        val progressPanel = CodexProgressPanel(layout)
        val dialog = readerDialog()
            .setCustomTitle(brainDialogTitle("Living Codex"))
            .setView(ScrollView(this).apply { addView(layout) })
            .setNegativeButton("Close", null)
            .create()
        showBrainDialog(dialog, layout)

        val lookupJob = lifecycleScope.launch {
            val tracker = CodexProgressTracker()
            var waitingForFullGraph = false
            val ticker = launch {
                while (dialog.isShowing) {
                    val value = if (waitingForFullGraph) fullIndexProgress.value else tracker.value ?: textIndexProgress.value
                    progressPanel.show(value ?: CodexProgress(CodexStage.CHECK))
                    kotlinx.coroutines.delay(150)
                }
            }
            try {
                val snapshot = ensureBrainIndex()
                tracker.report(CodexProgress(CodexStage.NAMES, detail = "Preparing reading scope"))
                val elements = snapshot.elements
                val cutoff = preservedCutoff ?: currentCutoff(elements, anchorLocator, selectedText)
                loadingText.text = if (wholeBook) "Building whole-book context…" else "Checking context up to your reading position…"
                waitingForFullGraph = wholeBook
                val brain = if (wholeBook) ensureFullBrainIndex() else snapshot
                waitingForFullGraph = false
                if (wholeBook) tracker.report(CodexProgress(CodexStage.RESULTS, detail = "Preparing whole-book profile"))
                run {
                    val overrides = withContext(Dispatchers.IO) { brainStore.overrides(id) }
                    val brainCard = withContext(Dispatchers.Default) {
                        val workContext = kotlinx.coroutines.currentCoroutineContext()
                        BookBrain.card(brain, query, cutoff, wholeBook, overrides,
                            onProgress = { workContext.ensureActive(); tracker.report(it) })
                    }
                    if (!dialog.isShowing) return@launch
                    if (brainCard.entity != null) {
                        val suggestedId = brainCard.entity.id
                        val saved = withContext(Dispatchers.IO) {
                            PersonalCodexRules.adoptedEntity(PersonalCodexRules.visibleEntities(
                                personalCodex().list(), elements, cutoff, wholeBook), suggestedId)
                        }
                        if (!dialog.isShowing) return@launch
                        if (saved != null) {
                            dialog.dismiss()
                            showSavedCodexEntity(saved.id, anchorLocator, cutoff, wholeBook)
                            return@launch
                        }
                        renderBrainCard(layout, dialog, brainCard, anchorLocator, cutoff, wholeBook)
                        return@launch
                    }
                }
                tracker.report(CodexProgress(CodexStage.RESULTS, detail = "Looking for matching source passages"))
                val matches = withContext(Dispatchers.Default) {
                    ReaderSearch.search(elements, query, cutoff, wholeBook, limit = 100,
                        options = SearchOptions(includePartial = false, includeFuzzy = false, includeAliases = false))
                }
                if (!dialog.isShowing) return@launch
                layout.removeAllViews()
                layout.addView(dialogText(query, 20f, bold = true))
                layout.addView(codexText(if (wholeBook) "Whole-book search · future spoilers visible"
                    else "Spoiler shield active · ${cutoff?.label ?: "current page"}", 13f, muted = true))
                layout.addView(codexText("No matching entity suggestion. Here are matching passages, not interpretations.", 14f))
                lexiconAction(layout, "+ Create Codex entry") {
                    showCodexEntityEditor(anchorLocator, cutoff, wholeBook, prefill = query) { row ->
                        dialog.dismiss(); showSavedCodexEntity(row.id, anchorLocator, cutoff, wholeBook)
                    }
                }
                if (matches.occurrences.isEmpty()) layout.addView(codexText("No exact passage matches in this reading scope.", 14f))
                else {
                    layout.addView(dialogText("${matches.totalCount} matching mentions", 16f, bold = true))
                    matches.occurrences.forEach { occurrence ->
                        layout.addView(passageButton("Open passage", occurrence) { dialog.dismiss() },
                            LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
                    }
                    if (matches.totalCount > matches.occurrences.size)
                        layout.addView(codexText("Showing the first 100 matches. Use Search in book for further navigation.", 12f, muted = true))
                }
                ReaderSearch.narrowerQuerySuggestion(query)?.let { suggestion ->
                    lexiconAction(layout, "Try '$suggestion'") {
                        dialog.dismiss()
                        showContext(suggestion, anchorLocator, selectedText = null, preservedCutoff = cutoff, wholeBook = wholeBook)
                    }
                }
                if (!wholeBook) lexiconAction(layout, "Reveal whole-book mentions…") {
                    readerDialog().setTitle("Reveal future spoilers?")
                        .setMessage("This lookup will include unread text.")
                        .setNegativeButton("Keep shield on", null)
                        .setPositiveButton("Reveal") { _, _ ->
                            dialog.dismiss()
                            showContext(query, anchorLocator, selectedText = null, preservedCutoff = cutoff, wholeBook = true)
                        }.show()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                layout.removeAllViews()
                layout.addView(dialogText(e.message ?: "Context lookup failed"))
            } finally {
                ticker.cancel()
                progressPanel.hide()
                if (dialog.isShowing) styleBrainContent(layout)
            }
        }
        dialog.setOnDismissListener { lookupJob.cancel() }
    }

    private fun preferences(): EpubPreferences {
        val twoPages = twoPageLayout()
        val families = listOf(FontFamily.SERIF, FontFamily.SANS_SERIF, FontFamily.OPEN_DYSLEXIC)
        val theme = brainTheme()
        return EpubPreferences(
            scroll = false,
            publisherStyles = false,
            columnCount = if (twoPages) ColumnCount.TWO else ColumnCount.ONE,
            spread = if (twoPages) Spread.ALWAYS else Spread.NEVER,
            fontFamily = families[senseInt("font", 0).coerceIn(families.indices)],
            fontSize = senseInt("zoom", 100) / 100.0,
            lineHeight = senseInt("spacing", 150) / 100.0,
            pageMargins = senseInt("margin", 20) / 20.0,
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
        if (links.isEmpty()) { readerDialog().setMessage("This book has no table of contents.").setPositiveButton("Close", null).show(); return }
        readerDialog().setTitle("Contents").setItems(links.map { (depth, link) -> "  ".repeat(depth) + (link.title ?: link.href.toString()) }.toTypedArray()) { _, index -> navigator?.go(links[index].second) }.setNegativeButton("Close", null).show()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        senseOpeningPeriod?.let { outState.putString("sensePeriod", it.name) }
        outState.putString("senseToken", sense.token())
        outState.putBoolean("environmentManual", envManual)
        outState.putBundle("senseValues", Bundle().apply { senseOverrides.forEach { (key, value) -> putInt(key, value) } })
        markDraft?.let { outState.putBundle("readerMarkDraft", it) }
        returnLocator?.let { anchor ->
            outState.putString("readerReturnLocator", anchor.toJSON().toString())
            currentLocator?.let { outState.putString("readerPreviewLocator", it.toJSON().toString()) }
        }
        super.onSaveInstanceState(outState)
    }

    private fun marks() = ReaderMarks(prefs, id)

    private fun refreshHighlights() {
        val nav = navigator ?: return
        highlightJob?.cancel()
        highlightJob = lifecycleScope.launch {
            try {
                val dark = brainTheme().darkChrome
                val decorations = withContext(Dispatchers.IO) {
                    marks().list().filter { it.kind == MarkRules.HIGHLIGHT && !it.deleted }.mapNotNull { mark ->
                        val locator = Locator.fromJSON(JSONObject(mark.locator)) ?: return@mapNotNull null
                        Decoration(mark.id, locator, Decoration.Style.Highlight(HighlightPalette.tint(mark.color, dark)))
                    }
                }
                if (nav.supportsDecorationStyle(Decoration.Style.Highlight::class)) {
                    nav.applyDecorations(decorations, HIGHLIGHT_GROUP)
                }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                Toast.makeText(this@ReaderActivity, "Unable to display highlights: " + (e.message ?: "unknown error"), Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun highlightSwatch(choice: HighlightPalette.Choice, chosen: Boolean): GradientDrawable =
        GradientDrawable().apply {
            setColor(HighlightPalette.tint(choice.id, brainTheme().darkChrome))
            cornerRadius = dp(8).toFloat()
            setStroke(dp(if (chosen) 3 else 1), brainTheme().chromeForegroundColor)
        }

    private fun removeHighlight(mark: ReaderMark, after: () -> Unit = {}) {
        readerDialog().setTitle("Remove highlight?")
            .setMessage("“${mark.excerpt.take(180)}”\n\nRemove the colour from this passage. Any attached note will be kept.")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Remove") { _, _ ->
                try {
                    marks().unhighlight(mark.id)
                    refreshHighlights()
                    after()
                    Toast.makeText(this, "Highlight removed", Toast.LENGTH_SHORT).show()
                } catch (e: Exception) {
                    Toast.makeText(this, e.message ?: "Unable to remove highlight", Toast.LENGTH_LONG).show()
                }
            }.show()
    }

    private fun showUnhighlightSelection(anchor: Locator) {
        try {
            val matches = MarkRules.matchingHighlights(marks().list(), anchor.toJSON())
            when {
                matches.isEmpty() -> {
                    val dialog = readerDialog().setTitle("No matching highlight")
                        .setMessage("Select text inside the highlight, or remove it directly from the reading journal.")
                        .setNegativeButton("Close", null)
                        .setPositiveButton("Open highlights") { _, _ -> showMarks(MarkRules.HIGHLIGHT) }
                    dialog.show()
                }
                matches.size == 1 -> removeHighlight(matches.single())
                else -> readerDialog().setTitle("Choose highlight to remove")
                    .setItems(matches.map { HighlightPalette.label(it.color) + " · " + it.excerpt.take(150) }.toTypedArray()) { _, index ->
                        removeHighlight(matches[index])
                    }.setNegativeButton("Cancel", null).show()
            }
        } catch (e: Exception) {
            Toast.makeText(this, e.message ?: "Unable to find highlight", Toast.LENGTH_LONG).show()
        }
    }

    private fun showHighlightPicker(anchor: Locator, selected: String) {
        val layout = lexiconLayout()
        layout.addView(codexText(selected.take(300), 16f))
        val dialog = lexiconDialog("Highlight passage", layout)
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        layout.addView(grid)
        for (pair in HighlightPalette.choices.chunked(2)) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            grid.addView(row)
            for (choice in pair) {
                val item = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = brainSurface()
                    setPadding(dp(10), dp(12), dp(10), dp(12))
                    isClickable = true
                    isFocusable = true
                    contentDescription = "Highlight " + choice.label
                    setOnClickListener {
                        try {
                            marks().add(MarkRules.HIGHLIGHT, anchor.toJSON(), "", "", selected.take(MarkRules.MAX_EXCERPT), choice.id)
                            refreshHighlights()
                            dialog.dismiss()
                        } catch (e: Exception) {
                            Toast.makeText(this@ReaderActivity, e.message ?: "Unable to save highlight", Toast.LENGTH_LONG).show()
                        }
                    }
                }
                item.addView(View(this).apply { background = highlightSwatch(choice, false) }, LinearLayout.LayoutParams(dp(20), dp(20)))
                item.addView(codexText("  " + choice.label, 14f))
                row.addView(item, LinearLayout.LayoutParams(0, -2, 1f).apply { setMargins(dp(3), dp(4), dp(3), dp(4)) })
            }
        }
        if (runCatching { MarkRules.matchingHighlights(marks().list(), anchor.toJSON()).isNotEmpty() }.getOrDefault(false)) {
            lexiconAction(layout, "Remove existing highlight") { dialog.dismiss(); showUnhighlightSelection(anchor) }
        }
        styleBrainContent(layout)
    }

    private fun restoreMarkDraft(draft: Bundle) {
        try {
            val kind = draft.getString("kind") ?: return
            val locator = Locator.fromJSON(JSONObject(draft.getString("locator") ?: return)) ?: return
            val existingId = draft.getString("id")
            val existing = existingId?.let { id -> marks().list().firstOrNull { it.id == id && !it.deleted } }
            showMarkEditor(kind, locator, draft.getString("excerpt").orEmpty(), existing,
                draft.getBoolean("returnToList"), draft.getString("title"), draft.getString("note"), draft.getString("color"))
        } catch (e: Exception) {
            Toast.makeText(this, e.message ?: "Unable to reopen note draft", Toast.LENGTH_LONG).show()
        }
    }

    private fun markLocation(mark: ReaderMark): String {
        val locator = JSONObject(mark.locator)
        val title = locator.optString("title").ifBlank { locator.optString("href") }
        val percent = locator.optJSONObject("locations")?.optDouble("totalProgression")
            ?.takeIf { it.isFinite() && it in 0.0..1.0 }
            ?.let { ReaderChromeLayout.progressPercent(it) }
        return title + (percent?.let { " · $it%" } ?: "")
    }

    private fun markHeading(mark: ReaderMark): String =
        mark.title.ifBlank {
            if (mark.kind == MarkRules.BOOKMARK) "Bookmark" else if (mark.kind == MarkRules.HIGHLIGHT && mark.note.isBlank()) "Highlight" else mark.note.lineSequence().firstOrNull()
                ?.take(70)?.ifBlank { "Note" } ?: "Note"
        }

    private fun openMark(mark: ReaderMark) {
        try {
            val locator = Locator.fromJSON(JSONObject(mark.locator)) ?: error("Invalid saved reading position")
            val nav = navigator ?: error("Book is still opening")
            if (returnLocator == null) {
                returnLocator = currentLocator
                if (!focused) returnBar.visibility = View.VISIBLE
            }
            nav.go(locator)
        } catch (e: Exception) {
            Toast.makeText(this, e.message ?: "Cannot open saved position", Toast.LENGTH_LONG).show()
        }
    }

    private fun showMarks(initialKind: String? = null) {
        val theme = brainTheme()
        val fg = theme.chromeForegroundColor
        val bg = theme.chromeBackgroundColor
        val accent = brainAccent()
        val muted = androidx.core.graphics.ColorUtils.blendARGB(fg, bg, 0.32f)
        fun textLine(value: String, size: Float, color: Int = fg, bold: Boolean = false) =
            TextView(readerUiContext()).apply {
                text = value
                textSize = size
                setTextColor(color)
                setLineSpacing(dp(2).toFloat(), 1f)
                if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
            }
        fun action(label: String, primary: Boolean = false, callback: () -> Unit) =
            Button(readerUiContext()).apply {
                text = label
                isAllCaps = false
                textSize = 13f
                setTextColor(if (primary) accent else fg)
                minWidth = 0
                minimumWidth = 0
                minHeight = dp(48)
                minimumHeight = dp(48)
                maxLines = 1
                setPadding(dp(12), 0, dp(12), 0)
                elevation = 0f
                stateListAnimator = null
                backgroundTintList = null
                background = android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(
                        androidx.core.graphics.ColorUtils.setAlphaComponent(accent, 36)),
                    if (primary) brainSurface(true) else null,
                    GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dp(10).toFloat() })
                setOnClickListener { callback() }
            }
        fun rule() = View(this).apply {
            setBackgroundColor(androidx.core.graphics.ColorUtils.blendARGB(bg, fg, 0.14f))
        }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(14), dp(18), dp(6))
        }
        val heading = textLine("The Margins", 28f, fg).apply { setTypeface(android.graphics.Typeface.SERIF, android.graphics.Typeface.NORMAL) }
        layout.addView(heading)
        val subtitle = textLine(publication?.metadata?.title ?: "This book", 13f, muted)
        subtitle.maxLines = 1
        subtitle.ellipsize = android.text.TextUtils.TruncateAt.END
        layout.addView(subtitle, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(3); bottomMargin = dp(12) })
        val search = EditText(readerUiContext()).apply {
            hint = "Search journal"
            isSingleLine = true
            inputType = android.text.InputType.TYPE_CLASS_TEXT
            textSize = 14f
            setTextColor(fg)
            setHintTextColor(muted)
            background = brainSurface()
            setPadding(dp(13), dp(10), dp(13), dp(10))
            minimumHeight = dp(48)
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH
        }
        layout.addView(search, LinearLayout.LayoutParams(-1, -2))
        val filterScroll = android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = false
        }
        val filters = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        filterScroll.addView(filters, FrameLayout.LayoutParams(-2, -2))
        layout.addView(filterScroll, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6); bottomMargin = dp(4) })
        val toolbar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val count = textLine("", 12f, muted)
        toolbar.addView(count, LinearLayout.LayoutParams(0, -2, 1f))
        layout.addView(toolbar)
        layout.addView(rule(), LinearLayout.LayoutParams(-1, dp(1)).apply { bottomMargin = dp(8) })
        val results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply {
            isFillViewport = false
            addView(results, FrameLayout.LayoutParams(-1, -2))
        }
        val shortLayout = resources.configuration.screenHeightDp < 480 || resources.configuration.fontScale > 1.5f
        val dialogContent: View = if (shortLayout) {
            // In landscape or with large fonts, let all journal controls scroll.
            scroll.removeView(results)
            layout.addView(results, LinearLayout.LayoutParams(-1, -2))
            ScrollView(this).apply { addView(layout, FrameLayout.LayoutParams(-1, -2)) }
        } else {
            layout.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
            layout
        }
        val dialog = readerDialog().setView(dialogContent).setNegativeButton("Close", null).create()
        var kind = initialKind
        var visibleCount = 30
        var snapshot: List<ReaderMark> = emptyList()
        var loadError: String? = null
        fun reload() {
            try { snapshot = marks().list(); loadError = null }
            catch (e: Exception) { loadError = e.message ?: "Unable to load saved entries" }
        }
        val filterButtons = mutableListOf<Pair<String?, Button>>()
        fun refresh() {
            results.removeAllViews()
            filterButtons.forEach { (type, button) ->
                val selected = kind == type
                button.isSelected = selected
                button.setTextColor(if (selected) accent else muted)
                button.background = android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(
                        androidx.core.graphics.ColorUtils.setAlphaComponent(accent, 36)),
                    if (selected) brainSurface(true) else null,
                    GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = dp(12).toFloat() })
            }
            if (loadError != null) {
                count.text = "Journal unavailable"
                results.addView(textLine(loadError.orEmpty(), 14f))
                results.addView(action("Retry") { reload(); refresh() })
                return
            }
            val rows = MarkRules.search(snapshot, search.text.toString(), kind)
            count.text = if (rows.size == 1) "1 entry" else "${rows.size} entries"
            if (rows.isEmpty()) {
                results.addView(LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    setPadding(dp(16), dp(32), dp(16), dp(24))
                    addView(textLine(if (search.text.isNotBlank()) "No matching entries" else "Nothing saved here yet", 17f, fg, true))
                    addView(textLine(if (search.text.isNotBlank()) "Try a different search." else "Bookmark a page or select text to add a note or highlight.", 14f, muted).apply {
                        gravity = Gravity.CENTER
                        setPadding(0, dp(8), 0, 0)
                    })
                }, LinearLayout.LayoutParams(-1, -2))
            }
            for (mark in rows.take(visibleCount)) {
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(12), dp(12), dp(12), dp(4))
                    background = brainSurface()
                }
                val meta = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
                val typeColor = if (mark.kind == MarkRules.HIGHLIGHT) HighlightPalette.tint(mark.color, theme.darkChrome) else accent
                meta.addView(View(this).apply {
                    background = GradientDrawable().apply { setColor(typeColor); cornerRadius = dp(3).toFloat() }
                }, LinearLayout.LayoutParams(dp(6), dp(14)).apply { marginEnd = dp(8) })
                val type = when (mark.kind) {
                    MarkRules.BOOKMARK -> "Bookmark"
                    MarkRules.HIGHLIGHT -> "Highlight"
                    else -> "Note"
                }
                val location = JSONObject(mark.locator).let { it.optString("title").ifBlank { it.optString("href") } }
                meta.addView(textLine("$type · $location", 12f, muted).apply {
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                }, LinearLayout.LayoutParams(0, -2, 1f))
                val overflow = action("⋮") {}
                overflow.contentDescription = "More actions for " + markHeading(mark)
                overflow.setPadding(0, 0, 0, 0)
                overflow.setOnClickListener {
                    android.widget.PopupMenu(this, overflow).apply {
                        menu.add(0, 1, 0, "Edit")
                        if (mark.kind == MarkRules.HIGHLIGHT) menu.add(0, 2, 1, "Remove highlight")
                        setOnMenuItemClickListener { item ->
                            when (item.itemId) {
                                1 -> { dialog.dismiss(); showMarkEditor(mark.kind, existing = mark, returnToList = true); true }
                                2 -> { removeHighlight(mark) { reload(); refresh() }; true }
                                else -> false
                            }
                        }
                    }.show()
                }
                if (mark.kind == MarkRules.HIGHLIGHT) meta.addView(overflow, LinearLayout.LayoutParams(dp(48), dp(48)))
                card.addView(meta)
                val displayTitle = mark.title.ifBlank {
                    when (mark.kind) { MarkRules.BOOKMARK -> "Saved page"; MarkRules.HIGHLIGHT -> "Highlighted passage"; else -> "Untitled note" }
                }
                card.addView(textLine(displayTitle, 17f, fg, true).apply {
                    maxLines = 2; ellipsize = android.text.TextUtils.TruncateAt.END
                })
                if (mark.note.isNotBlank()) card.addView(textLine(mark.note, 15f).apply {
                    maxLines = 5; ellipsize = android.text.TextUtils.TruncateAt.END
                }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
                if (mark.excerpt.isNotBlank()) {
                    val quote = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                    quote.addView(View(this).apply { setBackgroundColor(typeColor) }, LinearLayout.LayoutParams(dp(2), -1).apply { marginEnd = dp(10) })
                    quote.addView(textLine("“${mark.excerpt}”", 13f, muted).apply {
                        maxLines = 3; ellipsize = android.text.TextUtils.TruncateAt.END
                    }, LinearLayout.LayoutParams(0, -2, 1f))
                    card.addView(quote, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(10); bottomMargin = dp(4) })
                }
                val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END }
                actions.addView(action("Edit") { dialog.dismiss(); showMarkEditor(mark.kind, existing = mark, returnToList = true) })
                actions.addView(action(if (mark.kind == MarkRules.BOOKMARK) "Open page" else "Open passage", true) { dialog.dismiss(); openMark(mark) })
                card.addView(actions, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
                results.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) })
            }
            if (rows.size > visibleCount) results.addView(action("Show more (${rows.size - visibleCount})") {
                visibleCount += 30; refresh()
            })
        }
        for ((label, type) in listOf("All" to null, "Bookmarks" to MarkRules.BOOKMARK, "Notes" to MarkRules.NOTE, "Highlights" to MarkRules.HIGHLIGHT)) {
            val button = action(label) { kind = type; visibleCount = 30; refresh(); scroll.scrollTo(0, 0) }
            filterButtons.add(type to button)
            filters.addView(button, LinearLayout.LayoutParams(-2, dp(48)).apply { marginEnd = dp(4) })
        }
        fun addEntry(type: String) {
            val anchor = currentLocator
            if (anchor == null) Toast.makeText(this, "Book is still opening", Toast.LENGTH_SHORT).show()
            else { dialog.dismiss(); showMarkEditor(type, anchor, returnToList = true) }
        }
        val createActions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        createActions.addView(action("+ Bookmark") { addEntry(MarkRules.BOOKMARK) })
        createActions.addView(action("+ Note", true) { addEntry(MarkRules.NOTE) })
        val createScroll = android.widget.HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(createActions, FrameLayout.LayoutParams(-2, -2))
        }
        toolbar.addView(createScroll, LinearLayout.LayoutParams(0, -2, 2f).apply { marginStart = dp(4) })
        createActions.gravity = Gravity.END
        createScroll.isFillViewport = true
        search.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                visibleCount = 30; refresh(); scroll.scrollTo(0, 0)
            }
            override fun afterTextChanged(s: android.text.Editable?) = Unit
        })
        layout.isFocusableInTouchMode = true
        layout.requestFocus()
        reload()
        refresh()
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(accent)
        dialog.window?.apply {
            setBackgroundDrawable(GradientDrawable().apply { setColor(bg); cornerRadius = dp(20).toFloat() })
            val width = (root.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels) - dp(20)
            val height = (root.height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels) - dp(24)
            setLayout(width.coerceAtMost(dp(680)).coerceAtLeast(dp(240)), height.coerceAtMost(dp(780)).coerceAtLeast(dp(180)))
            setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        }
    }

    private fun showMarkEditor(
        kind: String,
        anchor: Locator? = null,
        selected: String = "",
        existing: ReaderMark? = null,
        returnToList: Boolean = false,
        draftTitle: String? = null,
        draftNote: String? = null,
        draftColor: String? = null,
    ) {
        val locator = existing?.let { JSONObject(it.locator) } ?: anchor?.toJSON()
        if (locator == null) {
            Toast.makeText(this, "No reading position available", Toast.LENGTH_SHORT).show()
            return
        }
        val excerpt = existing?.excerpt ?: selected.take(MarkRules.MAX_EXCERPT)
        val layout = lexiconLayout()
        layout.addView(codexText(locator.optString("title").ifBlank { locator.optString("href") }, 13f, muted = true))
        if (excerpt.isNotBlank()) {
            codexExpandable(layout, "Selected passage") { target -> target.addView(codexText(excerpt, 15f)) }
        }
        val title = EditText(readerUiContext()).apply {
            hint = "Title (optional)"
            isSingleLine = true
            filters = arrayOf(android.text.InputFilter.LengthFilter(MarkRules.MAX_TITLE))
            setText(draftTitle ?: existing?.title.orEmpty())
        }
        val note = EditText(readerUiContext()).apply {
            hint = if (kind == MarkRules.BOOKMARK) "Optional note" else "Write your thoughts…"
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            gravity = Gravity.TOP or Gravity.START
            minLines = 5
            maxLines = 12
            filters = arrayOf(android.text.InputFilter.LengthFilter(MarkRules.MAX_NOTE))
            setText(draftNote ?: existing?.note.orEmpty())
        }
        var color = draftColor ?: existing?.color ?: "yellow"
        var colorButton: Button? = null
        if (kind == MarkRules.HIGHLIGHT) {
            colorButton = lexiconAction(layout, "Colour: " + HighlightPalette.label(color)) {
                val choices = HighlightPalette.choices
                readerDialog().setTitle("Highlight colour")
                    .setSingleChoiceItems(choices.map { it.label }.toTypedArray(), choices.indexOfFirst { it.id == color }) { picker, index ->
                        color = choices[index].id
                        colorButton?.text = "Colour: " + choices[index].label
                        markDraft?.putString("color", color)
                        picker.dismiss()
                    }.setNegativeButton("Cancel", null).show()
            }
        }
        layout.addView(title)
        layout.addView(note)
        val count = codexText("${note.length()} / ${MarkRules.MAX_NOTE} characters", 12f, muted = true)
        layout.addView(count)
        fun rememberDraft() {
            markDraft = Bundle().apply {
                putString("kind", kind)
                putString("locator", locator.toString())
                putString("id", existing?.id)
                putString("title", title.text.toString())
                putString("note", note.text.toString())
                putString("excerpt", excerpt)
                putString("color", color)
                putBoolean("returnToList", returnToList)
            }
        }
        val watcher = object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, changed: Int) {
                count.text = "${note.length()} / ${MarkRules.MAX_NOTE} characters"
                rememberDraft()
            }
            override fun afterTextChanged(s: android.text.Editable?) = Unit
        }
        title.addTextChangedListener(watcher)
        note.addTextChangedListener(watcher)
        rememberDraft()
        val dialog = readerDialog()
            .setCustomTitle(brainDialogTitle(if (kind == MarkRules.HIGHLIGHT) "Edit highlight" else if (existing != null) "Edit entry" else if (kind == MarkRules.NOTE) "New note" else "New bookmark"))
            .setView(ScrollView(this).apply { addView(layout) })
            .setPositiveButton("Save", null).setNegativeButton("Cancel", null).create()
        var completed = false
        fun closeEditor() {
            completed = true
            markDraft = null
            dialog.dismiss()
            if (returnToList) showMarks()
        }
        if (existing != null) {
            lexiconAction(layout, "Copy note") {
                val text = listOf(title.text.toString(), note.text.toString(), excerpt).filter { it.isNotBlank() }.joinToString("\n\n")
                getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("GoblinReader note", text))
                Toast.makeText(this, "Copied", Toast.LENGTH_SHORT).show()
            }
            lexiconAction(layout, "Share note") {
                val text = listOf(title.text.toString(), note.text.toString(), excerpt).filter { it.isNotBlank() }.joinToString("\n\n")
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text)
                }, "Share note"))
            }
            if (kind == MarkRules.HIGHLIGHT) lexiconAction(layout, "Remove highlight · keep note") {
                readerDialog().setTitle("Remove highlight?")
                    .setMessage("The colour will be removed. Your note and title will be saved.")
                    .setNegativeButton("Cancel", null).setPositiveButton("Remove") { _, _ ->
                        try { marks().unhighlight(existing.id, title.text.toString(), note.text.toString()); refreshHighlights(); closeEditor() }
                        catch (e: Exception) { Toast.makeText(this, e.message ?: "Unable to remove highlight", Toast.LENGTH_LONG).show() }
                    }.show()
            }
            lexiconAction(layout, "Delete entry") {
                readerDialog().setTitle("Delete saved entry?")
                    .setMessage("This removes the saved entry, not the book.")
                    .setNegativeButton("Keep", null).setPositiveButton("Delete") { _, _ ->
                        try { marks().remove(existing.id); if (kind == MarkRules.HIGHLIGHT) refreshHighlights(); closeEditor() }
                        catch (e: Exception) { Toast.makeText(this, e.message ?: "Delete failed", Toast.LENGTH_LONG).show() }
                    }.show()
            }
        }
        showBrainDialog(dialog, layout)
        dialog.setCancelable(false)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).apply {
            setTextColor(brainAccent())
            setOnClickListener {
                val heading = title.text.toString()
                val body = note.text.toString()
                if (kind == MarkRules.NOTE && body.isBlank() && heading.isBlank()) {
                    note.error = "Write a note or title first"
                    return@setOnClickListener
                }
                try {
                    if (existing == null) marks().add(kind, locator, heading, body, excerpt, color)
                    else marks().update(existing.id, heading, body, color)
                    if (kind == MarkRules.HIGHLIGHT) refreshHighlights()
                    Toast.makeText(this@ReaderActivity, "Saved", Toast.LENGTH_SHORT).show()
                    closeEditor()
                } catch (e: Exception) {
                    Toast.makeText(this@ReaderActivity, e.message ?: "Unable to save", Toast.LENGTH_LONG).show()
                }
            }
        }
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener {
            if (completed) return@setOnClickListener
            val changed = title.text.toString() != existing?.title.orEmpty() || note.text.toString() != existing?.note.orEmpty() || (kind == MarkRules.HIGHLIGHT && color != (existing?.color ?: "yellow"))
            if (!changed) closeEditor()
            else readerDialog().setTitle("Discard unsaved changes?")
                .setNegativeButton("Keep editing", null)
                .setPositiveButton("Discard") { _, _ -> closeEditor() }.show()
        }
    }

    private fun lexicon() = DictionaryPacks(File(filesDir, "lexicon"))
    private fun customDictionaries() = CustomDictionaries(File(filesDir, "lexicon/custom"))
    private fun openCustomDictionaries() = startActivity(Intent(this, CustomDictionaryActivity::class.java))

    private fun lexiconLayout() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(18), dp(8), dp(18), dp(16))
    }

    private fun lexiconDialog(title: String, layout: LinearLayout): AlertDialog =
        readerDialog().setCustomTitle(brainDialogTitle(title))
            .setView(ScrollView(this).apply { addView(layout) })
            .setNegativeButton("Close", null).create().also { showBrainDialog(it, layout) }

    private fun lexiconAction(layout: LinearLayout, label: String, action: () -> Unit): Button =
        Button(readerUiContext()).apply {
            text = label
            setOnClickListener { action() }
            layout.addView(this, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(6) })
        }

    private fun openVocabulary() {
        startActivity(Intent(this, VocabularyActivity::class.java))
    }

    private fun saveVocabulary(selected: String, anchor: Locator?, source: String, target: String = "",
                               definition: String = "", translation: String = "", dictionaryAttribution: String = "", dictionarySource: String = "") {
        if (anchor?.text?.highlight.isNullOrBlank()) {
            Toast.makeText(this, "Select a passage in the book first", Toast.LENGTH_SHORT).show()
            return
        }
        val loc = anchor ?: return
        if (selected.length > VocabularyRules.MAX_TEXT || definition.length > VocabularyRules.MAX_TEXT ||
            translation.length > VocabularyRules.MAX_TEXT) {
            Toast.makeText(this, "Selection is too long to save. Choose a shorter passage.", Toast.LENGTH_LONG).show()
            return
        }
        val now = System.currentTimeMillis()
        val entry = VocabularyEntry(java.util.UUID.randomUUID().toString(), selected.trim(), source, target,
            definition, translation, bookId = id,
            bookTitle = (publication?.metadata?.title ?: "Untitled book").take(VocabularyRules.MAX_TEXT),
            locator = loc.toJSON().toString(), created = now, modified = now,
            dictionaryAttribution = dictionaryAttribution, dictionarySource = dictionarySource)
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) { VocabularyStore(prefs).add(entry) }
                Toast.makeText(this@ReaderActivity, "Saved to My vocabulary", Toast.LENGTH_SHORT).show()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { Toast.makeText(this@ReaderActivity, e.message ?: "Unable to save vocabulary", Toast.LENGTH_LONG).show() }
        }
    }

    private data class DictionaryResult(val language: String, val name: String, val attribution: String,
        val source: String, val definitions: List<LexiconDefinition>)

    private fun showLexicon(selected: String, anchor: Locator? = currentLocator) {
        val layout = lexiconLayout()
        layout.addView(dialogText(selected.take(160), 22f, bold = true))
        var language = DictionaryCatalog.choose(prefs.getString("dictionaryLanguage:$id", null), publication?.metadata?.languages.orEmpty())
        var all = prefs.getBoolean("dictionarySearchAll:$id", false)
        val selector = Button(readerUiContext())
        layout.addView(selector)
        val body = lexiconLayout().apply { setPadding(0, dp(8), 0, 0) }
        layout.addView(body)
        val dialog = lexiconDialog("Dictionary", layout)
        var job: Job? = null
        var generation = 0
        fun lookup(download: Boolean = false) {
            job?.cancel()
            val request = ++generation
            body.removeAllViews()
            val code = language
            val searchAll = all
            selector.text = if (searchAll) "Dictionary: All installed" else "Dictionary: " + DictionaryCatalog.languages.getValue(code)
            body.addView(codexText(if (download) "Downloading and verifying dictionary…" else "Looking up locally…"))
            job = lifecycleScope.launch {
                try {
                    val results = withContext(Dispatchers.IO) {
                        val dictionary = lexicon()
                        if (download && !searchAll) dictionary.install(code)
                        val custom = customDictionaries().lookup(selected, if (searchAll) null else code)
                            .groupBy { it.dictionary }.map { (pack, matches) ->
                                DictionaryResult(pack.language, pack.name, "Imported dictionary: " + pack.name,
                                    pack.attribution, matches.map { it.definition })
                            }
                        val builtin = (if (searchAll) DictionaryCatalog.languages.keys.toList() else listOf(code))
                            .filter { dictionary.installed(it) }
                            .mapNotNull { lang ->
                                val definitions = dictionary.lookup(lang, selected)
                                definitions.takeIf { it.isNotEmpty() }?.let {
                                    DictionaryResult(lang, DictionaryCatalog.languages.getValue(lang), DictionaryCatalog.attribution(lang),
                                        DictionaryCatalog.source(lang), it)
                                }
                            }
                        custom + builtin
                    }
                    if (!dialog.isShowing || request != generation) return@launch
                    body.removeAllViews()
                    if (results.isEmpty()) body.addView(codexText("No matching entry in installed dictionaries. Try another word, language or translation."))
                    for (result in results) {
                        codexSection(body, result.name)
                        for (definition in result.definitions) {
                            if (definition.partOfSpeech.isNotBlank()) body.addView(codexText(definition.partOfSpeech, 12f, muted = true))
                            body.addView(codexText(definition.gloss, 15f))
                            body.addView(codexText(definition.lemma, 12f, muted = true))
                            lexiconAction(body, "Save this meaning") {
                                val meaning = listOf(definition.partOfSpeech, definition.gloss).filter { it.isNotBlank() }.joinToString(": ")
                                saveVocabulary(selected, anchor, result.language, definition = meaning,
                                    dictionaryAttribution = result.attribution, dictionarySource = result.source)
                            }
                        }
                        body.addView(codexText(result.attribution + " · Offline", 12f, muted = true))
                        if (result.source.isNotBlank()) body.addView(codexText(result.source, 12f, muted = true))
                    }
                    if (!searchAll && !lexicon().installed(code)) lexiconAction(body, "Download " + DictionaryCatalog.languages.getValue(code)) { lookup(true) }
                    lexiconAction(body, "Translate selection") { dialog.dismiss(); showTranslation(selected, anchor) }
                    lexiconAction(body, "Custom dictionaries") { dialog.dismiss(); openCustomDictionaries() }
                    lexiconAction(body, "My vocabulary") { dialog.dismiss(); openVocabulary() }
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    if (dialog.isShowing && request == generation) {
                        body.removeAllViews()
                        body.addView(codexText(e.message ?: "Dictionary unavailable"))
                        lexiconAction(body, "Retry") { lookup(download) }
                        lexiconAction(body, "Search installed only") { lookup(false) }
                    }
                } finally { if (dialog.isShowing && request == generation) styleBrainContent(layout) }
            }
        }
        selector.setOnClickListener {
            val codes = DictionaryCatalog.languages.keys.toList()
            val labels = listOf("Automatic (book language)", "All installed dictionaries") + codes.map { DictionaryCatalog.languages.getValue(it) }
            readerDialog().setTitle("Dictionary language").setItems(labels.toTypedArray()) { _, index ->
                val manual = codes.getOrNull(index - 2)
                all = index == 1
                prefs.edit().putBoolean("dictionarySearchAll:$id", all).apply {
                    if (manual == null) remove("dictionaryLanguage:$id") else putString("dictionaryLanguage:$id", manual)
                }.apply()
                language = DictionaryCatalog.choose(manual, publication?.metadata?.languages.orEmpty())
                lookup()
            }.setNegativeButton("Cancel", null).show()
        }
        dialog.setOnDismissListener { job?.cancel() }
        lookup()
    }

    private fun translationLanguages(): List<String> =
        com.google.mlkit.nl.translate.TranslateLanguage.getAllLanguages().sortedBy { languageName(it) }

    private fun languageName(code: String): String =
        java.util.Locale.forLanguageTag(code).getDisplayLanguage(java.util.Locale.getDefault()).ifBlank { code }

    private fun pickTranslationLanguage(title: String, selected: (String) -> Unit) {
        val languages = translationLanguages()
        readerDialog().setTitle(title)
            .setItems(languages.map { languageName(it) }.toTypedArray()) { _, index -> selected(languages[index]) }
            .setNegativeButton("Cancel", null).show()
    }

    private fun showTranslation(selected: String, anchor: Locator? = currentLocator) {
        val layout = lexiconLayout()
        val supported = translationLanguages()
        var source = prefs.getString("lexicon.source", "en")?.takeIf { it in supported } ?: "en"
        val local = java.util.Locale.getDefault().language
        var target = prefs.getString("lexicon.target", if (local in supported && local != "en") local else "nl")
            ?.takeIf { it in supported } ?: "nl"
        val sourceButton = Button(readerUiContext())
        val targetButton = Button(readerUiContext())
        layout.addView(sourceButton)
        layout.addView(targetButton)
        layout.addView(dialogText("Selected text", 16f, bold = true))
        layout.addView(codexText(selected, 15f))
        val output = lexiconLayout().apply { setPadding(0, dp(8), 0, 0) }
        layout.addView(output)
        val dialog = lexiconDialog("Translate", layout)
        var job: Job? = null
        fun translate(download: Boolean) {
            job?.cancel()
            val from = source
            val to = target
            output.removeAllViews()
            if (from == to) {
                output.addView(codexText(selected))
                styleBrainContent(layout)
                return
            }
            output.addView(codexText(if (download) "Downloading language models over Wi-Fi…" else "Translating on device…"))
            job = lifecycleScope.launch {
                try {
                    val result = withContext(Dispatchers.IO) {
                        val options = com.google.mlkit.nl.translate.TranslatorOptions.Builder()
                            .setSourceLanguage(from).setTargetLanguage(to).build()
                        val translator = com.google.mlkit.nl.translate.Translation.getClient(options)
                        try {
                            if (download) com.google.android.gms.tasks.Tasks.await(translator.downloadModelIfNeeded(
                                com.google.mlkit.common.model.DownloadConditions.Builder().requireWifi().build()
                            ))
                            com.google.android.gms.tasks.Tasks.await(translator.translate(selected))
                        } finally { translator.close() }
                    }
                    if (!dialog.isShowing) return@launch
                    output.removeAllViews()
                    codexSection(output, languageName(to))
                    output.addView(codexText(result, 17f))
                    output.addView(codexText("Translated on device · Google ML Kit · Literary nuance may vary", 12f, muted = true))
                    lexiconAction(output, "Save to vocabulary") { saveVocabulary(selected, anchor, from, to, translation = result) }
                    lexiconAction(output, "My vocabulary") { dialog.dismiss(); openVocabulary() }
                    lexiconAction(output, "Copy translation") {
                        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Translation", result))
                    }
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    if (dialog.isShowing) {
                        output.removeAllViews()
                        output.addView(codexText(if (download) "Download or translation failed. Check Wi-Fi and retry." else "Translation unavailable. Download language models if they are missing."))
                        lexiconAction(output, "Download models and translate") { translate(true) }
                        lexiconAction(output, "Retry offline") { translate(false) }
                    }
                } finally { if (dialog.isShowing) styleBrainContent(layout) }
            }
        }
        fun refreshLanguages() {
            job?.cancel()
            sourceButton.text = "From: ${languageName(source)}"
            targetButton.text = "To: ${languageName(target)}"
            prefs.edit().putString("lexicon.source", source).putString("lexicon.target", target).apply()
            output.removeAllViews()
            lexiconAction(output, "Translate offline") { translate(false) }
            lexiconAction(output, "Download models and translate") { translate(true) }
            styleBrainContent(layout)
        }
        sourceButton.setOnClickListener { pickTranslationLanguage("Source language") { source = it; refreshLanguages() } }
        targetButton.setOnClickListener { pickTranslationLanguage("Target language") { target = it; refreshLanguages() } }
        dialog.setOnDismissListener { job?.cancel() }
        refreshLanguages()
    }

    private fun showLexiconManager() {
        val layout = lexiconLayout()
        val dialog = lexiconDialog("Goblin Lexicon", layout)
        var job: Job? = null
        fun refresh() {
            job?.cancel()
            layout.removeAllViews()
            lexiconAction(layout, "My vocabulary · all books") { dialog.dismiss(); openVocabulary() }
            lexiconAction(layout, "Custom dictionaries · import or create") { dialog.dismiss(); openCustomDictionaries() }
            val dictionary = lexicon()
            codexSection(layout, "Offline dictionaries")
            layout.addView(codexText("Install only the languages you need. Downloads and updates are manual; lookups never send selected words online."))
            for ((code, name) in DictionaryCatalog.languages) {
                val installed = dictionary.installed(code)
                val card = lexiconLayout().apply { background = brainSurface(); setPadding(dp(12), dp(10), dp(12), dp(10)) }
                card.addView(dialogText(name, 18f, bold = true))
                card.addView(codexText(if (installed) "Installed · %.1f MB".format(dictionary.size(code) / 1048576.0)
                    else if (code == "en") "Optional WordNet download" else "Optional native-language Wiktionary pack", 13f, muted = true))
                fun operation(remove: Boolean, update: Boolean = false) {
                    layout.removeAllViews()
                    layout.addView(codexText(if (remove) "Removing $name…" else "Downloading and verifying $name…"))
                    styleBrainContent(layout)
                    job = lifecycleScope.launch {
                        try {
                            withContext(Dispatchers.IO) {
                                if (remove) dictionary.remove(code) else dictionary.install(code, update)
                            }
                            if (dialog.isShowing) refresh()
                        } catch (e: CancellationException) { throw e }
                        catch (e: Exception) {
                            if (dialog.isShowing) {
                                layout.addView(codexText(e.message ?: "Dictionary operation failed"))
                                lexiconAction(layout, "Back") { refresh() }
                                styleBrainContent(layout)
                            }
                        }
                    }
                }
                if (!installed) lexiconAction(card, "Download") { operation(false) }
                else {
                    if (code != "en") lexiconAction(card, "Check / install update") { operation(false, true) }
                    lexiconAction(card, "Remove") {
                        readerDialog().setTitle("Remove $name dictionary?")
                            .setMessage("Saved vocabulary will remain available.")
                            .setNegativeButton("Cancel", null).setPositiveButton("Remove") { _, _ -> operation(true) }.show()
                    }
                }
                lexiconAction(card, "Source & license") {
                    readerDialog().setTitle("$name dictionary").setMessage(dictionary.license(code)).setPositiveButton("Close", null).show()
                }
                layout.addView(card, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
            }
            codexSection(layout, "Translation language models")
            layout.addView(codexText("Download a language when needed. Models are stored on your device."))
            val manager = com.google.mlkit.common.model.RemoteModelManager.getInstance()
            lexiconAction(layout, "Download a language") {
                pickTranslationLanguage("Download over Wi-Fi") { code ->
                    val model = com.google.mlkit.nl.translate.TranslateRemoteModel.Builder(code).build()
                    manager.download(model, com.google.mlkit.common.model.DownloadConditions.Builder().requireWifi().build())
                        .addOnSuccessListener { if (dialog.isShowing) refresh() }
                        .addOnFailureListener { if (dialog.isShowing) Toast.makeText(this, "Model download failed", Toast.LENGTH_LONG).show() }
                    Toast.makeText(this, "Model download requested", Toast.LENGTH_SHORT).show()
                }
            }
            val modelList = lexiconLayout().apply { setPadding(0, 0, 0, 0) }
            layout.addView(modelList)
            manager.getDownloadedModels(com.google.mlkit.nl.translate.TranslateRemoteModel::class.java)
                .addOnSuccessListener { models ->
                    if (!dialog.isShowing || modelList.parent == null) return@addOnSuccessListener
                    if (models.isEmpty()) modelList.addView(codexText("No translation models installed."))
                    models.sortedBy { languageName(it.language) }.forEach { model ->
                        lexiconAction(modelList, "Remove ${languageName(model.language)}") {
                            manager.deleteDownloadedModel(model).addOnSuccessListener { if (dialog.isShowing) refresh() }
                                .addOnFailureListener { Toast.makeText(this, "Unable to remove model", Toast.LENGTH_SHORT).show() }
                        }
                    }
                    styleBrainContent(layout)
                }.addOnFailureListener {
                    if (dialog.isShowing) { modelList.addView(codexText("Model list unavailable.")); styleBrainContent(layout) }
                }
            styleBrainContent(layout)
        }
        dialog.setOnDismissListener { job?.cancel() }
        refresh()
    }

    private fun resolvePublisherPage(locator: Locator) {
        publisherJob?.cancel()
        if (prefs.getInt("readerProgressMode", ReaderPageProgress.AUTO) == ReaderPageProgress.DIGITAL ||
            printMarkers.isEmpty()) return
        val nav = navigator ?: return
        val order = publication?.readingOrder?.map { it.url().toString().substringBefore('#') }.orEmpty()
        val href = locator.href.toString().substringBefore('#')
        val resourceIndex = order.indexOf(href)
        if (resourceIndex < 0) return
        val previous = printMarkers.lastOrNull { marker ->
            val index = order.indexOf(marker.resource)
            index >= 0 && index < resourceIndex
        }
        val local = printMarkers.filter { it.resource == href }
        if (local.isEmpty()) {
            publisherLabel = previous?.label
            updateReaderProgress(locator)
            return
        }
        // Query the live, paginated document. Never guess which same-file marker
        // is current from a chapter href alone. IDs are encoded as JSON data.
        publisherJob = lifecycleScope.launch {
            try {
                val ids = org.json.JSONArray(local.map { it.fragment }).toString()
                val script = """
                    (function() {
                        const ids = $ids;
                        const rtl = getComputedStyle(document.documentElement).direction === 'rtl';
                        const vertical = getComputedStyle(document.documentElement).writingMode !== 'horizontal-tb';
                        if (vertical) return -2;
                        let previous = -1, visible = -1, found = 0;
                        for (let i=0; i<ids.length; i++) {
                            const el = ids[i] ? (document.getElementById(ids[i]) || document.getElementsByName(ids[i])[0]) : document.body;
                            if (!el || !el.getClientRects().length) continue;
                            found++;
                            const r = el.getBoundingClientRect();
                            const before = rtl ? r.left >= window.innerWidth : r.right <= 0;
                            const onScreen = r.right >= 0 && r.left < window.innerWidth &&
                                r.bottom >= 0 && r.top < window.innerHeight;
                            if (before) previous = i;
                            if (onScreen && visible < 0) visible = i;
                        }
                        // Prefer the first publisher marker on the displayed screen;
                        // otherwise keep the last marker before it.
                        return found ? (visible >= 0 ? visible : previous) : -2;
                    })()
                """.trimIndent()
                val index = nav.evaluateJavascript(script)?.trim()?.toIntOrNull()
                if (currentLocator != locator || prefs.getInt("readerProgressMode", 0) == ReaderPageProgress.DIGITAL) return@launch
                publisherLabel = when {
                    index == null || index == -2 -> null
                    index == -1 -> previous?.label
                    else -> local.getOrNull(index)?.label
                }
                updateReaderProgress(locator)
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { /* Keep clearly labeled estimate or digital fallback. */ }
        }
    }

    private fun showProgressSettings() {
        val layout = lexiconLayout()
        val mode = prefs.getInt("readerProgressMode", ReaderPageProgress.AUTO)
        val modes = listOf("Print pages when available", "Digital locations")
        val group = android.widget.RadioGroup(this).apply { orientation = LinearLayout.VERTICAL }
        modes.forEachIndexed { index, name ->
            group.addView(android.widget.RadioButton(readerUiContext()).apply {
                this.id = View.generateViewId()
                text = name
                tag = index
                isChecked = index == (if (mode == ReaderPageProgress.DIGITAL) 1 else 0)
            })
        }
        val fields = ReaderPageProgress.fields(
            if (prefs.contains("readerProgressFields")) prefs.getInt("readerProgressFields", 3) else null, mode)
        val chapter = CheckBox(readerUiContext()).apply { text = "Chapter / section pages"; isChecked = fields and ReaderPageProgress.SHOW_CHAPTER != 0 }
        val book = CheckBox(readerUiContext()).apply { text = "Book pages"; isChecked = fields and ReaderPageProgress.SHOW_BOOK != 0 }
        val percentage = CheckBox(readerUiContext()).apply { text = "Book percentage and progress bar"; isChecked = fields and ReaderPageProgress.SHOW_PERCENT != 0 }
        val remaining = CheckBox(readerUiContext()).apply { text = "Show pages left (otherwise current / total)"; isChecked = prefs.getBoolean("readerProgressRemaining", true) }
        layout.addView(codexText("Show while reading", 16f))
        listOf(chapter, book, percentage, remaining).forEach { layout.addView(it) }
        layout.addView(codexText("Book page source", 16f))
        layout.addView(group)
        layout.addView(codexText("Print page count for this edition (optional)", 14f))
        val count = EditText(readerUiContext()).apply {
            hint = "e.g. 400"
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
            setText(prefs.getInt("editionPages:$id", 0).takeIf { it > 0 }?.toString().orEmpty())
        }
        layout.addView(count)
        layout.addView(codexText("Print estimates use ~. Without a print count, book progress uses EPUB locations. Chapter pages are current-layout screen pages; a section may contain more than one chapter.", 13f, muted = true))
        val dialog = readerDialog().setCustomTitle(brainDialogTitle("Reading progress"))
            .setView(ScrollView(this).apply { addView(layout) })
            .setPositiveButton("Save", null).setNegativeButton("Cancel", null).create()
        showBrainDialog(dialog, layout)
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).apply {
            setTextColor(brainAccent())
            setOnClickListener {
                val raw = count.text.toString().trim()
                val pages = raw.toIntOrNull()
                if (raw.isNotEmpty() && (pages == null || !ReaderPageProgress.validEditionCount(pages))) {
                    count.error = "Enter 1–${ReaderPageProgress.MAX_EDITION_PAGES}, or leave blank"
                    return@setOnClickListener
                }
                val selected = group.findViewById<View>(group.checkedRadioButtonId)?.tag as? Int ?: ReaderPageProgress.AUTO
                val selectedFields = (if (chapter.isChecked) ReaderPageProgress.SHOW_CHAPTER else 0) or
                    (if (book.isChecked) ReaderPageProgress.SHOW_BOOK else 0) or
                    (if (percentage.isChecked) ReaderPageProgress.SHOW_PERCENT else 0)
                prefs.edit().putInt("readerProgressMode", selected).putInt("readerProgressFields", selectedFields)
                    .putBoolean("readerProgressRemaining", remaining.isChecked).apply {
                    if (pages == null) remove("editionPages:$id") else putInt("editionPages:$id", pages)
                }.apply()
                publisherLabel = null
                updateReaderProgress(currentLocator)
                currentLocator?.let { resolvePublisherPage(it) }
                dialog.dismiss()
            }
        }
    }


    private fun showMidnightSettings() {
        val layout = lexiconLayout()
        var policy = midnightPolicy()
        var start = prefs.getInt("midnightStart", MidnightMode.DEFAULT_START).coerceIn(0, 1439)
        var end = prefs.getInt("midnightEnd", MidnightMode.DEFAULT_END).coerceIn(0, 1439)
        var brightness = (if (midnightActive) envBrightness?.let { (it * 100 + 0.5f).toInt() } else null)
            ?.coerceIn(MidnightMode.MIN_BRIGHTNESS, 100)
            ?: senseInt("midnightBrightness", MidnightMode.DEFAULT_BRIGHTNESS).coerceIn(MidnightMode.MIN_BRIGHTNESS, 100)
        var inkColor = senseInt("midnightInkColor", 0).coerceIn(MidnightMode.inks.indices)
        var ink = senseInt("midnightInk", MidnightMode.DEFAULT_INK).coerceIn(45, 100)
        var dim = senseInt("midnightDim", MidnightMode.DEFAULT_DIM).coerceIn(0, MidnightMode.MAX_DIM)
        val initialSenseValues = mapOf("midnightBrightness" to brightness, "midnightInkColor" to inkColor,
            "midnightInk" to ink, "midnightDim" to dim)
        layout.addView(codexText("Pure black for OLED, warm ink and reader-only brightness. Automatic mode checks the device's local time while reading.", 14f))
        val preview = TextView(readerUiContext()).apply {
            text = "The night is quiet. One more chapter."
            textSize = 21f
            setPadding(dp(16), dp(18), dp(16), dp(18))
            setBackgroundColor(Color.BLACK)
        }
        layout.addView(preview)
        val state = codexText("", 14f)
        layout.addView(state)
        fun update() {
            val now = java.time.LocalTime.now()
            val active = MidnightMode.active(policy, now.hour * 60 + now.minute, start, end)
            state.text = if (active) "Would activate now" else "Would use normal reading appearance"
            preview.setTextColor(MidnightMode.ink(inkColor, ink))
            preview.foreground = android.graphics.drawable.ColorDrawable(MidnightMode.overlay(dim))
        }
        val mode = Button(readerUiContext())
        layout.addView(mode)
        fun modeLabel() { mode.text = "Mode: " + when (policy) {
            MidnightPolicy.OFF -> "Off"
            MidnightPolicy.AUTOMATIC -> "Automatic (scheduled)"
            MidnightPolicy.ON -> "Always on"
        } }
        modeLabel()
        mode.setOnClickListener {
            val choices = arrayOf("Off · manual override", "Automatic · use bedtime schedule", "On · manual override")
            readerDialog().setTitle("Midnight mode").setItems(choices) { _, index ->
                policy = MidnightPolicy.entries[index]; modeLabel(); update()
            }.setNegativeButton("Cancel", null).show()
        }
        fun timeButton(label: String, isStart: Boolean) {
            val button = Button(readerUiContext())
            layout.addView(button)
            fun labelTime() { button.text = label + ": " + MidnightMode.minuteLabel(if (isStart) start else end) }
            labelTime()
            button.setOnClickListener {
                val value = if (isStart) start else end
                val picker = android.app.TimePickerDialog(this,
                    if (midnightActive) android.R.style.Theme_Material_Dialog_Alert else android.R.style.Theme_Material_Light_Dialog_Alert,
                    { _, hour, minute ->
                        if (isStart) start = hour * 60 + minute else end = hour * 60 + minute
                        labelTime(); update()
                    }, value / 60, value % 60, true)
                picker.show()
                if (midnightActive) picker.window?.apply {
                    attributes = attributes.apply { screenBrightness = readerBrightness() }
                    decorView.foreground = android.graphics.drawable.ColorDrawable(brainTheme().overlayColor)
                }
            }
        }
        timeButton("Bedtime", true)
        timeButton("Morning", false)
        val color = Button(readerUiContext())
        layout.addView(color)
        fun colorLabel() { color.text = "Ink: " + MidnightMode.inks[inkColor] }
        colorLabel()
        color.setOnClickListener { inkColor = (inkColor + 1) % MidnightMode.inks.size; colorLabel(); update() }
        fun slider(label: String, min: Int, max: Int, initial: Int, changed: (Int) -> Unit): SeekBar {
            val caption = codexText("$label: $initial%", 14f)
            layout.addView(caption)
            return SeekBar(readerUiContext()).apply {
                this.max = max - min
                progress = initial - min
                layout.addView(this)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                        val v = value + min
                        caption.text = "$label: $v%"
                        changed(v); update()
                    }
                    override fun onStartTrackingTouch(bar: SeekBar) {}
                    override fun onStopTrackingTouch(bar: SeekBar) {}
                })
            }
        }
        slider("Screen brightness", MidnightMode.MIN_BRIGHTNESS, 100, brightness) { brightness = it }
        slider("Ink intensity", 45, 100, ink) { ink = it }
        slider("Extra dim", 0, MidnightMode.MAX_DIM, dim) { dim = it }
        layout.addView(codexText("Manual Off or On overrides the schedule until you select Automatic again. Equal bedtime and morning disable the automatic window. Brightness and dimming apply only inside the EPUB reader. Long-press Settings to exit Midnight immediately.", 12f, muted = true))
        val dialog = readerDialog().setCustomTitle(brainDialogTitle("Midnight reading"))
            .setView(ScrollView(readerUiContext()).apply { addView(layout) })
            .setPositiveButton("Save", null).setNegativeButton("Cancel", null)
            .setNeutralButton("Exit now") { _, _ -> exitMidnight() }.create()
        showBrainDialog(dialog, layout)
        // The preview intentionally uses the staged palette, not the current theme.
        update()
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setTextColor(brainAccent())
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(brainAccent())
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val edit = prefs.edit().putString("midnightPolicy", policy.name).putInt("midnightStart", start)
                .putInt("midnightEnd", end)
            mapOf("midnightBrightness" to brightness, "midnightInkColor" to inkColor,
                "midnightInk" to ink, "midnightDim" to dim).forEach { (key, value) ->
                if (initialSenseValues[key] != value) {
                    manualSenseValue(key, value)
                    edit.putInt(key, value)
                    sense.observe(key, value)
                    observeEnvironmentValue(key, value)
                }
            }
            edit.apply()
            dialog.dismiss()
            refreshMidnight(force = true)
        }
    }

    private fun showEnvironment(selectedBand: LightBand? = null, selectedPeriod: SensePeriod? = null) {
        val layout = lexiconLayout()
        val actual = stableEnvironment()
        val band = selectedBand ?: actual ?: LightBand.INDOOR
        val period = selectedPeriod ?: sense.period()
        val dialog = readerDialog().setCustomTitle(brainDialogTitle("GoblinSense Environment"))
            .setView(ScrollView(readerUiContext()).apply { addView(layout) })
            .setPositiveButton("Done", null)
            .setNegativeButton("GoblinSense") { _, _ -> showGoblinSense() }.create()
        fun reopen(nextBand: LightBand? = selectedBand, nextPeriod: SensePeriod? = selectedPeriod) {
            dialog.dismiss(); showEnvironment(nextBand, nextPeriod)
        }
        fun action(label: String, run: () -> Unit) {
            layout.addView(Button(readerUiContext()).apply { text = label; setOnClickListener { run() } })
        }
        layout.addView(codexText("Learn brightness and paper colors for different lighting conditions and times of day. Only lighting bands and deliberate settings are stored, not raw sensor history.", 14f))
        val available = envLight != null
        layout.addView(codexText(when {
            !available -> "No ambient light sensor. Your existing time-of-day preferences and system brightness still work."
            !sense.environmentEnabled -> "Environmental learning is off."
            !envRunning -> "Light sensor unavailable. Using existing reader settings."
            actual == null -> "Waiting for stable ambient light."
            else -> "Detected: ${actual.label}"
        }, 14f))
        if (available || sense.environmentEnabled) action(if (sense.environmentEnabled) "Turn off Environment and delete its data" else "Enable environmental learning") {
            sense.setEnvironmentEnabled(!sense.environmentEnabled)
            envManual = false
            syncEnvironment()
            reopen(null, null)
        }
        if (sense.environmentEnabled) {
            if (envRunning) action("Refresh detected lighting") { reopen(null, null) }
            val state = when {
                sense.mode != SenseMode.ADAPT -> "Learning only until Adapt mode is selected"
                sense.paused -> "Paused by GoblinSense manual lock"
                envManual -> "Manual brightness for this book opening"
                envBrightness != null -> "Environmental brightness: ${(envBrightness!! * 100 + 0.5f).toInt()}%"
                else -> "Waiting for an approved brightness profile"
            }
            layout.addView(codexText(state, 14f))
            action(if (envManual) "Resume environmental adaptation for this book" else "Pause environmental adaptation for this book") {
                envManual = !envManual
                syncEnvironment()
                reopen()
            }
            action("Lighting profile: ${band.label}") {
                readerDialog().setTitle("Lighting profile").setItems(LightBand.entries.map { it.label }.toTypedArray()) { _, index ->
                    reopen(LightBand.entries[index], period)
                }.show()
            }
            action("Time of day: ${period.label}") {
                readerDialog().setTitle("Time of day").setItems(SensePeriod.entries.map { it.label }.toTypedArray()) { _, index ->
                    reopen(band, SensePeriod.entries[index])
                }.show()
            }
            if (sense.mode == SenseMode.OBSERVE) {
                layout.addView(codexText("Observe mode collects manual choices without suggesting or applying them.", 13f, muted = true))
            } else {
                val proposals = sense.environmentSuggestions(band, period)
                if (proposals.isEmpty()) layout.addView(codexText("No confident preferences for this lighting and time yet. Make deliberate changes on at least three different days.", 13f, muted = true))
                proposals.forEach { proposal ->
                    val setting = proposal.setting
                    layout.addView(codexText("${setting.label}: ${setting.display(proposal.value)} · ${proposal.confidence}% agreement (${proposal.days} days)", 14f))
                    action("Apply once · ${setting.label}") {
                        manualSenseValue(setting.key, proposal.value)
                        prefs.edit().putInt(setting.key, proposal.value).apply()
                        dialog.dismiss()
                        refreshMidnight(force = true)
                    }
                    if (setting.automatic && sense.environmentApproved(setting, band, period) != proposal.value) {
                        action("Approve automatic ${setting.label.lowercase()}") {
                            sense.approveEnvironment(proposal); invalidateEnvironment(); reopen()
                        }
                    }
                    if (!setting.automatic) layout.addView(codexText("Palette suggestions are applied only by you, never automatically mid-book.", 12f, muted = true))
                }
            }
            EnvironmentSetting.entries.filter { it.automatic && sense.environmentApproved(it, band, period) != null }.forEach { setting ->
                action("Revoke ${setting.label.lowercase()} approval") {
                    sense.revokeEnvironment(setting, band, period)
                    invalidateEnvironment()
                    reopen()
                }
            }
            layout.addView(codexText("Stable light is required before adaptation. Brightness changes gradually; no automatic theme or font changes. Midnight's existing schedule always decides whether its palette is active.", 12f, muted = true))
        }
        showBrainDialog(dialog, layout)
    }

    private fun showGoblinSense() {
        val layout = lexiconLayout()
        layout.addView(codexText("Private, offline learning. Approved appearance settings apply when opening a book; optional Environment can gradually adjust brightness while reading. Your manual defaults are kept separately.", 14f))
        val enabled = sense.enabled
        val period = sense.period()
        val dialog = readerDialog().setCustomTitle(brainDialogTitle("GoblinSense"))
            .setView(ScrollView(readerUiContext()).apply { addView(layout) })
            .setPositiveButton("Done", null).create()
        fun reopen() { dialog.dismiss(); showGoblinSense() }
        fun action(label: String, run: () -> Unit) {
            layout.addView(Button(readerUiContext()).apply { text = label; setOnClickListener { run() } })
        }
        action("Shortcut visibility") {
            val choices = arrayOf("Show on Home", "Show in reader toolbar (when space allows)")
            val selected = booleanArrayOf(senseDiscovery.homeShortcut, senseDiscovery.readerShortcut)
            readerDialog().setTitle("Optional GoblinSense shortcuts")
                .setMultiChoiceItems(choices, selected) { _, index, checked -> selected[index] = checked }
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save") { _, _ ->
                    senseDiscovery.setShortcuts(selected[0], selected[1])
                    adaptiveChrome()
                    reopen()
                }.show()
        }
        if (enabled) {
            val rows = sense.sessions()
            val average = if (rows.isEmpty()) 0L else rows.sumOf { it.seconds } / rows.size / 60
            val common = rows.groupingBy { it.period }.eachCount().maxByOrNull { it.value }?.key?.label
            layout.addView(codexText("GoblinSense Memory", 16f))
            layout.addView(codexText("Optional local continuity checkpoints: book ID, time and a hash of the saved position. Recaps reuse earlier indexed text, never whole-book analysis.", 12f, muted = true))
            action(if (sense.memoryEnabled) "Turn off Memory and delete its data" else "Enable reading memory") {
                sense.setMemoryEnabled(!sense.memoryEnabled)
                clearMemoryBanner()
                reopen()
            }
            if (sense.memoryEnabled) {
                action(if (sense.memoryPrompt) "Hide welcome-back reminders" else "Show welcome-back reminders") {
                    sense.setMemoryPrompt(!sense.memoryPrompt)
                    updateMemoryBanner()
                    reopen()
                }
                action("Refresh story now") { dialog.dismiss(); showMemoryRecap() }
            }
            action("GoblinSense Environment · " + if (sense.environmentEnabled) "Enabled" else "Off") {
                dialog.dismiss(); showEnvironment()
            }
            layout.addView(codexText("GoblinSense Pace", 16f))
            layout.addView(codexText("Optional: stores estimated word counts, elapsed time and local book IDs for 30 days. No book text is stored in this profile.", 12f, muted = true))
            action(if (sense.paceEnabled) "Turn off Pace and delete its data" else "Enable reading pace learning") {
                sense.setPaceEnabled(!sense.paceEnabled)
                refreshPaceConsent()
                reopen()
            }
            if (sense.paceEnabled) {
                val rate = paceRate
                val position = pacePosition(currentLocator)
                layout.addView(codexText(if (rate == null) "Learning · needs at least 5 eligible turns, 400 words and 90 seconds." else
                    "~${rate.wpm} words/min · ${rate.confidence} · ${rate.samples} turns · " + if (rate.bookSpecific) "This book" else "Across books", 14f))
                if (rate != null && position != null) {
                    val left = PaceRules.minutes(position.sectionEnd - position.words, rate)
                    layout.addView(codexText("~${PaceRules.label(left)} remaining in current ${chapterPageLabel(currentLocator).lowercase()} · ~${PaceRules.label(PaceRules.minutes(position.bookEnd - position.words, rate))} in book", 14f))
                    if (rows.size >= 5 && average > 0 && left > 0)
                        layout.addView(codexText(if (left <= average) "This section may fit a typical reading interval (~$average min)." else "This section is longer than your typical reading interval (~$average min).", 13f, muted = true))
                }
                action(if (sense.paceFooter) "Hide reading-time footer" else "Show reading-time footer") {
                    sense.setPaceFooter(!sense.paceFooter)
                    resetPaceTracking()
                    updatePaceFooter(currentLocator)
                    reopen()
                }
            }
            layout.addView(codexText("Last 30 days · ${rows.size} observed reading intervals", 14f))
            layout.addView(codexText(if (rows.isEmpty()) "Read for at least a minute to start learning." else "Average active interval: $average min\nMost frequent time: $common", 14f))
            action("Mode: ${sense.mode.name.lowercase().replaceFirstChar { it.uppercase() }}") {
                val choices = arrayOf("Observe · learn only", "Suggest · manual approval", "Adapt · approved values on opening")
                readerDialog().setTitle("Learning mode").setSingleChoiceItems(choices, sense.mode.ordinal) { pick, index ->
                    sense.setMode(SenseMode.entries[index])
                    if (sense.mode != SenseMode.ADAPT) clearSenseOverrides()
                    syncEnvironment()
                    pick.dismiss(); reopen()
                }.setNegativeButton("Cancel", null).show()
            }
            action(if (sense.paused) "Resume automatic adaptation" else "Manual lock · pause adaptation") {
                sense.setPaused(!sense.paused)
                if (sense.paused) clearSenseOverrides()
                syncEnvironment()
                reopen()
            }
            layout.addView(codexText("Mode changes and unlocking affect the next book opening for appearance profiles. Approved environmental brightness may resume during this opening. Locking restores manual defaults now; learning continues.", 12f, muted = true))
            if (senseOverrides.isNotEmpty()) {
                layout.addView(codexText("Applied at opening · ${senseOpeningPeriod?.label}", 15f))
                SenseSetting.entries.filter { senseOverrides.containsKey(it.key) }.forEach { setting ->
                    layout.addView(codexText("${setting.label}: ${setting.display(senseOverrides.getValue(setting.key))}", 13f))
                }
            }
            if (sense.mode != SenseMode.OBSERVE) {
                layout.addView(codexText("Suggestions for ${period.label}", 15f))
                val proposals = sense.suggestions()
                if (proposals.isEmpty()) layout.addView(codexText("No confident suggestions yet. At least three distinct days and 75% agreement are required.", 13f, muted = true))
                proposals.forEach { proposal ->
                    val setting = proposal.setting
                    val key = setting.key
                    val approved = sense.approved(setting, period) == proposal.value
                    layout.addView(codexText("${setting.label}: ${setting.display(proposal.value)} · ${proposal.confidence}% weighted agreement", 14f))
                    layout.addView(codexText("${proposal.agreeingDays} of ${proposal.observedDays} observed days agree. Recent choices count more. Midnight values only affect Midnight mode.", 12f, muted = true))
                    action("Apply once") {
                        manualEnvironmentValue(key, proposal.value)
                        senseOverrides.remove(key)
                        prefs.edit().putInt(key, proposal.value).apply()
                        dialog.dismiss()
                        refreshMidnight(force = true)
                    }
                    if (!approved) action("Approve this value for future openings") { sense.approve(proposal, period); reopen() }
                    else action("Revoke automatic approval") {
                        sense.revoke(key, period)
                        if (senseOpeningPeriod == period && senseOverrides.remove(key) != null) {
                            refreshMidnight(force = true)
                        }
                        reopen()
                    }
                }
                val stale = SenseSetting.entries.filter { setting ->
                    sense.approved(setting, period) != null && proposals.none { it.setting == setting && it.value == sense.approved(setting, period) }
                }
                stale.forEach { setting ->
                    action("Remove inactive approval · ${setting.label}") {
                        sense.revoke(setting.key, period)
                        if (senseOpeningPeriod == period && senseOverrides.remove(setting.key) != null) {
                            refreshMidnight(force = true)
                        }
                        reopen()
                    }
                }
            }
        } else {
            layout.addView(codexText("Learning is off. Enable to start a new private profile on this device. Existing reading history is not imported.", 13f, muted = true))
        }
        action(if (enabled) "Turn off and delete learned data" else "Enable learning") {
            sense.setEnabled(!enabled); clearMemoryBanner(); refreshPaceConsent(); clearSenseOverrides(); syncEnvironment(); reopen()
        }
        if (enabled) action("Reset learned data") {
            readerDialog().setMessage("Delete this device's learned GoblinSense profile and approvals? Your books, manual settings and regular reading history are unchanged.")
                .setNegativeButton("Cancel", null).setPositiveButton("Reset") { _, _ ->
                    sense.reset(); clearMemoryBanner(); refreshPaceConsent(); clearSenseOverrides(); syncEnvironment(); reopen()
                }.show()
        }
        showBrainDialog(dialog, layout)
    }

    private fun showSettings() {
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), 0, dp(16), dp(12)) }
        var settingsDialog: AlertDialog? = null
        val settingsTitle = brainDialogTitle("Reading settings")
        fun refreshSettingsTheme() {
            settingsDialog?.let { dialog ->
                dialog.window?.setBackgroundDrawable(GradientDrawable().apply {
                    setColor(brainTheme().chromeBackgroundColor)
                    cornerRadius = dp(22).toFloat()
                })
                settingsTitle.setTextColor(brainTheme().chromeForegroundColor)
                dialog.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(brainAccent())
                styleBrainContent(layout)
            }
        }
        fun section(title: String) {
            layout.addView(codexText(title, 14f).apply {
                tag = "codex-accent"
                setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD)
                setPadding(dp(4), dp(18), dp(4), dp(6))
            })
        }
        fun choice(label: String, key: String, names: List<String>) {
            layout.addView(Button(readerUiContext()).apply {
                fun update() { text = "$label: ${names[senseInt(key, 0).coerceIn(names.indices)]}" }
                update()
                setOnClickListener {
                    val menu = readerDialog().setTitle(label).setSingleChoiceItems(names.toTypedArray(), senseInt(key, 0).coerceIn(names.indices)) { dialog, index ->
                        val previous = senseInt(key, 0)
                        if (previous != index) {
                            manualSenseValue(key, index)
                            prefs.edit().putInt(key, index).apply()
                            sense.observe(key, index)
                            observeEnvironmentValue(key, index)
                        }
                        update(); navigator?.submitPreferences(preferences()); applyChrome()
                        if (key == "theme") { refreshSettingsTheme(); refreshHighlights() }
                        dialog.dismiss()
                    }.create()
                    menu.show()
                }
            })
        }
        fun slider(label: String, key: String, default: Int, min: Int, max: Int) {
            val caption = TextView(readerUiContext())
            layout.addView(caption)
            layout.addView(SeekBar(readerUiContext()).apply {
                this.max = max - min
                val effective = if (key == "paperBrightness" && !midnightActive)
                    envBrightness?.let { (it * 100 + 0.5f).toInt() } ?: senseInt(key, default)
                    else senseInt(key, default)
                progress = effective.coerceIn(min, max) - min
                caption.text = "$label: ${progress + min}"
                var dragging = false
                var changed = false
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                        if (fromUser) {
                            manualSenseValue(key, value + min)
                            prefs.edit().putInt(key, value + min).apply(); caption.text = "$label: ${value + min}"
                            navigator?.submitPreferences(preferences()); applyChrome()
                            if (dragging) changed = true else {
                                sense.observe(key, value + min)
                                observeEnvironmentValue(key, value + min)
                            }
                        }
                    }
                    override fun onStartTrackingTouch(bar: SeekBar) { dragging = true; changed = false }
                    override fun onStopTrackingTouch(bar: SeekBar) {
                        dragging = false
                        if (changed) {
                            sense.observe(key, bar.progress + min)
                            observeEnvironmentValue(key, bar.progress + min)
                        }
                        changed = false
                    }
                })
            })
        }
        section("Paper & light")
        layout.addView(Button(readerUiContext()).apply {
            text = "Midnight mode · " + (if (midnightActive) "Active" else midnightPolicy().name.lowercase().replaceFirstChar { it.uppercase() })
            setOnClickListener { settingsDialog?.dismiss(); showMidnightSettings() }
        })
        if (midnightActive) layout.addView(codexText("Normal theme and brightness below apply after leaving Midnight.", 12f, muted = true))
        choice("Theme", "theme", ReaderThemes.labels)
        slider("Normal screen brightness %", "paperBrightness", 50, 1, 100)
        layout.addView(Button(readerUiContext()).apply { text = "Use system brightness"; setOnClickListener { manualEnvironmentValue("paperBrightness", -1); senseOverrides.remove("paperBrightness"); prefs.edit().remove("paperBrightness").apply(); sense.forgetBrightness(); sense.forgetEnvironmentBrightness(); applyChrome() } })
        section("Typography & layout")
        choice("Font", "font", listOf("Serif", "Sans serif", "OpenDyslexic"))
        layout.addView(Button(readerUiContext()).apply {
            fun update() { text = "Two pages in landscape: ${if (prefs.getBoolean("two_pages", false)) "On" else "Off"}" }
            update(); setOnClickListener { prefs.edit().putBoolean("two_pages", !prefs.getBoolean("two_pages", false)).apply(); update(); navigator?.submitPreferences(preferences()); applyChrome() }
        })
        slider("Font size %", "zoom", 100, 70, 220)
        slider("Margins", "margin", 20, 8, 48)
        slider("Line spacing %", "spacing", 150, 110, 200)
        section("Page turning")
        listOf(
            Triple("Smooth edge-tap page turns", "epubPageTurnMotion", true),
            Triple("Gentle page-turn vibration", "epubPageTurnHaptics", false)
        ).forEach { (label, key, default) ->
            layout.addView(CheckBox(readerUiContext()).apply {
                text = label
                isChecked = prefs.getBoolean(key, default)
                setOnCheckedChangeListener { _, checked ->
                    prefs.edit().putBoolean(key, checked).apply()
                    pageTurnGestureAt = 0L
                }
            })
        }
        layout.addView(codexText("Swipe navigation stays native. Motion follows Android's animation setting.", 12f, muted = true))
        section("Reading progress")
        layout.addView(Button(readerUiContext()).apply {
            text = "Percentage and pages"
            setOnClickListener { settingsDialog?.dismiss(); showProgressSettings() }
        })
        section("Adaptive reading")
        layout.addView(Button(readerUiContext()).apply {
            text = "GoblinSense · " + if (!sense.enabled) "Off" else if (sense.paused) "Locked" else sense.mode.name.lowercase().replaceFirstChar { it.uppercase() }
            setOnClickListener { settingsDialog?.dismiss(); showGoblinSense() }
        })
        section("Reading tools")
        layout.addView(Button(readerUiContext()).apply {
            text = "My vocabulary"
            setOnClickListener { settingsDialog?.dismiss(); openVocabulary() }
        })
        layout.addView(Button(readerUiContext()).apply {
            text = "Goblin Lexicon · dictionaries and translation"
            setOnClickListener {
                settingsDialog?.dismiss()
                showLexiconManager()
            }
        })
        val dialog = readerDialog()
            .setCustomTitle(settingsTitle)
            .setView(ScrollView(this).apply { addView(layout) })
            .setPositiveButton("Done", null).create()
        settingsDialog = dialog
        showBrainDialog(dialog, layout)
        refreshSettingsTheme()
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        sessions?.interaction()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        resetPaceTracking()
        if (hasFocus && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) { sessions?.resume(); refreshMidnight() }
        else if (!hasFocus) sessions?.pause()
    }

    override fun onResume() {
        super.onResume(); sessions?.resume()
        if (::root.isInitialized) adaptiveChrome()
        envForeground = true
        syncEnvironment()
        midnightForeground = true
        refreshMidnight()
        midnightHandler.removeCallbacks(midnightCheck)
        midnightHandler.postDelayed(midnightCheck, 15_000L)
        if (::id.isInitialized && id.matches(Regex("[a-f0-9]{64}"))) {
            getSharedPreferences("reader", MODE_PRIVATE).edit().putString("last", id)
                .putLong("libraryRead:$id", System.currentTimeMillis()).apply()
        }
    }
    override fun onPause() {
        envForeground = false
        stopEnvironment()
        resetPaceTracking()
        midnightForeground = false
        midnightHandler.removeCallbacks(midnightCheck)
        (returnLocator ?: durableLocator)?.let { persistReadingPosition(it, sync = true) }
        sessions?.pause(); super.onPause()
        ReadingWidget.refresh(this)
    }

    override fun onDestroy() {
        envForeground = false
        stopEnvironment()
        midnightForeground = false
        midnightHandler.removeCallbacks(midnightCheck)
        if (::root.isInitialized) cancelFocusToggle()
        publisherJob?.cancel()
        highlightJob?.cancel()
        brainJob?.cancel()
        paceBuildJob?.cancel()
        brainDeferred?.cancel()
        fullBrainDeferred?.cancel()
        navigator?.let { supportFragmentManager.commitNow(allowStateLoss = true) { remove(it) } }
        publication?.close()
        if (!isChangingConfigurations) smbCacheTicket?.let { SmbEpubCache.release(cacheDir, it) }
        super.onDestroy()
    }

    private companion object {
        const val MENU_CONTEXT = 7101
        const val MENU_SEARCH = 7102
        const val MENU_COPY = 7103
        const val MENU_SHARE = 7104
        const val MENU_DICTIONARY = 7105
        const val MENU_TRANSLATE = 7106
        const val MENU_NOTE = 7107
        const val MENU_HIGHLIGHT = 7108
        const val MENU_UNHIGHLIGHT = 7109
        const val MENU_CODEX_ATTACH = 7110
        const val HIGHLIGHT_GROUP = "reader-highlights"
    }
}
