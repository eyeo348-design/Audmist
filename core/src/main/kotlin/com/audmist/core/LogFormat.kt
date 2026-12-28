package com.audmist.core

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun LogEntry.format(): String {
    val time = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date(timeMillis))
    val line = "$time ${level.name} [$tag] $message"
    return if (stackTrace == null) line else "$line\n$stackTrace"
}
