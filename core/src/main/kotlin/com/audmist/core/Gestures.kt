package com.audmist.core

import kotlin.math.abs

/*
 * Every gesture of the app, in this one file: what there is, how far a finger
 * reaches, and what a touch on the timeline starts. A new gesture is added here
 * first, where it is seen next to the ones it could be confused with.
 */

/** Sizes of touch, in dp: a finger is the same size on every screen. */
object GestureReach {
    /** From an end of the selection, to take hold of it. */
    const val SELECTION_EDGE = 16f
    /** From a side of the screen, where an end of the selection keeps the back swipe off. */
    const val BACK_SWIPE = 40f
    /** Half the height kept off it, around the grip; the system allows 200dp in all. */
    const val BACK_SWIPE_FREE = 24f
    /** From a cut, a marker or the playhead, for a selection to catch on it. */
    const val SNAP = 6f
    /** The strip at each side where a selecting finger scrolls, and its fastest step. */
    const val SCROLL_ZONE = 32f
    const val SCROLL_STEP = 12f
    /** Below the ruler, where a tap on a flag means the marker. */
    const val FLAG_HEIGHT = 28f
    const val FLAG_LEAST_WIDTH = 32f
    /** Around the divider between wave and spectrogram, at the left only. */
    const val DIVIDER = 18f
    const val DIVIDER_ZONE = 72f
    /** Fingers closer than this zoom as if this far apart. */
    const val PINCH_LEAST = 40f
}

/** A second tap zooms in this many times, if within this many touch slops of the first. */
const val DOUBLE_TAP_ZOOM = 4f
private const val DOUBLE_TAP_SLOPS = 3

fun isDoubleTap(since: Long, window: Int, moved: Float, slop: Int): Boolean =
    since < window && abs(moved) < slop * DOUBLE_TAP_SLOPS

/*
 * Who wins when two gestures fit the same touch, strongest first:
 *
 * 1. The system taking the touch away: what was half made is dropped.
 * 2. A second finger: zooming. A half made selection is dropped.
 * 3. A wave still rolling from a flick: the touch stops it and does nothing else,
 *    though it may go on to drag.
 * 4. The divider's grip.
 * 5. An end of the selection: dragged or held, it is the end that is meant.
 *    Near a side of the screen it also beats the system's back swipe.
 * 6. A finger that moves before the hold: scrolling, or the sound under it;
 *    with the selection tool on, a new selection.
 * 7. A finger that stays: a new selection.
 * 8. A finger that lifts: a flag under it, else the place; twice, zoom.
 */

/** What a finger that stayed put, without moving, turns into. */
enum class HeldTouch { EDGE, SELECT }

fun heldTouch(onSelectionEdge: Boolean): HeldTouch = if (onSelectionEdge) HeldTouch.EDGE else HeldTouch.SELECT

/** What one finger that moved, before the hold, turns into. */
enum class MovedTouch { EDGE, SELECT, PAN }

/**
 * [dragSelects] is the selection tool of Audacity: a drag on the wave selects at
 * once. The ruler stays for moving around.
 */
fun movedTouch(onSelectionEdge: Boolean, dragSelects: Boolean, onRuler: Boolean): MovedTouch = when {
    onSelectionEdge -> MovedTouch.EDGE
    dragSelects && !onRuler -> MovedTouch.SELECT
    else -> MovedTouch.PAN
}

/**
 * A tap on the wave outside the selection drops it, as in Audacity and BandLab.
 * Inside it only the line moves. The ruler and the flags are for moving around
 * and drop nothing.
 */
fun tapClearsSelection(selection: FrameRange?, target: Long, onRuler: Boolean, onFlag: Boolean): Boolean =
    selection != null && !selection.isEmpty && !onRuler && !onFlag &&
        (target < selection.start || target > selection.end)

/** What one finger going down on the timeline may become. */
enum class TouchStart {
    /** The rolling wave is stopped. */
    CATCH,
    /** The divider between the two displays is dragged. */
    DIVIDER,
    /** An end of the selection is dragged. */
    EDGE,
    /** Not known yet: a tap, a double tap, a hold to select, or a drag. */
    TAP,
    /** The sound follows the finger along the ruler. */
    SCRUB,
}

/** The first rule that fits wins: the small targets before the large ones. */
fun touchStart(
    onDivider: Boolean,
    onSelectionEdge: Boolean,
    onRuler: Boolean,
    centred: Boolean,
    rolling: Boolean = false,
): TouchStart = when {
    rolling -> TouchStart.CATCH
    onDivider -> TouchStart.DIVIDER
    onSelectionEdge && onRuler -> TouchStart.EDGE
    // Centred, the ruler drags the sound like the wave does
    !onRuler || centred -> TouchStart.TAP
    else -> TouchStart.SCRUB
}

enum class GesturePlace(val title: String) {
    WAVE("على الموجة"),
    RULER("على المسطرة"),
    BUTTONS("على الأزرار"),
}

/** The list a user reads. No two gestures share a place and a way. */
enum class AppGesture(val place: GesturePlace, val how: String, val does: String) {
    TAP(GesturePlace.WAVE, "ضغطة", "ينقل المؤشر"),
    TAP_OUTSIDE(GesturePlace.WAVE, "ضغطة خارج التحديد", "ينقل المؤشر ويلغي التحديد"),
    TOOL_DRAG(GesturePlace.WAVE, "سحب وزر «سحب للتحديد» شغال", "تحديد على طول"),
    DOUBLE_TAP(GesturePlace.WAVE, "ضغطتين", "تكبير حول المكان"),
    HOLD_DRAG(GesturePlace.WAVE, "ضغطة مطولة ثم سحب", "تحديد جديد"),
    DRAG(GesturePlace.WAVE, "سحب", "الطولي: يمرر الموجة. العرضي: يحرك الصوت تحت المؤشر"),
    FLICK(GesturePlace.WAVE, "سحبة سريعة", "يكمّل التمرير لوحده، ولمسة توقفه"),
    DRAG_EDGE(GesturePlace.WAVE, "سحب حافة التحديد", "يغيّر بدايته أو نهايته"),
    PINCH_ACROSS(GesturePlace.WAVE, "إصبعين بالعرض", "تكبير الزمن مع التمرير، ولو مايلين شوية برضه زمن"),
    PINCH_UPRIGHT(GesturePlace.WAVE, "إصبعين بالطول", "ارتفاع الموجة، لما يكونوا فوق بعض بوضوح"),
    FLAG(GesturePlace.WAVE, "ضغطة على علم", "ينتقل للعلامة"),
    DIVIDER(GesturePlace.WAVE, "سحب المقبض الأبيض", "يقسم المساحة بين الموجة والطيف"),

    SCRUB(GesturePlace.RULER, "سحب (الطولي)", "تقديم وتأخير"),
    RULER_EDGE(GesturePlace.RULER, "سحب طرف شريط التحديد", "يغيّر بدايته أو نهايته"),

    TIME(GesturePlace.BUTTONS, "ضغطة على الوقت", "انتقال لوقت تكتبه"),
    TIME_HOLD(GesturePlace.BUTTONS, "مطولة على الوقت", "المدة أو المتبقي"),
    SELECTION_BOX(GesturePlace.BUTTONS, "ضغطة على صندوق التحديد", "تكتب البداية والنهاية والمدة"),
    PLAY_HOLD(GesturePlace.BUTTONS, "مطولة على التشغيل", "إيقاف ورجوع للبداية"),
    PREVIOUS_HOLD(GesturePlace.BUTTONS, "مطولة على السابق", "أول الملف"),
    NEXT_HOLD(GesturePlace.BUTTONS, "مطولة على التالي", "آخر الملف"),
    FLAG_HOLD(GesturePlace.BUTTONS, "مطولة على العلم", "قائمة العلامات"),
    UNDO_HOLD(GesturePlace.BUTTONS, "مطولة على التراجع", "سجل التعديلات"),
    MARKER_HOLD(GesturePlace.BUTTONS, "مطولة على اسم علامة", "خيارات العلامة"),
    TOOL_HOLD(GesturePlace.BUTTONS, "مطولة على أداة", "شرحها"),
}
