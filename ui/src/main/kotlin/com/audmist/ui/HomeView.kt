package com.audmist.ui

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.TextView
import com.audmist.core.AppInfo

fun homeView(context: Context): View = TextView(context).apply {
    text = "${AppInfo.NAME}\nKotlin ${KotlinVersion.CURRENT}"
    textSize = 24f
    gravity = Gravity.CENTER
}
