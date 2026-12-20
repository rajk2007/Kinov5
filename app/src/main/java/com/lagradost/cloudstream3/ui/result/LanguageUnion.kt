package com.lagradost.cloudstream3.ui.result

/** A single download candidate as seen by the language-union layer. */
data class LinkCandidate(
    val providerName: String,
    val linkLabel: String,
    val probeLabel: String? = null,
    val resultTitle: String,
)

private val unionLanguageTokens = listOf(
    "tamil", "telugu", "kannada", "malayalam", "hindi", "english", "korean", "japanese",
    "chinese", "spanish", "french", "german", "arabic", "thai", "russian", "portuguese",
    "italian", "urdu", "bengali", "marathi", "punjabi",
)

private val canonicalLanguageNames = mapOf(
    "tamil" to "Tamil", "telugu" to "Telugu", "kannada" to "Kannada", "malayalam" to "Malayalam",
    "hindi" to "Hindi", "english" to "English", "korean" to "Korean", "japanese" to "Japanese",
    "chinese" to "Chinese", "mandarin" to "Chinese", "cantonese" to "Chinese", "spanish" to "Spanish",
    "french" to "French", "german" to "German", "arabic" to "Arabic", "thai" to "Thai",
    "russian" to "Russian", "portuguese" to "Portuguese", "italian" to "Italian", "urdu" to "Urdu",
    "bengali" to "Bengali", "marathi" to "Marathi", "punjabi" to "Punjabi",
)

fun parseLanguageTokens(text: String): List<String> {
    val lower = text.lowercase()
    val tokens = unionLanguageTokens.filter { token ->
        Regex("(?<![a-z])${Regex.escape(token)}(?![a-z])").containsMatchIn(lower)
    }.map { canonicalLanguageNames.getValue(it) }.toMutableList()
    if (Regex("(?<![a-z])(?:mandarin|cantonese)(?![a-z])").containsMatchIn(lower)) tokens += "Chinese"
    return tokens.distinct()
}

/** Languages contributed by one candidate. Probe and link labels are merged; title is fallback only. */
fun languagesForCandidate(candidate: LinkCandidate): List<String> {
    val probe = candidate.probeLabel.orEmpty().let(::parseLanguageTokens)
    val label = parseLanguageTokens(candidate.linkLabel)
    val direct = (probe + label).distinct()
    if (direct.isNotEmpty()) return direct
    val title = parseLanguageTokens(candidate.resultTitle)
    return if (title.size == 1) title else listOf("Original")
}

/** First encounter order for real languages, with Original guaranteed last and never omitted. */
fun buildLanguageUnion(candidates: List<LinkCandidate>): List<String> {
    val union = linkedSetOf<String>()
    candidates.forEach { union += languagesForCandidate(it) }
    if (union.isEmpty()) union += "Original"
    val originals = union.filter { it.equals("Original", ignoreCase = true) }
    val real = union.filterNot { it.equals("Original", ignoreCase = true) }
    return real + originals
}
