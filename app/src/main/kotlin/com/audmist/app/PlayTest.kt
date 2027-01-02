package com.audmist.app

import java.util.concurrent.atomic.AtomicBoolean
import com.audmist.core.progressLine
import com.audmist.core.StagedProgress
import com.audmist.ui.ProblemStrip
import com.audmist.ui.Problem
import com.audmist.core.remainingSeconds
import com.audmist.ui.LoadingCard
import com.audmist.ui.StatusStrip
import com.audmist.ui.Type
import com.audmist.ui.Palette
import android.text.style.StyleSpan
import android.text.style.RelativeSizeSpan
import android.text.style.ForegroundColorSpan
import android.text.Spanned
import android.text.SpannableStringBuilder
import android.graphics.Typeface
import android.util.TypedValue
import android.graphics.drawable.GradientDrawable
import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import kotlin.math.floor
import java.util.Locale
import android.content.BroadcastReceiver
import android.content.Context
import android.content.res.Configuration
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import android.system.Os
import android.os.ParcelFileDescriptor
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.text.InputType
import android.view.Choreographer
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import com.audmist.audio.OutputWatch
import com.audmist.audio.PlaybackFocus
import com.audmist.audio.contentDigest
import com.audmist.audio.openAudio
import com.audmist.audio.openAudioOutput
import com.audmist.core.unprocessed
import com.audmist.core.isProcessed
import com.audmist.core.SwitchSource
import com.audmist.core.INSERTED_SILENCE_KEY
import com.audmist.core.presetRange
import com.audmist.core.presetGain
import com.audmist.core.applyPreset
import com.audmist.core.PresetGroup
import com.audmist.core.Preset
import com.audmist.core.DEFAULT_WAVE_SHARE
import com.audmist.core.AppGesture
import com.audmist.core.GesturePlace
import com.audmist.core.TimelineDisplay
import com.audmist.core.typedRange
import com.audmist.core.AppLog
import com.audmist.core.AudioSource
import com.audmist.core.ClickSource
import com.audmist.core.FrameRange
import com.audmist.core.Outcome
import com.audmist.core.edit
import com.audmist.core.cropTo
import com.audmist.core.delete
import com.audmist.core.healed
import com.audmist.core.gain
import com.audmist.core.fade
import com.audmist.core.MAX_GAIN_DB
import com.audmist.core.Clipboard
import com.audmist.core.Clip
import com.audmist.core.Marker
import com.audmist.core.Source
import com.audmist.core.withChannels
import com.audmist.core.resampledTo
import com.audmist.core.copyOf
import com.audmist.core.paste
import com.audmist.core.pasteOver
import com.audmist.core.silence
import com.audmist.core.borrowed
import com.audmist.core.Project
import com.audmist.core.History
import com.audmist.core.ClipsSource
import com.audmist.core.Selection
import com.audmist.core.SelectionModel
import com.audmist.core.nearestZeroCrossing
import com.audmist.core.cleanRange
import com.audmist.core.PeakData
import com.audmist.core.PeakCache
import com.audmist.core.SharedSource
import com.audmist.core.extractPeaks
import com.audmist.audio.fingerprint
import com.audmist.core.OutputKind
import com.audmist.core.PlaybackController
import com.audmist.core.PlaybackState
import com.audmist.core.PlaybackStatus
import com.audmist.core.Playhead
import com.audmist.core.Samples
import com.audmist.core.Timebase
import com.audmist.core.flatMap
import com.audmist.core.fold
import com.audmist.core.outcomeOf
import com.audmist.ui.AdaptiveColumns
import com.audmist.ui.TimelineView
import com.audmist.ui.userMessage
import java.io.File
import java.io.FileInputStream
import kotlin.concurrent.thread
import kotlin.coroutines.cancellation.CancellationException

private const val PICK_FOR_PLAY = 2
private const val PICK_TO_INSERT = 3
private const val PICK_TO_FIND = 4
private const val ORIGINAL = "media/original"
private const val GAIN_FROM = -30f
private const val CLEAN_CUTS_KEY = "cuts_at_zero"
private const val DISPLAY_KEY = "timeline_display"
private const val WAVE_SHARE_KEY = "wave_share"
private const val METER_FLOOR_DB = -48f
private const val DELAY_KEY = "extra_delay_ms"
/** A lamp, not words. */
private const val BEEP_SIGN_SIZE = 72f

/** Temporary tool for debug builds: plays a picked file. */
class PlayTest(private val activity: Activity) {
    @Volatile
    private var controller: PlaybackController? = null
    private val timeline: TimelineView = TimelineView(
        activity,
        onSeek = { controller?.seek(it) },
        onSelect = {
            selections.set(selections.current.copy(range = it))
            // Turned, the wave is centred on the line: bring it to what was selected
            val player = controller
            if (timeline.centred && player != null && player.state.status != PlaybackStatus.PLAYING) player.seek(it.start)
        },
    )
    // After the timeline: it tells of taps that drop the selection
    init {
        timeline.onDeselect = { selections.clear() }
    }

    private var total = 0L
    private var timebase = Timebase()
    private var opening: Opening? = null
    private var visible = false
    private var dragging = false
    private var playhead: Playhead? = null
    private var ticking = false
    private var checkingSync = false

    /** Every edit starts and ends where the wave crosses zero, so joins do not click. */
    private val cleanCuts = CheckBox(activity).apply {
        text = "قص نضيف: عند الصفر (منع الطقطقة)"
        isChecked = true
        setOnCheckedChangeListener { _, on -> preferences.edit().putBoolean(CLEAN_CUTS_KEY, on).apply() }
    }
    private val selections = SelectionModel { applyLoop() }

    /** The selected stretch, null when there is none. */
    private val selection: FrameRange? get() = selections.current.range.takeUnless { it.isEmpty }
    private var looping = false

    private val preferences by lazy { activity.getSharedPreferences("playback", Context.MODE_PRIVATE) }
    private var output = OutputKind.SPEAKER
    private val delays = mutableMapOf<OutputKind, Int>()
    private val delayMillis get() = delays[output] ?: 0

    /** Lights up as each beep of the sync check should be heard. */
    private val flash = TextView(activity).apply {
        text = "●"
        textSize = BEEP_SIGN_SIZE
        gravity = android.view.Gravity.CENTER
        visibility = View.GONE
    }

    private val delayLabel = TextView(activity).apply { gravity = android.view.Gravity.CENTER }

    init {
        // The first read of the settings goes to disk
        thread(name = "settings") {
            val saved = OutputKind.entries.associateWith { preferences.getInt(delayKey(it), 0) }
            val clean = preferences.getBoolean(CLEAN_CUTS_KEY, true)
            val display = preferences.getString(DISPLAY_KEY, null)
            val share = preferences.getFloat(WAVE_SHARE_KEY, DEFAULT_WAVE_SHARE)
            activity.runOnUiThread {
                cleanCuts.isChecked = clean
                timeline.onScrub = { writeTime(it) }
                timeline.bothShare = share
                timeline.onBothShare = { preferences.edit().putFloat(WAVE_SHARE_KEY, it).apply() }
                showDisplay(TimelineDisplay.entries.firstOrNull { it.name == display } ?: TimelineDisplay.WAVE)
                delays.putAll(saved)
                showDelay()
            }
        }
    }

    val syncButton = Button(activity).apply {
        text = "اختبار المزامنة"
        setOnClickListener {
            close()
            checkingSync = true
            more = true
            panel.visibility = View.VISIBLE
            takeBack(true)
            nameProject("اختبار المزامنة")
            load(ClickSource(), null, null)
            decodingOver = true
        }
    }

    /** Runs once per screen frame while something is playing. */
    private val tick = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            val state = controller?.state
            ticking = visible && state?.status == PlaybackStatus.PLAYING
            if (!ticking) return
            showPosition()
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    private val focus = PlaybackFocus(
        activity,
        pause = { controller?.pause() },
        resume = {
            // A second again: the last words were probably lost under the ringing
            controller?.rewind(timebase.sampleRate.toLong())
            // Behind a call screen too: the service keeps us allowed to play
            startPlaying()
        },
    )

    /** Asks for the speaker first, so that nothing is heard over a call. */
    private fun startPlaying() {
        val current = controller ?: return
        if (focus.acquire()) {
            current.play()
        } else {
            Toast.makeText(activity, "الصوت مشغول دلوقتي (مكالمة؟)", Toast.LENGTH_SHORT).show()
        }
    }

    /** The preparing of one file, so that a newer pick can cancel it. */
    private class Opening {
        @Volatile var cancelled = false
    }

    val button = Button(activity).apply {
        text = "تشغيل ملف"
        setOnClickListener {
            pickAudio(PICK_FOR_PLAY)
        }
    }

    private fun pickAudio(request: Int) {
        val pick = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
            .putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("audio/*", "application/ogg", "video/mp4"))
        activity.startActivityForResult(pick, request)
    }

    private val time = TextView(activity).apply {
        // Digits of one width: the readout does not tremble while it runs
        fontFeatureSettings = "tnum"
        setOnLongClickListener {
            showRemaining = !showRemaining
            showPosition()
            true
        }
        setPadding(24, 8, 24, 8)
        setOnClickListener { askForPosition() }
    }
    private val meter = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
    private val seek = SeekBar(activity).apply {
        max = 10_000
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                if (fromUser) writeTime(total * value / bar.max)
            }

            override fun onStartTrackingTouch(bar: SeekBar) {
                dragging = true
            }

            // One seek when the finger lifts, not one for every pixel
            override fun onStopTrackingTouch(bar: SeekBar) {
                dragging = false
                controller?.seek(total * bar.progress / bar.max)
            }
        })
    }
    private val playButton = Button(activity).apply {
        // Stop, as Audacity's square does: back to the start
        setOnLongClickListener {
            controller?.stop()
            true
        }
        setOnClickListener {
            val current = controller ?: return@setOnClickListener
            if (current.state.status == PlaybackStatus.PLAYING) current.pause() else startPlaying()
        }
    }
    private val stopButton = Button(activity).apply {
        text = "إيقاف"
        setOnClickListener {
            controller?.stop()
        }
    }
    private val loopButton = Button(activity).apply {
        setOnClickListener {
            looping = !looping
            applyLoop()
        }
    }

    private val selectionLabel = TextView(activity).apply {
        gravity = android.view.Gravity.CENTER
        fontFeatureSettings = "tnum"
        setOnClickListener { askForSelection() }
    }

    /** Moves one edge of the selection to where the sound is now. */
    private fun mark(edge: (position: Long) -> Selection) {
        val current = controller ?: return
        // Where the line is drawn: what the user saw when tapping
        val position = playhead?.frameAt(System.nanoTime()) ?: current.state.position
        val range = edge(position)
        // Shorter than this is a buzz, not a loop
        if (range.range.length < timebase.sampleRate / 100) return
        selections.set(range)
    }

    /** Moves both edges to where the wave crosses zero, so nothing clicks. */
    private fun snapToZero() {
        val source = loadedSource ?: return
        val from = selections.current
        if (from.isEmpty) return
        val reach = source.format.sampleRate / 100
        thread(name = "zero-crossing") {
            val start = source.nearestZeroCrossing(from.range.start, reach)
            val end = source.nearestZeroCrossing(from.range.end, reach)
            activity.runOnUiThread {
                // Only if nothing else was picked while reading
                if (loadedSource !== source || selections.current != from || start >= end) return@runOnUiThread
                selections.set(from.copy(range = FrameRange(start, end)))
                Toast.makeText(activity, "الحواف اتظبطت", Toast.LENGTH_SHORT).show()
            }
        }
    }

    /** Repeats the selection, or the whole sound when nothing is selected. */
    private fun applyLoop() {
        labelControls()
        timeline.selection = selection
        timeline.looping = looping
        shown?.showTools(selection != null)
        controller?.setLoop(if (looping) selection ?: FrameRange(0, total) else null)
    }

    /** Type a time or a sample number, like the time box of Audacity. */
    private fun askForPosition() {
        val current = controller ?: return
        val position = current.state.position
        val timeBefore = timebase.format(position)
        val timeField = EditText(activity).apply { setText(timeBefore) }
        val sampleField = EditText(activity).apply {
            setText(position.toString())
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        val fields = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 16, 48, 0)
            addView(TextView(activity).apply { text = "الوقت (دقيقة:ثانية.ملي)" })
            addView(timeField)
            addView(TextView(activity).apply { text = "أو رقم العينة" })
            addView(sampleField)
        }
        AlertDialog.Builder(activity)
            .setTitle("اذهب إلى")
            .setView(ScrollView(activity).apply { addView(fields) })
            .setPositiveButton("اذهب") { _, _ ->
                // The sample wins when it was edited: it is the exact one
                val sample = sampleField.text.toString().toLongOrNull()?.takeIf { it != position }
                val typed = timeField.text.toString().takeIf { it != timeBefore }?.let(timebase::parse)
                (sample ?: typed)?.let(current::seek)
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private val seekResult = TextView(activity).apply { gravity = android.view.Gravity.CENTER }
    private var seekTesting = false

    private fun testSeeking() {
        val current = controller ?: return
        if (seekTesting) return
        if (total < timebase.sampleRate * 30L) {
            seekResult.text = "اختار ملف أطول من 30 ثانية"
            return
        }
        looping = false
        applyLoop()
        val source = loadedSource ?: return
        if (source.readyFrames < source.totalFrames) {
            seekResult.text = "استنى لما الملف يخلص تجهيز"
            return
        }
        startPlaying()
        if (current.state.status != PlaybackStatus.PLAYING) return
        seekTesting = true
        val length = total
        val rate = timebase.sampleRate
        thread(name = "seek-test") {
            fun show(text: String) = activity.runOnUiThread { if (controller === current) seekResult.text = text }
            // Pausing or picking another file ends the test
            val result = timeSeeks(
                current, length, rate,
                isCancelled = { controller !== current || current.state.status != PlaybackStatus.PLAYING },
                report = ::show,
            )
            show(result ?: "الاختبار اتلغى")
            activity.runOnUiThread { seekTesting = false }
        }
    }

    private fun changeDelay(millis: Int) {
        val changed = (delayMillis + millis).coerceIn(-200, 500)
        delays[output] = changed
        preferences.edit().putInt(delayKey(output), changed).apply()
        showDelay()
    }

    private fun showDelay() {
        val name = when (output) {
            OutputKind.SPEAKER -> "سماعة الموبايل"
            OutputKind.WIRED -> "سماعة سلك"
            OutputKind.BLUETOOTH -> "بلوتوث"
        }
        delayLabel.text = "الخرج: $name — تأخير إضافي: $delayMillis ms"
    }

    private fun delayKey(kind: OutputKind) =
        if (kind == OutputKind.SPEAKER) DELAY_KEY else "${DELAY_KEY}_${kind.name}"

    private var decibelButton: Button? = null

    private fun toggleDecibels() {
        decibelButton?.text = if (timeline.toggleDecibels()) "عرض dB: نعم" else "عرض dB: لا"
    }

    /** Everything that has no place on a bar. Toggles are marked while they are on. */
    private fun showSecondaryTools() {
        fun mark(on: Boolean) = if (on) "✓ " else ""
        fun nudge(name: String, frames: () -> Long) = SheetTool(name, stays = true) { controller?.skip(frames()) }
        val sections = mutableListOf(
            SheetSection("التعديلات", listOf(
                SheetTool("سجل التعديلات") { showHistory() },
                SheetTool("${mark(cleanCuts.isChecked)}قص عند الصفر") { cleanCuts.isChecked = !cleanCuts.isChecked },
            )),
            SheetSection("التحديد", listOf(
                SheetTool("[ من المؤشر") { mark { selections.current.startingAt(it, total) } },
                SheetTool("لحد المؤشر ]") { mark { selections.current.endingAt(it, total) } },
                SheetTool("التحديد السابق") { if (!selections.restore()) toast("مفيش تحديد قبله") },
                SheetTool("حوافه على الصفر") { snapToZero() },
            )),
            SheetSection("العلامات", listOf(
                SheetTool("قائمة العلامات") { showMarkers() },
            )),
            SheetSection("تحريك دقيق", listOf(
                SheetTool("اذهب إلى وقت…") { askForPosition() },
                nudge("−10ms") { -timebase.framesAt(0.01) },
                nudge("+10ms") { timebase.framesAt(0.01) },
                nudge("\u2066−1\u2069 عينة") { -1L },
                nudge("\u2066+1\u2069 عينة") { 1L },
            )),
            SheetSection("العرض والملف", listOf(
                SheetTool("${mark(timeline.inDecibels)}الموجة بالديسيبل") { toggleDecibels() },
                SheetTool("فحص الملف الأصلي") { checkOriginals() },
                SheetTool("دليل الإيماءات") { showGestures() },
            )),
        )
        // The page of tests is the upright one
        if (!turned) {
            sections += SheetSection("للمطور", listOf(SheetTool("صفحة الاختبار") { showMore(true) }))
        }
        showToolSheet(activity, sections, columns = if (turned) 4 else 2)
    }

    /** The list of core's Gestures, as a help page. */
    private fun showGestures() {
        val text = SpannableStringBuilder()
        for (place in GesturePlace.entries) {
            val start = text.length
            text.append(if (start == 0) place.title else "\n\n${place.title}")
            text.setSpan(StyleSpan(Typeface.BOLD), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            text.setSpan(ForegroundColorSpan(Palette.ACCENT), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            for (gesture in AppGesture.entries.filter { it.place == place }) {
                text.append("\n• ${gesture.how}: ${gesture.does}")
            }
        }
        val list = TextView(activity).apply {
            this.text = text
            textSize = Type.TITLE
            setPadding(48, 24, 48, 24)
        }
        AlertDialog.Builder(activity)
            .setTitle("دليل الإيماءات")
            .setView(ScrollView(activity).apply { addView(list) })
            .setPositiveButton("تمام", null)
            .show()
    }

    private fun jumpButton(label: String, jump: (PlaybackController) -> Unit) = Button(activity).apply {
        text = label
        setOnClickListener { controller?.let(jump) }
    }

    private val undoButton = Button(activity).apply {
        setOnClickListener { undo(redo = false) }
        // Held down, it shows every step, as BandLab and Audacity offer
        setOnLongClickListener {
            showHistory()
            true
        }
    }
    private val redoButton = Button(activity).apply { setOnClickListener { undo(redo = true) } }

    /** One button a marker: a tap goes there, a long press changes it. */
    private val markerChips = LinearLayout(activity)

    /** Gone without markers, so that it takes no place among the rows. */
    private val markerRow = HorizontalScrollView(activity).apply {
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        visibility = View.GONE
        addView(markerChips)
    }

    private fun showMarkerChips() {
        markerChips.removeAllViews()
        markerRow.visibility = if (history?.state?.markers.isNullOrEmpty()) View.GONE else View.VISIBLE
        val document = history ?: return
        for (marker in document.state.markers) {
            markerChips.addView(Button(activity).apply {
                isAllCaps = false
                text = "🚩 ${marker.name.take(14)}\n${timebase.format(marker.range.start)}"
                setOnClickListener { if (history === document) goTo(marker) }
                setOnLongClickListener {
                    if (history === document) showMarker(document, marker)
                    true
                }
            })
        }
    }

    private fun goTo(marker: Marker) {
        if (!marker.range.isEmpty) selections.set(selections.current.copy(range = marker.range))
        jump(marker.range.start)
    }

    /** Playing goes on from there, and the wave scrolls to show it. */
    private fun jump(frame: Long) {
        val current = controller ?: return
        current.seek(frame)
        timeline.reveal(frame)
    }

    /* How the two borrowed buttons of the transport look on the page, and in an editor */
    private val pagePlayBackground by lazy { playButton.background }
    private val pageLoopBackground by lazy { loopButton.background }
    private val playCircle = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(Palette.ACCENT)
    }
    private val loopRipple by lazy {
        val ripple = TypedValue()
        activity.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, ripple, true)
        activity.getDrawable(ripple.resourceId)
    }

    /**
     * In words on the page. In an editor, signs and one line, whatever is
     * selected or done: a label that grows would take height from the wave and
     * move it under the finger.
     */
    private fun labelControls() {
        // Kept before the first change
        pagePlayBackground
        pageLoopBackground
        val compact = shown != null
        val playing = controller?.state?.status == PlaybackStatus.PLAYING
        val density = activity.resources.displayMetrics.density
        playButton.text = if (compact) "" else if (playing) "إيقاف مؤقت" else "تشغيل"
        // In the editor a round button in the colour of the playhead
        playButton.foreground = if (!compact) null else TransportIcon(
            if (playing) TransportIcon.Sign.PAUSE else TransportIcon.Sign.PLAY, Palette.ON_ACCENT, density)
        playButton.background = if (compact) playCircle else pagePlayBackground
        playButton.contentDescription = if (playing) "إيقاف مؤقت" else "تشغيل"
        loopButton.foreground = if (!compact) null else TransportIcon(
            TransportIcon.Sign.LOOP, if (looping) Palette.ACCENT else Palette.TEXT, density)
        loopButton.background = when {
            !compact -> pageLoopBackground
            looping -> activeMark(density)
            else -> loopRipple
        }
        loopButton.text = when {
            compact -> ""
            !looping -> "تكرار: لا"
            selection == null -> "تكرار: الكل"
            else -> "تكرار: التحديد"
        }
        loopButton.alpha = if (compact && !looping) 0.4f else 1f
        loopButton.contentDescription = if (looping) "التكرار شغال" else "التكرار واقف"

        val document = history
        val undos = document?.undoCount ?: 0
        val redos = document?.redoCount ?: 0
        // The number rides on the sign, small; nothing when there is none
        fun counted(sign: String, steps: Int): CharSequence = if (steps == 0) sign else {
            SpannableStringBuilder("$sign $steps").apply {
                setSpan(RelativeSizeSpan(0.75f), sign.length, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(ForegroundColorSpan(Palette.ACCENT), sign.length, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        undoButton.maxLines = if (compact) 1 else 2
        redoButton.maxLines = undoButton.maxLines
        undoButton.text = if (compact) counted("↶", undos) else {
            document?.undoLabel?.let { "↶ تراجع ($undos): $it" } ?: "↶ تراجع"
        }
        redoButton.text = if (compact) counted("↷", redos) else {
            document?.redoLabel?.let { "↷ إعادة ($redos): $it" } ?: "↷ إعادة"
        }
        undoButton.contentDescription = "تراجع، متاح $undos"
        redoButton.contentDescription = "إعادة، متاح $redos"

        writeSelection(compact)

        shown?.refreshTools()

        // Narrow in a bar, as wide as any button on the page
        val dp = activity.resources.displayMetrics.density
        for (button in listOf(playButton, loopButton, undoButton, redoButton)) {
            val least = if (compact) 0 else (64 * dp).toInt()
            button.minWidth = least
            button.minimumWidth = least
            val side = ((if (compact) 2 else 12) * dp).toInt()
            button.setPadding(side, button.paddingTop, side, button.paddingBottom)
        }
    }

    /**
     * From where, to where and how long: one line upright, two on its side,
     * shrinking to fit. A tap types them.
     */
    private fun writeSelection(compact: Boolean) {
        // Beside the name it takes two lines; with a line to itself, one
        val stacked = turned && activity.resources.configuration.smallestScreenWidthDp >= 360
        val between = if (compact && !stacked) "   " else "\n"
        selectionLabel.maxLines = if (compact && !stacked) 1 else 2
        if (compact) {
            selectionLabel.setAutoSizeTextTypeUniformWithConfiguration(Type.SMALLEST, Type.BODY.toInt(), 1, TypedValue.COMPLEX_UNIT_SP)
        } else {
            selectionLabel.setAutoSizeTextTypeWithDefaults(TextView.AUTO_SIZE_TEXT_TYPE_NONE)
            selectionLabel.textSize = Type.BODY
        }
        val range = selection
        // The blue of the selection on the wave
        selectionLabel.setTextColor(if (range == null) Palette.TEXT_DIM else Palette.SELECTION_TEXT)
        selectionLabel.text = if (range == null) {
            "مفيش تحديد — دوس تكتبه"
        } else {
            "من ${timebase.format(range.start)}  إلى ${timebase.format(range.end)}" +
                "${between}المدة ${timebase.format(range.length)}"
        }
    }

    /** The three boxes of Audacity: type any of them. */
    private fun askForSelection() {
        val current = controller ?: return
        val had = selection
        val old = had ?: FrameRange(current.state.position.coerceAtMost(total), total)
        fun box(frames: Long) = EditText(activity).apply { setText(timebase.format(frames)) }
        val from = box(old.start)
        val to = box(old.end)
        val length = box(old.length)
        val before = listOf(from, to, length).map { it.text.toString() }
        val fields = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 16, 48, 0)
            for ((title, field) in listOf("من" to from, "إلى" to to, "أو المدة" to length)) {
                addView(TextView(activity).apply { text = title })
                addView(field)
            }
        }
        val dialog = AlertDialog.Builder(activity)
            .setTitle("التحديد (دقيقة:ثانية.ملي)")
            .setView(ScrollView(activity).apply { addView(fields) })
            .setPositiveButton("تطبيق") { _, _ ->
                // Only what was changed is read: the rest keeps its exact frame
                val typed = listOf(from, to, length).mapIndexed { i, field ->
                    field.text.toString().takeIf { it != before[i] }
                }
                val frames = typed.map { it?.let(timebase::parse) }
                val range = typedRange(old, frames[0], frames[1], frames[2], total, timebase.sampleRate / 100L)
                // Another file, or an unreadable box, changes nothing
                if (controller == null || range == null || typed.indices.any { typed[it] != null && frames[it] == null }) {
                    toast("التحديد ده مينفعش")
                } else {
                    selections.set(selections.current.copy(range = range))
                    timeline.reveal(range.start)
                }
            }
            .setNegativeButton("رجوع", null)
        if (had != null) dialog.setNeutralButton("إلغاء التحديد") { _, _ -> selections.clear() }
        dialog.show()
    }

    /** Each says what it would do, and sleeps when there is nothing. */
    private fun showUndoRedo() {
        val document = history
        undoButton.isEnabled = document?.canUndo == true
        redoButton.isEnabled = document?.canRedo == true
        labelControls()
        showMarkerChips()
    }

    // The wave across the screen; the rows under it go two by two when turned
    private val controls = AdaptiveColumns(activity, fullWidth = 1).apply {
        addView(timeline)
        addView(LinearLayout(activity).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            val half = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            addView(undoButton, half)
            addView(Button(activity).apply {
                text = "📜 السجل"
                setOnClickListener { showHistory() }
            }, half)
            addView(redoButton, half)
        })
        addView(LinearLayout(activity).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            val quarter = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            addView(Button(activity).apply {
                text = "⏮"
                setOnClickListener { jumpToMarker(forward = false) }
            }, quarter)
            addView(Button(activity).apply {
                text = "🚩 علامة"
                setOnClickListener { addMarker() }
            }, quarter)
            addView(Button(activity).apply {
                text = "📑 القائمة"
                setOnClickListener { showMarkers() }
            }, quarter)
            addView(Button(activity).apply {
                text = "⏭"
                setOnClickListener { jumpToMarker(forward = true) }
            }, quarter)
        })
        addView(markerRow)
        addView(LinearLayout(activity).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            val third = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            addView(Button(activity).apply {
                text = "تصغير −"
                setOnClickListener { timeline.zoom(0.5f) }
            }, third)
            addView(Button(activity).apply {
                text = "الكل"
                setOnClickListener { timeline.showAll() }
            }, third)
            addView(Button(activity).apply {
                text = "تكبير +"
                setOnClickListener { timeline.zoom(2f) }
            }, third)
            addView(Button(activity).apply {
                val height = this
                text = "ارتفاع ×1"
                // Fingers change it too
                timeline.onAmplitude = { height.text = "ارتفاع ×${"%.0f".format(java.util.Locale.US, it)}" }
                setOnClickListener { timeline.nextAmplitude() }
            }, third)
        })
        addView(LinearLayout(activity).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            val half = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            addView(Button(activity).apply {
                text = "تكبير التحديد"
                setOnClickListener {
                    if (!timeline.zoomToSelection()) {
                        Toast.makeText(activity, "حدد جزء الأول", Toast.LENGTH_SHORT).show()
                    }
                }
            }, half)
            addView(Button(activity).apply {
                decibelButton = this
                text = "عرض dB: لا"
                setOnClickListener { toggleDecibels() }
            }, half)
        })
        addView(seek)
        addView(meter)
        // Fine steps, as the arrow keys give on a computer
        addView(LinearLayout(activity).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            val quarter = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            addView(jumpButton("−10ms") { it.skip(-timebase.framesAt(0.01)) }, quarter)
            addView(jumpButton("−1") { it.skip(-1) }, quarter)
            addView(jumpButton("+1") { it.skip(1) }, quarter)
            addView(jumpButton("+10ms") { it.skip(timebase.framesAt(0.01)) }, quarter)
        })
        // Left to right in every language: these point along the timeline
        addView(LinearLayout(activity).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            val third = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            addView(jumpButton("⏮ البداية") { it.seek(0) }, third)
            addView(jumpButton("−5 ث") { it.skip(-5L * timebase.sampleRate) }, third)
            addView(jumpButton("+5 ث") { it.skip(5L * timebase.sampleRate) }, third)
        })
        addView(LinearLayout(activity).apply {
            val third = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            addView(playButton, third)
            addView(stopButton, third)
            addView(loopButton, third)
        })
        addView(selectionLabel)
        addView(cleanCuts)
        addView(LinearLayout(activity).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            val third = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            addView(Button(activity).apply {
                text = "⇤ Trim البداية"
                setOnClickListener { trim(start = true) }
            }, third)
            addView(Button(activity).apply {
                text = "✂ Crop المحدد"
                setOnClickListener { crop() }
            }, third)
            addView(Button(activity).apply {
                text = "Trim النهاية ⇥"
                setOnClickListener { trim(start = false) }
            }, third)
        })
        addView(LinearLayout(activity).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            val half = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            addView(Button(activity).apply {
                text = "⧉ نسخ المحدد"
                setOnClickListener { copySelection() }
            }, half)
            addView(Button(activity).apply {
                text = "📋 لصق"
                setOnClickListener { paste() }
            }, half)
        })
        addView(LinearLayout(activity).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            val half = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            addView(Button(activity).apply {
                text = "➕ إدراج ملف"
                setOnClickListener { chooseInsert() }
            }, half)
            addView(Button(activity).apply {
                text = "➕ سكوت ثانية"
                setOnClickListener { insertSilence() }
            }, half)
        })
        addView(LinearLayout(activity).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            val half = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            addView(Button(activity).apply {
                text = "🗑 حذف المحدد"
                setOnClickListener { deleteSelection() }
            }, half)
            addView(Button(activity).apply {
                text = "🔇 إسكات المحدد"
                setOnClickListener { silenceSelection() }
            }, half)
        })
        addView(Button(activity).apply {
            text = "🔊 مستوى صوت المحدد (Gain)"
            setOnClickListener { askForGain() }
        })
        addView(LinearLayout(activity).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            val half = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            addView(Button(activity).apply {
                text = "◢ Fade In"
                setOnClickListener { fadeSelection(isIn = true) }
            }, half)
            addView(Button(activity).apply {
                text = "Fade Out ◣"
                setOnClickListener { fadeSelection(isIn = false) }
            }, half)
        })
        addView(Button(activity).apply {
            text = "🔒 فحص الملف الأصلي"
            setOnClickListener { checkOriginals() }
        })
        addView(LinearLayout(activity).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            val third = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            addView(Button(activity).apply {
                text = "تحديد الكل"
                setOnClickListener { if (controller != null) selections.set(selections.current.all(total)) }
            }, third)
            addView(Button(activity).apply {
                text = "السابق"
                setOnClickListener {
                    if (!selections.restore()) Toast.makeText(activity, "مفيش تحديد قبله", Toast.LENGTH_SHORT).show()
                }
            }, third)
            addView(Button(activity).apply {
                text = "عند الصفر"
                setOnClickListener { snapToZero() }
            }, third)
        })
        addView(LinearLayout(activity).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            val third = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            addView(Button(activity).apply {
                text = "[ من هنا"
                setOnClickListener { mark { selections.current.startingAt(it, total) } }
            }, third)
            addView(Button(activity).apply {
                text = "لحد هنا ]"
                setOnClickListener { mark { selections.current.endingAt(it, total) } }
            }, third)
            addView(Button(activity).apply {
                text = "✕ التحديد"
                setOnClickListener {
                    selections.clear()
                }
            }, third)
        })
        addView(Button(activity).apply {
            text = "اختبار التنقل السريع"
            setOnClickListener { testSeeking() }
        })
        addView(seekResult)
        addView(delayLabel)
        addView(LinearLayout(activity).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            val half = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            addView(Button(activity).apply {
                text = "−20"
                setOnClickListener { changeDelay(-20) }
            }, half)
            addView(Button(activity).apply {
                text = "+20"
                setOnClickListener { changeDelay(20) }
            }, half)
        })
    }

    private val preparing = StatusStrip(activity)
    private val loading = LoadingCard(activity)
    private val problem = ProblemStrip(activity)
    /** What is said over the wave: the work going on, and what went wrong. */
    private val notices = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        addView(preparing)
        addView(problem)
    }

    private val toEditor = Button(activity).apply {
        text = "↩ رجوع للمحرر"
        visibility = View.GONE
        setOnClickListener { showMore(false) }
    }

    val panel = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        visibility = View.GONE
        addView(toEditor)
        addView(loading)
        addView(time)
        addView(notices)
        addView(flash)
        addView(controls)
    }

    /* The editor, upright and on its side */

    private val landscape by lazy { editor(upright = false) }
    private val portrait by lazy { editor(upright = true) }

    private fun editor(upright: Boolean): EditorLayout {
        val sign = TransportIcon.Sign.entries.associateBy { it.name }
        fun tool(
            name: String, icon: String, hint: String, ready: () -> Boolean = { true }, removes: Boolean = false,
            active: () -> Boolean = { false }, action: () -> Unit,
        ) = BarTool(sign.getValue(icon), name, hint, ready, active, removes, action)
        val paste = tool("لصق", "PASTE", "يلصق آخر جزء اتنسخ أو اتقص", ready = { clipboard != null }) { paste() }
        val fadeIn = tool("Fade In", "FADE_IN", "الصوت يعلى بالتدريج") { fadeSelection(isIn = true) }
        val fadeOut = tool("Fade Out", "FADE_OUT", "الصوت يوطى بالتدريج") { fadeSelection(isIn = false) }
        val dragSelect = tool(
            "سحب للتحديد", "DRAG_SELECT", "السحب على الموجة يحدد. للتنقل: المسطرة أو إصبعين",
            active = { timeline.dragSelects },
        ) { toggleDragSelects() }
        val presets = tool("جاهز", "PRESETS", "اختصارات جاهزة: مستوى الصوت، البداية والنهاية، نغمة") { showPresets() }
        val editor = EditorLayout(
            activity, upright, time, notices, selectionLabel, undoButton, redoButton, markerRow, timeline,
            playButton, loopButton, seek,
            back = Tool("رجوع", TransportIcon.Sign.BACK) { back() },
            export = Tool("تصدير", TransportIcon.Sign.EXPORT) { toast("التصدير لسه متعملش، جاي في مهمته") },
            more = Tool("المزيد", TransportIcon.Sign.MORE) { showSecondaryTools() },
            compare = HoldTool("الأصل", ready = { versus != null }, press = { startCompare() }, release = { endCompare() }),
            flag = Tool("علامة جديدة", TransportIcon.Sign.FLAG, hold = { showMarkers() }) { addMarker() },
            zoom = listOf(
                Tool("تكبير", TransportIcon.Sign.ZOOM_IN, low = true) { timeline.zoom(2f) },
                Tool("تصغير", TransportIcon.Sign.ZOOM_OUT, low = true) { timeline.zoom(0.5f) },
                Tool("الملف كله", TransportIcon.Sign.ZOOM_ALL, low = true) { timeline.showAll() },
            ),
            fitSelection = Tool("ملاءمة التحديد", TransportIcon.Sign.ZOOM_SELECTION, low = true) { timeline.zoomToSelection() },
            height = Tool("↕") { timeline.nextAmplitude() },
            display = Tool("موجة") { chooseDisplay() },
            transport = listOf(
                Tool("العلامة السابقة", TransportIcon.Sign.PREVIOUS, hold = { controller?.seek(0) }) { jumpToMarker(forward = false) },
                Tool("رجوع 5 ثواني", TransportIcon.Sign.BACK_FIVE) { controller?.skip(-5L * timebase.sampleRate) },
            ),
            afterPlay = listOf(
                Tool("تقديم 5 ثواني", TransportIcon.Sign.FORWARD_FIVE) { controller?.skip(5L * timebase.sampleRate) },
                Tool("العلامة التالية", TransportIcon.Sign.NEXT, hold = { controller?.seek(total) }) { jumpToMarker(forward = true) },
            ),
            // The most used first: they are what shows before any scrolling
            plain = ToolSet(
                pinned = tool("تحديد الكل", "SELECT_ALL", "يحدد الملف كله") {
                    if (controller != null) selections.set(selections.current.all(total))
                },
                groups = listOf(
                    listOf(
                        presets,
                        dragSelect,
                        paste,
                        tool("قص البداية", "TRIM_START", "يشيل كل اللي قبل المؤشر", removes = true) { trim(start = true) },
                        tool("قص النهاية", "TRIM_END", "يشيل كل اللي بعد المؤشر", removes = true) { trim(start = false) },
                    ),
                    listOf(
                        tool("إضافة ملف", "ADD_FILE", "يدخل ملف صوت عند المؤشر", active = { inserting }) { chooseInsert() },
                        tool("إضافة سكوت", "ADD_SILENCE", "يدخل ثانية سكوت عند المؤشر") { insertSilence() },
                    ),
                    listOf(fadeIn, fadeOut),
                ),
            ),
            selecting = ToolSet(
                pinned = tool("إلغاء", "CLOSE", "يلغي التحديد") { selections.clear() },
                groups = listOf(
                    listOf(
                        tool("قص", "CUT", "ينسخ المحدد ويشيله", removes = true) { cutSelection() },
                        tool("نسخ", "COPY", "ينسخ المحدد") { copySelection() },
                        paste,
                        tool("حذف", "DELETE", "يمسح المحدد", removes = true) { deleteSelection() },
                    ),
                    listOf(
                        tool("Crop", "CROP", "يسيب المحدد بس", removes = true) { crop() },
                        tool("إسكات", "SILENCE", "يخلي المحدد سكوت") { silenceSelection() },
                        tool("Gain", "GAIN", "يعلي أو يوطي المحدد") { askForGain() },
                        presets,
                    ),
                    listOf(fadeIn, fadeOut),
                    // Last here: the edits of the selection come first
                    listOf(dragSelect),
                ),
            ),
        )
        // The upright button listens already: both show the same height
        val others = timeline.onAmplitude
        timeline.onAmplitude = {
            others(it)
            editor.showHeight(it)
        }
        editor.showHeight(timeline.amplitude)
        editor.showDisplay(displayName(timeline.display), timeline.display != TimelineDisplay.WAVE)
        return editor
    }

    private fun toggleDragSelects() {
        timeline.dragSelects = !timeline.dragSelects
        shown?.refreshTools()
        if (timeline.dragSelects) toast("اسحب على الموجة للتحديد. للتنقل: المسطرة أو إصبعين")
    }

    private fun displayName(display: TimelineDisplay) = when (display) {
        TimelineDisplay.WAVE -> "موجة"
        TimelineDisplay.SPECTRUM -> "طيف"
        TimelineDisplay.BOTH -> "اتنين"
    }

    private fun showDisplay(display: TimelineDisplay) {
        timeline.display = display
        val changed = display != TimelineDisplay.WAVE
        portrait.showDisplay(displayName(display), changed)
        landscape.showDisplay(displayName(display), changed)
    }

    /** The three views under the button, the one on screen marked, as the menu of an Audacity track. */
    private fun chooseDisplay() {
        val anchor = shown?.displayAnchor ?: return
        val menu = PopupMenu(activity, anchor)
        for (display in TimelineDisplay.entries) {
            val title = when (display) {
                TimelineDisplay.WAVE -> "〰 الموجة"
                TimelineDisplay.SPECTRUM -> "▦ الطيف"
                TimelineDisplay.BOTH -> "◫ الاتنين (اسحب الفاصل)"
            }
            menu.menu.add(0, display.ordinal, display.ordinal, title).isChecked = display == timeline.display
        }
        menu.menu.setGroupCheckable(0, true, true)
        // Checkable only now: mark it again
        menu.menu.findItem(timeline.display.ordinal).isChecked = true
        menu.setOnMenuItemClickListener {
            val display = TimelineDisplay.entries[it.itemId]
            showDisplay(display)
            preferences.edit().putString(DISPLAY_KEY, display.name).apply()
            true
        }
        menu.show()
    }

    private fun nameProject(name: CharSequence) {
        portrait.projectName = name
        landscape.projectName = name
    }

    /* Going back: one layer a press, first the selection, then the file */

    private var backCallback: Any? = null

    /** On Android 13 and later the back gesture is taken only while there is something to close. */
    private fun takeBack(take: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val registered = backCallback as OnBackInvokedCallback?
        if (take && registered == null) {
            val callback = OnBackInvokedCallback { back() }
            activity.onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback)
            backCallback = callback
        } else if (!take && registered != null) {
            activity.onBackInvokedDispatcher.unregisterOnBackInvokedCallback(registered)
            backCallback = null
        }
    }

    /** False when nothing is open, so that back leaves the app as usual. */
    fun back(): Boolean {
        if (panel.visibility != View.VISIBLE) return false
        when {
            more && !turned && loadedSource != null && !checkingSync -> showMore(false)
            selection != null -> selections.clear()
            // Projects are not saved yet: leaving would lose the edits
            history?.isModified == true -> AlertDialog.Builder(activity)
                .setTitle("تقفل الملف؟")
                .setMessage("التعديلات لسه مبتتحفظش، وهتضيع.")
                .setPositiveButton("اقفل") { _, _ -> leave() }
                .setNegativeButton("كمّل شغل", null)
                .show()
            else -> leave()
        }
        return true
    }

    private fun leave() {
        close()
        panel.visibility = View.GONE
        val back = returnTo
        returnTo = null
        back?.invoke()
    }

    /** Where leaving the editor leads, when it was not opened from the home page. */
    private var returnTo: (() -> Unit)? = null

    /** The debug page, hidden while an editor is up. */
    var page: View? = null
    val editorViews: List<View> get() = listOf(portrait.view, landscape.view)
    private var shown: EditorLayout? = null
    private var turned = false

    /** Upright, the debug page was asked for, with everything the editor leaves out. */
    private var more = false

    private fun showMore(show: Boolean) {
        more = show
        arrange()
    }

    /** Picks the layout for how the phone is held. Without a file there is one page. */
    fun arrange() {
        val loaded = loadedSource != null
        val sideways = loaded &&
            activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val wanted = when {
            !loaded -> null
            sideways -> landscape
            more -> null
            else -> portrait
        }
        // The test of synchronisation has nothing to edit: it stays on its page
        toEditor.visibility = if (loaded && wanted == null && !checkingSync) View.VISIBLE else View.GONE
        if (wanted === shown) return
        shown?.detach()
        shown = wanted
        turned = sideways
        // On its side the line stays in the middle; upright, a finger drag still selects
        timeline.centred = sideways
        fitTime(wanted != null)
        wanted?.showTools(selection != null)
        // The other layout's buttons may have been switched meanwhile
        wanted?.refreshTools()
        wanted?.attach()
        page?.visibility = if (wanted == null) View.VISIBLE else View.GONE
        showSystemBars(!sideways)
    }

    /** In an editor the time takes one small line; on the page its full form. */
    private fun fitTime(compact: Boolean) {
        time.maxLines = if (compact) 1 else 2
        // It is tapped to jump to a position: tall enough for a finger
        time.minHeight = if (compact) (32 * activity.resources.displayMetrics.density).toInt() else 0
        time.gravity = android.view.Gravity.CENTER_VERTICAL
        // In a narrow bar it shrinks to fit, never cut
        if (compact) {
            time.setAutoSizeTextTypeUniformWithConfiguration(Type.SMALLEST, Type.TITLE.toInt(), 1, TypedValue.COMPLEX_UNIT_SP)
        } else {
            time.setAutoSizeTextTypeWithDefaults(TextView.AUTO_SIZE_TEXT_TYPE_NONE)
            time.textSize = Type.BODY
        }
        time.textDirection = View.TEXT_DIRECTION_LTR
        if (compact) time.setPadding(0, 0, 0, 0) else time.setPadding(24, 8, 24, 8)
        labelControls()
        // Also while paused, when nothing else would write it again
        showPosition()
    }

    /** A dialog or leaving the app brings the bars back: hide them again. */
    fun hideBarsAgain() {
        if (turned) showSystemBars(false)
    }

    /**
     * The turned editor takes the whole screen, as BandLab does: a swipe from
     * the edge shows the bars for a moment.
     */
    private fun showSystemBars(show: Boolean) {
        val window = activity.window
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bars = window.insetsController ?: return
            if (show) {
                bars.show(WindowInsets.Type.systemBars())
            } else {
                bars.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                bars.hide(WindowInsets.Type.systemBars())
            }
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = if (show) {
                View.SYSTEM_UI_FLAG_VISIBLE
            } else {
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            }
        }
    }

    /** Headphones pulled out: pause rather than surprise everyone from the speaker. */
    private val unplugged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            // Also during a call: it must not come back on the speaker afterwards
            focus.release()
            val current = controller ?: return
            if (current.state.status != PlaybackStatus.PLAYING) return
            current.pause()
            // Back a second: that part was heard while pulling the plug
            current.rewind(timebase.sampleRate.toLong())
            Toast.makeText(context, "السماعة اتفصلت، وقفت التشغيل", Toast.LENGTH_SHORT).show()
        }
    }

    private var listening = false
    private var outputs: OutputWatch? = null

    /** For as long as something is loaded, even behind a call screen. */
    private fun listenForUnplugging(on: Boolean) {
        if (on == listening) return
        listening = on
        if (on) {
            activity.registerReceiver(unplugged, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
            outputs = OutputWatch(activity) {
                output = it
                showDelay()
            }
        } else {
            activity.unregisterReceiver(unplugged)
            outputs?.close()
            outputs = null
        }
    }

    fun onStart() {
        visible = true
        // The line stopped moving while nobody could see it
        controller?.state?.let(::show)
        // Back from elsewhere, where a file may have been moved or deleted
        lookForOriginals()
    }

    /** Screen off or another app in front: the sound carries on. */
    fun onStop() {
        visible = false
        if (controller?.state?.status == PlaybackStatus.PLAYING) AppLog.i("PlayTest", "Playing out of sight")
    }

    /** The buttons of the lock screen, the notification and the headset. */
    private val remote = object : PlaybackService.Commands {
        override fun play() = startPlaying()

        override fun pause() {
            // Paused by hand: nothing may bring it back by itself
            focus.release()
            controller?.pause()
        }

        override fun stop() {
            focus.release()
            controller?.stop()
        }

        override fun skip(seconds: Int) {
            controller?.skip(seconds.toLong() * timebase.sampleRate)
        }

        override fun seekTo(millis: Long) {
            controller?.seek(millis * timebase.sampleRate / 1000)
        }
    }

    private fun report(state: PlaybackState) {
        val now = if (state.status == PlaybackStatus.STOPPED) null else PlaybackService.Now(
            playing = state.status == PlaybackStatus.PLAYING,
            positionMillis = state.position * 1000 / timebase.sampleRate,
            durationMillis = total * 1000 / timebase.sampleRate,
        )
        PlaybackService.update(activity, now)
    }

    /** For the log: whether a change of the phone, or the end of the screen, met edits. */
    fun noteEdits(event: String) {
        if (history?.isModified == true) AppLog.i("Edits", "$event, with unsaved edits")
    }

    fun close() {
        opening?.cancelled = true
        controller?.close()
        controller = null
        loadedSource = null
        more = false
        arrange()
        takeBack(false)
        nameProject("")
        history = null
        heardClips = null
        versus = null
        clipboard = null
        pasted = null
        inserting = false
        // After the player: its thread may still be reading for a moment
        original?.close()
        original = null
        added.values.forEach { it.first.close() }
        added.clear()
        digests.clear()
        lost = null
        addedCount = 0
        preparing.clear()
        problem.clear()
        loading.visibility = View.GONE
        time.visibility = View.VISIBLE
        timeline.show(null)
        PlaybackService.update(activity, null)
        PlaybackService.commands = null
        focus.release()
        listenForUnplugging(false)
    }

    fun onResult(requestCode: Int, resultCode: Int, data: Intent?) {
        val uri = data?.data ?: return
        if (resultCode != Activity.RESULT_OK) return
        if (requestCode == PICK_TO_INSERT) insertFile(uri)
        if (requestCode == PICK_TO_FIND) relink(uri)
        if (requestCode == PICK_FOR_PLAY) openFile(uri)
    }

    /** What is playing goes quiet, for the microphone not to hear it. */
    fun hush() = remote.pause()

    /** [marks] are frames of the file to set markers at. */
    fun openFile(uri: Uri, marks: List<Long> = emptyList(), backTo: (() -> Unit)? = null) {
        close()
        returnTo = backTo
        pendingMarks = marks
        checkingSync = false
        val current = Opening().also { opening = it }
        panel.visibility = View.VISIBLE
        controls.visibility = View.GONE
        // The card has the page to itself until the sound can be heard
        time.visibility = View.GONE
        loading.start { back() }
        thread(name = "open-for-play") { open(uri, current) }
        remember(uri, "الملف الأصلي", current)
        takeBack(true)
        showName(uri, current)
    }

    /** The name of the file without its extension, to head the editor. */
    private fun showName(uri: Uri, owner: Opening) {
        thread(name = "file-name") {
            // A file of the app's own has its name in its address
            val name = if (uri.scheme == "file") uri.lastPathSegment ?: return@thread else try {
                activity.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                    ?.use { if (it.moveToFirst()) it.getString(0) else null }
            } catch (e: Exception) {
                AppLog.e("PlayTest", "No name for the file", e)
                null
            } ?: return@thread
            activity.runOnUiThread {
                if (opening !== owner || owner.cancelled) return@runOnUiThread
                nameProject(name.substringBeforeLast('.'))
                loading.name(name)
            }
        }
    }

    private fun open(uri: Uri, current: Opening) {
        val wav = File.createTempFile("play", ".wav", activity.cacheDir)
        val started = System.nanoTime()
        var handedOut: AudioSource? = null
        var percent = -1

        fun progress(done: Float) {
            val now = (done * 100).toInt()
            if (now == percent) return
            percent = now
            activity.runOnUiThread {
                if (current.cancelled) return@runOnUiThread
                val left = remainingSeconds(now, (System.nanoTime() - started) / 1_000_000)
                if (loadedSource == null) {
                    loading.progress(now, left)
                } else {
                    val line = progressLine("بيجهز باقي الملف", now, left)
                    preparing.busy("$line\nاسمع دلوقتي، والتعديل لما يخلص", now)
                }
            }
        }

        // Seen before? Then its waveform is already on disk
        var key: String? = null
        var cached: PeakData? = null

        fun playable(source: AudioSource) {
            handedOut = source
            AppLog.i("PlayTest", "Playable after ${(System.nanoTime() - started) / 1_000_000} ms")
            activity.runOnUiThread { if (current.cancelled) source.close() else load(source, key, cached) }
        }

        val result = try {
            outcomeOf { activity.contentResolver.openFileDescriptor(uri, "r") ?: error("Cannot open file") }
                .flatMap { file ->
                    key = identify(file)
                    cached = key?.let { peakCache.load(it) }
                    file.use { openAudio(it, wav, { current.cancelled }, ::progress, ::playable) }
                }
        } catch (e: CancellationException) {
            return
        } finally {
            // An open file stays readable, and nothing is left behind in the cache
            wav.delete()
        }
        activity.runOnUiThread {
            if (handedOut != null) {
                // Already playing: only the exact length is new
                if (!current.cancelled) {
                    decodingOver = true
                    decodedWhole = result.fold({ !it.isIncomplete }, { false })
                    completeLength()
                    preparing.note(result.fold({ "" }, { "الملف اتقرا لحد هنا بس: ${it.userMessage()}" }))
                }
                return@runOnUiThread
            }
            result.fold(
                onSuccess = { audio ->
                    if (current.cancelled) {
                        audio.source.close()
                    } else {
                        load(audio.source, key, cached)
                        decodingOver = true
                        decodedWhole = !audio.isIncomplete
                    }
                },
                onFailure = {
                    if (!current.cancelled) loading.fail(it.userMessage()) { pickAudio(PICK_FOR_PLAY) }
                },
            )
        }
    }

    private var loadedSource: AudioSource? = null
    private var pendingMarks: List<Long> = emptyList()

    /** The decoding ended: the estimated length gives way to the real one. */
    private fun completeLength() {
        val source = loadedSource ?: return
        val current = controller ?: return
        val before = total
        total = source.totalFrames
        if (total != before) {
            playhead = newPlayhead().also { it.update(current.state) }
            timeline.setLength(total)
            applyLoop()
            showPosition()
        }
        // Again, when the summary at hand or on its way does not reach the real end
        val have = summary
        if (if (have == null) total > before else have.totalFrames != total) {
            summarise(source, current)
        } else {
            saveSummary()
        }
    }

    private val peakCache by lazy { PeakCache(File(activity.cacheDir, "peaks")) }
    private var peakKey: String? = null
    private var decodedWhole = false
    private var summary: PeakData? = null

    private fun identify(file: ParcelFileDescriptor): String? {
        val modified = outcomeOf { Os.fstat(file.fileDescriptor).st_mtime }.fold({ it }, { 0L })
        // Not closed: the descriptor is still to be read, and belongs to [file]
        return fingerprint(FileInputStream(file.fileDescriptor).channel, modified)
    }

    /** Keeps the summary for next time, once it is known to be of the whole file. */
    private fun saveSummary() {
        if (!decodedWhole) return
        val peaks = summary?.takeIf { it.totalFrames == total } ?: return
        val key = peakKey ?: return
        peakKey = null
        thread(name = "peak-save") { peakCache.save(key, peaks) }
    }

    private fun newPlayhead() =
        Playhead(timebase.sampleRate, total) { delayMillis * timebase.sampleRate / 1000L }

    /** Draws the waveform bit by bit while the sound already plays. */
    private fun summarise(source: AudioSource, owner: PlaybackController) {
        thread(name = "peaks", priority = Thread.MIN_PRIORITY) {
            fun show(peaks: PeakData) = activity.runOnUiThread { if (controller === owner) timeline.peaks = peaks }
            try {
                val started = System.nanoTime()
                extractPeaks(source, { controller !== owner }, onPartial = ::show).fold(
                    onSuccess = {
                        activity.runOnUiThread {
                            if (controller !== owner) return@runOnUiThread
                            timeline.peaks = it
                            summary = it
                            saveSummary()
                        }
                        AppLog.i("Waveform", "Summary in ${(System.nanoTime() - started) / 1_000_000} ms")
                    },
                    onFailure = { failed ->
                        if (controller !== owner) return@fold
                        AppLog.e("Waveform", "Summary failed", failed.cause)
                        activity.runOnUiThread {
                            if (controller !== owner) return@runOnUiThread
                            problem.show(Problem.WAVE, "الموجة ما اترسمتش، والتعديل مستنيها: ${failed.userMessage()}") {
                                loadedSource?.let { again -> summarise(again, owner) }
                            }
                        }
                    },
                )
            } catch (e: CancellationException) {
                // Another file was picked
            }
        }
    }

    private fun load(loaded: AudioSource, key: String?, cached: PeakData?) {
        // Read by the player, the waveform and every edit; closed with the file
        val source = SharedSource(loaded)
        original = source
        history = null
        decodingOver = false
        preparing.clear()
        loading.visibility = View.GONE
        time.visibility = View.VISIBLE
        flash.visibility = if (checkingSync) View.INVISIBLE else View.GONE
        controls.visibility = View.VISIBLE
        val created = present(source.borrowed())
        markFromTheStart(source)
        peakKey = key
        decodedWhole = false
        summary = cached?.takeIf { it.channels == source.format.channels }
        if (summary == null) {
            summarise(loadedSource ?: return, created)
        } else {
            timeline.peaks = summary
            peakKey = null // nothing new to save
            AppLog.i("Waveform", "Summary from the cache")
        }
        listenForUnplugging(true)
        if (visible) startPlaying()
        arrange()
    }

    /** Markers that come with the file: they are there before any edit, and undo nothing. */
    private fun markFromTheStart(source: AudioSource) {
        val marks = pendingMarks.filter { it < source.totalFrames }
        pendingMarks = emptyList()
        if (marks.isEmpty()) return
        val plain = documentOf(source).state
        val marked = marks.foldIndexed(plain) { i, project, at -> project.addMarker(FrameRange(at, at), "وقفة ${i + 1}") }
        history = History(marked, limit = 500)
        heardClips = marked.tracks.single().clips
        timeline.markers = marked.markers
        showUndoRedo()
    }

    /** Puts [source] on the timeline and in a new player, from its start. */
    private fun present(source: AudioSource, edited: Boolean = false): PlaybackController {
        // Another sound: what was compared is gone
        versus = null
        if (!edited) shown?.meter?.reset()
        val old = controller
        controller = null
        old?.close()
        total = source.totalFrames
        timebase = Timebase(source.format.sampleRate)
        loadedSource = source
        playhead = newPlayhead()
        showDelay()
        lateinit var created: PlaybackController
        created = PlaybackController(source, ::openAudioOutput) { state ->
            activity.runOnUiThread { if (controller === created) show(state) }
        }
        controller = created
        PlaybackService.commands = remote
        if (!edited) looping = false
        selections.reset()
        if (edited) timeline.replace(source) else timeline.show(source)
        seekResult.text = ""
        applyLoop()
        show(created.state)
        showUndoRedo()
        return created
    }

    /* Editing: the file is never changed, only the list of what is heard of it */

    private var original: AudioSource? = null
    private var history: History<Project>? = null
    private var decodingOver = false

    /** What the player was last given, to tell an edit of the sound from one of the markers. */
    private var heardClips: List<Clip>? = null

    private fun documentOf(source: AudioSource): History<Project> {
        val format = source.format
        val project = Project("play", format.sampleRate)
            .addSource(ORIGINAL, "original", format.sampleRate, format.channels, source.totalFrames)
            .addTrack("1")
        return History(project.addClip(project.tracks[0].id, project.sources[0].id, 0), limit = 500)
    }

    /** Keeps the selection and drops the rest. */
    private fun crop() {
        val range = cutRange()
        if (range == null) {
            toast("حدد الجزء اللي عايز تسيبه الأول")
            return
        }
        keep(range, "Crop", focus = range)
    }

    /** Drops what is before the playhead, or after it: no selection needed. */
    private fun trim(start: Boolean) {
        val current = controller ?: return
        // Where the line is drawn: what the user saw when tapping
        val position = clean(playhead?.frameAt(System.nanoTime()) ?: current.state.position)
        val shortest = timebase.sampleRate / 100
        if (position < shortest || total - position < shortest) {
            toast("حط المؤشر جوه الملف، عند المكان اللي عايز تقص منه")
            return
        }
        val before = FrameRange(0, position)
        val after = FrameRange(position, total)
        // Undo selects what had been cut off
        keep(if (start) after else before, "Trim", focus = if (start) before else after)
    }

    /** Takes the selection out and closes the gap, as the Delete of Audacity. */
    private fun deleteSelection() {
        val range = cutRange()
        if (range == null) {
            toast("حدد الجزء اللي عايز تحذفه الأول")
            return
        }
        if (range.start <= 0 && range.end >= total) {
            toast("ده الملف كله، سيب منه حاجة")
            return
        }
        val changed = change("حذف", range) { delete(range, tracks.map { it.id }.toSet(), ripple = true) }
        // A second before the join, so that play lets it be heard at once
        if (changed) controller?.seek((range.start - timebase.sampleRate).coerceAtLeast(0))
    }

    /** Copy and delete in one: the first tool of any editor. */
    private fun cutSelection() {
        val range = cutRange()
        if (range == null) {
            toast("حدد الجزء اللي عايز تقصه الأول")
            return
        }
        if (range.start <= 0 && range.end >= total) {
            toast("ده الملف كله، سيب منه حاجة")
            return
        }
        val project = (document() ?: return).state
        val copied = project.copyOf(project.tracks[0].id, range)
        if (!change("قص", range) { delete(range, tracks.map { it.id }.toSet(), ripple = true) }) return
        clipboard = copied
        pasted = null
        labelControls()
        controller?.seek((range.start - timebase.sampleRate).coerceAtLeast(0))
    }

    /** Mutes the selection where it is; it stays selected to be heard or undone. */
    private fun silenceSelection() {
        val range = cutRange()
        if (range == null) {
            toast("حدد الجزء اللي عايز تسكته الأول")
            return
        }
        val chosen = selections.current.copy(range = range)
        if (!change("إسكات", range) { silence(range, tracks.map { it.id }.toSet()) }) return
        selections.set(chosen)
        controller?.seek((range.start - timebase.sampleRate).coerceAtLeast(0))
    }

    private var clipboard: Clipboard? = null

    /** Where the last paste landed: pasting again with it selected repeats it. */
    private var pasted: FrameRange? = null

    private fun copySelection() {
        val range = cutRange()
        if (range == null) {
            toast("حدد الجزء اللي عايز تنسخه الأول")
            return
        }
        val project = (document() ?: return).state
        clipboard = project.copyOf(project.tracks[0].id, range)
        pasted = null
        // Left selected, the paste would only replace it with itself
        selections.clear()
        toast("اتنسخ ${timebase.format(range.length)}. حط المؤشر واضغط لصق")
    }

    private fun paste() {
        val copied = clipboard
        if (copied == null) {
            toast("انسخ جزء الأول")
            return
        }
        put(copied, "لصق")
    }

    /** A second of silence, to leave room or to take a breath. */
    private fun insertSilence() {
        val document = document() ?: return
        val source = document.state.sources.firstOrNull { it.file == ORIGINAL } ?: return
        val length = minOf(timebase.sampleRate.toLong(), source.frames)
        // Marked, so that comparing with the original does not fill it with sound
        val quiet = Clip(0, source.id, FrameRange(0, length), 0, isSilent = true, extras = mapOf(INSERTED_SILENCE_KEY to "true"))
        put(Clipboard(length, listOf(quiet), listOf(source)), "إدراج سكوت")
    }

    /* Another file in the middle of this one */

    /** The inserted files by their name in the project, each already in the shape of the first. */
    private val added = HashMap<String, Pair<AudioSource, PeakData>>()
    private var addedCount = 0
    private var inserting = false
    private var insertAt: Long? = null

    private fun chooseInsert() {
        if (inserting) {
            toast("لسه بيجهز الملف اللي قبله")
            return
        }
        val current = controller ?: return
        if (document() == null) return
        // Where the line is now: it may move while the other file is picked
        insertAt = playhead?.frameAt(System.nanoTime()) ?: current.state.position
        pickAudio(PICK_TO_INSERT)
    }

    private fun insertFile(uri: Uri) {
        val owner = opening ?: return
        remember(uri, "الملف المضاف ${addedCount + 1}", owner)
        val format = original?.format ?: return
        val temp = File.createTempFile("insert", ".wav", activity.cacheDir)
        val file = "media/insert-${++addedCount}"
        inserting = true
        shown?.refreshTools()
        // A way out of its own: the rest of the work stays
        val stopped = AtomicBoolean()
        fun isCancelled() = owner.cancelled || stopped.get()
        val cancel = {
            stopped.set(true)
            inserting = false
            shown?.refreshTools()
            preparing.clear()
            toast("اتلغت الإضافة")
        }
        preparing.busy("بيجهز الملف المضاف…", null, cancel)
        thread(name = "insert") {
            val started = System.nanoTime()
            // Decoding takes most of it, drawing the wave the rest
            val stages = StagedProgress(3f, 1f)
            var percent = -1
            fun progress(stage: Int, done: Float) {
                val now = stages.percent(stage, done)
                if (now == percent) return
                percent = now
                val left = remainingSeconds(now, (System.nanoTime() - started) / 1_000_000)
                activity.runOnUiThread {
                    if (opening === owner && !isCancelled()) {
                        preparing.busy(progressLine("بيجهز الملف المضاف", now, left), now, cancel)
                    }
                }
            }
            var converted: AudioSource? = null
            fun finish(why: String) = activity.runOnUiThread {
                if (opening !== owner || isCancelled()) return@runOnUiThread
                inserting = false
                shown?.refreshTools()
                preparing.clear()
                problem.show(Problem.INSERT, "الملف ما اتضافش: $why") { chooseInsert() }
            }
            try {
                val opened = outcomeOf { activity.contentResolver.openFileDescriptor(uri, "r") ?: error("Cannot open file") }
                    .flatMap { picked -> picked.use { openAudio(it, temp, ::isCancelled, { done -> progress(0, done) }) } }
                opened.fold(
                    onSuccess = { audio ->
                        val source = SharedSource(audio.source.withChannels(format.channels).resampledTo(format.sampleRate))
                        converted = source
                        extractPeaks(source, ::isCancelled, { done -> progress(1, done) }).fold(
                            onSuccess = { peaks ->
                                activity.runOnUiThread {
                                    if (opening !== owner || isCancelled()) {
                                        source.close()
                                        return@runOnUiThread
                                    }
                                    inserting = false
                                    shown?.refreshTools()
                                    preparing.note(if (audio.isIncomplete) "الملف المضاف مش كامل" else "")
                                    added[file] = source to peaks
                                    val length = source.totalFrames
                                    val entry = Source(0, file, "insert", format.sampleRate, format.channels, length)
                                    val clips = listOf(Clip(0, 0, FrameRange(0, length), 0))
                                    put(Clipboard(length, clips, listOf(entry)), "إدراج ملف", insertAt)
                                }
                            },
                            onFailure = {
                                source.close()
                                finish(it.userMessage())
                            },
                        )
                    },
                    onFailure = { finish(it.userMessage()) },
                )
            } catch (e: CancellationException) {
                converted?.close()
            } finally {
                temp.delete()
            }
        }
    }

    /** At [spot] or the playhead, or in the place of the selection. */
    private fun put(copied: Clipboard, label: String, spot: Long? = null) {
        val current = controller ?: return
        val chosen = selection
        val over = if (chosen != null && chosen != pasted) cutRange() else null
        val at = over?.start
            ?: chosen?.end
            ?: clean((spot ?: playhead?.frameAt(System.nanoTime()) ?: current.state.position).coerceIn(0, total))
        val done = change(label, over ?: FrameRange(at, at)) {
            val track = tracks[0].id
            if (over != null) pasteOver(track, over, copied) else paste(track, at, copied)
        }
        if (!done) return
        val landed = FrameRange(at, at + copied.length)
        pasted = landed
        selections.set(selections.current.copy(range = landed))
        controller?.seek((at - timebase.sampleRate).coerceAtLeast(0))
    }

    /** The list of edits, made on the first need. Null while the file is not whole yet. */
    private fun document(): History<Project>? {
        val source = original ?: return null
        // An edit needs the real length and the whole waveform
        if (!decodingOver || summary?.totalFrames != source.totalFrames) {
            toast("استنى لما الملف يخلص تجهيز")
            return null
        }
        return history ?: documentOf(source).also {
            history = it
            heardClips = it.state.tracks.single().clips
        }
    }

    /** The loudest of [range] in dB; null for silence, which has no peak to speak of. */
    private fun peakDecibels(range: FrameRange): Float? {
        val peaks = timeline.peaks ?: return null
        var loudest = 0f
        for (channel in 0 until peaks.channels) {
            val column = peaks.columns(channel, range.start, range.end, 1)
            loudest = maxOf(loudest, column.max[0], -column.min[0])
        }
        return if (loudest > 0f) Samples.toDecibels(loudest) else null
    }

    /* Ready shortcuts */

    private fun showPresets() {
        if (document() == null) return
        val chosen = selection
        val target = if (chosen == null) "على الملف كله" else "على المحدد (${timebase.format(chosen.length)})"
        val sections = PresetGroup.entries.map { group ->
            // The pieces say themselves where they start
            val title = if (group == PresetGroup.CLIPS) group.title else "${group.title} · $target"
            SheetSection(title, Preset.entries.filter { it.group == group }.map { preset ->
                SheetTool(preset.title, detail = preset.detail) { usePreset(preset) }
            })
        }
        val wide = activity.resources.configuration.screenWidthDp >= 600
        showToolSheet(activity, sections, columns = if (wide) 4 else 2)
    }

    /** One step of undo, whatever the preset is made of. */
    private fun usePreset(preset: Preset) {
        val current = controller ?: return
        if (document() == null) return
        val chosen = selection
        val spot = playhead?.frameAt(System.nanoTime()) ?: current.state.position
        var range = presetRange(preset, chosen, spot, total, timebase.sampleRate)
        val source = loadedSource?.takeIf { cleanCuts.isChecked && decodingOver }
        if (source != null && range.length < total) {
            range = source.cleanRange(range, source.format.sampleRate / 100)
        }
        val peak = if (preset.group == PresetGroup.LEVEL) peakDecibels(range) else null
        if (preset.group == PresetGroup.LEVEL) {
            if (peak == null) return toast("ده سكوت، مفيش صوت يتغير")
            if (presetGain(preset, peak) == 0f) return toast("الصوت أصلًا على أعلى حد من غير تشويه")
        }
        val rate = timebase.sampleRate
        val done = change("جاهز: ${preset.title}", range) {
            applyPreset(preset, range, tracks.map { it.id }.toSet(), peak, rate)
        }
        if (!done) return
        if (preset.seconds > 0) {
            // What is left is the piece itself
            selections.clear()
            controller?.seek(0)
        } else {
            if (chosen != null) selections.set(selections.current.copy(range = range))
            controller?.seek((range.start - timebase.sampleRate).coerceAtLeast(0))
        }
    }

    /** Louder or quieter, showing how high the peak will reach before doing it. */
    private fun askForGain() {
        val range = cutRange()
        if (range == null) {
            toast("حدد الجزء اللي عايز تغير صوته الأول")
            return
        }
        val document = document() ?: return
        if (timeline.peaks == null) return
        val peak = peakDecibels(range)

        val label = TextView(activity).apply { gravity = android.view.Gravity.CENTER }
        // Half a decibel a step, from -30 to the most a clip takes
        val bar = SeekBar(activity).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            max = ((MAX_GAIN_DB - GAIN_FROM) * 2).toInt()
            progress = (-GAIN_FROM * 2).toInt()
        }
        fun chosen() = bar.progress / 2f + GAIN_FROM
        fun describe() {
            val after = peak?.plus(chosen())
            label.text = "%+.1f dB".format(Locale.US, chosen()) + when {
                after == null -> ""
                after > 0f -> "\n⚠️ هيحصل تشويه: الذروة هتعدي الحد بـ %.1f dB".format(Locale.US, after)
                else -> "\nالذروة هتبقى %.1f dB".format(Locale.US, after)
            }
        }
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) = describe()
            override fun onStartTrackingTouch(seekBar: SeekBar) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
        })
        describe()
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 0)
            addView(label)
            addView(bar)
            addView(Button(activity).apply {
                text = "أعلى صوت من غير تشويه"
                isEnabled = peak != null
                setOnClickListener {
                    // Down to the step, so that it never goes over
                    bar.progress = floor((-(peak ?: 0f) - GAIN_FROM) * 2).toInt().coerceIn(0, bar.max)
                }
            })
        }
        AlertDialog.Builder(activity)
            .setTitle("مستوى صوت المحدد")
            .setView(ScrollView(activity).apply { addView(content) })
            .setPositiveButton("تطبيق") { _, _ ->
                // Another file may have been opened meanwhile
                if (history !== document) return@setPositiveButton
                val decibels = chosen()
                val kept = selections.current.copy(range = range)
                if (change("Gain %+.1f".format(Locale.US, decibels), range) {
                        gain(range, tracks.map { it.id }.toSet(), decibels)
                    }
                ) {
                    selections.set(kept)
                    controller?.seek((range.start - timebase.sampleRate).coerceAtLeast(0))
                }
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    /** Over the selection; with none, the first or last three seconds. */
    private fun fadeSelection(isIn: Boolean) {
        val usual = minOf(timebase.sampleRate * 3L, total)
        if (usual <= 0) return
        val range = cutRange() ?: if (isIn) FrameRange(0, usual) else FrameRange(total - usual, total)
        val kept = selections.current.copy(range = range)
        if (!change(if (isIn) "Fade In" else "Fade Out", range) { fade(range, tracks.map { it.id }.toSet(), isIn) }) return
        selections.set(kept)
        controller?.seek((range.start - timebase.sampleRate).coerceAtLeast(0))
    }

    /** 10 ms each way is enough to find a crossing and too little to be heard as a moved edge. */
    private fun clean(frame: Long): Long {
        val source = loadedSource?.takeIf { cleanCuts.isChecked && decodingOver } ?: return frame
        return source.nearestZeroCrossing(frame, source.format.sampleRate / 100)
    }

    /** The selection as an edit will take it. */
    private fun cutRange(): FrameRange? {
        val range = selection ?: return null
        val source = loadedSource?.takeIf { cleanCuts.isChecked && decodingOver } ?: return range
        return source.cleanRange(range, source.format.sampleRate / 100)
    }

    private fun keep(range: FrameRange, label: String, focus: FrameRange) {
        // What is left starts anew
        if (change(label, focus) { cropTo(range, tracks.map { it.id }.toSet()) }) controller?.seek(0)
    }

    /** One step that can be undone. False when nothing changed. */
    private fun change(label: String, focus: FrameRange?, how: Project.() -> Project): Boolean {
        val document = document() ?: return false
        val before = document.state
        val length = timebase.format(total)
        val result = document.execute(edit(label, focus = focus) { how().healed() })
        if (result is Outcome.Failure) {
            AppLog.e("Edits", "$label failed", result.error.cause)
            problem.show(Problem.EDIT, "$label ما اتعملش، والملف زي ما هو: ${result.error.userMessage()}")
            return false
        }
        problem.solved(Problem.EDIT)
        if (document.state == before) {
            toast("مفيش حاجة اتغيرت")
            return false
        }
        showEdit()
        // A marker is seen on the wave: nothing to say
        if (document.state.tracks == before.tracks) return true
        val now = timebase.format(total)
        toast(if (now == length) "تم، والطول زي ما هو" else "الطول بقى $now بدل $length")
        return true
    }

    /* Markers and labels */

    /** At the playhead, or over the selection. Playing goes on while the name is typed. */
    private fun addMarker() {
        val current = controller ?: return
        val document = document() ?: return
        val at = (playhead?.frameAt(System.nanoTime()) ?: current.state.position).coerceIn(0, total)
        val range = selection ?: FrameRange(at, at)
        askForName("علامة ${document.state.markers.size + 1}") { name ->
            if (history === document) change("علامة", null) { addMarker(range, name) }
        }
    }

    private fun askForName(usual: String, done: (String) -> Unit) {
        val field = EditText(activity).apply {
            setText(usual)
            setSingleLine()
            setSelectAllOnFocus(true)
        }
        AlertDialog.Builder(activity)
            .setTitle("اسم العلامة")
            .setView(field)
            .setPositiveButton("تمام") { _, _ -> done(field.text.toString().trim().ifEmpty { usual }) }
            .setNegativeButton("إلغاء", null)
            .show()
        field.requestFocus()
    }

    /** To the marker after the playhead, or the one before it. */
    private fun jumpToMarker(forward: Boolean) {
        val current = controller ?: return
        val at = playhead?.frameAt(System.nanoTime()) ?: current.state.position
        // The two ends are stops too
        val starts = (history?.state?.markers?.map { it.range.start }.orEmpty() + 0 + total).distinct().sorted()
        // Back from just after a marker goes past it, or while playing it never leaves
        val target = if (forward) starts.firstOrNull { it > at } else starts.lastOrNull { it < at - timebase.sampleRate / 2 }
        if (target != null) jump(target)
    }

    private fun describe(marker: Marker): String {
        val range = marker.range
        val time = timebase.format(range.start) + if (range.isEmpty) "" else " ← ${timebase.format(range.end)}"
        return "$time  ${marker.name}"
    }

    private fun showMarkers() {
        val document = history
        val markers = document?.state?.markers.orEmpty()
        if (document == null || markers.isEmpty()) {
            toast("لسه مفيش علامات")
            return
        }
        AlertDialog.Builder(activity)
            .setTitle("العلامات")
            .setItems(markers.map(::describe).toTypedArray()) { _, index ->
                if (history === document) showMarker(document, markers[index])
            }
            .setNeutralButton("نسخ القائمة") { _, _ ->
                val text = markers.joinToString("\n", transform = ::describe)
                activity.getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("markers", text))
                toast("اتنسخت")
            }
            .setNegativeButton("إغلاق", null)
            .show()
    }

    private fun showMarker(document: History<Project>, marker: Marker) {
        AlertDialog.Builder(activity)
            .setTitle(describe(marker))
            .setItems(arrayOf("روح لها", "غيّر الاسم", "احذفها")) { _, choice ->
                if (history !== document) return@setItems
                when (choice) {
                    0 -> goTo(marker)
                    1 -> askForName(marker.name) { name ->
                        if (history === document) change("اسم علامة", null) { renameMarker(marker.id, name) }
                    }
                    else -> change("حذف علامة", null) { removeMarker(marker.id) }
                }
            }
            .show()
    }

    /* Proof that the files are only read: what was in them when they were opened */

    private class Digest(val name: String, val value: String)

    private val digests = LinkedHashMap<Uri, Digest>()

    private fun digestOf(uri: Uri, isCancelled: () -> Boolean): String? = try {
        activity.contentResolver.openInputStream(uri)?.use { contentDigest(it, isCancelled) }
    } catch (e: Exception) {
        AppLog.e("Original", "Cannot read for the digest", e)
        null
    }

    private fun remember(uri: Uri, name: String, owner: Opening) {
        thread(name = "digest", priority = Thread.MIN_PRIORITY) {
            val value = digestOf(uri) { owner.cancelled } ?: return@thread
            activity.runOnUiThread {
                // The first one stays: it is from before any edit
                if (opening === owner && !owner.cancelled) digests.getOrPut(uri) { Digest(name, value) }
            }
        }
    }

    /* An original that is gone: the work goes on, and the user is told */

    /** The remembered file that can no longer be opened. */
    private var lost: Uri? = null

    /** Only opens each file, which is quick; what is in it is another question. */
    private fun lookForOriginals() {
        val owner = opening ?: return
        val files = digests.keys.toList()
        if (files.isEmpty()) return
        thread(name = "originals") {
            val gone = files.firstOrNull { uri ->
                outcomeOf { activity.contentResolver.openFileDescriptor(uri, "r")?.close() ?: error("Cannot open") } is Outcome.Failure
            }
            activity.runOnUiThread {
                if (opening !== owner || owner.cancelled) return@runOnUiThread
                if (gone == null) {
                    lost = null
                    problem.solved(Problem.ORIGINAL)
                } else {
                    tellLost(gone)
                }
            }
        }
    }

    private fun tellLost(uri: Uri) {
        val name = digests[uri]?.name ?: return
        lost = uri
        AppLog.i("Original", "$name: cannot be opened any more")
        problem.show(
            Problem.ORIGINAL,
            "$name مش موجود (اتمسح أو اتنقل؟). تقدر تكمّل دلوقتي من اللي اتقرا، بس متمسحش حاجة تانية",
            label = "دوّر عليه",
        ) { pickAudio(PICK_TO_FIND) }
    }

    /** Takes [uri] for the lost file only when it holds the very same bytes. */
    private fun relink(uri: Uri) {
        val owner = opening ?: return
        val missing = lost ?: return
        val wanted = digests[missing] ?: return
        preparing.busy("بيتأكد إنه نفس الملف…", null)
        thread(name = "relink") {
            val found = digestOf(uri) { owner.cancelled }
            activity.runOnUiThread {
                if (opening !== owner || owner.cancelled) return@runOnUiThread
                preparing.clear()
                if (found == wanted.value) {
                    digests.remove(missing)
                    digests[uri] = wanted
                    lost = null
                    toast("لقيناه: ${wanted.name}")
                    lookForOriginals()
                } else {
                    problem.show(Problem.ORIGINAL, "ده ملف تاني، مش ${wanted.name}", label = "دوّر تاني") {
                        pickAudio(PICK_TO_FIND)
                    }
                }
            }
        }
    }

    private fun checkOriginals() {
        val owner = opening
        val before = digests.toMap()
        if (owner == null || before.isEmpty()) {
            toast("لسه بيقرا الملف، جرّب كمان شوية")
            return
        }
        val stopped = AtomicBoolean()
        val cancel = {
            stopped.set(true)
            preparing.clear()
        }
        thread(name = "digest-check") {
            val lines = before.entries.mapIndexed { i, (uri, digest) ->
                activity.runOnUiThread {
                    if (opening === owner && !stopped.get()) {
                        preparing.busy("بيفحص ملف ${i + 1} من ${before.size}…", i * 100 / before.size, cancel)
                    }
                }
                val now = digestOf(uri) { owner.cancelled || stopped.get() }
                val verdict = when (now) {
                    digest.value -> "✅ زي ما هو"
                    null -> "⚠️ مش قادر أقراه (اتمسح أو اتنقل؟)"
                    else -> "❌ اتغير من برّه التطبيق"
                }
                AppLog.i("Original", "${digest.name}: $verdict ${digest.value.take(16)}")
                "${digest.name}: $verdict\nبصمة: ${digest.value.take(16)}"
            }
            activity.runOnUiThread {
                if (owner.cancelled || stopped.get()) return@runOnUiThread
                preparing.clear()
                AlertDialog.Builder(activity)
                    .setTitle("فحص الملف الأصلي")
                    .setMessage(lines.joinToString("\n\n"))
                    .setPositiveButton("تمام", null)
                    .show()
            }
        }
    }

    /** Every step so far. Picking one goes there; the later ones stay until a new edit. */
    private fun showHistory() {
        val document = history
        if (document == null || document.labels.isEmpty()) {
            toast("لسه معملتش أي تعديل")
            return
        }
        val steps = listOf("الملف الأصلي") + document.labels.mapIndexed { index, label -> "${index + 1}. $label" }
        AlertDialog.Builder(activity)
            .setTitle("سجل التعديلات — تراجع ${document.undoCount}، إعادة ${document.redoCount}")
            .setSingleChoiceItems(steps.toTypedArray(), document.position) { dialog, step ->
                dialog.dismiss()
                // Another file may have been opened meanwhile
                if (history !== document || step == document.position) return@setSingleChoiceItems
                document.jumpTo(step)
                showEdit()
            }
            .setNegativeButton("إغلاق", null)
            .show()
    }

    private fun undo(redo: Boolean) {
        val document = history
        if (document == null || !(if (redo) document.canRedo else document.canUndo)) {
            toast(if (redo) "مفيش حاجة تتعاد" else "مفيش حاجة تتراجع")
            return
        }
        val focus = if (redo) document.redoFocus else document.undoFocus
        // The editor's buttons are signs: say what was taken back, as Audacity's menu does
        val name = if (redo) document.redoLabel else document.undoLabel
        if (redo) document.redo() else document.undo()
        val left = if (redo) document.redoCount else document.undoCount
        if (shown != null) toast("${if (redo) "إعادة" else "تراجع"}: $name — فاضل $left")
        pasted = null
        showEdit()
        // Back to the place of the edit; what was undone is selected again
        if (focus == null) return
        val from = focus.start.coerceIn(0, total)
        val to = focus.end.coerceIn(from, total)
        if (!redo && to > from) selections.set(selections.current.copy(range = FrameRange(from, to)))
        controller?.seek((from - timebase.sampleRate).coerceAtLeast(0))
    }

    private fun showEdit() {
        val source = original ?: return
        val whole = summary ?: return
        val project = history?.state ?: return
        val clips = project.tracks.single().clips
        val files = project.sources.associate { it.id to it.file }
        fun other(clip: Clip) = added[files[clip.sourceId]]
        // The untouched file needs no list
        val untouched = clips.size == 1 && !clips[0].isSilent && !clips[0].isFaded && clips[0].gainDb == 0f && files[clips[0].sourceId] == ORIGINAL && clips[0].position == 0L && clips[0].range == FrameRange(0, source.totalFrames)
        timeline.markers = project.markers
        // Markers alone leave the sound, and so the player, as they were
        if (clips == heardClips) {
            showUndoRedo()
            return
        }
        endCompare()
        heardClips = clips
        // An edit must not stop the listening, nor lose the place
        val old = controller ?: return
        val playing = old.state.status == PlaybackStatus.PLAYING
        val position = playhead?.frameAt(System.nanoTime()) ?: old.state.position
        fun arranged(list: List<Clip>) = ClipsSource(source.format, list) { other(it)?.first ?: source }
        val plain = clips.map { it.unprocessed() }
        val switch = if (clips.isProcessed()) SwitchSource(arranged(clips), arranged(plain)) else null
        val heard = if (untouched) source.borrowed() else switch ?: arranged(clips)
        val player = present(heard, edited = true)
        player.seek(position.coerceIn(0, total))
        if (playing) startPlaying()
        timeline.cuts = clips.drop(1).map { it.position }
        timeline.markers = project.markers
        val peaks = if (untouched) whole else whole.arranged(clips) { other(it)?.second ?: whole }
        timeline.peaks = peaks
        versus = switch?.let { Versus(it, peaks) { whole.arranged(plain) { clip -> other(clip)?.second ?: whole } } }
        shown?.refreshTools()
    }

    /* Before and after, for as long as a finger holds the button */

    private class Versus(val source: SwitchSource, val edited: PeakData, plain: () -> PeakData) {
        /** Made the first time it is asked for. */
        val plain by lazy(plain)
        /** Where to go back to, when holding the button started the playing. */
        var returnTo: Long? = null
    }

    private var versus: Versus? = null

    private fun startCompare() {
        val compared = versus
        val current = controller
        if (compared == null || current == null) {
            toast("مفيش حاجة تتقارن: جرّب بعد Gain أو Fade أو إسكات أو اختصار")
            return
        }
        compared.source.useOther = true
        timeline.peaks = compared.plain
        if (current.state.status != PlaybackStatus.PLAYING) {
            val spot = playhead?.frameAt(System.nanoTime()) ?: current.state.position
            compared.returnTo = spot
            // From afresh: what was waiting to be heard is the edited sound
            current.seek(spot)
            startPlaying()
        }
    }

    private fun endCompare() {
        val compared = versus ?: return
        if (!compared.source.useOther) return
        compared.source.useOther = false
        timeline.peaks = compared.edited
        val spot = compared.returnTo ?: return
        compared.returnTo = null
        controller?.pause()
        controller?.seek(spot)
    }

    private fun toast(text: String) = Toast.makeText(activity, text, Toast.LENGTH_SHORT).show()

    private var showRemaining = false

    /**
     * Where the sound is, large and in the colour of the line, then how long it
     * is, or how much is left, as a long press picks.
     */
    private fun writeTime(position: Long) {
        val now = timebase.format(position)
        val rest = if (showRemaining) {
            "  −${timebase.format((total - position).coerceAtLeast(0))}"
        } else {
            " / ${timebase.format(total)}"
        }
        val text = SpannableStringBuilder(now).append(rest)
        val over = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        text.setSpan(ForegroundColorSpan(Palette.ACCENT), 0, now.length, over)
        text.setSpan(StyleSpan(Typeface.BOLD), 0, now.length, over)
        text.setSpan(RelativeSizeSpan(1.15f), 0, now.length, over)
        text.setSpan(RelativeSizeSpan(0.85f), now.length, text.length, over)
        if (shown == null) text.append("\nعينة $position — دوس للانتقال")
        time.text = text
    }

    private fun show(state: PlaybackState) {
        val playing = state.status == PlaybackStatus.PLAYING
        labelControls()
        panel.keepScreenOn = playing
        when (state.status) {
            PlaybackStatus.PLAYING -> if (!focus.acquire()) controller?.pause()
            PlaybackStatus.PAUSED -> if (!focus.isInterrupted) focus.release()
            PlaybackStatus.STOPPED -> focus.release()
        }
        val decibels = Samples.toDecibels(state.peak).coerceIn(METER_FLOOR_DB, 0f)
        meter.progress = ((1 - decibels / METER_FLOOR_DB) * 100).toInt()
        playhead?.update(state)
        report(state)
        val error = state.error
        if (error != null) {
            AppLog.e("PlayTest", "Playback failed", error.cause)
            problem.show(Problem.PLAYBACK, "الصوت وقف: ${error.userMessage()}") { startPlaying() }
        } else if (playing) {
            problem.solved(Problem.PLAYBACK)
        }
        showPosition()
        if (playing && !ticking) {
            ticking = true
            Choreographer.getInstance().postFrameCallback(tick)
        }
    }

    /**
     * The meter of the editor reads the summary of the sound where the line is,
     * not what was last sent out: so it moves with what is heard, in both
     * channels, and with every edit.
     */
    private fun showLevel(position: Long) {
        val meter = shown?.meter ?: return
        val peaks = timeline.peaks
        // A thirtieth of a second, about one step of the eye
        val end = minOf(position + timebase.sampleRate / 30, total)
        if (controller?.state?.status != PlaybackStatus.PLAYING || peaks == null || end <= position) {
            meter.show(FloatArray(0))
            return
        }
        meter.show(FloatArray(peaks.channels) { channel ->
            val column = peaks.columns(channel, position, end, 1)
            maxOf(column.max[0], -column.min[0])
        })
    }

    private fun showPosition() {
        if (dragging) return
        val position = playhead?.frameAt(System.nanoTime()) ?: return
        showLevel(position)
        // Lit for the first moment of every second
        if (checkingSync) {
            val lit = controller?.state?.status == PlaybackStatus.PLAYING &&
                position % timebase.sampleRate < timebase.sampleRate / 8
            flash.visibility = if (lit) View.VISIBLE else View.INVISIBLE
        }
        // On its side the bar is short: the time alone, on one line
        // A finger on the wave says where the readout is, not the sound under it
        if (timeline.isScrubbing) return
        writeTime(position)
        timeline.playhead = position
        seek.progress = if (total > 0) (position * seek.max / total).toInt() else 0
    }
}
