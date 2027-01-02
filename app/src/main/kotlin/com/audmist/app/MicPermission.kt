package com.audmist.app

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Rect
import android.view.Gravity
import android.net.Uri
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.audmist.core.AppLog
import com.audmist.core.MicStep
import com.audmist.core.micStep
import com.audmist.ui.Type

private const val ASK_TO_RECORD = 10
private const val REFUSED = "refused"

/**
 * The way to the microphone. It is asked for only when something is about to be
 * recorded, never at the start of the app; what it is for is said after a
 * refusal, and when Android asks no more, [view] leads to its settings.
 */
class MicPermission(private val activity: Activity, private val granted: () -> Unit) {
    private val memory = activity.getSharedPreferences("microphone", Context.MODE_PRIVATE)

    private val words = TextView(activity).apply {
        textSize = Type.BODY
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(32, 16, 32, 16)
    }
    private val first = Button(activity)
    private val second = Button(activity)

    /** Says where things stand; hidden while there is nothing to say. */
    val view = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        visibility = View.GONE
        addView(words)
        addView(first)
        addView(second)
    }

    private val allowed
        get() = activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** Goes on to [granted] at once, or first gets the permission. */
    fun want() {
        val rationale = activity.shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)
        when (micStep(allowed, rationale, memory.getBoolean(REFUSED, false))) {
            MicStep.RECORD -> {
                view.visibility = View.GONE
                memory.edit().remove(REFUSED).apply()
                granted()
            }
            MicStep.ASK -> ask()
            MicStep.EXPLAIN -> explain()
            MicStep.SEND_TO_SETTINGS -> sendToSettings()
        }
    }

    fun onResult(requestCode: Int, results: IntArray) {
        if (requestCode != ASK_TO_RECORD) return
        // Empty when the question was cut off: no answer was given
        val answer = results.firstOrNull() ?: return
        if (answer == PackageManager.PERMISSION_GRANTED) {
            want()
            return
        }
        AppLog.i("Record", "Microphone refused")
        memory.edit().putBoolean(REFUSED, true).apply()
        if (activity.shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
            explain()
        } else {
            sendToSettings()
        }
    }

    /**
     * Back from the settings. Recording does not start by itself: the microphone
     * opens only under a finger.
     */
    fun onResume() {
        if (view.visibility != View.VISIBLE || !allowed) return
        memory.edit().remove(REFUSED).apply()
        show("الإذن اتفعّل — دوس زرار التسجيل وابدأ", null, null)
    }

    private fun ask() {
        view.visibility = View.GONE
        activity.requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), ASK_TO_RECORD)
    }

    private fun explain() = show(
        "عشان تسجل، Audmist محتاج الميكروفون.\n" +
            "بيشتغل بس وإنت بتسجل، والصوت بيتحفظ على موبايلك ومش بيتبعت لأي مكان.",
        "اسمح بالميكروفون" to ::ask,
        "مش دلوقتي" to { view.visibility = View.GONE },
    )

    private fun sendToSettings() = show(
        "إذن الميكروفون مقفول.\nمن الإعدادات: الأذونات ← الميكروفون ← السماح أثناء استخدام التطبيق",
        "افتح الإعدادات" to {
            activity.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", activity.packageName, null)),
            )
        },
        // A dismissed question looks the same as a closed door: asking again finds out
        "حاول تاني" to ::ask,
    )

    private fun show(text: String, one: Pair<String, () -> Unit>?, two: Pair<String, () -> Unit>?) {
        words.text = text
        for ((button, offer) in listOf(first to one, second to two)) {
            button.visibility = if (offer == null) View.GONE else View.VISIBLE
            button.text = offer?.first
            button.setOnClickListener { offer?.second?.invoke() }
        }
        view.visibility = View.VISIBLE
        // On a small screen it is below the fold
        view.post { view.requestRectangleOnScreen(Rect(0, 0, view.width, view.height), true) }
    }
}
