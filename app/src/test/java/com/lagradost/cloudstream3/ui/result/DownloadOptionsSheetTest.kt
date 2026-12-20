package com.lagradost.cloudstream3.ui.result

import org.junit.Assert.assertEquals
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
}
