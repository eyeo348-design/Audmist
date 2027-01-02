package com.audmist.app

import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import com.audmist.core.AppLog
import com.audmist.ui.AdaptiveColumns
import com.audmist.ui.homeView

class MainActivity : Activity() {
    private var decodeTest: DecodeTest? = null
    private var playTest: PlayTest? = null
    private var recordScreen: RecordScreen? = null
    private var library: RecordingLibrary? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppLog.i("MainActivity", "App opened, commit ${BuildConfig.COMMIT_HASH}")
        val buildInfo = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})\n" +
            "${BuildConfig.COMMIT_HASH}\n${BuildConfig.COMMIT_NAME}"
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            // Room under the last row for the floating LOG button
            setPadding(0, 0, 0, (48 * resources.displayMetrics.density).toInt())
        }
        if (BuildConfig.DEBUG) {
            val test = DecodeTest(this).also { decodeTest = it }
            val player = PlayTest(this).also { playTest = it }
            val recorder = RecordScreen(this, player).also { recordScreen = it }
            val recordings = RecordingLibrary(this, player, recorder).also { library = it }
            recorder.showLibrary = recordings::open
            layout.addView(AdaptiveColumns(this).apply {
                addView(test.button)
                addView(test.formatsButton)
                addView(player.button)
                addView(player.syncButton)
                addView(recorder.button)
                addView(recordings.button)
            })
            layout.addView(test.progress)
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
        val page = ScrollView(this).apply {
            isFillViewport = true
            addView(layout)
        }
        setContentView(FrameLayout(this).apply {
            fitsSystemWindows = true
            // The words are Arabic whatever the language of the phone. What has to
            // run with time, the wave and the transport, says so itself
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            addView(page)
            playTest?.let {
                it.page = page
                for (editor in it.editorViews) addView(editor)
            }
            recordScreen?.let { addView(it.view) }
            library?.let { addView(it.view) }
        })
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) playTest?.hideBarsAgain()
    }

    // Before Android 13; later the screen registers for the gesture itself
    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION", "GestureBackNavigation")
    override fun onBackPressed() {
        if (library?.back() != true && recordScreen?.back() != true && playTest?.back() != true) super.onBackPressed()
    }

    // No change of the phone restarts the screen (see the manifest): it only changes the layout
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        playTest?.noteEdits("Screen changed and kept")
        playTest?.arrange()
        recordScreen?.arrange()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        decodeTest?.onResult(requestCode, resultCode, data)
        playTest?.onResult(requestCode, resultCode, data)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        recordScreen?.onPermission(requestCode, grantResults)
    }

    override fun onResume() {
        super.onResume()
        recordScreen?.onResume()
    }

    override fun onStart() {
        super.onStart()
        recordScreen?.onStart()
        playTest?.onStart()
    }

    override fun onStop() {
        super.onStop()
        library?.onStop()
        recordScreen?.onStop()
        playTest?.onStop()
    }

    override fun onDestroy() {
        super.onDestroy()
        playTest?.noteEdits("Screen destroyed")
        library?.onStop()
        recordScreen?.close()
        playTest?.close()
        decodeTest?.close()
    }
}
