package com.audmist.core

import java.io.File

/**
 * Deletes files left in [folder] by a run that was killed before it could tidy
 * up, such as a half decoded WAV of hundreds of megabytes. Only files older
 * than [before] go, so nothing made by this run is touched. Returns the bytes
 * freed.
 */
fun deleteLeftovers(folder: File, before: Long): Long {
    var freed = 0L
    for (file in folder.listFiles().orEmpty()) {
        if (!file.isFile || file.lastModified() >= before) continue
        val size = file.length()
        if (file.delete()) freed += size
    }
    return freed
}
