package com.audmist.app

import android.app.Activity
import android.os.Bundle
import com.audmist.ui.homeView

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(homeView(this))
    }
}
