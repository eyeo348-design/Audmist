package com.audmist.audio

/**
 * Where the time of one decoding went: pulling data out of the file, waiting for
 * Android's codec, and writing the result to the cache.
 */
data class DecodeTimings(val readMillis: Long, val codecMillis: Long, val writeMillis: Long) {
    val totalMillis: Long get() = readMillis + codecMillis + writeMillis
}
