package com.lagradost.cloudstream3.ui.result

import android.util.Log

/**
 * V116: bounded evidence for the last provider result page as it reaches the sheet.
 * The HDHub4u extractor is an external plugin, so the app core cannot retain its raw HTML.
 */
data class ProviderLanguageAuditSnapshot(
    val fetchStatus: String,
    val pageLinkCount: Int,
    val loadedLinkCount: Int,
    val pageLanguageCounts: Map<String, Int>,
    val loadedLanguageCounts: Map<String, Int>,
    val samples: List<String>,
) {
    fun format(): String = buildString {
        appendLine("=== PROVIDER LANGUAGE AUDIT (last result page) ===")
        appendLine("fetch=$fetchStatus pageLinks=$pageLinkCount loadedLinks=$loadedLinkCount")
        appendLine("pageLanguages=${pageLanguageCounts.entries.joinToString(",") { "${it.key}:${it.value}" }.ifBlank { "(none)" }}")
        appendLine("loadedLanguages=${loadedLanguageCounts.entries.joinToString(",") { "${it.key}:${it.value}" }.ifBlank { "(none)" }}")
        samples.take(5).forEach { appendLine("sample=$it") }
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
        samples = emptyList(),
    )

    fun recordLoadedCandidates(candidates: List<LinkCandidate>, fetchStatus: String = "plugin-page-loaded") {
        val loadedCounts = candidates.flatMap { languagesForCandidate(it) }
            .groupingBy { it }.eachCount().toSortedMap()
        latest = ProviderLanguageAuditSnapshot(
            fetchStatus = fetchStatus,
            pageLinkCount = candidates.size,
            loadedLinkCount = candidates.size,
            pageLanguageCounts = loadedCounts,
            loadedLanguageCounts = loadedCounts,
            samples = candidates.take(5).map { candidate ->
                "${candidate.linkLabel} -> ${languagesForCandidate(candidate).joinToString("+")}"
            },
        )
        Log.i(TAG, latest.format())
    }

    fun recordPageAudit(
        fetchStatus: String,
        pageLinkCount: Int,
        pageLanguageCounts: Map<String, Int>,
        samples: List<String> = emptyList(),
    ) {
        val current = latest
        latest = current.copy(
            fetchStatus = fetchStatus,
            pageLinkCount = pageLinkCount,
            pageLanguageCounts = pageLanguageCounts.toSortedMap(),
            samples = samples.take(5),
        )
        Log.i(TAG, latest.format())
    }

    fun snapshot(): String = latest.format()
}
