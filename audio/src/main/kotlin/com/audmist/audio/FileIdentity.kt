package com.audmist.audio

import com.audmist.audio.codec.digestOf
import com.audmist.audio.codec.hashEnds
import java.io.InputStream
import java.nio.channels.FileChannel

/**
 * Names a file by what is in it, so that it is known again however it is picked:
 * its size, the time it was [modified] and both its ends. Null when the file
 * cannot be read at any position, as some providers only stream. The position
 * of [file] does not move.
 */
fun fingerprint(file: FileChannel, modified: Long): String? = hashEnds(file, modified)

/**
 * A SHA-256 of every byte, to prove that a file has not changed. Reads all of
 * it: not for the UI thread. Null when cancelled. [input] is not closed.
 */
fun contentDigest(input: InputStream, isCancelled: () -> Boolean = { false }): String? =
    digestOf(input, isCancelled)
