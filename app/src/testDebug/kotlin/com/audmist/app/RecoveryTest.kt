package com.audmist.app

import android.content.DialogInterface
import android.os.Looper
import com.audmist.audio.createRecording
import com.audmist.core.AudioFormat
import com.audmist.core.Outcome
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
class RecoveryTest {
    private val app = RuntimeEnvironment.getApplication()

    private fun open() {
        ShadowAlertDialog.reset()
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        shadowOf(Looper.getMainLooper()).idle()
        controller.get()
    }

    @Test
    fun offersWhatWasCutOffUntilDecidedAbout() {
        val format = AudioFormat(8_000, 1)
        val file = File(app.filesDir, "recordings/cut.wav").also { it.parentFile!!.mkdirs() }
        // As a killed app leaves it: written and synced, never finished
        val sink = (createRecording(file, format) as Outcome.Success).value
        sink.write(FloatArray(8_000) { 0.25f }, 8_000)
        sink.sync()
        RecordingSession.journal(app).begin(file.name, format)

        open()
        assertNotNull(ShadowAlertDialog.getLatestAlertDialog())
        // Closed without an answer: asked again
        ShadowAlertDialog.getLatestAlertDialog().dismiss()
        open()
        val dialog = ShadowAlertDialog.getLatestAlertDialog()
        assertTrue(shadowOf(dialog).message.toString().contains("00:01.000"))
        dialog.getButton(DialogInterface.BUTTON_NEUTRAL).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(file.exists())
        open()
        assertNull(ShadowAlertDialog.getLatestAlertDialog())
    }

    @Test
    fun aRecordingKilledBeforeAnySoundIsCleared() {
        val file = File(app.filesDir, "recordings/empty.wav").also { it.parentFile!!.mkdirs() }
        (createRecording(file, AudioFormat(8_000, 1)) as Outcome.Success).value.close()
        RecordingSession.journal(app).begin(file.name, AudioFormat(8_000, 1))
        open()
        assertFalse(file.exists())
        assertNull(ShadowAlertDialog.getLatestAlertDialog())
        assertEquals(null, RecordingSession.journal(app).read(file.name))
    }
}
