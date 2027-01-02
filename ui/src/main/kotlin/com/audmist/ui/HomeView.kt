package com.audmist.ui

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.TextView
import com.audmist.core.AppInfo

fun homeView(context: Context, buildInfo: String): View = TextView(context).apply {
    text = "${AppInfo.NAME}\n$buildInfo"
    // Which build this is: to be found when asked for, not to take the screen
    textSize = Type.CAPTION
    setTextColor(Palette.TEXT_DIM)
    gravity = Gravity.CENTER
}
