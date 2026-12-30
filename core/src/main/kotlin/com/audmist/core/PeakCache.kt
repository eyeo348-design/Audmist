package com.audmist.core

import java.io.File
import java.io.IOException

private const val KEEP_BYTES = 50L * 1024 * 1024

/**
 * Waveform summaries kept on disk, so a file opened before is drawn at once.
 * The ones used longest ago are dropped past [maxBytes]. A damaged or missing
 * entry only means summarising again, so failures are not reported.
 */
class PeakCache(private val folder: File, private val maxBytes: Long = KEEP_BYTES) {
    private fun fileFor(key: String) = File(folder, "$key.peaks")

    fun load(key: String): PeakData? = try {
        val file = fileFor(key)
        val peaks = if (file.isFile) file.inputStream().use { PeakData.read(it, file.length()) } else null
        if (peaks != null) file.setLastModified(System.currentTimeMillis())
        peaks
    } catch (e: IOException) {
        null
    }

    fun save(key: String, peaks: PeakData) {
        try {
            folder.mkdirs()
            // Renamed into place: a killed app leaves no half entry behind
            val temp = File.createTempFile("saving", ".tmp", folder)
            try {
                temp.outputStream().use { peaks.writeTo(it) }
                temp.renameTo(fileFor(key))
            } finally {
                temp.delete()
            }
            trim()
        } catch (e: IOException) {
            AppLog.e("Waveform", "Could not save the summary", e)
        }
    }

    private fun trim() {
        val files = folder.listFiles().orEmpty().sortedByDescending { it.lastModified() }
        var total = 0L
        for (file in files) {
            total += file.length()
            if (total > maxBytes) file.delete()
        }
    }
}
