package com.audmist.core

import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/**
 * Lets the player and the waveform read one source in turn. The turns are fair,
 * so a long summary never keeps the player waiting for more than one read.
 */
class SharedSource(private val inner: AudioSource) : AudioSource {
    private val lock = ReentrantLock(true)

    override val format get() = inner.format
    override val totalFrames get() = inner.totalFrames
    override val readyFrames get() = inner.readyFrames

    override fun read(startFrame: Long, buffer: AudioBuffer): Outcome<Int> =
        lock.withLock { inner.read(startFrame, buffer) }

    override fun close() = lock.withLock { inner.close() }
}
