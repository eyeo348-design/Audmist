package com.audmist.ui

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout

private const val TAG_LOG_BUTTON = "audmist-log-button"

/** Puts a small "LOG" button on top of every screen. */
fun installLogButton(application: Application) {
    application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
        override fun onActivityResumed(activity: Activity) = addLogButton(activity)
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
        override fun onActivityStarted(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivityStopped(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    })
}

private fun addLogButton(activity: Activity) {
    if (activity is LogsActivity) return
    val content = activity.findViewById<ViewGroup>(android.R.id.content)
    if (content.findViewWithTag<FrameLayout>(TAG_LOG_BUTTON) != null) return

    val button = Button(activity).apply {
        text = "LOG"
        // Small and faint: it floats over whatever is under it
        alpha = 0.45f
        textSize = Type.CAPTION
        minWidth = 0
        minimumWidth = 0
        minHeight = 0
        minimumHeight = 0
        setPadding(16, 8, 16, 8)
        setOnClickListener { activity.startActivity(Intent(activity, LogsActivity::class.java)) }
    }
    val overlay = FrameLayout(activity).apply {
        tag = TAG_LOG_BUTTON
        fitsSystemWindows = true
        // Bottom right on every phone: the screens leave it room there
        layoutDirection = View.LAYOUT_DIRECTION_LTR
        addView(
            button,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.END,
            ),
        )
    }
    activity.addContentView(
        overlay,
        ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
    )
}
