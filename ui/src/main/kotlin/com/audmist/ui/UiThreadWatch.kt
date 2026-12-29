package com.audmist.ui

import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.StrictMode
import android.os.SystemClock
import com.audmist.core.AppLog
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

private const val TAG = "UiThread"
private const val FROZEN_MS = 500L
private const val CHECK_EVERY_MS = 1_000L

/**
 * For debug builds: writes to the LOG screen whenever the UI thread reads or
 * writes files, or stops answering. Call once, from the UI thread.
 */
fun watchUiThread() {
    reportDiskUse()
    reportFreezes()
}

private fun reportDiskUse() {
    val policy = StrictMode.ThreadPolicy.Builder()
        .detectDiskReads()
        .detectDiskWrites()
        .detectNetwork()
        .detectCustomSlowCalls()
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        val seen = ConcurrentHashMap.newKeySet<String>()
        policy.penaltyListener({ it.run() }) { violation ->
            // Only what our own code caused, once for each place
            val place = violation.stackTrace.firstOrNull { it.className.startsWith("com.audmist") }
            if (place != null && seen.add(place.toString())) {
                AppLog.w(TAG, "${violation.javaClass.simpleName} at $place")
            }
        }
    } else {
        policy.penaltyLog()
    }
    StrictMode.setThreadPolicy(policy.build())
}

/** Asks the UI thread to answer every second, and notes where it was stuck when it does not. */
private fun reportFreezes() {
    val main = Looper.getMainLooper()
    val handler = Handler(main)
    thread(name = "ui-watch", isDaemon = true) {
        while (true) {
            val answered = CountDownLatch(1)
            val asked = SystemClock.uptimeMillis()
            handler.post { answered.countDown() }
            if (!answered.await(FROZEN_MS, TimeUnit.MILLISECONDS)) {
                val stack = main.thread.stackTrace.take(8).joinToString("\n  ")
                answered.await()
                AppLog.w(TAG, "Froze for ${SystemClock.uptimeMillis() - asked} ms in:\n  $stack")
            }
            Thread.sleep(CHECK_EVERY_MS)
        }
    }
}
