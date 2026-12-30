package com.audmist.audio

import com.audmist.audio.codec.hashEnds
import java.nio.channels.FileChannel

/**
 * Names a file by what is in it, so that it is known again however it is picked:
 * its size, the time it was [modified] and both its ends. Null when the file
 * cannot be read at any position, as some providers only stream. The position
 * of [file] does not move.
 */
fun fingerprint(file: FileChannel, modified: Long): String? = hashEnds(file, modified)
