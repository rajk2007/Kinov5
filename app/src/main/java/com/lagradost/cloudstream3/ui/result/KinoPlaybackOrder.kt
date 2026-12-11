package com.lagradost.cloudstream3.ui.result

import com.lagradost.cloudstream3.CloudStreamApp

/**
 * V68: one place for the playback preferences and the language-aware
 * source order that replaces the KDesa-only order (kdesaSourceTier).
 *
 *  - "kino"/"preferred_audio_language": the language playback should
 *    start on (default "Hindi"). Rows that NAME the language
 *    ("Orion · Hindi") tier right after multi-audio masters, and
 *    multi-audio streams START on this language's audio track when the
 *    user has not picked one.
 *  - "kino"/"merge_other_providers": when on (default), playing a title
 *    also searches every other ENABLED provider for the same
 *    movie/episode and streams their links into the player as extra
 *    source rows (the track sheet's source list grows while loading).
 */
private const val PREFS_FOLDER = "kino"
private const val PREF_PREFERRED_LANGUAGE = "preferred_audio_language"
private const val PREF_MERGE_PROVIDERS = "merge_other_providers"
const val DEFAULT_PREFERRED_LANGUAGE = "Hindi"

fun kinoPreferredAudioLanguage(): String =
    CloudStreamApp.getKey(PREFS_FOLDER, PREF_PREFERRED_LANGUAGE, DEFAULT_PREFERRED_LANGUAGE)
        ?: DEFAULT_PREFERRED_LANGUAGE

fun kinoMergeOtherProviders(): Boolean =
    CloudStreamApp.getKey(PREFS_FOLDER, PREF_MERGE_PROVIDERS, true) ?: true

/** Common audio languages with the ISO tag streams report tracks with. */
val kinoAudioLanguages: List<Pair<String, String>> = listOf(
    "Hindi" to "hi",
    "English" to "en",
    "Tamil" to "ta",
    "Telugu" to "te",
    "Malayalam" to "ml",
    "Kannada" to "kn",
    "Bengali" to "bn",
    "Punjabi" to "pa",
    "Marathi" to "mr",
    "Urdu" to "ur",
)

/** The picker list shown in the profile's "Preferred audio language" dialog. */
val kinoAudioLanguageOptions: List<String> = kinoAudioLanguages.map { it.first } + "Any"

fun kinoPreferredAudioIso(language: String): String? =
    kinoAudioLanguages.firstOrNull { it.first.equals(language, ignoreCase = true) }?.second

/**
 * V68: the playback filter — drop ONLY the KDesa mirrors the user
 * rejected (Vela/Atlas/Evion/Selfhost/Titan/Lyra) and torrents.
 * Everything else stays playable: the shortlisted sources
 * (Vexon/Orion/BigBang) AND the arbitrary names other providers emit
 * ("Sweetfox. Vidout.1080p", "Vidly.multi-dub.1080p") — those are the
 * companion links the merge adds, so the old shortlist filter
 * (isKinoAllowedSource) would have thrown them away. The download sheet
 * keeps using isKinoAllowedSource; only playback uses this.
 */
fun isKinoPlaybackSource(name: String?): Boolean {
    if (name.isNullOrBlank()) return true
    val lower = name.lowercase()
    // V69: 10Gbps never works (Raj) — its links never reach the sheet.
    if (lower.contains("10gbps") || lower.contains("10 gbps")) return false
    val mirrorTokens = listOf("vela", "atlas", "evion", "selfhost", "titan", "lyra")
    return mirrorTokens.none { lower.contains(it) }
}

/**
 * V68: the order playback picks sources in — multi-audio masters first
 * (their language list is the richest, and playback starts them on the
 * preferred track), then single-audio rows that NAME the preferred
 * language, then original-audio mirrors (BigBang, "Original" rows), then
 * other named languages, then unknown names. Replaces kdesaSourceTier
 * (Vexon/Orion/BigBang), which only knew KDesa's names.
 */
fun kinoLinkLanguageTier(
    name: String?,
    preferred: String = kinoPreferredAudioLanguage(),
): Int {
    if (name.isNullOrBlank()) return 4
    val n = name.trim()
    val lower = n.lowercase()
    val prefLower = preferred.lowercase()

    // 0: multi-audio masters — Vexon and any name that says multi/dual audio.
    // V69: PlayDrive and HDStream4u sit above even those — Raj: they work
    // most of the time, so playback STARTS there.
    if (lower.contains("playdrive") || lower.contains("hdstream4u")) return -1
    if (n.contains("Vexon", ignoreCase = true)) return 0
    if (lower.contains("multi") || lower.contains("dual audio") || lower.contains("dual-audio")) return 0

    // 1: single-audio rows that name the preferred language.
    parseKdesaLanguage(n)?.let { if (it.lowercase().contains(prefLower)) return 1 }
    if (lower == prefLower || lower.startsWith("$prefLower ") || lower.startsWith("$prefLower·")) return 1
    if (Regex("""\b$prefLower\b""").containsMatchIn(lower)) return 1

    // 2: original-audio mirrors (BigBang and friends, "Original" rows).
    if (kdesaLanguageLabel(n) != null || lower == "original" || lower.startsWith("original")) return 2

    // 3: rows that name some other language.
    if (parseKdesaLanguage(n) != null || parseLanguageFromLinkName(n) != null) return 3

    // 4: unknown.
    return 4
}
