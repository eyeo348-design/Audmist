package com.audmist.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.audmist.core.AppLog
import com.audmist.core.fold
import com.audmist.core.format
import com.audmist.core.outcomeOf
import java.io.File
import java.text.DateFormat
import java.util.Date
import kotlin.concurrent.thread

class LogsActivity : Activity() {
    private lateinit var text: TextView
    private lateinit var scroll: ScrollView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        text = TextView(this).apply {
            textSize = Type.CAPTION
            typeface = android.graphics.Typeface.MONOSPACE
            textDirection = View.TEXT_DIRECTION_LTR
            setTextIsSelectable(true)
            setPadding(24, 24, 24, 24)
        }
        scroll = ScrollView(this).apply { addView(text) }

        val firstRow = LinearLayout(this).apply {
            addView(button("تحديث") { refresh() })
            addView(button("مسح") { AppLog.buffer.clear(); refresh() })
            addView(button("رجوع") { finish() })
        }
        val secondRow = LinearLayout(this).apply {
            addView(button("نسخ") { copyText(this@LogsActivity.text.text.toString()) })
            addView(button("مشاركة") { shareText(this@LogsActivity.text.text.toString()) })
            addView(button("الأعطال") { chooseSavedCrash() })
            // Debug builds only: lets us try the crash screen
            if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
                addView(button("Crash") { throw IllegalStateException("Test crash") })
            }
        }

        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            // Reports are read from the left, also on a phone set to Arabic
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            // Side by side when the phone is turned, to leave the log its height
            addView(AdaptiveColumns(context).apply {
                addView(firstRow)
                addView(secondRow)
            })
            addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        })
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        val entries = AppLog.buffer.snapshot()
        text.text = if (entries.isEmpty()) "لا توجد أحداث" else entries.joinToString("\n") { it.format() }
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
    }

    /** Reports saved on disk, including ones from before a restart. */
    private fun chooseSavedCrash() {
        thread(name = "crash-list") {
            val dates = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.MEDIUM)
            val files = crashStore(this).all()
            val names = files.map { dates.format(Date(it.lastModified())) }.toTypedArray()
            runOnUiThread { showSavedCrashes(files, names) }
        }
    }

    private fun showSavedCrashes(files: List<File>, names: Array<String>) {
        if (isFinishing || isDestroyed) return
        if (files.isEmpty()) {
            Toast.makeText(this, "لا توجد أعطال محفوظة", Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("الأعطال المحفوظة")
            .setItems(names) { _, index -> open(files[index]) }
            .show()
    }

    private fun open(report: File) {
        thread(name = "crash-read") {
            val content = outcomeOf { report.readText() }
                .fold(onSuccess = { it }, onFailure = { "تعذر قراءة التقرير" })
            runOnUiThread {
                text.text = content
                scroll.post { scroll.fullScroll(View.FOCUS_UP) }
            }
        }
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
    }
}
