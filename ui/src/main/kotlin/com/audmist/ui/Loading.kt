package com.audmist.ui

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView

private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

private fun Context.bar() = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
    max = 100
    // Fills from the left, as the wave does
    layoutDirection = View.LAYOUT_DIRECTION_LTR
}

private fun ProgressBar.show(percent: Int?) {
    isIndeterminate = percent == null
    if (percent != null) progress = percent
}

/**
 * The wait before a file can be heard: its name, how far it is, how long is left,
 * and a way out. A file that cannot be opened says why, here, and offers another.
 */
class LoadingCard(context: Context) : LinearLayout(context) {
    private val density = resources.displayMetrics.density
    private fun dp(value: Int) = (value * density).toInt()

    private fun words(size: Float, color: Int) = TextView(context).apply {
        textSize = size
        setTextColor(color)
        gravity = Gravity.CENTER
        setPadding(0, dp(4), 0, dp(4))
    }

    private val title = words(Type.TITLE, Palette.TEXT).apply { typeface = Type.STRONG }
    private val name = words(Type.BODY, Palette.TEXT_DIM).apply { maxLines = 2 }
    private val bar = context.bar()
    private val detail = words(Type.BODY, Palette.TEXT_DIM)
    private val button = Button(context).apply { isAllCaps = false }

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dp(32), dp(48), dp(32), dp(24))
        addView(title, LayoutParams(MATCH, WRAP))
        addView(name, LayoutParams(MATCH, WRAP))
        addView(bar, LayoutParams(MATCH, WRAP))
        addView(detail, LayoutParams(MATCH, WRAP))
        addView(button, LayoutParams(WRAP, WRAP))
        visibility = View.GONE
    }

    fun start(cancel: () -> Unit) {
        title.text = "بيفتح الملف"
        title.setTextColor(Palette.TEXT)
        name.text = ""
        bar.visibility = View.VISIBLE
        bar.show(null)
        detail.text = "بيقرا الملف…"
        offer("إلغاء", cancel)
        visibility = View.VISIBLE
    }

    fun name(file: CharSequence) {
        name.text = file
    }

    /** [left] is in seconds, null while it cannot be told. */
    fun progress(percent: Int, left: Int?) {
        bar.show(percent)
        detail.text = "بيفك الترميز $percent%" + if (left == null) "" else " · باقي حوالي $left ث"
    }

    fun fail(why: String, another: () -> Unit) {
        title.text = "الملف ما اتفتحش"
        title.setTextColor(Palette.REMOVES)
        bar.visibility = View.GONE
        detail.text = why
        offer("اختار ملف تاني", another)
        visibility = View.VISIBLE
    }

    private fun offer(label: String, action: () -> Unit) {
        button.text = label
        button.setOnClickListener { action() }
    }
}

/**
 * Work that goes on while the editor is usable, in a small plate over the wave
 * so that nothing moves: what it is and how far. A note about how it ended stays
 * until tapped.
 */
class StatusStrip(context: Context) : LinearLayout(context) {
    private val density = resources.displayMetrics.density
    private fun dp(value: Int) = (value * density).toInt()

    private val words = TextView(context).apply {
        textSize = Type.CAPTION
        setTextColor(Palette.TEXT)
        gravity = Gravity.CENTER
    }
    private val bar = context.bar()

    init {
        orientation = VERTICAL
        setPadding(dp(12), dp(6), dp(12), dp(4))
        background = GradientDrawable().apply {
            cornerRadius = 8 * density
            setColor(Palette.shade(0xD8))
        }
        addView(words, LayoutParams(MATCH, WRAP))
        addView(bar, LayoutParams(MATCH, WRAP))
        clear()
    }

    /** [percent] is null when it cannot be counted. */
    fun busy(text: String, percent: Int?) {
        words.text = text
        bar.visibility = View.VISIBLE
        bar.show(percent)
        setOnClickListener(null)
        isClickable = false
        visibility = View.VISIBLE
    }

    fun note(text: String) {
        if (text.isEmpty()) return clear()
        words.text = "$text  ✕"
        bar.visibility = View.GONE
        setOnClickListener { clear() }
        visibility = View.VISIBLE
    }

    fun clear() {
        words.text = ""
        visibility = View.GONE
    }
}
