package com.audmist.app

import android.app.Activity
import android.app.AlertDialog
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import com.audmist.core.cleanName
import com.audmist.ui.Type
import java.io.File

private const val LONGEST_MEMO = 2_000

/**
 * The name of a recording and what the user wants to remember about it, as the
 * save window of a voice recorder. Stays open while the name cannot be used.
 * [done] gets the file under its name from now on.
 */
fun askDetails(
    activity: Activity,
    files: RecordingFiles,
    file: File,
    title: String,
    leave: String,
    closed: () -> Unit = {},
    // Last, so that it can trail the call
    done: (File) -> Unit,
) {
    val density = activity.resources.displayMetrics.density
    val name = EditText(activity).apply {
        setText(file.nameWithoutExtension)
        textSize = Type.BODY
        isSingleLine = true
        hint = "اسم التسجيل"
        setSelectAllOnFocus(true)
    }
    val memo = EditText(activity).apply {
        setText(files.memo(file))
        textSize = Type.BODY
        hint = "مذكرة (اختياري): التسجيل ده عن إيه؟"
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        minLines = 2
        maxLines = 5
        gravity = Gravity.TOP or Gravity.START
        filters = arrayOf(InputFilter.LengthFilter(LONGEST_MEMO))
    }
    val fields = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        val side = (20 * density).toInt()
        setPadding(side, side / 2, side, 0)
        addView(name)
        addView(memo)
    }
    val dialog = AlertDialog.Builder(activity)
        .setTitle(title)
        .setView(ScrollView(activity).apply { addView(fields) })
        .setPositiveButton("حفظ", null)
        .setNegativeButton(leave, null)
        .create()
    // A touch beside it must not throw away what was typed
    dialog.setCanceledOnTouchOutside(false)
    // However it is closed: by either button, or by back
    dialog.setOnDismissListener { closed() }
    dialog.show()
    // Set after showing, so that a refused name leaves the window open
    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
        val wanted = cleanName(name.text.toString())
        val now = when (wanted) {
            null -> null
            file.nameWithoutExtension -> file
            else -> files.rename(file, wanted)
        }
        if (now == null) {
            name.error = if (wanted == null) "اكتب اسم" else "فيه تسجيل بالاسم ده"
            name.requestFocus()
            return@setOnClickListener
        }
        val kept = files.setMemo(now, memo.text.toString())
        done(now)
        if (kept) {
            dialog.dismiss()
        } else {
            memo.error = "المذكرة ما اتحفظتش: فضّي مساحة وحاول تاني"
        }
    }
}
