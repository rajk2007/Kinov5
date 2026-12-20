package com.rajk2007.kino.debug

import android.util.Log
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

/** Process-lifetime lifecycle evidence for diagnosing activity/process recreation. */
object KinoLifecycleLog {
    private const val MAX_ENTRIES = 100
    private val lock = Any()
    private val entries = ArrayDeque<String>()

    fun log(event: String, details: String = "") {
        synchronized(lock) {
            val timestamp = SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date())
            val suffix = if (details.isBlank()) "" else " | $details"
            val line = "$timestamp | $event$suffix"
            entries.addLast(line)
            while (entries.size > MAX_ENTRIES) entries.removeFirst()
            Log.i("KinoLifecycle", line)
        }
    }

    fun snapshot(): List<String> = synchronized(lock) { entries.toList() }
}
