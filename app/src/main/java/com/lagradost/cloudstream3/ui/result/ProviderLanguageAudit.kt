package com.lagradost.cloudstream3.ui.result

import android.util.Log

/** Bounded evidence for the last provider page and the candidates passed to its download sheet. */
data class ProviderLanguageAuditSnapshot(
    val fetchStatus: String,
    val pageLinkCount: Int,
    val loadedLinkCount: Int,
    val pageLanguageCounts: Map<String, Int>,
    val loadedLanguageCounts: Map<String, Int>,
    val pageSamples: List<String>,
    val loadedSamples: List<String>,
) {
    fun format(): String = buildString {
        appendLine("=== PROVIDER LANGUAGE AUDIT (last result page) ===")
        appendLine("fetch=$fetchStatus pageDownloadLinks=$pageLinkCount loadedSheetCandidates=$loadedLinkCount")
        appendLine("pageLanguages=${pageLanguageCounts.entries.joinToString(",") { "${it.key}:${it.value}" }.ifBlank { "(none)" }}")
        appendLine("loadedLanguages=${loadedLanguageCounts.entries.joinToString(",") { "${it.key}:${it.value}" }.ifBlank { "(none)" }}")
        pageSamples.take(3).forEach { appendLine("page-sample=$it") }
        loadedSamples.take(2).forEach { appendLine("loaded-sample=$it") }
    }.trimEnd()
}

object ProviderLanguageAudit {
    private const val TAG = "ProviderLanguageAudit"
    @Volatile private var latest = ProviderLanguageAuditSnapshot(
        fetchStatus = "not-recorded",
        pageLinkCount = 0,
        loadedLinkCount = 0,
        pageLanguageCounts = emptyMap(),
        loadedLanguageCounts = emptyMap(),
        pageSamples = emptyList(),
        loadedSamples = emptyList(),
    )

    fun beginPageFetch() {
        latest = ProviderLanguageAuditSnapshot(
            fetchStatus = "fetching",
            pageLinkCount = 0,
            loadedLinkCount = 0,
            pageLanguageCounts = emptyMap(),
            loadedLanguageCounts = emptyMap(),
            pageSamples = emptyList(),
            loadedSamples = emptyList(),
        )
    }

    fun recordLoadedCandidates(candidates: List<LinkCandidate>) {
        val loadedCounts = candidates.flatMap(::languagesForCandidate)
            .groupingBy { it }.eachCount().toSortedMap()
        latest = latest.copy(
            loadedLinkCount = candidates.size,
            loadedLanguageCounts = loadedCounts,
            loadedSamples = candidates.take(2).map { candidate ->
                "${candidate.linkLabel.take(100)} -> ${languagesForCandidate(candidate).joinToString("+")}".take(160)
            },
        )
        Log.i(TAG, latest.format())
    }

    fun recordPageAudit(page: ProviderPageLanguageResult) {
        latest = latest.copy(
            fetchStatus = page.fetchStatus,
            pageLinkCount = page.downloads.size,
            pageLanguageCounts = page.languageCounts,
            pageSamples = page.downloads.take(3).map { link ->
                "${link.sectionHeading.take(48)} | ${link.label.take(64)} | ${link.url.take(88)} | ${link.languageTokens.joinToString("+")}".take(220)
            },
        )
        Log.i(TAG, latest.format())
    }

    fun snapshot(): String = latest.format()
}
