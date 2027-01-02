package com.audmist.app

import android.os.Looper
import com.audmist.core.AudioFormat
import com.audmist.core.BehindSink
import com.audmist.core.BitDepth
import com.audmist.core.RecordInput
import com.audmist.core.RecordSink
import com.audmist.core.Recorder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RecordingSessionTest {
    private class Steady : RecordInput {
        override val format = AudioFormat(1_000, 1)
        override val isFloat = true
        override fun start() {}
        override fun read(target: FloatArray): Int {
            Thread.sleep(5)
            target.fill(0.5f)
            return target.size
        }
        override fun close() {}
    }

    private object Nowhere : RecordSink {
        override fun write(samples: FloatArray, count: Int) {}
        override fun sync() {}
        override fun finish() {}
        override fun close() {}
    }

    @Test
    fun goesOnWithoutAScreenAndEndsWhenTold() {
        val app = RuntimeEnvironment.getApplication()
        val first = Robolectric.buildActivity(MainActivity::class.java).setup()
        val disk = BehindSink(Nowhere, 1)
        val take = RecordingSession.Take(File(app.filesDir, "a.wav"), Recorder(Steady(), disk) { Long.MAX_VALUE }, disk, BitDepth.FLOAT32)
        RecordingSession.start(app, take)
        assertEquals(RecordingService::class.java.name, shadowOf(app).nextStartedService.component?.className)
        val service = Robolectric.buildService(RecordingService::class.java).create().startCommand(0, 1)
        assertTrue(RecordingSession.protected)

        // Left and thrown away: it goes on
        first.pause().stop().destroy()
        assertNotNull(RecordingSession.take)
        val again = Robolectric.buildActivity(MainActivity::class.java).setup()
        assertNotNull(RecordingSession.take)

        RecordingSession.stop()
        take.worker.join(5_000)
        shadowOf(Looper.getMainLooper()).idle()
        assertNull(RecordingSession.take)
        assertNotNull(RecordingSession.ended)
        again.pause().stop().destroy()
        service.destroy()
    }
}
