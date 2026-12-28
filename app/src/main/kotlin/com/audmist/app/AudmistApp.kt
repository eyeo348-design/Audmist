package com.audmist.app

import android.app.Application
import com.audmist.ui.installCrashHandler
import com.audmist.ui.installLogButton
import com.audmist.ui.isCrashProcess

class AudmistApp : Application() {
    override fun onCreate() {
        super.onCreate()
        if (isCrashProcess()) return
        installCrashHandler(
            this,
            "Audmist ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) ${BuildConfig.COMMIT_HASH}",
        )
        installLogButton(this)
    }
}
