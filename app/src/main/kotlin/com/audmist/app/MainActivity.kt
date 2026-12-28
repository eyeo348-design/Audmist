package com.audmist.app

import android.app.Activity
import android.os.Bundle
import com.audmist.ui.homeView

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val buildInfo = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})\n" +
            "${BuildConfig.COMMIT_HASH}\n${BuildConfig.COMMIT_NAME}"
        setContentView(homeView(this, buildInfo))
    }
}
