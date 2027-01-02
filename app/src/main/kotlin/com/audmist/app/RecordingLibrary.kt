package com.audmist.app

import android.app.Activity
import android.app.AlertDialog
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import com.audmist.audio.PlaybackFocus
import com.audmist.audio.recordingHeader
import com.audmist.core.AppLog
import com.audmist.core.RecordingHeader
import com.audmist.core.RecordingOrder
import com.audmist.core.SavedRecording
import com.audmist.core.Timebase
import com.audmist.core.arranged
import com.audmist.core.cleanName
import com.audmist.core.dayText
import com.audmist.core.sizeText
import com.audmist.ui.Palette
import com.audmist.ui.Type
import java.io.File
import java.io.IOException
import java.time.ZoneId

private const val PROGRESS_MILLIS = 100L
private const val SEARCH_FROM = 6

/**
 * All the recordings, as the library of BandLab: touch one to hear it where it
 * is, rename it, delete it or take it to the editor; hold one to pick several.
 */
class RecordingLibrary(
    private val activity: Activity,
    private val player: PlayTest,
    private val record: RecordScreen,
) {
    private val files = RecordingFiles(activity)
    private val preferences = activity.getSharedPreferences("recording", Activity.MODE_PRIVATE)
    private val density = activity.resources.displayMetrics.density
    private fun dp(value: Int) = (value * density).toInt()

    private var order = RecordingOrder.entries.firstOrNull { it.name == preferences.getString("order", null) }
        ?: RecordingOrder.NEWEST
    private var headers = HashMap<String, RecordingHeader?>()
    /** The one whose controls are out. */
    private var opened: String? = null
    private val picked = LinkedHashSet<String>()

    private var media: MediaPlayer? = null
    private var playing: File? = null
    private var seek: SeekBar? = null
    private var position: TextView? = null
    private var playButton: Button? = null
    private val focus = PlaybackFocus(activity, pause = { pausePlaying() }, resume = { resumePlaying() })

    /** The way in, on the home page. */
    val button = Button(activity).apply {
        text = "تسجيلاتي"
        setOnClickListener { open() }
    }

    private val summary = TextView(activity).apply {
        textSize = Type.CAPTION
        setTextColor(Palette.TEXT_DIM)
    }
    private val sort = small("") { chooseOrder() }
    private val search = EditText(activity).apply {
        hint = "دوّر باسم التسجيل"
        textSize = Type.BODY
        isSingleLine = true
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = showList()
        })
    }
    private val deletePicked = small("امسح المحدد") { askToDelete(picked.map { File(files.folder, it) }) }
    private val cancelPicking = small("إلغاء") {
        picked.clear()
        showList()
    }
    private val list = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL }

    /** The whole screen, over the others. */
    val view = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        visibility = View.GONE
        setBackgroundColor(Palette.BACKGROUND)
        isClickable = true
        addView(LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Palette.SURFACE)
            addView(Button(activity).apply {
                contentDescription = "رجوع"
                foreground = TransportIcon(TransportIcon.Sign.BACK, Palette.TEXT, density)
                background = null
                setOnClickListener { back() }
            }, LinearLayout.LayoutParams(dp(52), dp(48)))
            addView(TextView(activity).apply {
                text = "التسجيلات"
                textSize = Type.TITLE
                typeface = Type.STRONG
                setPadding(dp(8), 0, dp(8), 0)
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(sort)
        })
        addView(LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(4), dp(8), dp(4))
            addView(summary, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(deletePicked)
            addView(cancelPicking)
        })
        addView(search)
        addView(ScrollView(activity).apply {
            // Room under the last one for the floating LOG button
            clipToPadding = false
            setPadding(0, 0, 0, dp(48))
            addView(list)
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
    }

    private var backCallback: Any? = null

    fun open() {
        player.hush()
        headers.clear()
        opened = null
        picked.clear()
        search.setText("")
        view.visibility = View.VISIBLE
        showList()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val callback = OnBackInvokedCallback { back() }
            activity.onBackInvokedDispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback)
            backCallback = callback
        }
    }

    private fun hide() {
        stopPlaying()
        view.visibility = View.GONE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            (backCallback as OnBackInvokedCallback?)?.let { activity.onBackInvokedDispatcher.unregisterOnBackInvokedCallback(it) }
            backCallback = null
        }
        record.reload()
    }

    /** False when this screen is not the one shown. */
    fun back(): Boolean {
        if (view.visibility != View.VISIBLE) return false
        if (picked.isEmpty()) {
            hide()
        } else {
            picked.clear()
            showList()
        }
        return true
    }

    fun onStop() = stopPlaying()

    private fun small(label: String, action: () -> Unit) = Button(activity).apply {
        text = label
        textSize = Type.BODY
        isAllCaps = false
        minWidth = 0
        minimumWidth = 0
        setPadding(dp(8), 0, dp(8), 0)
        setOnClickListener { action() }
    }

    private fun header(file: File) = headers.getOrPut(file.name) { recordingHeader(file) }

    private fun showList() {
        val all = files.all()
        val byName = all.associateBy { it.nameWithoutExtension }
        val shown = arranged(
            all.map { SavedRecording(it.nameWithoutExtension, it.lastModified(), it.length(), header(it)?.millis) },
            order,
            search.text.toString(),
        )
        // A player or a pick of one that is not there any more
        picked.retainAll(all.map { it.name }.toSet())
        if (playing?.exists() == false) stopPlaying()
        seek = null
        position = null
        playButton = null

        sort.text = "${order.label} ▾"
        summary.text = if (picked.isEmpty()) {
            if (all.isEmpty()) "الفاضي ${sizeText(activity.filesDir.usableSpace)}" else "${all.size} تسجيل · ${sizeText(all.sumOf { it.length() })} · الفاضي ${sizeText(activity.filesDir.usableSpace)}" +
                if (RecordingSession.take == null) "" else "\nفي تسجيل شغال دلوقتي: هيظهر لما ينتهي"
        } else {
            "محدد ${picked.size} · ${sizeText(picked.sumOf { File(files.folder, it).length() })}"
        }
        for (button in listOf(deletePicked, cancelPicking)) button.visibility = if (picked.isEmpty()) View.GONE else View.VISIBLE
        search.visibility = if (all.size >= SEARCH_FROM) View.VISIBLE else View.GONE

        list.removeAllViews()
        if (shown.isEmpty()) {
            list.addView(TextView(activity).apply {
                text = if (all.isEmpty()) "لسه مفيش تسجيلات" else "مفيش تسجيل بالاسم ده"
                textSize = Type.BODY
                setTextColor(Palette.TEXT_DIM)
                gravity = Gravity.CENTER
                setPadding(dp(16), dp(48), dp(16), dp(16))
            })
        }
        for (recording in shown) byName[recording.name]?.let { list.addView(row(it, recording)) }
    }

    private fun row(file: File, recording: SavedRecording) = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(10), dp(16), dp(10))
        val out = opened == file.name && picked.isEmpty()
        setBackgroundColor(
            when {
                file.name in picked -> Palette.SELECTING
                out -> Palette.SURFACE
                else -> Palette.BACKGROUND
            },
        )
        minimumHeight = dp(56)
        addView(TextView(activity).apply {
            text = (if (file.name in picked) "✓ " else "") + recording.name
            textSize = Type.BODY
            typeface = Type.STRONG
            maxLines = if (out) 3 else 1
            ellipsize = TextUtils.TruncateAt.MIDDLE
        })
        val header = header(file)
        addView(TextView(activity).apply {
            text = listOfNotNull(
                dayText(recording.modified, System.currentTimeMillis(), ZoneId.systemDefault()),
                header?.let { clock(it.millis) } ?: "مش مقروء",
                sizeText(recording.bytes),
                "اتقطع واسترجعناه".takeIf { files.journal.read(file.name) != null },
            ).joinToString(" · ")
            textSize = Type.CAPTION
            setTextColor(Palette.TEXT_DIM)
        })
        if (out) controls(file, header, this)
        setOnClickListener {
            if (picked.isNotEmpty()) {
                toggle(file)
            } else {
                stopPlaying()
                opened = if (opened == file.name) null else file.name
                showList()
            }
        }
        setOnLongClickListener {
            stopPlaying()
            toggle(file)
            true
        }
    }

    private fun toggle(file: File) {
        if (!picked.remove(file.name)) picked += file.name
        showList()
    }

    private fun controls(file: File, header: RecordingHeader?, row: LinearLayout) {
        val length = header?.millis?.toInt() ?: 0
        if (header != null) {
            row.addView(TextView(activity).apply {
                text = "\u2066${header.format.sampleRate} Hz · ${if (header.format.channels == 2) "Stereo" else "Mono"} · ${header.bits}-bit\u2069"
                textSize = Type.CAPTION
                setTextColor(Palette.TEXT_DIM)
            })
        }
        val bar = SeekBar(activity).apply {
            // Time runs to the right
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            max = length
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    if (playing != file) prepare(file)
                    media?.seekTo(value)
                    showProgress(value)
                }
                override fun onStartTrackingTouch(bar: SeekBar) {}
                override fun onStopTrackingTouch(bar: SeekBar) {}
            })
        }
        val at = TextView(activity).apply {
            textSize = Type.CAPTION
            textDirection = View.TEXT_DIRECTION_LTR
            gravity = Gravity.CENTER
            text = "${clock(0)} / ${clock(length.toLong())}"
        }
        seek = bar
        position = at
        row.addView(bar)
        row.addView(at)
        row.addView(LinearLayout(activity).apply {
            gravity = Gravity.CENTER
            val even = LinearLayout.LayoutParams(0, dp(48), 1f)
            val play = small("اسمع") { playOrPause(file) }
            playButton = play
            addView(play, even)
            addView(small("تعديل") { edit(file) }, even)
            addView(small("تسمية") { askName(file) }, even)
            addView(small("مسح") { askToDelete(listOf(file)) }, even)
        })
    }

    private fun clock(millis: Long) = Timebase(1_000).format(millis).substringBeforeLast('.')

    /* Hearing one where it is */

    private fun prepare(file: File): Boolean {
        stopPlaying()
        val made = MediaPlayer()
        return try {
            made.setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build(),
            )
            made.setDataSource(file.path)
            made.prepare()
            made.setOnCompletionListener {
                focus.release()
                playButton?.text = "اسمع"
                showProgress(0)
            }
            media = made
            playing = file
            true
        } catch (e: IOException) {
            refused(made, e)
        } catch (e: IllegalStateException) {
            refused(made, e)
        }
    }

    private fun refused(made: MediaPlayer, e: Exception): Boolean {
        made.release()
        AppLog.e("Library", "Could not play", e)
        summary.text = "الموبايل مقدرش يشغّل الملف هنا: دوس «تعديل» واسمعه في المحرر"
        return false
    }

    private fun playOrPause(file: File) {
        if (playing != file && !prepare(file)) return
        val current = media ?: return
        if (current.isPlaying) {
            pausePlaying()
            focus.release()
        } else if (focus.acquire()) {
            resumePlaying()
        }
    }

    private fun pausePlaying() {
        media?.takeIf { it.isPlaying }?.pause()
        playButton?.text = "اسمع"
    }

    private fun resumePlaying() {
        val current = media ?: return
        current.start()
        playButton?.text = "وقّف"
        view.removeCallbacks(progress)
        view.post(progress)
    }

    private fun stopPlaying() {
        view.removeCallbacks(progress)
        media?.release()
        media = null
        playing = null
        focus.release()
        playButton?.text = "اسمع"
    }

    private val progress = object : Runnable {
        override fun run() {
            val current = media?.takeIf { it.isPlaying } ?: return
            showProgress(current.currentPosition)
            view.postDelayed(this, PROGRESS_MILLIS)
        }
    }

    private fun showProgress(millis: Int) {
        val bar = seek ?: return
        bar.progress = millis
        position?.text = "${clock(millis.toLong())} / ${clock(bar.max.toLong())}"
    }

    /* What is done to one */

    private fun edit(file: File) {
        stopPlaying()
        files.settle(file)
        val marks = files.marks(file)
        hide()
        record.hide()
        player.openFile(Uri.fromFile(file), marks)
    }

    private fun askName(file: File) {
        stopPlaying()
        val field = EditText(activity).apply {
            setText(file.nameWithoutExtension)
            isSingleLine = true
            selectAll()
        }
        AlertDialog.Builder(activity)
            .setTitle("اسم التسجيل")
            .setView(field)
            .setPositiveButton("حفظ") { _, _ -> rename(file, field.text.toString()) }
            .setNegativeButton("إلغاء", null)
            .show()
        field.requestFocus()
    }

    private fun rename(file: File, typed: String) {
        val name = cleanName(typed)
        if (name == file.nameWithoutExtension) return
        val renamed = name?.let { files.rename(file, it) }
        if (renamed != null) {
            headers.remove(file.name)
            opened = renamed.name
        }
        showList()
        if (renamed == null) summary.text = if (name == null) "الاسم فاضي" else "فيه تسجيل بالاسم ده، أو الموبايل رفض التسمية"
    }

    private fun askToDelete(which: List<File>) {
        stopPlaying()
        val one = which.singleOrNull()
        AlertDialog.Builder(activity)
            .setTitle(if (one != null) "تمسح التسجيل؟" else "تمسح ${which.size} تسجيلات؟")
            .setMessage((if (one != null) "${one.nameWithoutExtension}\n" else "") + "المسح نهائي")
            .setPositiveButton("امسح") { _, _ ->
                for (file in which) files.delete(file)
                picked.clear()
                showList()
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun chooseOrder() {
        val menu = PopupMenu(activity, sort)
        for ((i, choice) in RecordingOrder.entries.withIndex()) menu.menu.add(0, i, i, choice.label)
        menu.setOnMenuItemClickListener {
            order = RecordingOrder.entries[it.itemId]
            preferences.edit().putString("order", order.name).apply()
            showList()
            true
        }
        menu.show()
    }
}
