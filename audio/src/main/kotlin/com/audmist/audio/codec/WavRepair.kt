package com.audmist.audio.codec

import com.audmist.core.AudioFormat
import com.audmist.core.RecordingHeader
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

private const val HEADER = 44
private const val DATA_SIZE_AT = 40

/**
 * A recording cut off in the middle has its sound on the disk but a header that
 * tells of less of it. Sets the header by the length of the file. Only for
 * files written by [PcmWavWriter]. True when something was got back.
 */
internal fun repairWav(file: File): Boolean = RandomAccessFile(file, "rw").use { out ->
    if (out.length() <= HEADER) return false
    val bytes = ByteArray(HEADER)
    out.readFully(bytes)
    val header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    val isOurs = String(bytes, 0, 4, Charsets.US_ASCII) == "RIFF" && String(bytes, 36, 4, Charsets.US_ASCII) == "data"
    val frame = header.getShort(32).toInt()
    if (!isOurs || frame <= 0) return false
    val told = header.getInt(DATA_SIZE_AT).toLong() and 0xFFFF_FFFFL
    // A last frame that is only partly there is left out
    val there = (out.length() - HEADER) / frame * frame
    if (there <= told) return false
    for ((at, value) in listOf(4 to there + HEADER - 8, DATA_SIZE_AT to there)) {
        header.putInt(at, value.toInt())
        out.seek(at.toLong())
        out.write(bytes, at, 4)
    }
    true
}

/** The header of a file of ours; null for any other file. */
internal fun wavHeader(file: File): RecordingHeader? = RandomAccessFile(file, "r").use { input ->
    if (input.length() < HEADER) return null
    val bytes = ByteArray(HEADER)
    input.readFully(bytes)
    val header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
    val channels = header.getShort(22).toInt()
    val rate = header.getInt(24)
    val frame = header.getShort(32).toInt()
    if (String(bytes, 36, 4, Charsets.US_ASCII) != "data" || frame <= 0 || channels <= 0 || rate <= 0) return null
    val frames = (header.getInt(DATA_SIZE_AT).toLong() and 0xFFFF_FFFFL) / frame
    RecordingHeader(AudioFormat(rate, channels), header.getShort(34).toInt(), frames)
}
