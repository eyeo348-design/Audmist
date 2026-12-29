package com.audmist.audio

import com.audmist.core.AudioBuffer
import com.audmist.core.Outcome
import com.audmist.core.PROJECT_SAMPLE_RATE
import com.audmist.core.resampledTo
import java.io.File
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Real WAV files made by another program, the same ones the app's format check uses. */
class WavVariantsTest {
    private val files = File("../app/src/debug/assets/formats")
        .listFiles { file -> file.extension == "wav" }.orEmpty()

    @Test
    fun everyDepthAndRateGivesTheSameTone() {
        assertEquals(5, files.size)
        for (file in files) {
            val (_, rate, channels) = file.nameWithoutExtension.split('-')
            (openWav(file) as Outcome.Success).value.use { source ->
                assertEquals(file.name, rate.toInt(), source.format.sampleRate)
                assertEquals(file.name, channels.toInt(), source.format.channels)
                assertEquals(file.name, rate.toLong() / 2, source.totalFrames)

                val converted = source.resampledTo(PROJECT_SAMPLE_RATE)
                val buffer = AudioBuffer(converted.format, PROJECT_SAMPLE_RATE)
                assertEquals(file.name, Outcome.Success(PROJECT_SAMPLE_RATE / 2), converted.read(0, buffer))
                for (c in 0 until converted.format.channels) {
                    var power = 0.0
                    for (i in 4800 until 19200) power += (buffer.channel(c)[i] * buffer.channel(c)[i]).toDouble()
                    assertTrue(file.name, sqrt(power / 14400) in 0.34..0.37)
                }
            }
        }
    }
}
