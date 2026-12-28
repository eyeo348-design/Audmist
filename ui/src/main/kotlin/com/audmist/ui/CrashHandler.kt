package com.audmist.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import com.audmist.core.AppLog
import com.audmist.core.CrashStore
import com.audmist.core.crashReport
import java.io.File
import kotlin.system.exitProcess

/** True inside the separate process that shows the crash screen. */
fun isCrashProcess(): Boolean =
    runCatching { File("/proc/self/cmdline").readText().trim('\u0000').endsWith(":crash") }
        .getOrDefault(false)

fun crashStore(context: Context) = CrashStore(File(context.filesDir, "crashes"))

fun installCrashHandler(application: Application, appVersion: String) {
    val previous = Thread.getDefaultUncaughtExceptionHandler()
    Thread.setDefaultUncaughtExceptionHandler { thread, error ->
        try {
            val header = "$appVersion\nAndroid ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), " +
                "${Build.MANUFACTURER} ${Build.MODEL}"
            val report = crashReport(header, thread.name, error, AppLog.buffer.snapshot())
            // Save first: the report survives even if the screen never shows
            crashStore(application).save(report)
            application.startActivity(
                Intent(application, CrashActivity::class.java)
                    .putExtra(CrashActivity.EXTRA_REPORT, report)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
            )
            Process.killProcess(Process.myPid())
            exitProcess(10)
        } catch (failure: Throwable) {
            // The crash screen failed: let Android handle the original error
            previous?.uncaughtException(thread, error)
        }
    }
}
