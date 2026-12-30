package com.audmist.app

import android.app.Application
import com.audmist.core.AppLog
import com.audmist.core.deleteLeftovers
import com.audmist.ui.installCrashHandler
import com.audmist.ui.installLogButton
import com.audmist.ui.isCrashProcess
import com.audmist.ui.watchUiThread
import kotlin.concurrent.thread

class AudmistApp : Application() {
    override fun onCreate() {
        super.onCreate()
        if (isCrashProcess()) return
        installCrashHandler(
            this,
            "Audmist ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) ${BuildConfig.COMMIT_HASH}",
        )
        installLogButton(this)
        if (BuildConfig.DEBUG) watchUiThread()
        val started = System.currentTimeMillis()
        thread(name = "cache-cleanup") {
            val freed = deleteLeftovers(cacheDir, started)
            if (freed > 0) AppLog.i("Cache", "Freed ${freed / 1024} KB left by an earlier run")
        }
    }
}
