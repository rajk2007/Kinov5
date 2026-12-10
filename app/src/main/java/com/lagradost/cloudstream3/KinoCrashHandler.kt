package com.lagradost.cloudstream3

import android.content.Context
import android.util.Log
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

/**
 * V67: the crash handler that actually stays installed. Records the trace
 * to kino_crash.txt, logs it as a KinoMerge ERROR line (so
 * `adb logcat -s KinoMerge` shows the crash even without the file), then
 * chains to the wrapped handler (the ExceptionHandler with the splash
 * relaunch) — the app still restarts from the splash exactly as before.
 *
 * The file is written to getExternalFilesDir(null) — inside the app's own
 * external storage directory, no permission needed, reachable from a file
 * manager as Android/data/com.lagradost.cloudstream3/files/kino_crash.txt.
 */
class KinoCrashHandler(
    private val context: Context,
    private val chained: Thread.UncaughtExceptionHandler? = null,
) : Thread.UncaughtExceptionHandler {

    override fun uncaughtException(thread: Thread, throwable: Throwable) {
        try {
            val sw = StringWriter()
            throwable.printStackTrace(PrintWriter(sw))
            val stackTrace = sw.toString()
            Log.e("KinoMerge", "APP CRASH on ${thread.name}: ${throwable.message}", throwable)
            val dir = context.getExternalFilesDir(null)
            if (dir != null) {
                val file = File(dir, "kino_crash.txt")
                file.writeText(
                    "CRASH ON THREAD: ${thread.name}\nAPP VERSION: ${BuildConfig.VERSION_NAME}\n\n$stackTrace"
                )
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        chained?.uncaughtException(thread, throwable)
    }
}
