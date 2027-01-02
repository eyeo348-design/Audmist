package com.audmist.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import com.audmist.core.AppLog

private const val CHANNEL = "recording"
private const val NOTIFICATION = 2
private const val PAUSE = "pause"
private const val STOP = "stop"
private const val LOOK_MILLIS = 500L
private const val LONGEST_MILLIS = 40 * 60 * 60 * 1000L

/**
 * Keeps [RecordingSession] alive with the screen off or another app in front,
 * and shows it in a notification with its time, pause and stop. It ends itself
 * when the recording has.
 */
class RecordingService : Service() {
    private lateinit var awake: PowerManager.WakeLock
    private val handler = Handler(Looper.getMainLooper())
    private var shown: Pair<Boolean, Boolean>? = null

    /** The phone is being switched off: close the file whole. */
    private val off = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = RecordingSession.stop()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "التسجيل", NotificationManager.IMPORTANCE_LOW),
        )
        awake = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "audmist:recording")
        awake.setReferenceCounted(false)
        registerReceiver(off, IntentFilter(Intent.ACTION_SHUTDOWN))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Android demands this at once, even when the recording is already over
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                startForeground(NOTIFICATION, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(NOTIFICATION, notification())
            }
        } catch (e: SecurityException) {
            AppLog.e("Record", "The service was refused", e)
            stopSelf()
            return START_NOT_STICKY
        }
        when (intent?.action) {
            PAUSE -> RecordingSession.togglePause()
            STOP -> RecordingSession.stop()
        }
        if (RecordingSession.take != null) {
            RecordingSession.protected = true
            awake.acquire(LONGEST_MILLIS)
        }
        shown = null
        handler.removeCallbacks(look)
        look.run()
        return START_NOT_STICKY
    }

    private val look = object : Runnable {
        override fun run() {
            val recorder = RecordingSession.take?.recorder
            if (recorder == null) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return
            }
            // The clock counts by itself: speak only when it stops or starts
            val now = recorder.paused to recorder.interrupted
            if (now != shown) {
                shown = now
                getSystemService(NotificationManager::class.java).notify(NOTIFICATION, notification())
            }
            handler.postDelayed(this, LOOK_MILLIS)
        }
    }

    private fun notification(): Notification {
        val recorder = RecordingSession.take?.recorder
        val running = recorder != null && !recorder.paused && !recorder.interrupted
        val open = PendingIntent.getActivity(
            this, 0, packageManager.getLaunchIntentForPackage(packageName), PendingIntent.FLAG_IMMUTABLE,
        )
        fun action(command: String, icon: Int, label: String): Notification.Action {
            val intent = Intent(this, RecordingService::class.java).setAction(command)
            val send = PendingIntent.getService(this, 0, intent, PendingIntent.FLAG_IMMUTABLE)
            return Notification.Action.Builder(Icon.createWithResource(this, icon), label, send).build()
        }
        val recorded = recorder?.let { it.frames * 1000 / it.format.sampleRate } ?: 0
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(
                when {
                    recorder?.interrupted == true -> "التسجيل متوقف: الميكروفون مشغول"
                    running -> "بيسجل"
                    else -> "التسجيل متوقف مؤقتًا"
                },
            )
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setShowWhen(running)
            .setWhen(System.currentTimeMillis() - recorded)
            .setUsesChronometer(running)
            .addAction(
                if (recorder?.paused == true) action(PAUSE, android.R.drawable.ic_media_play, "كمّل")
                else action(PAUSE, android.R.drawable.ic_media_pause, "إيقاف مؤقت"),
            )
            .addAction(action(STOP, android.R.drawable.ic_menu_save, "إنهاء وحفظ"))
            .build()
    }

    override fun onDestroy() {
        handler.removeCallbacks(look)
        unregisterReceiver(off)
        if (awake.isHeld) awake.release()
        RecordingSession.protected = false
        super.onDestroy()
    }
}
