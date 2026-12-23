package com.lagradost.cloudstream3.ui.result

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class DownloadOptionsSheetTest {
    @Test
    fun languageParserReturnsEveryNamedLanguageOnce() {
        assertEquals(
            listOf("Hindi", "English"),
            parseAllLanguagesFromLinkName("Breaking.Bad.S05.E01.720p.BluRay.Hindi.ORG.2.0-English.x264-HDHub4u.Tv.mkv", "Hindi"),
        )
    }

    @Test
    fun canonicalQualityTiersCollapseAndOrder() {
        val cases = mapOf(
            "2160p" to "2160p",
            "4K" to "2160p",
            "1080p" to "1080p",
            "1920x804" to "1080p",
            "1920×804 (1080p)" to "1080p",
            "720p" to "720p",
            "480p" to "480p",
            "576p" to "576p",
            "Auto (best: 1080p)" to "Auto",
            "garbage input" to "Auto",
        )
        cases.forEach { (input, expected) -> assertEquals(input, expected, canonicalQualityTier(input)) }
    }

    @Test
    fun realScenePageFixtureRetainsAllDownloadLinksAndFiveLanguage4kCandidate() {
        val html = javaClass.classLoader!!.getResource("scene-2026-hdhub4u.html")!!.readText()
        val page = ProviderPageLanguageAudit.parseHtml(html, "https://new18.hdhub4u.cl/scene-2026-hindi-webrip-full-movie/")

        assertEquals("ok", page.fetchStatus)
        assertEquals(9, page.downloads.size)
        assertEquals(mapOf("Hindi" to 9, "Kannada" to 1, "Malayalam" to 1, "Tamil" to 9, "Telugu" to 1), page.languageCounts)
        val fiveLanguages = listOf("Hindi", "Tamil", "Telugu", "Kannada", "Malayalam").sorted()
        assertEquals(fiveLanguages, page.downloads.last().languageTokens.sorted())

        val candidate = LinkCandidate(
            providerName = "[HDHub4u]",
            linkLabel = "[HDHub4u] 2160p HubDrive",
            resultTitle = "Scene (2026)",
            url = "https://cdn.example/video-2160p.mp4",
        )
        val enriched = ProviderPageLanguageAudit.enrichCandidates(listOf(candidate), page).single()
        assertEquals(fiveLanguages, languagesForCandidate(enriched).sorted())
    }

    @Test
    fun languageSummaryUsesFirstTwoAndMoreWithoutDanglingPunctuation() {
        assertEquals("—", formatLanguageSummary(emptyList()))
        assertEquals("Hindi", formatLanguageSummary(listOf("Hindi")))
        assertEquals("Tamil, Hindi", formatLanguageSummary(listOf("Tamil", "Hindi")))
        assertEquals("Tamil, Hindi +1", formatLanguageSummary(listOf("Tamil", "Hindi", "Telugu")))
        assertEquals("Tamil, Hindi +3", formatLanguageSummary(listOf("Tamil", "Hindi", "Telugu", "Kannada", "Malayalam")))
        assertEquals("Hindi, Original", formatLanguageSummary(listOf("Hindi", "Original")))
        listOf(emptyList(), listOf("Hindi"), listOf("Tamil", "Hindi", "Telugu")).forEach {
            val value = formatLanguageSummary(it)
            assertFalse(value.endsWith(","))
            assertFalse(value.endsWith("."))
        }
    }
}
