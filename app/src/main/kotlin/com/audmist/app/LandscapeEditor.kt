package com.audmist.app

import android.content.Context
import android.text.SpannableString
import android.text.Spanned
import android.text.TextUtils
import android.text.style.RelativeSizeSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Locale

private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
private const val BAR_COLOR = 0xFF17191F.toInt()
private const val DIVIDER_COLOR = 0x33FFFFFF
private const val ACCENT_COLOR = 0xFFFFC400.toInt()

/** A button of this layout: what it says and does. */
class Tool(val label: String, val action: () -> Unit)

/** A tool of the bottom bar: a sign over its name, and what a long press explains. */
class BarTool(val icon: String, val name: String, val hint: String, val action: () -> Unit)

/**
 * What the bottom bar offers at one moment: [pinned] never scrolls away, the
 * [groups] after it do, with a line between a group and the next.
 */
class ToolSet(val pinned: BarTool, val groups: List<List<BarTool>>)

/**
 * The editor for a phone on its side, made for it instead of squeezing the
 * upright page: the wave has the whole width of the screen, with the tools for
 * what is selected in a strip under it and the transport along the bottom.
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
    /** Down the side of the wave: how much of the sound is on screen. */
    private val zoom: List<Tool>,
    fitSelection: Tool,
    height: Tool,
    transport: List<Tool>,
    afterPlay: List<Tool>,
    private val plain: ToolSet,
    private val selecting: ToolSet,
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

    private val pinned = FrameLayout(context)
    private val tools = LinearLayout(context).apply { isBaselineAligned = false }
    private val scroll = HorizontalScrollView(context).apply {
        isFillViewport = true
        // A faded edge says there is more to scroll to
        isHorizontalFadingEdgeEnabled = true
        setFadingEdgeLength(dp(32))
        addView(tools)
    }
    private var toolsFor: Boolean? = null

    /** How far each set was scrolled, to find it as it was left. */
    private val scrolled = HashMap<Boolean, Int>()

    private val fitButton = button(fitSelection)
    private val heightButton = button(height)

    fun showHeight(times: Float) {
        heightButton.text = "↕ ×${"%.0f".format(Locale.US, times)}"
    }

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
            }, share(3.4f))
            addView(preparingSlot, share(0.7f))
            addView(selectionSlot, share(1.8f))
            addView(redoSlot, share(1.2f))
            addView(undoSlot, share(1.2f))
            addView(button(history), share(1f))
            // Not built yet: shown faint, in the place it will have
            addView(button(export).apply { alpha = 0.45f }, share(1f))
        }, LinearLayout.LayoutParams(MATCH, WRAP))

        addView(markerSlot, LinearLayout.LayoutParams(MATCH, WRAP))
        // Zoom and fit beside the wave, under the right thumb, as few pixels wide as will do
        addView(LinearLayout(context).apply {
            isBaselineAligned = false
            addView(waveSlot, LinearLayout.LayoutParams(0, MATCH, 1f))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(BAR_COLOR)
                // They share the height of the wave, whatever it is
                for (one in zoom.map { button(it) } + fitButton + heightButton) {
                    one.minimumHeight = 0
                    addView(one, LinearLayout.LayoutParams(MATCH, 0, 1f))
                }
            }, LinearLayout.LayoutParams(dp(56), MATCH))
        }, LinearLayout.LayoutParams(MATCH, 0, 1f))
        addView(LinearLayout(context).apply {
            setBackgroundColor(BAR_COLOR)
            gravity = Gravity.CENTER_VERTICAL
            addView(pinned, LinearLayout.LayoutParams(dp(72), WRAP))
            addView(divider())
            addView(scroll, share(1f))
        }, LinearLayout.LayoutParams(MATCH, WRAP))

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
        // Faint with nothing to fit
        fitButton.isEnabled = hasSelection
        fitButton.alpha = if (hasSelection) 1f else 0.4f
        if (toolsFor == hasSelection) return
        toolsFor?.let { scrolled[it] = scroll.scrollX }
        toolsFor = hasSelection
        val set = if (hasSelection) selecting else plain
        pinned.removeAllViews()
        // In the colour of the playhead: it says which mode the bar is in
        pinned.addView(barButton(set.pinned).apply { setTextColor(ACCENT_COLOR) })
        tools.removeAllViews()
        for ((index, group) in set.groups.withIndex()) {
            if (index > 0) tools.addView(divider())
            // They share the width when it is enough, and scroll when it is not
            for (tool in group) tools.addView(barButton(tool), LinearLayout.LayoutParams(WRAP, WRAP, 1f))
        }
        val place = scrolled[hasSelection] ?: 0
        scroll.post { scroll.scrollTo(place, 0) }
    }

    private fun barButton(tool: BarTool) = TextView(context).apply {
        text = SpannableString("${tool.icon}\n${tool.name}").apply {
            setSpan(RelativeSizeSpan(1.5f), 0, tool.icon.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        textSize = 11f
        gravity = Gravity.CENTER
        minWidth = dp(64)
        minHeight = dp(52)
        setPadding(dp(6), dp(2), dp(6), dp(2))
        val ripple = TypedValue()
        context.theme.resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)
        setBackgroundResource(ripple.resourceId)
        isClickable = true
        isFocusable = true
        tooltipText = tool.hint
        setOnClickListener { tool.action() }
    }

    private fun divider() = View(context).apply {
        setBackgroundColor(DIVIDER_COLOR)
        layoutParams = LinearLayout.LayoutParams(dp(1), dp(32)).apply {
            gravity = Gravity.CENTER_VERTICAL
            setMargins(dp(4), 0, dp(4), 0)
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
        minHeight = 0
        minimumHeight = dp(40)
        setPadding(dp(4), 0, dp(4), 0)
        setOnClickListener { tool.action() }
    }
}
