package com.audmist.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import com.audmist.core.AppLog
import kotlin.math.abs

private const val CHANNEL = "playback"
private const val NOTIFICATION = 1
private const val PLAY = "play"
private const val PAUSE = "pause"
private const val STOP = "stop"
private const val CALM_MS = 300L
private const val LONGEST_MS = 10 * 60 * 60 * 1000L

/**
 * Keeps the app alive while sound plays with the screen off or another app in
 * front, and puts the controls on the lock screen and on headset buttons. The
 * player itself stays with its owner, which reports here with [update].
 * Everything runs on the main thread.
 */
class PlaybackService : Service() {
    interface Commands {
        fun play()
        fun pause()
        fun stop()
        fun skip(seconds: Int)
        fun seekTo(millis: Long)
    }

    data class Now(val playing: Boolean, val positionMillis: Long, val durationMillis: Long)

    companion object {
        var commands: Commands? = null
        private var now: Now? = null
        private var running: PlaybackService? = null
        private var starting = false

        /** Null when there is nothing to control any more. */
        fun update(context: Context, next: Now?) {
            now = next
            val service = running
            if (service != null) {
                service.show()
            } else if (next?.playing == true && !starting) {
                starting = true
                try {
                    context.startForegroundService(Intent(context, PlaybackService::class.java))
                } catch (e: IllegalStateException) {
                    // Android refuses this from the background: play on without it
                    starting = false
                    AppLog.e("Service", "Could not start", e)
                }
            }
        }
    }

    private lateinit var session: MediaSession
    private lateinit var awake: PowerManager.WakeLock
    private var shown: Now? = null
    private var shownAt = 0L
    private val handler = Handler(Looper.getMainLooper())
    private val later = Runnable { show() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, "التشغيل", NotificationManager.IMPORTANCE_LOW),
        )
        session = MediaSession(this, "Audmist")
        session.setCallback(object : MediaSession.Callback() {
            override fun onPlay() { commands?.play() }
            override fun onPause() { commands?.pause() }
            override fun onStop() { commands?.stop() }
            override fun onSkipToPrevious() { commands?.skip(-5) }
            override fun onSkipToNext() { commands?.skip(5) }
            override fun onSeekTo(pos: Long) { commands?.seekTo(pos) }
            override fun onCustomAction(action: String, extras: android.os.Bundle?) {
                if (action == STOP) commands?.stop()
            }
        })
        session.isActive = true
        awake = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "audmist:playback")
        awake.setReferenceCounted(false)
        AppLog.i("Service", "Started")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        running = this
        starting = false
        // Android demands this at once, even when there is already nothing to play
        startForeground(NOTIFICATION, notification())
        when (intent?.action) {
            PLAY -> commands?.play()
            PAUSE -> commands?.pause()
            STOP -> commands?.stop()
        }
        shown = null
        show()
        return START_NOT_STICKY
    }

    private fun show() {
        handler.removeCallbacks(later)
        val current = now
        if (current == null) {
            running = null
            if (awake.isHeld) awake.release()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        if (current.playing) awake.acquire(LONGEST_MS) else if (awake.isHeld) awake.release()

        // The system moves the progress bar by itself: speak only when it is wrong
        val before = shown
        val elapsed = SystemClock.elapsedRealtime()
        if (before != null && before.playing == current.playing && before.durationMillis == current.durationMillis) {
            val expected = before.positionMillis + if (before.playing) elapsed - shownAt else 0
            if (abs(current.positionMillis - expected) < 1000) return
            // Many jumps in a row: Android drops notifications sent this fast
            if (elapsed - shownAt < CALM_MS) {
                handler.postDelayed(later, CALM_MS)
                return
            }
        }
        shown = current
        shownAt = elapsed

        session.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, "Audmist")
                .putLong(MediaMetadata.METADATA_KEY_DURATION, current.durationMillis)
                .build(),
        )
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                        PlaybackState.ACTION_STOP or PlaybackState.ACTION_SEEK_TO or
                        PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_SKIP_TO_NEXT,
                )
                .addCustomAction(STOP, "إيقاف", android.R.drawable.ic_menu_close_clear_cancel)
                .setState(
                    if (current.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                    current.positionMillis,
                    if (current.playing) 1f else 0f,
                )
                .build(),
        )
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION, notification())
    }

    private fun notification(): Notification {
        val playing = now?.playing == true
        val open = PendingIntent.getActivity(
            this, 0, packageManager.getLaunchIntentForPackage(packageName), PendingIntent.FLAG_IMMUTABLE,
        )
        fun action(command: String, icon: Int, label: String): Notification.Action {
            val intent = Intent(this, PlaybackService::class.java).setAction(command)
            val send = PendingIntent.getService(this, 0, intent, PendingIntent.FLAG_IMMUTABLE)
            return Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this, icon), label, send)
                .build()
        }
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("Audmist")
            .setContentText(if (playing) "شغال" else "متوقف مؤقتاً")
            .setContentIntent(open)
            .setOnlyAlertOnce(true)
            .addAction(
                if (playing) action(PAUSE, android.R.drawable.ic_media_pause, "إيقاف مؤقت")
                else action(PLAY, android.R.drawable.ic_media_play, "تشغيل"),
            )
            .addAction(action(STOP, android.R.drawable.ic_menu_close_clear_cancel, "إيقاف"))
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1))
            .build()
    }

    /** Swiped away from the recent apps. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        commands?.stop()
    }

    override fun onDestroy() {
        if (running === this) running = null
        handler.removeCallbacks(later)
        if (awake.isHeld) awake.release()
        session.release()
        AppLog.i("Service", "Stopped")
        super.onDestroy()
    }
}
