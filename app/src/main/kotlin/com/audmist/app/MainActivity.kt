package com.audmist.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import com.audmist.core.AppLog
import com.audmist.ui.homeView

class MainActivity : Activity() {
    private var mp3Test: Mp3Test? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppLog.i("MainActivity", "App opened, commit ${BuildConfig.COMMIT_HASH}")
        val buildInfo = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})\n" +
            "${BuildConfig.COMMIT_HASH}\n${BuildConfig.COMMIT_NAME}"
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            fitsSystemWindows = true
        }
        if (BuildConfig.DEBUG) {
            val test = Mp3Test(this).also { mp3Test = it }
            layout.addView(test.button)
            layout.addView(test.result)
        }
        layout.addView(
            homeView(this, buildInfo),
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f),
        )
        setContentView(layout)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        mp3Test?.onResult(requestCode, resultCode, data)
    }
}
