package com.lagradost.cloudstream3.ui.player.merge

import com.lagradost.cloudstream3.CloudStreamApp
import com.lagradost.cloudstream3.ui.result.kinoMergeOtherProviders

/**
 * V68: the one switch for the whole smart-merge path. Default ON. Every
 * entry point (RepoLinkGenerator's companion fan-out, GeneratorPlayer's
 * grouped sheets) checks this first, and every merge call is wrapped so
 * a throw falls back to the exact V67 behavior.
 */
object KinoMergeSettings {
    fun isEnabled(): Boolean =
        try {
            kinoMergeOtherProviders()
        } catch (e: Exception) {
            false
        }
}
