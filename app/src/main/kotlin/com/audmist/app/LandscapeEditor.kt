package com.audmist.app

import android.content.Context
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

/** A button of this layout: what it says and does. */
class Tool(val label: String, val action: () -> Unit)

/**
 * The editor for a phone on its side, made for it instead of squeezing the
 * upright page: the wave takes the screen, the tools for what is selected run
 * down the side, and the transport lies along the bottom.
 *
 * The views that hold a state (the wave, the time, play, undo) are not made
 * twice: they are borrowed from the upright page and given back.
 */
class LandscapeEditor(
    private val context: Context,
    private val time: View,
    private val preparing: View,
    private val selectionLabel: View,
    private val undo: View,
    private val redo: View,
    private val markers: View,
    private val wave: View,
    private val play: View,
    private val loop: View,
    back: Tool,
    export: Tool,
    history: Tool,
    transport: List<Tool>,
    afterPlay: List<Tool>,
    private val plain: List<Tool>,
    private val selecting: List<Tool>,
) {
    private val density = context.resources.displayMetrics.density
    private fun dp(value: Int) = (value * density).toInt()

    private val title = TextView(context).apply {
        textSize = 15f
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.MIDDLE
        textDirection = View.TEXT_DIRECTION_FIRST_STRONG
    }

    var projectName: CharSequence
        get() = title.text
        set(value) {
            title.text = value
        }

    private val timeSlot = FrameLayout(context)
    private val preparingSlot = FrameLayout(context)
    private val selectionSlot = FrameLayout(context)
    private val undoSlot = FrameLayout(context)
    private val redoSlot = FrameLayout(context)
    private val markerSlot = FrameLayout(context)
    private val waveSlot = FrameLayout(context)
    private val playSlot = FrameLayout(context)
    private val loopSlot = FrameLayout(context)

    private val rail = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private var railFor: Boolean? = null

    val view: View = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        // The order of time, whatever the language of the phone
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        visibility = View.GONE

        // Read from the right, as Arabic is: back first, export last
        addView(LinearLayout(context).apply {
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER_VERTICAL
            addView(button(back), LinearLayout.LayoutParams(dp(52), WRAP))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(8), 0, dp(8), 0)
                addView(title)
                addView(timeSlot)
            }, share(2.4f))
            addView(preparingSlot, share(1f))
            addView(selectionSlot, share(2f))
            addView(redoSlot, share(1.2f))
            addView(undoSlot, share(1.2f))
            addView(button(history), share(1f))
            // Not built yet: shown faint, in the place it will have
            addView(button(export).apply { alpha = 0.45f }, share(1f))
        }, LinearLayout.LayoutParams(MATCH, WRAP))

        addView(LinearLayout(context).apply {
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(markerSlot, LinearLayout.LayoutParams(MATCH, WRAP))
                addView(waveSlot, LinearLayout.LayoutParams(MATCH, 0, 1f))
            }, LinearLayout.LayoutParams(0, MATCH, 1f))
            addView(ScrollView(context).apply { addView(rail) }, LinearLayout.LayoutParams(dp(104), MATCH))
        }, LinearLayout.LayoutParams(MATCH, 0, 1f))

        addView(LinearLayout(context).apply {
            // The floating LOG button sits in this corner
            setPadding(0, 0, dp(48), 0)
            for (tool in transport) addView(button(tool), share(1f))
            addView(playSlot, share(1.6f))
            addView(loopSlot, share(1.6f))
            for (tool in afterPlay) addView(button(tool), share(1f))
        }, LinearLayout.LayoutParams(MATCH, WRAP))
    }

    /** Puts every borrowed view back where it was taken from. */
    private val returns = ArrayList<() -> Unit>()

    fun attach() {
        if (returns.isNotEmpty()) return
        borrow(time, timeSlot)
        borrow(preparing, preparingSlot)
        borrow(selectionLabel, selectionSlot)
        borrow(undo, undoSlot)
        borrow(redo, redoSlot)
        borrow(markers, markerSlot)
        borrow(wave, waveSlot, MATCH)
        borrow(play, playSlot)
        borrow(loop, loopSlot)
        view.visibility = View.VISIBLE
    }

    fun detach() {
        view.visibility = View.GONE
        // Last taken, first returned: the places are counted as they were
        for (back in returns.asReversed()) back()
        returns.clear()
    }

    /** Only the tools that can act on what there is now. */
    fun showTools(hasSelection: Boolean) {
        if (railFor == hasSelection) return
        railFor = hasSelection
        rail.removeAllViews()
        for (tool in if (hasSelection) selecting else plain) {
            rail.addView(button(tool), LinearLayout.LayoutParams(MATCH, WRAP))
        }
    }

    private fun borrow(child: View, into: FrameLayout, height: Int = WRAP) {
        val home = child.parent as ViewGroup
        val index = home.indexOfChild(child)
        val params = child.layoutParams
        home.removeView(child)
        into.addView(child, FrameLayout.LayoutParams(MATCH, height))
        returns += {
            into.removeView(child)
            home.addView(child, index, params)
        }
    }

    private fun share(weight: Float) = LinearLayout.LayoutParams(0, WRAP, weight)

    private fun button(tool: Tool) = Button(context).apply {
        text = tool.label
        textSize = 12f
        isAllCaps = false
        minWidth = 0
        minimumWidth = 0
        setPadding(dp(4), 0, dp(4), 0)
        setOnClickListener { tool.action() }
    }
}
