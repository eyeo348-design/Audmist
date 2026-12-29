package com.audmist.audio

/**
 * Where the time of one decoding went. Reading runs beside the codec, so the
 * parts do not add up to [totalMillis].
 */
data class DecodeTimings(val readMillis: Long, val writeMillis: Long, val totalMillis: Long)
