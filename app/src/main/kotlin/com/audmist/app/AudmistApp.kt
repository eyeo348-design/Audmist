package com.audmist.app

import android.app.Application
import com.audmist.ui.installLogButton

class AudmistApp : Application() {
    override fun onCreate() {
        super.onCreate()
        installLogButton(this)
    }
}
