package com.audmist.app

import com.audmist.ui.LevelMeterView
import com.audmist.ui.Type
import com.audmist.ui.Palette
import android.annotation.SuppressLint
import android.content.Context
import android.view.MotionEvent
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
import android.widget.ScrollView
import android.widget.TextView
import java.util.Locale

private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

/** A button of this layout: what it says and does. */
class Tool(
    val label: String,
    /** Shown instead of the label, which stays as its name. */
    val sign: TransportIcon.Sign? = null,
    /** In the row of the zoom, which leaves the height to the wave. */
    val low: Boolean = false,
    /** What a long press does, when it does something. */
    val hold: (() -> Unit)? = null,
    /** Last, so that a plain tool is its label and what it does. */
    val action: () -> Unit,
)

/** A button that does something only for as long as a finger is on it. */
class HoldTool(val label: String, val ready: () -> Boolean, val press: () -> Unit, val release: () -> Unit)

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
    setColor(Palette.ACCENT_TINT)
    setStroke((1.5f * density).toInt(), Palette.ACCENT)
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
    private val flag: Tool,
    /** Held to hear the sound before it was worked on. */
    private val compare: HoldTool,
    /** Down the side of the wave, or in a row under it: how much of the sound is on screen. */
    private val zoom: List<Tool>,
    fitSelection: Tool,
    height: Tool,
    display: Tool,
    private val transport: List<Tool>,
    private val afterPlay: List<Tool>,
    private val plain: ToolSet,
    private val selecting: ToolSet,
) {
    private val density = context.resources.displayMetrics.density
    private fun dp(value: Int) = (value * density).toInt()

    /** A screen narrower than 360dp either way: what has another way in makes room for the wave. */
    private val tiny = context.resources.configuration.smallestScreenWidthDp < 360

    private val title = TextView(context).apply {
        textSize = Type.TITLE
        typeface = Type.STRONG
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
    /** Over the wave, under the ruler: it comes and goes without moving anything. */
    private val preparingSlot = FrameLayout(context).apply { elevation = 4 * context.resources.displayMetrics.density }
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

    /** Each layout has its own: only the one on screen is fed. */
    val meter = LevelMeterView(context)
    private val compareButton = holdButton(compare)
    private val fitButton = button(fitSelection)
    private val heightButton = button(height)

    fun showHeight(times: Float) {
        heightButton.text = "↕ ×${"%.0f".format(Locale.US, times)}"
    }

    private val toolbar = LinearLayout(context).apply {
        setBackgroundColor(Palette.SURFACE)
        gravity = Gravity.CENTER_VERTICAL
        addView(pinned, LinearLayout.LayoutParams(dp(64), WRAP))
        addView(divider())
        addView(scroll, share(1f))
    }

    private val displayButton = button(display)

    /** Where the menu of views opens. */
    val displayAnchor: View get() = displayButton

    /** The button says what is on the screen now. */
    fun showDisplay(name: String, changed: Boolean) {
        displayButton.text = "$name ▾"
        // Marked while it is not the usual wave
        mark(displayButton, changed)
    }

    private val zoomButtons = zoom.map { button(it) } + fitButton + heightButton + displayButton

    init {
        waveSlot.addView(preparingSlot, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.TOP).apply {
            setMargins(dp(if (tiny) 8 else 24), dp(if (tiny) 4 else 56), dp(if (tiny) 8 else 24), 0)
        })
    }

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
                addView(compareButton, LinearLayout.LayoutParams(dp(64), WRAP))
            })
            addView(markerSlot, LinearLayout.LayoutParams(MATCH, WRAP))
            addView(waveSlot, LinearLayout.LayoutParams(MATCH, 0, 1f))
            addView(meter, LinearLayout.LayoutParams(MATCH, WRAP))
            // The ruler moves along the file too
            if (!tiny) addView(seekSlot, LinearLayout.LayoutParams(MATCH, WRAP))
            // One row for what changes the sound's history and how much of it shows
            addView(row().apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(undoSlot, share(1f))
                addView(redoSlot, share(1f))
                addView(divider())
                // The one with a word is given the room of its word
                for (one in zoomButtons) addView(one, share(if (one === displayButton) 1.5f else 1f))
            })
            addView(toolbar, LinearLayout.LayoutParams(MATCH, WRAP))
            // The transport is a bar of its own at the very foot, under the thumb
            addView(row().apply {
                setBackgroundColor(Palette.DEEP)
                gravity = Gravity.CENTER_VERTICAL
                // Room for the floating LOG button, and as much again: play stays in the middle
                setPadding(dp(if (tiny) 8 else 48), dp(4), dp(if (tiny) 40 else 48), dp(4))
                addView(loopSlot, share(1f))
                for (tool in transport) addView(button(tool), share(1f))
                addView(playSlot, LinearLayout.LayoutParams(dp(64), WRAP))
                for (tool in afterPlay + flag) addView(button(tool), share(1f))
            })
        } else {
            val key = if (tiny) 40 else 52
            top.addView(button(back), LinearLayout.LayoutParams(dp(key), WRAP))
            // What is selected gets as much room as the name: the buttons need no more than a finger
            top.addView(name, share(1f))
            if (!tiny) top.addView(selectionSlot, share(1f))
            top.addView(compareButton, LinearLayout.LayoutParams(dp(if (tiny) 44 else 52), WRAP))
            top.addView(redoSlot, LinearLayout.LayoutParams(dp(key), WRAP))
            top.addView(undoSlot, LinearLayout.LayoutParams(dp(key), WRAP))
            // Export is not built yet: its place is the first to go
            if (!tiny) top.addView(exportButton, LinearLayout.LayoutParams(dp(48), WRAP))
            top.addView(button(more), LinearLayout.LayoutParams(dp(if (tiny) 40 else 48), WRAP))
            // No room beside the name: a thin line of its own
            if (tiny) addView(selectionSlot, LinearLayout.LayoutParams(MATCH, WRAP))

            addView(markerSlot, LinearLayout.LayoutParams(MATCH, WRAP))
            // Zoom and fit beside the wave, under the right thumb, as few pixels wide as will do
            addView(LinearLayout(context).apply {
                isBaselineAligned = false
                addView(waveSlot, LinearLayout.LayoutParams(0, MATCH, 1f))
                val column = LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL
                    setBackgroundColor(Palette.SURFACE)
                    // They share the height of the wave; on a tiny screen they keep theirs and scroll
                    for (one in zoomButtons) {
                        one.minimumHeight = 0
                        addView(one, LinearLayout.LayoutParams(MATCH, if (tiny) dp(40) else 0, if (tiny) 0f else 1f))
                    }
                }
                val beside = if (tiny) ScrollView(context).apply { addView(column) } else column
                addView(beside, LinearLayout.LayoutParams(dp(56), MATCH))
            }, LinearLayout.LayoutParams(MATCH, 0, 1f))
            addView(meter, LinearLayout.LayoutParams(MATCH, WRAP))
            // One bar under the wave: the transport stays, the tools scroll beside it
            addView(row().apply {
                setBackgroundColor(Palette.SURFACE)
                gravity = Gravity.CENTER_VERTICAL
                // The floating LOG button sits in this corner
                setPadding(0, 0, dp(if (tiny) 40 else 48), 0)
                // On a tiny screen only play stays: the rest of the transport scrolls after the tools
                if (tiny) {
                    addView(playSlot, LinearLayout.LayoutParams(dp(52), WRAP))
                    addView(toolbar, share(1f))
                    return@apply
                }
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
        // On its side it takes two lines, beside the taller name and time
        borrow(selectionLabel, selectionSlot, dp(if (upright || tiny) 32 else 44))
        borrow(undo, undoSlot)
        borrow(redo, redoSlot)
        borrow(markers, markerSlot)
        borrow(wave, waveSlot, MATCH)
        // Round, and the largest thing on the bar
        val size = dp(if (!upright) 44 else if (tiny) 48 else 56)
        borrow(play, playSlot, size, size)
        borrow(loop, loopSlot)
        if (upright && !tiny) borrow(seek, seekSlot)
        view.visibility = View.VISIBLE
    }

    fun detach() {
        view.visibility = View.GONE
        // Last taken, first returned: the places are counted as they were
        for (back in returns.asReversed()) back()
        returns.clear()
    }

    /** What follows the tools on a tiny screen held on its side. */
    private val extras: List<View> by lazy {
        if (!tiny || upright) emptyList() else listOf<View>(loopSlot) + (transport + afterPlay + flag).map { button(it) }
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
        pinned.addView(barButton(set.pinned, Palette.ACCENT))
        tools.removeAllViews()
        for ((index, group) in set.groups.withIndex()) {
            if (index > 0) tools.addView(divider())
            // They share the width when it is enough, and scroll when it is not
            for (tool in group) tools.addView(barButton(tool), LinearLayout.LayoutParams(WRAP, WRAP, 1f))
        }
        // Which set the bar holds is seen from across the room: blue is the selection's
        toolbar.setBackgroundColor(if (hasSelection) Palette.SELECTING else Palette.SURFACE)
        if (extras.isNotEmpty()) tools.addView(divider())
        for (one in extras) tools.addView(one, LinearLayout.LayoutParams(dp(44), WRAP))
        refreshTools()
        val place = scrolled[hasSelection] ?: 0
        scroll.post { scroll.scrollTo(place, 0) }
    }

    /**
     * The pill while [on]. Drawn over the button: a new background would bring
     * its own padding, and a button that changes size moves the wave.
     */
    private fun mark(view: View, on: Boolean) {
        view.isSelected = on
        view.foreground = if (on) activeMark(density) else null
    }

    private val onBar = ArrayList<Pair<BarTool, View>>()

    /** For what became possible, or stopped being, without the bar changing. */
    fun refreshTools() {
        compareButton.alpha = if (compare.ready()) 1f else 0.4f
        for ((tool, view) in onBar) {
            view.alpha = if (tool.ready()) 1f else 0.4f
            mark(view, tool.active())
        }
    }

    private fun barButton(tool: BarTool, color: Int = if (tool.removes) Palette.REMOVES else Palette.TEXT) =
        TextView(context).apply {
            text = tool.name
            textSize = Type.CAPTION
            setTextColor(color)
            maxLines = 1
            gravity = Gravity.CENTER
            setCompoundDrawablesWithIntrinsicBounds(null, TransportIcon(tool.sign, color, density), null, null)
            compoundDrawablePadding = dp(2)
            minWidth = dp(56)
            minHeight = dp(52)
            setPadding(dp(6), dp(4), dp(6), dp(2))
            val ripple = TypedValue()
            context.theme.resolveAttribute(android.R.attr.selectableItemBackground, ripple, true)
            setBackgroundResource(ripple.resourceId)
            isClickable = true
            isFocusable = true
            tooltipText = tool.hint
            setOnClickListener { tool.action() }
            onBar += tool to this
        }

    private fun divider() = View(context).apply {
        setBackgroundColor(Palette.white(0x33))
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

    @SuppressLint("ClickableViewAccessibility")
    private fun holdButton(tool: HoldTool) = Button(context).apply {
        text = tool.label
        textSize = Type.CAPTION
        isAllCaps = false
        minWidth = 0
        minimumWidth = 0
        minHeight = 0
        minimumHeight = dp(if (tiny) 32 else 40)
        setPadding(dp(4), 0, dp(4), 0)
        contentDescription = "اضغط مع الاستمرار لسماع الأصل"
        setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    view.isPressed = true
                    mark(view, tool.ready())
                    tool.press()
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    view.isPressed = false
                    mark(view, false)
                    tool.release()
                }
            }
            true
        }
    }

    private fun button(tool: Tool) = Button(context).apply {
        val sign = tool.sign
        if (sign == null) {
            text = tool.label
        } else {
            foreground = TransportIcon(sign, Palette.TEXT, density)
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
        textSize = Type.CAPTION
        isAllCaps = false
        minWidth = 0
        minimumWidth = 0
        minHeight = 0
        minimumHeight = dp(if (tool.sign == null || tool.low) 40 else 48)
        setPadding(dp(4), 0, dp(4), 0)
        setOnClickListener { tool.action() }
    }
}
