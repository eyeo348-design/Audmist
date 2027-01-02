package com.audmist.core

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** What the header of a recording tells. */
data class RecordingHeader(val format: AudioFormat, val bits: Int, val frames: Long) {
    val millis: Long get() = frames * 1000 / format.sampleRate
}

/** One line of the list of recordings. [millis] is null when the file cannot be read. */
data class SavedRecording(
    val name: String,
    val modified: Long,
    val bytes: Long,
    val millis: Long?,
    val memo: String = "",
)

enum class RecordingOrder(val label: String) {
    NEWEST("الأحدث"),
    OLDEST("الأقدم"),
    LONGEST("الأطول"),
    LARGEST("الأكبر"),
    NAME("الاسم"),
}

/** Those whose name or memo has [query] in it, in the order asked for; equals keep the newest first. */
fun arranged(all: List<SavedRecording>, order: RecordingOrder, query: String = ""): List<SavedRecording> {
    val wanted = query.trim()
    val newest = compareByDescending<SavedRecording> { it.modified }
    val by = when (order) {
        RecordingOrder.NEWEST -> newest
        RecordingOrder.OLDEST -> compareBy<SavedRecording> { it.modified }
        RecordingOrder.LONGEST -> compareByDescending<SavedRecording> { it.millis ?: -1L }.then(newest)
        RecordingOrder.LARGEST -> compareByDescending<SavedRecording> { it.bytes }.then(newest)
        RecordingOrder.NAME -> compareBy<SavedRecording> { it.name.lowercase(Locale.ROOT) }.then(newest)
    }
    return all.filter { it.name.contains(wanted, ignoreCase = true) || it.memo.contains(wanted, ignoreCase = true) }
        .sortedWith(by)
}

private const val LONGEST_NAME = 80

/** A typed name as one a file can carry; null when nothing is left of it. */
fun cleanName(typed: String): String? = typed
    .filterNot { it in "/\\:*?\"<>|" || it.isISOControl() }
    .trim()
    .trimStart('.')
    .take(LONGEST_NAME)
    .trim()
    .ifEmpty { null }

/** When, as a person says it. */
fun dayText(time: Long, now: Long, zone: ZoneId): String {
    val then = Instant.ofEpochMilli(time).atZone(zone)
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val clock = DateTimeFormatter.ofPattern("HH:mm", Locale.US).format(then)
    return when (then.toLocalDate()) {
        today -> "النهارده $clock"
        today.minusDays(1) -> "امبارح $clock"
        else -> "\u2066${then.toLocalDate()}\u2069 $clock"
    }
}
