package com.audmist.app

import android.content.Context
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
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
private const val TRANSPORT_COLOR = 0xFF101218.toInt()
private const val REMOVES_COLOR = 0xFFFF8A80.toInt()
private const val SELECTING_COLOR = 0xFF16294A.toInt()
private const val SIGN_COLOR = 0xFFE8E8E8.toInt()

/** A button of this layout: what it says and does. */
class Tool(
    val label: String,
    /** A button of the transport shows this instead of its label. */
    val sign: TransportIcon.Sign? = null,
    /** What a long press does, when it does something. */
    val hold: (() -> Unit)? = null,
    /** Last, so that a plain tool is its label and what it does. */
    val action: () -> Unit,
)

/** A tool of the bottom bar: a sign over its name, and what a long press explains. */
class BarTool(
    val sign: TransportIcon.Sign,
    val name: String,
    val hint: String,
    /** Faint while it has nothing to work with; a tap still says why. */
    val ready: () -> Boolean = { true },
    /** On while what it started is still going, or what it switched is still on. */
    val active: () -> Boolean = { false },
    /** What takes sound away is marked. */
    val removes: Boolean = false,
    val action: () -> Unit,
)

/**
 * Behind whatever is on, the same everywhere: a pill in the colour of the
 * playhead, as Audacity holds its button down.
 */
fun activeMark(density: Float) = GradientDrawable().apply {
    cornerRadius = 12 * density
    setColor(0x40FFC400)
    setStroke((1.5f * density).toInt(), 0xFFFFC400.toInt())
}

/**
 * What the bottom bar offers at one moment: [pinned] never scrolls away, the
 * [groups] after it do, with a line between a group and the next.
 */
class ToolSet(val pinned: BarTool, val groups: List<List<BarTool>>)

/**
 * The editor, made once for a phone held [upright] and once for one on its
 * side, with the same tools. Upright, everything is stacked: the bar, the wave,
 * then the tools down to the transport under the thumb. On its side the wave
 * has the width, with the zoom in a column beside it.
 *
 * The views that hold a state (the wave, the time, play, undo) are not made
 * twice: they are borrowed from the debug page and given back.
 */
class EditorLayout(
    private val context: Context,
    private val upright: Boolean,
    private val time: View,
    private val preparing: View,
    private val selectionLabel: View,
    private val undo: View,
    private val redo: View,
    private val markers: View,
    private val wave: View,
    private val play: View,
    private val loop: View,
    /** The bar under the wave that moves along the file; only used upright. */
    private val seek: View,
    back: Tool,
    export: Tool,
    /** Opens the sheet of everything else. */
    more: Tool,
    flag: Tool,
    /** Down the side of the wave, or in a row under it: how much of the sound is on screen. */
    private val zoom: List<Tool>,
    fitSelection: Tool,
    height: Tool,
    display: Tool,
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
    private val seekSlot = FrameLayout(context)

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

    private val toolbar = LinearLayout(context).apply {
        setBackgroundColor(BAR_COLOR)
        gravity = Gravity.CENTER_VERTICAL
        addView(pinned, LinearLayout.LayoutParams(dp(64), WRAP))
        addView(divider())
        addView(scroll, share(1f))
    }

    private val displayButton = button(display)
    private var displayBackground: Drawable? = null

    /** Where the menu of views opens. */
    val displayAnchor: View get() = displayButton

    /** The button says what is on the screen now. */
    fun showDisplay(name: String, changed: Boolean) {
        displayButton.text = "$name ▾"
        // Marked while it is not the usual wave
        if (displayBackground == null) displayBackground = displayButton.background
        displayButton.background = if (changed) activeMark(density) else displayBackground
    }

    private val zoomButtons = zoom.map { button(it) } + fitButton + heightButton + displayButton

    val view: View = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        // The order of time, whatever the language of the phone
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        visibility = View.GONE

        val name = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), 0, dp(8), 0)
            addView(title)
            addView(timeSlot)
        }
        // Not built yet: shown faint, in the place it will have
        val exportButton = button(export).apply { alpha = 0.45f }

        // Read from the right, as Arabic is: back first
        val top = LinearLayout(context).apply {
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = Gravity.CENTER_VERTICAL
        }
        addView(top, LinearLayout.LayoutParams(MATCH, WRAP))

        if (upright) {
            top.addView(button(back), LinearLayout.LayoutParams(dp(48), WRAP))
            top.addView(name, share(1f))
            top.addView(exportButton, LinearLayout.LayoutParams(dp(48), WRAP))
            top.addView(button(more), LinearLayout.LayoutParams(dp(48), WRAP))

            addView(row(View.LAYOUT_DIRECTION_RTL).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(selectionSlot, share(6f))
                addView(preparingSlot, share(1f))
            })
            addView(markerSlot, LinearLayout.LayoutParams(MATCH, WRAP))
            addView(waveSlot, LinearLayout.LayoutParams(MATCH, 0, 1f))
            addView(seekSlot, LinearLayout.LayoutParams(MATCH, WRAP))
            // One row for what changes the sound's history and how much of it shows
            addView(row().apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(undoSlot, share(1f))
                addView(redoSlot, share(1f))
                addView(divider())
                for (one in zoomButtons) addView(one, share(1f))
            })
            addView(toolbar, LinearLayout.LayoutParams(MATCH, WRAP))
            // The transport is a bar of its own at the very foot, under the thumb
            addView(row().apply {
                setBackgroundColor(TRANSPORT_COLOR)
                gravity = Gravity.CENTER_VERTICAL
                // Room for the floating LOG button, and as much again: play stays in the middle
                setPadding(dp(48), dp(4), dp(48), dp(4))
                addView(loopSlot, share(1f))
                for (tool in transport) addView(button(tool), share(1f))
                addView(playSlot, LinearLayout.LayoutParams(dp(64), WRAP))
                for (tool in afterPlay + flag) addView(button(tool), share(1f))
            })
        } else {
            top.addView(button(back), LinearLayout.LayoutParams(dp(52), WRAP))
            top.addView(name, share(3.4f))
            top.addView(preparingSlot, share(0.7f))
            top.addView(selectionSlot, share(1.8f))
            top.addView(redoSlot, share(1.2f))
            top.addView(undoSlot, share(1.2f))
            top.addView(exportButton, share(1f))
            top.addView(button(more), LinearLayout.LayoutParams(dp(48), WRAP))

            addView(markerSlot, LinearLayout.LayoutParams(MATCH, WRAP))
            // Zoom and fit beside the wave, under the right thumb, as few pixels wide as will do
            addView(LinearLayout(context).apply {
                isBaselineAligned = false
                addView(waveSlot, LinearLayout.LayoutParams(0, MATCH, 1f))
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setBackgroundColor(BAR_COLOR)
                    // They share the height of the wave, whatever it is
                    for (one in zoomButtons) {
                        one.minimumHeight = 0
                        addView(one, LinearLayout.LayoutParams(MATCH, 0, 1f))
                    }
                }, LinearLayout.LayoutParams(dp(56), MATCH))
            }, LinearLayout.LayoutParams(MATCH, 0, 1f))
            // One bar under the wave: the transport stays, the tools scroll beside it
            addView(row().apply {
                setBackgroundColor(BAR_COLOR)
                gravity = Gravity.CENTER_VERTICAL
                // The floating LOG button sits in this corner
                setPadding(0, 0, dp(48), 0)
                addView(loopSlot, LinearLayout.LayoutParams(dp(40), WRAP))
                for (tool in transport) addView(button(tool), LinearLayout.LayoutParams(dp(40), WRAP))
                addView(playSlot, LinearLayout.LayoutParams(dp(52), WRAP))
                for (tool in afterPlay + flag) addView(button(tool), LinearLayout.LayoutParams(dp(40), WRAP))
                addView(divider())
                addView(toolbar, share(1f))
            })
        }
    }

    private fun row(direction: Int = View.LAYOUT_DIRECTION_LTR) = LinearLayout(context).apply {
        layoutDirection = direction
        isBaselineAligned = false
    }

    /** Puts every borrowed view back where it was taken from. */
    private val returns = ArrayList<() -> Unit>()

    fun attach() {
        if (returns.isNotEmpty()) return
        // A height of its own: the text inside sizes itself to it
        borrow(time, timeSlot, dp(32))
        borrow(preparing, preparingSlot)
        borrow(selectionLabel, selectionSlot, dp(32))
        borrow(undo, undoSlot)
        borrow(redo, redoSlot)
        borrow(markers, markerSlot)
        borrow(wave, waveSlot, MATCH)
        // Round, and the largest thing on the bar
        val size = dp(if (upright) 56 else 44)
        borrow(play, playSlot, size, size)
        borrow(loop, loopSlot)
        if (upright) borrow(seek, seekSlot)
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
        onBar.clear()
        // In the colour of the playhead: it says which mode the bar is in
        pinned.addView(barButton(set.pinned, ACCENT_COLOR))
        tools.removeAllViews()
        for ((index, group) in set.groups.withIndex()) {
            if (index > 0) tools.addView(divider())
            // They share the width when it is enough, and scroll when it is not
            for (tool in group) tools.addView(barButton(tool), LinearLayout.LayoutParams(WRAP, WRAP, 1f))
        }
        // Which set the bar holds is seen from across the room: blue is the selection's
        toolbar.setBackgroundColor(if (hasSelection) SELECTING_COLOR else BAR_COLOR)
        refreshTools()
        val place = scrolled[hasSelection] ?: 0
        scroll.post { scroll.scrollTo(place, 0) }
    }

    /** The pill while [on], else what shows that a finger is down. */
    private fun mark(view: View, on: Boolean) {
        view.isSelected = on
        if (on) {
            view.background = activeMark(density)
        } else {
            val ripple = TypedValue()
            context.theme.resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)
            view.setBackgroundResource(ripple.resourceId)
        }
    }

    private val onBar = ArrayList<Pair<BarTool, View>>()

    /** For what became possible, or stopped being, without the bar changing. */
    fun refreshTools() {
        for ((tool, view) in onBar) {
            view.alpha = if (tool.ready()) 1f else 0.4f
            mark(view, tool.active())
        }
    }

    private fun barButton(tool: BarTool, color: Int = if (tool.removes) REMOVES_COLOR else SIGN_COLOR) =
        TextView(context).apply {
            text = tool.name
            textSize = 11f
            setTextColor(color)
            maxLines = 1
            gravity = Gravity.CENTER
            setCompoundDrawablesWithIntrinsicBounds(null, TransportIcon(tool.sign, color, density), null, null)
            compoundDrawablePadding = dp(2)
            minWidth = dp(56)
            minHeight = dp(52)
            setPadding(dp(6), dp(4), dp(6), dp(2))
            mark(this, false)
            isClickable = true
            isFocusable = true
            tooltipText = tool.hint
            setOnClickListener { tool.action() }
            onBar += tool to this
        }

    private fun divider() = View(context).apply {
        setBackgroundColor(DIVIDER_COLOR)
        layoutParams = LinearLayout.LayoutParams(dp(1), dp(32)).apply {
            gravity = Gravity.CENTER_VERTICAL
            setMargins(dp(4), 0, dp(4), 0)
        }
    }

    private fun borrow(child: View, into: FrameLayout, height: Int = WRAP, width: Int = MATCH) {
        val home = child.parent as ViewGroup
        val index = home.indexOfChild(child)
        val params = child.layoutParams
        home.removeView(child)
        into.addView(child, FrameLayout.LayoutParams(width, height, Gravity.CENTER))
        returns += {
            into.removeView(child)
            home.addView(child, index, params)
        }
    }

    private fun share(weight: Float) = LinearLayout.LayoutParams(0, WRAP, weight)

    private fun button(tool: Tool) = Button(context).apply {
        val sign = tool.sign
        if (sign == null) {
            text = tool.label
        } else {
            foreground = TransportIcon(sign, SIGN_COLOR, density)
            contentDescription = tool.label
            tooltipText = tool.label
            val ripple = TypedValue()
            context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, ripple, true)
            setBackgroundResource(ripple.resourceId)
        }
        tool.hold?.let { hold ->
            setOnLongClickListener {
                hold()
                true
            }
        }
        textSize = 12f
        isAllCaps = false
        minWidth = 0
        minimumWidth = 0
        minHeight = 0
        minimumHeight = dp(if (tool.sign == null) 40 else 48)
        setPadding(dp(4), 0, dp(4), 0)
        setOnClickListener { tool.action() }
    }
}
