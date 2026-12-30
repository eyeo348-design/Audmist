package com.audmist.audio

import android.os.Looper
import android.os.ParcelFileDescriptor
import com.audmist.core.AppError
import com.audmist.core.AudioSource
import com.audmist.core.Outcome
import com.audmist.core.flatMap
import com.audmist.core.outcomeOf
import java.io.File
import java.nio.channels.FileChannel

/**
 * An opened audio file. Whatever its format was, [source] gives Float32 PCM.
 *
 * [wasDecoded] is false when the original is read in place, and true when it was
 * first decoded into the cache file, which the caller deletes when done with it.
 * [isIncomplete] warns that the file seems cut off: what could be read is kept.
 */
class ImportedAudio(
    val source: AudioSource,
    val wasDecoded: Boolean,
    val isIncomplete: Boolean = false,
    /** Null when nothing was decoded. */
    val timings: DecodeTimings? = null,
)

/**
 * The single way to open a user's file. The format is detected from the content,
 * not the name: supported WAV files are read directly, everything else is
 * decoded into [cache] by Android's codecs.
 *
 * [input] stays owned by the caller and may be closed as soon as this returns.
 * Slow: never call on the UI thread. A long compressed file can be played
 * before it is ready: [onPlayable] gets its source, on this thread, as soon as
 * the start is decoded. That same source comes back in the result, and belongs
 * to whoever got it, also when this then fails or is cancelled.
 */
fun openAudio(
    input: ParcelFileDescriptor,
    cache: File,
    isCancelled: () -> Boolean = { false },
    onProgress: (Float) -> Unit = {},
    onPlayable: ((AudioSource) -> Unit)? = null,
): Outcome<ImportedAudio> {
    // Fails loudly in testing rather than freezing the screen for a user
    check(Looper.myLooper() != Looper.getMainLooper()) { "openAudio on the UI thread" }
    // A duplicate, so that the source outlives [input]
    return outcomeOf { ParcelFileDescriptor.AutoCloseInputStream(input.dup()).channel }.flatMap { channel ->
        readDirectlyOrDecode(channel) {
            decodeToWav(input.fileDescriptor, cache, isCancelled, onProgress, onPlayable)
        }
    }
}

/** Takes ownership of [channel]. */
internal fun readDirectlyOrDecode(
    channel: FileChannel,
    decode: () -> Outcome<ImportedAudio>,
): Outcome<ImportedAudio> = when (val direct = openWav(channel)) {
    is Outcome.Success -> Outcome.Success(ImportedAudio(direct.value, wasDecoded = false))
    // Not a WAV we can read ourselves. A damaged WAV is reported, not retried
    is Outcome.Failure ->
        if (direct.error is AppError.UnsupportedFormat) {
            decode()
        } else {
            direct
        }
}
