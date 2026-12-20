package com.lagradost.cloudstream3.ui.result

import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/** URL-derived language evidence from a direct filename or content-disposition parameter. */
data class UrlLanguageSignals(
    val languages: List<String>,
    val subtitles: List<String>,
)

private val urlLanguageWords = listOf(
    "Tamil", "Telugu", "Kannada", "Malayalam", "Hindi", "English", "Korean", "Japanese",
    "Chinese", "Spanish", "French", "German", "Arabic", "Thai", "Russian", "Portuguese",
    "Italian", "Urdu", "Bengali", "Marathi", "Punjabi",
)

private val urlLanguageByLowercase = urlLanguageWords.associateBy { it.lowercase() }
private val filenameParameter = Regex("(?:filename\\*?|filename)\\s*=\\s*(?:UTF-8''|\\\")?([^;\\\"]+)", RegexOption.IGNORE_CASE)

private fun decodeUrl(value: String): String = runCatching {
    URLDecoder.decode(value, StandardCharsets.UTF_8.name())
}.getOrDefault(value)

private fun filenameCandidates(decodedUrl: String): List<String> {
    val path = decodedUrl.substringBefore('?').substringBefore('#')
        .substringAfterLast('/', missingDelimiterValue = decodedUrl)
    return buildList {
        add(path)
        filenameParameter.findAll(decodedUrl).forEach { add(it.groupValues[1]) }
    }.filter { it.isNotBlank() }.distinct()
}

private fun languageWords(text: String): List<String> {
    val tokens = text.split(Regex("[^A-Za-z]+"))
    return tokens.mapNotNull { urlLanguageByLowercase[it.lowercase()] }.distinct()
}

/**
 * Reads only real language words from a raw URL. Noise such as Multi, Dual, Atmos,
 * codecs, quality markers, and provider names is intentionally not in the word list.
 */
fun extractUrlLanguageSignals(url: String?): UrlLanguageSignals {
    if (url.isNullOrBlank()) return UrlLanguageSignals(emptyList(), emptyList())
    val decoded = decodeUrl(url)
    val texts = filenameCandidates(decoded)
    val languages = texts.flatMap(::languageWords).distinct()
    val hasEnglishSubtitles = texts.any { text ->
        Regex("(?:^|[^A-Za-z])ESubs?(?:[^A-Za-z]|$)", RegexOption.IGNORE_CASE).containsMatchIn(text) ||
            Regex("English\\s+Subs?", RegexOption.IGNORE_CASE).containsMatchIn(text)
    }
    return UrlLanguageSignals(languages, if (hasEnglishSubtitles) listOf("English") else emptyList())
}
