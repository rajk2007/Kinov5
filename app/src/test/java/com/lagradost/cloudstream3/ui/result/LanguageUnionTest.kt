package com.lagradost.cloudstream3.ui.result

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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

    @Test
    fun datasetG_realRamayanaUrls_contributeHindiAndEnglishSubs() {
        val candidates = listOf(
            LinkCandidate("HDHub4u", "2160p FSL", null, "Ramayana", "https://cdn.example/Ramayana.2026.4K.2160p.SDR.JHS.WEB-DL.Hindi.DDP5.1.Atmos.HEVC.x265-HDHub4u.Ag.mkv?X-Amz-signature=1"),
            LinkCandidate("HDHub4u", "480p Instant", null, "Ramayana", "https://cdn.example/?content-disposition=attachment%3B%20filename%3D%22Ramayana.2026.4K-2160p.SDR.JHS.WEB-DL.Hindi-Multi.DDPA5.1.HEVC.ESub.x265-HDHub4u.Ag.mkv%22&X-Amz-signature=1"),
            LinkCandidate("HDHub4u", "720p T3", null, "Ramayana", "https://cdn.example/Ramayana.2026.720p.HEVC.Hindi.DS4K.WEB-DL.ESub.x265-HDHub4u.Ag.mkv"),
        )
        assertEquals(listOf("Hindi"), buildLanguageUnion(candidates))
        assertEquals(listOf("English"), subtitleLanguagesForCandidates(candidates))
    }

    @Test
    fun datasetH_urlWithoutLanguage_contributesNothing() {
        val signals = extractUrlLanguageSignals("https://cdn.example.t3/d1d2c0ffee.mkv")
        assertTrue(signals.languages.isEmpty())
        assertTrue(signals.subtitles.isEmpty())
    }

    @Test
    fun datasetI_noiseTokensNeverBecomeLanguages() {
        val candidate = LinkCandidate("HDHub4u", "480p", null, "Ramayana", "https://cdn.example/Ramayana.2026.1080p.Dual.Audio.4K.HEVC.x265-HDHub4u.Ag.mkv")
        assertEquals(listOf("Original"), languagesForCandidate(candidate))
        assertTrue(languagesForCandidate(candidate).none { it == "Dual" || it == "Multi" })
    }

    @Test
    fun providerAudit_isBoundedAndCountsLoadedLanguageTokens() {
        ProviderLanguageAudit.recordLoadedCandidates(
            listOf(
                LinkCandidate("HDHub4u", "720p Hindi", null, "Scene"),
                LinkCandidate("HDHub4u", "1080p Tamil", null, "Scene"),
            ),
        )
        val snapshot = ProviderLanguageAudit.snapshot()
        assertTrue(snapshot.contains("loadedLinks=2"))
        assertTrue(snapshot.contains("Hindi:1"))
        assertTrue(snapshot.contains("Tamil:1"))
        assertTrue(snapshot.lines().count { it.startsWith("sample=") } <= 5)
    }
}
