package com.audmist.ui

import android.app.Activity
import android.graphics.Typeface
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Runs in its own process, so it survives the crash of the main one. */
class CrashActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val report = TextView(this).apply {
            text = intent.getStringExtra(EXTRA_REPORT) ?: "No report"
            textSize = 12f
            typeface = Typeface.MONOSPACE
            textDirection = View.TEXT_DIRECTION_LTR
            setTextIsSelectable(true)
            setPadding(24, 24, 24, 24)
        }
        val title = TextView(this).apply {
            text = "حصل خطأ وقفل التطبيق"
            textSize = 20f
            setPadding(24, 24, 24, 24)
        }
        val close = Button(this).apply {
            text = "إغلاق"
            setOnClickListener { finishAndRemoveTask() }
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
            addView(title)
            addView(
                ScrollView(context).apply { addView(report) },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f),
            )
            addView(close)
        })
    }

    companion object {
        const val EXTRA_REPORT = "report"
    }
}
