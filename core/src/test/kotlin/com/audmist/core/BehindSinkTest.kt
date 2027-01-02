package com.audmist.core

import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class BehindSinkTest {
    private open class Kept : RecordSink {
        val all = ArrayList<Float>()
        var finished = false
        override fun write(samples: FloatArray, count: Int) {
            all += samples.take(count)
        }

        override fun sync() {}
        override fun finish() {
            finished = true
        }

        override fun close() {}
    }

    @Test(timeout = 10_000)
    fun aStalledDiskDoesNotHoldTheWriterUp() {
        val gate = CountDownLatch(1)
        val kept = object : Kept() {
            override fun write(samples: FloatArray, count: Int) {
                gate.await(5, TimeUnit.SECONDS)
                super.write(samples, count)
            }
        }
        val sink = BehindSink(kept, channels = 2)
        val block = FloatArray(4)
        // The same array again and again, as the recorder hands it over
        for (i in 0 until 50) {
            block.fill(i.toFloat())
            sink.write(block, 4)
        }
        assertEquals(100L, sink.waitingFrames)
        assertEquals(0L, sink.securedFrames)
        gate.countDown()
        sink.finish()
        sink.close()
        assertEquals(200, kept.all.size)
        assertEquals(List(200) { (it / 4).toFloat() }, kept.all)
        assertEquals(100L, sink.securedFrames)
        assertEquals(0L, sink.waitingFrames)
    }

    @Test(timeout = 10_000)
    fun aFailureIsToldAndNothingHangs() {
        val kept = object : Kept() {
            override fun write(samples: FloatArray, count: Int) = throw IOException("full")
        }
        val sink = BehindSink(kept, channels = 1, blocks = 2)
        // More pieces than may wait: must not block for ever after the failure
        runCatching { for (i in 0 until 20) sink.write(FloatArray(4), 4) }
        assertThrows(IOException::class.java) { sink.finish() }
        sink.close()
    }
}
