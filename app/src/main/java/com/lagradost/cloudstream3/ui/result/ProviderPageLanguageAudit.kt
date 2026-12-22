package com.lagradost.cloudstream3.ui.result

import org.jsoup.Jsoup
import java.net.HttpURLConnection
import java.net.URL

/** One provider-page link, retaining the language heading that applies to it. */
data class ProviderPageDownload(
    val sectionHeading: String,
    val label: String,
    val url: String,
    val quality: Int?,
    val languageTokens: List<String>,
)

data class ProviderPageLanguageResult(
    val fetchStatus: String,
    val downloads: List<ProviderPageDownload>,
) {
    val languageCounts: Map<String, Int>
        get() = downloads.flatMap { it.languageTokens }.groupingBy { it }.eachCount().toSortedMap()
}

/**
 * Best-effort audit for the page behind an HDHub4u result. The provider's current extractor
 * flattens the article anchors to quality/server labels, so the nearby language heading is lost.
 * This parser only reads page evidence; it never creates a candidate or adds a language unless
 * an already-loaded HDHub4u candidate matches a quality present on the page.
 */
object ProviderPageLanguageAudit {
    private val qualityRegex = Regex("\\b(144|240|360|480|576|720|1080|1440|2160)p\\b|\\b4k\\b", RegexOption.IGNORE_CASE)
    private val downloadHosts = listOf("hubdrive", "hubcdn", "greenmotors", "4khdhub", "pixeldrain", "hubcloud", "gdtot")

    fun parseHtml(html: String, pageUrl: String): ProviderPageLanguageResult = runCatching {
        val document = Jsoup.parse(html, pageUrl)
        val content = document.selectFirst("section.left-wrapper")
            ?: document.selectFirst(".entry-content")
            ?: document.body()
        var languageHeading = ""
        var languageContext = emptyList<String>()
        val result = mutableListOf<ProviderPageDownload>()

        for (element in content.select("*")) {
            when (element.tagName().lowercase()) {
                "h2", "h3", "h4", "h5" -> {
                    val text = element.text().replace(Regex("\\s+"), " ").trim()
                    val tokens = parseLanguageTokens(text)
                    if (tokens.isNotEmpty()) {
                        languageHeading = text.take(180)
                        languageContext = tokens
                    }
                }
                "a" -> {
                    val label = element.text().replace(Regex("\\s+"), " ").trim()
                    val href = element.absUrl("href").ifBlank { element.attr("href") }.trim()
                    val host = runCatching { URL(href).host.lowercase() }.getOrDefault("")
                    val lowerLabel = label.lowercase()
                    val isWatch = "watch" in lowerLabel || "player" in lowerLabel || host.contains("hdplay4u")
                    val qualityMatch = qualityRegex.find(label)
                    val providerDownload = downloadHosts.any { host.contains(it) }
                    if (href.startsWith("http", true) && providerDownload && !isWatch && qualityMatch != null) {
                        val qualityText = qualityMatch.value
                        val quality = if (qualityText.equals("4k", true)) 2160 else qualityText.removeSuffix("p").toIntOrNull()
                        result += ProviderPageDownload(
                            sectionHeading = languageHeading.ifBlank { "(no language heading)" },
                            label = label.take(180),
                            url = href.take(500),
                            quality = quality,
                            languageTokens = languageContext,
                        )
                    }
                }
            }
        }
        ProviderPageLanguageResult("ok", result)
    }.getOrElse {
        ProviderPageLanguageResult("parse-error:${it.javaClass.simpleName}", emptyList())
    }

    fun fetch(pageUrl: String): ProviderPageLanguageResult {
        val parsed = runCatching { URL(pageUrl) }.getOrElse {
            return ProviderPageLanguageResult("invalid-url", emptyList())
        }
        if (!parsed.host.contains("hdhub4u", ignoreCase = true)) {
            return ProviderPageLanguageResult("not-hdhub4u", emptyList())
        }
        return runCatching {
            val connection = (parsed.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 10_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36")
                setRequestProperty("Referer", "${parsed.protocol}://${parsed.authority}/")
            }
            try {
                connection.connect()
                if (connection.responseCode !in 200..299) {
                    ProviderPageLanguageResult("http-${connection.responseCode}", emptyList())
                } else {
                    parseHtml(connection.inputStream.bufferedReader().use { it.readText() }, pageUrl)
                }
            } finally {
                connection.disconnect()
            }
        }.getOrElse { ProviderPageLanguageResult("fetch-error:${it.javaClass.simpleName}", emptyList()) }
    }

    fun enrichCandidates(
        candidates: List<LinkCandidate>,
        page: ProviderPageLanguageResult,
    ): List<LinkCandidate> {
        if (page.fetchStatus != "ok" || page.downloads.isEmpty()) return candidates
        return candidates.map { candidate ->
            if (!candidate.providerName.contains("hdhub4u", true) && !candidate.linkLabel.contains("hdhub4u", true)) {
                return@map candidate
            }
            val quality = qualityRegex.find(candidate.linkLabel + " " + candidate.url.orEmpty())?.value?.let {
                if (it.equals("4k", true)) 2160 else it.removeSuffix("p").toIntOrNull()
            } ?: return@map candidate
            val matching = page.downloads.filter { it.quality == quality }
            val contexts = matching.map { it.languageTokens }.distinct()
            val tokens = contexts.singleOrNull().orEmpty()
            if (tokens.isEmpty()) candidate else candidate.copy(
                probeLabel = listOfNotNull(candidate.probeLabel, tokens.joinToString(" ")).joinToString(" "),
            )
        }
    }
}
