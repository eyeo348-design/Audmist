package com.audmist.audio

import com.audmist.core.AudioBuffer
import com.audmist.core.Outcome
import java.io.File
import kotlin.random.Random
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DamagedWavTest {
    @get:Rule
    val folder = TemporaryFolder()

    /** Cuts and scrambles a good file many ways: every one must open or fail, never crash. */
    @Test
    fun damagedHeadersNeverThrow() {
        val good = File("../app/src/debug/assets/formats/wav16bit-44100-2.wav").readBytes().copyOf(400)
        val random = Random(7)
        val file = folder.newFile()

        repeat(3000) {
            val bytes = good.copyOf(random.nextInt(good.size + 1))
            if (bytes.isNotEmpty()) {
                repeat(random.nextInt(4)) {
                    // The header is where a wrong byte hurts most
                    bytes[random.nextInt(minOf(bytes.size, 80))] = random.nextInt().toByte()
                }
            }
            file.writeBytes(bytes)

            val result = openWav(file)
            if (result is Outcome.Success) {
                result.value.use { source ->
                    val read = source.read(0, AudioBuffer(source.format, 512))
                    assertTrue(read is Outcome.Success)
                }
            }
        }
    }
}
