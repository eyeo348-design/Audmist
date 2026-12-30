package com.audmist.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.ScrollView
import com.audmist.core.AppLog
import com.audmist.ui.homeView

class MainActivity : Activity() {
    private var decodeTest: DecodeTest? = null
    private var playTest: PlayTest? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppLog.i("MainActivity", "App opened, commit ${BuildConfig.COMMIT_HASH}")
        val buildInfo = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})\n" +
            "${BuildConfig.COMMIT_HASH}\n${BuildConfig.COMMIT_NAME}"
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        if (BuildConfig.DEBUG) {
            val test = DecodeTest(this).also { decodeTest = it }
            layout.addView(test.button)
            layout.addView(test.formatsButton)
            layout.addView(test.progress)
            val player = PlayTest(this).also { playTest = it }
            layout.addView(player.button)
            layout.addView(player.syncButton)
            layout.addView(player.panel)
            layout.addView(test.result)
        }
        layout.addView(
            homeView(this, buildInfo),
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f,
            ),
        )
        // The debug tools can be taller than the screen
        setContentView(ScrollView(this).apply {
            fitsSystemWindows = true
            isFillViewport = true
            addView(layout)
        })
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        decodeTest?.onResult(requestCode, resultCode, data)
        playTest?.onResult(requestCode, resultCode, data)
    }

    override fun onStart() {
        super.onStart()
        playTest?.onStart()
    }

    override fun onStop() {
        super.onStop()
        playTest?.onStop()
    }

    override fun onDestroy() {
        super.onDestroy()
        playTest?.close()
        decodeTest?.close()
    }
}
