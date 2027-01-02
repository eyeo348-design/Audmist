package com.audmist.app

import android.app.AlertDialog
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import com.audmist.core.AudioFormat
import com.audmist.core.BehindSink
import com.audmist.core.BitDepth
import com.audmist.core.RecordInput
import com.audmist.core.RecordSink
import com.audmist.core.Recorder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
import org.robolectric.shadows.ShadowAlertDialog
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

    private fun edits(view: View): List<EditText> = when (view) {
        is EditText -> listOf(view)
        is ViewGroup -> (0 until view.childCount).flatMap { edits(view.getChildAt(it)) }
        else -> emptyList()
    }

    @Test
    fun goesOnWithoutAScreenAndEndsWhenTold() {
        val app = RuntimeEnvironment.getApplication()
        val first = Robolectric.buildActivity(MainActivity::class.java).setup()
        val files = RecordingFiles(app)
        val disk = BehindSink(Nowhere, 1)
        val take = RecordingSession.Take(File(files.folder.also { it.mkdirs() }, "a.wav"), Recorder(Steady(), disk) { Long.MAX_VALUE }, disk, BitDepth.FLOAT32)
        take.file.writeText("x")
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

        // Asked for its name and a memo, once it has stopped
        val dialog = ShadowAlertDialog.getLatestAlertDialog() as AlertDialog
        val fields = edits(dialog.window!!.decorView)
        fields[0].setText("درس / أول")
        fields[1].setText(" مراجعة ")
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val named = File(files.folder, "درس  أول.wav")
        assertTrue(named.exists())
        assertEquals("مراجعة", files.memo(named))

        // Straight on to the editor, and back from it to where it was recorded
        val activity = again.get()
        fun part(name: String) = activity.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(activity)
        val record = part("recordScreen") as RecordScreen
        val player = part("playTest") as PlayTest
        assertFalse(record.isShown)
        assertTrue(player.back())
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(record.isShown)
        again.pause().stop().destroy()
        service.destroy()
    }
}
