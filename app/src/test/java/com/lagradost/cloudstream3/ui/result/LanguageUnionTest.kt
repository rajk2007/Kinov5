package com.lagradost.cloudstream3.ui.result

import org.junit.Assert.assertEquals
import org.junit.Test

class LanguageUnionTest {
    @Test
    fun sceneShaped_mergesLabelAndTitleInheritance() {
        val title = "Scene (2026) Hindi Dubbed"
        val candidates = listOf(
            LinkCandidate("Scene", "4K ~21 GB Tamil", null, title),
            LinkCandidate("Scene", "1080p", null, title),
            LinkCandidate("Scene", "720p", null, title),
            LinkCandidate("Scene", "480p", null, title),
        )
        assertEquals(listOf("Tamil", "Hindi"), buildLanguageUnion(candidates))
    }

    @Test
    fun ramayanaShaped_keepsHindiAndOriginal() {
        val title = "Ramayana (2025)"
        val candidates = listOf(
            LinkCandidate("Ramayana", "Hindi 1080p", null, title),
            LinkCandidate("Ramayana", "720p", null, title),
            LinkCandidate("Ramayana", "Multi Audio 1080p", null, title),
        )
        assertEquals(listOf("Hindi", "Original"), buildLanguageUnion(candidates))
    }

    @Test
    fun probeShaped_mergesProbeAndLabelSources() {
        val title = "Teach You a Lesson"
        val candidates = listOf(
            LinkCandidate("Probe", "1080p", "Hindi + Multiple", title),
            LinkCandidate("Probe", "1080p", "English + Multiple", title),
            LinkCandidate("Probe", "Korean", null, title),
        )
        assertEquals(listOf("Hindi", "English", "Korean"), buildLanguageUnion(candidates))
    }

    @Test
    fun bareTitle_neverInheritsLanguage() {
        val candidates = listOf(
            LinkCandidate("HDHub4u", "720p FSL", null, "Scene"),
            LinkCandidate("HDHub4u", "720p T3", null, "Scene"),
        )
        assertEquals(listOf("Original"), buildLanguageUnion(candidates))
    }

    @Test
    fun fixedFullTitle_inheritsHindiAlongsideLabelTamil() {
        val title = "Scene (2026) Hindi Dubbed"
        val candidates = listOf(
            LinkCandidate("HDHub4u", "2160p ~21 GB Tamil", null, title),
            LinkCandidate("HDHub4u", "720p FSL", null, title),
            LinkCandidate("HDHub4u", "480p", null, title),
        )
        assertEquals(listOf("Tamil", "Hindi"), buildLanguageUnion(candidates))
    }

    @Test
    fun edgeCases_keepOriginalAndSplitProbeLanguages() {
        val candidates = listOf(
            LinkCandidate("Edge", "Dual Audio", null, "Some Movie (2025)"),
            LinkCandidate("Edge", "1080p", "Tamil | Telugu | Hindi", "Some Movie (2025)"),
        )
        assertEquals(listOf("Tamil", "Telugu", "Hindi", "Original"), buildLanguageUnion(candidates))
    }
}
