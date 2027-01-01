package com.audmist.app

import com.audmist.ui.Type
import com.audmist.ui.Palette
import android.app.Activity
import android.app.AlertDialog
import android.text.SpannableString
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** A tool of the sheet. One that [stays] can be tapped again and again. */
class SheetTool(
    val name: String,
    val stays: Boolean = false,
    /** A second, smaller line that says what it does. */
    val detail: String? = null,
    val action: () -> Unit,
)

class SheetSection(val title: String, val tools: List<SheetTool>)

/**
 * Every tool that is not on a bar, in one place: a sheet from the bottom, as in
 * BandLab, sorted into sections as the menus of Audacity are.
 */
fun showToolSheet(activity: Activity, sections: List<SheetSection>, columns: Int): AlertDialog {
    val density = activity.resources.displayMetrics.density
    fun dp(value: Int) = (value * density).toInt()
    lateinit var sheet: AlertDialog

    val list = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(12), dp(4), dp(12), dp(12))
    }
    for (section in sections) {
        list.addView(TextView(activity).apply {
            text = section.title
            textSize = Type.BODY
            typeface = Type.STRONG
            setTextColor(Palette.ACCENT)
            setPadding(dp(4), dp(12), dp(4), dp(2))
        })
        for (row in section.tools.chunked(columns)) {
            list.addView(LinearLayout(activity).apply {
                for (tool in row) {
                    addView(Button(activity).apply {
                        text = if (tool.detail == null) tool.name else SpannableString("${tool.name}\n${tool.detail}").apply {
                            val from = tool.name.length + 1
                            setSpan(RelativeSizeSpan(Type.CAPTION / Type.BODY), from, length, 0)
                            setSpan(ForegroundColorSpan(Palette.TEXT_DIM), from, length, 0)
                        }
                        isAllCaps = false
                        textSize = Type.BODY
                        setOnClickListener {
                            if (!tool.stays) sheet.dismiss()
                            tool.action()
                        }
                    }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                }
                // A short last row keeps the width of the others
                repeat(columns - row.size) {
                    addView(TextView(activity), LinearLayout.LayoutParams(0, 1, 1f))
                }
            })
        }
    }
    sheet = AlertDialog.Builder(activity)
        .setView(ScrollView(activity).apply { addView(list) })
        .create()
    sheet.show()
    sheet.window?.apply {
        setGravity(Gravity.BOTTOM)
        setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }
    return sheet
}
