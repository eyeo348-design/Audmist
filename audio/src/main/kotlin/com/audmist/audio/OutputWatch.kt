package com.audmist.audio

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import com.audmist.core.AppLog
import com.audmist.core.OutputKind
import com.audmist.core.musicOutput

/**
 * Tells what the sound comes out of, now and whenever headphones come or go.
 * Use from the main thread; [onChange] arrives there too.
 */
class OutputWatch(context: Context, private val onChange: (OutputKind) -> Unit) : AutoCloseable {
    private val manager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var last: OutputKind? = null

    private val callback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = check()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = check()
    }

    init {
        // Also reports the devices already there
        manager.registerAudioDeviceCallback(callback, null)
    }

    private fun check() {
        val kind = musicOutput(manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).mapNotNull { kindOf(it.type) })
        if (kind == last) return
        last = kind
        AppLog.i("Output", "Sound goes to $kind")
        onChange(kind)
    }

    private fun kindOf(type: Int): OutputKind? = when (type) {
        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        AudioDeviceInfo.TYPE_HEARING_AID,
        AudioDeviceInfo.TYPE_BLE_HEADSET,
        AudioDeviceInfo.TYPE_BLE_SPEAKER,
        -> OutputKind.BLUETOOTH

        AudioDeviceInfo.TYPE_WIRED_HEADSET,
        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
        AudioDeviceInfo.TYPE_USB_HEADSET,
        -> OutputKind.WIRED

        else -> null
    }

    override fun close() = manager.unregisterAudioDeviceCallback(callback)
}
