package com.audmist.audio.codec

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.security.MessageDigest

private const val EDGE = 65_536

/** A hash of the size of [file], [modified] and both its ends. */
internal fun hashEnds(file: FileChannel, modified: Long): String? = try {
    val size = file.size()
    val digest = MessageDigest.getInstance("SHA-256")
    digest.update(ByteBuffer.allocate(16).putLong(size).putLong(modified).array())
    for (start in listOf(0L, (size - EDGE).coerceAtLeast(0))) {
        val part = ByteBuffer.allocate(minOf(EDGE.toLong(), size - start).toInt())
        while (part.hasRemaining()) {
            if (file.read(part, start + part.position()) < 0) break
        }
        digest.update(part.array())
    }
    digest.digest().joinToString("") { "%02x".format(it) }
} catch (e: IOException) {
    null
}
