package com.lagradost.cloudstream3.ui.buildinfo

import com.lagradost.cloudstream3.BuildConfig
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * V67: the build's identity, on a plate. Every Kino build since V63 has
 * shown the same "4.7.0" — so two APKs from two different versions look
 * identical on the phone and nobody can tell what they are testing.
 * The home header chip and Settings > About read from here.
 */
object BuildStamp {
    /** "V67" from a versionName like "4.7.2-V67" (fallback: "V?"). */
    fun versionTag(): String {
        val name = BuildConfig.VERSION_NAME
        val idx = name.lastIndexOf('-')
        return if (idx > 0 && idx < name.length - 1) name.substring(idx + 1) else "V?"
    }

    /** "12 Dec 2026 05:41" — UTC, minute resolution. */
    fun buildTime(): String = runCatching {
        val fmt = SimpleDateFormat("d MMM yyyy HH:mm", Locale.US)
        fmt.timeZone = TimeZone.getTimeZone("UTC")
        fmt.format(Date(BuildConfig.BUILD_DATE))
    }.getOrDefault("unknown")

    /** The one-liner for the home chip. */
    fun short(): String = "${versionTag()} · ${buildTime()}"
}
