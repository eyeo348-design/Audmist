package com.audmist.audio.codec

import java.io.InputStream
import java.security.MessageDigest

private const val BLOCK = 64 * 1024

internal fun digestOf(input: InputStream, isCancelled: () -> Boolean): String? {
    val digest = MessageDigest.getInstance("SHA-256")
    val block = ByteArray(BLOCK)
    while (!isCancelled()) {
        val count = input.read(block)
        if (count < 0) return digest.digest().joinToString("") { "%02x".format(it) }
        digest.update(block, 0, count)
    }
    return null
}
