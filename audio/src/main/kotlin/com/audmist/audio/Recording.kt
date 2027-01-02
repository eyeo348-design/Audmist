package com.audmist.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import com.audmist.audio.codec.WavRecording
import com.audmist.audio.codec.repairWav
import com.audmist.audio.codec.wavHeader
import com.audmist.core.AppLog
import com.audmist.core.AudioFormat
import com.audmist.core.BitDepth
import com.audmist.core.InputRoute
import com.audmist.core.MicKind
import com.audmist.core.RECORD_RATES
import com.audmist.core.Outcome
import com.audmist.core.RecordInput
import com.audmist.core.RecordSink
import com.audmist.core.RecordingHeader
import com.audmist.core.Samples
import com.audmist.core.outcomeOf
import java.io.File
import java.io.IOException
import android.media.AudioFormat as AndroidFormat

/** A new WAV file to record into. */
fun createRecording(file: File, format: AudioFormat, depth: BitDepth = BitDepth.FLOAT32): Outcome<RecordSink> =
    outcomeOf { WavRecording(file, format, depth) }

/** Gets back the end of a recording the app or the phone died in the middle of. Never on one being written. */
fun repairRecording(file: File): Boolean = try {
    repairWav(file)
} catch (e: IOException) {
    AppLog.e("Record", "Could not repair a recording", e)
    false
}

/** What the header of a recording of this app tells; null when it cannot be read. */
fun recordingHeader(file: File): RecordingHeader? = try {
    wavHeader(file)
} catch (e: IOException) {
    AppLog.e("Record", "Could not read a recording", e)
    null
}

/** Those of [RECORD_RATES] the phone says its microphone can be read at. Needs no permission. */
fun microphoneRates(): List<Int> = RECORD_RATES.filter {
    AudioRecord.getMinBufferSize(it, AndroidFormat.CHANNEL_IN_MONO, AndroidFormat.ENCODING_PCM_16BIT) > 0
}

/** The rate the phone itself works at, when it says. */
fun phoneRate(context: Context): Int? = (context.getSystemService(Context.AUDIO_SERVICE) as AudioManager)
    .getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull()

/**
 * Opens the microphone; the caller has the permission to record. Where [channels]
 * or [rate] is refused, what the phone does give is opened: see the format.
 *
 * By default the sound is asked for as it is, without the phone's automatic
 * gain, through the source meant for speech recognition, which Android requires
 * to be left flat. [processed] asks for the phone's ordinary microphone, with
 * whatever the maker does to it.
 */
fun openMicrophone(
    context: Context,
    processed: Boolean = false,
    rate: Int? = null,
    channels: Int = 1,
    phoneMic: Boolean = false,
): Outcome<RecordInput> = outcomeOf {
    val sources = if (processed) {
        listOf(MediaRecorder.AudioSource.MIC)
    } else {
        listOf(MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC)
    }
    // The one asked for; else that of the phone, where nothing is converted on the way
    val rates = listOfNotNull(rate, phoneRate(context), 48_000, 44_100).distinct()
    val encodings = listOf(AndroidFormat.ENCODING_PCM_FLOAT, AndroidFormat.ENCODING_PCM_16BIT)
    var refusal: Exception? = null
    val counts = listOf(channels, 1).distinct()
    for (count in counts) for (rate in rates) for (source in sources) for (encoding in encodings) {
        try {
            val record = create(source, rate, encoding, count) ?: continue
            AppLog.i("Record", "Microphone: source $source, $rate Hz, encoding $encoding, $count channels")
            val manager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            if (phoneMic) {
                // A wish: the system may still use another, and the route then says so
                manager.getDevices(AudioManager.GET_DEVICES_INPUTS)
                    .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }
                    ?.let { record.setPreferredDevice(it) }
            }
            return@outcomeOf MicInput(record, AudioFormat(rate, count), encoding, manager)
        } catch (e: UnsupportedOperationException) {
            refusal = e
        } catch (e: IllegalArgumentException) {
            refusal = e
        }
    }
    throw IOException("The microphone could not be opened", refusal)
}

@SuppressLint("MissingPermission")
private fun create(source: Int, rate: Int, encoding: Int, channels: Int): AudioRecord? {
    val channel = if (channels == 2) AndroidFormat.CHANNEL_IN_STEREO else AndroidFormat.CHANNEL_IN_MONO
    val minimum = AudioRecord.getMinBufferSize(rate, channel, encoding)
    if (minimum <= 0) return null
    // Half a second of room: a slow phone may look away that long without losing sound
    val sample = if (encoding == AndroidFormat.ENCODING_PCM_FLOAT) Float.SIZE_BYTES else Short.SIZE_BYTES
    val record = AudioRecord.Builder()
        .setAudioSource(source)
        .setAudioFormat(
            AndroidFormat.Builder().setEncoding(encoding).setSampleRate(rate).setChannelMask(channel).build(),
        )
        .setBufferSizeInBytes(maxOf(minimum * 2, rate / 2 * sample * channels))
        .build()
    if (record.state == AudioRecord.STATE_INITIALIZED) return record
    record.release()
    return null
}

private class MicInput(
    private val record: AudioRecord,
    override val format: AudioFormat,
    private val encoding: Int,
    private val manager: AudioManager,
) : RecordInput {
    private var shorts = ShortArray(0)
    private var reads = 0

    override var interrupted = false
        private set

    override var route: InputRoute? = null
        private set

    private fun lookAtRoute(): InputRoute? {
        val device = record.routedDevice ?: return null
        val configuration = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) record.activeRecordingConfiguration else null
        val kind = when (device.type) {
            AudioDeviceInfo.TYPE_BUILTIN_MIC -> MicKind.PHONE
            AudioDeviceInfo.TYPE_WIRED_HEADSET -> MicKind.WIRED
            AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET -> MicKind.USB
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO, AudioDeviceInfo.TYPE_BLE_HEADSET -> MicKind.BLUETOOTH
            else -> MicKind.OTHER
        }
        val bluetooth = manager.getDevices(AudioManager.GET_DEVICES_INPUTS)
            .any { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET }
        val effects = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && configuration?.effects?.isNotEmpty() == true
        return InputRoute(kind, configuration?.format?.sampleRate ?: 0, effects, bluetooth)
    }

    override val isFloat = encoding == AndroidFormat.ENCODING_PCM_FLOAT

    override fun start() {
        // Already, when the way was looked at before the recording
        if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) return
        record.startRecording()
        // Refused when a call or another app holds the microphone
        if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) throw IOException("The microphone is busy")
    }

    /**
     * From Android 10 the system says when it feeds this recording silence.
     * Before that, only a call can be told by the mode of the phone.
     */
    private fun silenced() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        record.activeRecordingConfiguration?.isClientSilenced == true
    } else {
        manager.mode == AudioManager.MODE_IN_CALL || manager.mode == AudioManager.MODE_IN_COMMUNICATION
    }

    override fun read(target: FloatArray): Int {
        // Each ask goes to the system: five a second are enough
        if (reads % 10 == 0) interrupted = silenced()
        if (reads++ % 50 == 0) route = lookAtRoute()
        if (isFloat) {
            return record.read(target, 0, target.size, AudioRecord.READ_BLOCKING)
        }
        if (shorts.size < target.size) shorts = ShortArray(target.size)
        val count = record.read(shorts, 0, target.size, AudioRecord.READ_BLOCKING)
        for (i in 0 until count) target[i] = Samples.fromInt16(shorts[i])
        return count
    }

    override fun close() {
        if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) record.stop()
        record.release()
    }
}
