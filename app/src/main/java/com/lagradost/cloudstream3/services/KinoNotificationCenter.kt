package com.lagradost.cloudstream3.services

import com.lagradost.cloudstream3.APIHolder.unixTimeMS
import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKey
import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKeys
import com.lagradost.cloudstream3.CloudStreamApp.Companion.removeKey
import com.lagradost.cloudstream3.CloudStreamApp.Companion.setKey

/**
 * V83: KINO's own notification CENTER — the store behind the bell. Every
 * notification the app posts (episode drops on subscribed anime, the
 * twice-daily TMDB "trending / everyone is watching" buzz) is ALSO recorded
 * here, so the same message shows in-app under the bell, not only in the
 * system tray. Plain data class + the app's existing get/setKey
 * (kotlinx-serialization-first, Jackson-kotlin fallback — the exact path
 * SubscribedData already rides). Newest first, per-item read state for the
 * badge, capped at 60 items (oldest evicted).
 */
object KinoNotificationCenter {
    private const val FOLDER = "kino_notification_center"
    private const val MAX_ITEMS = 60

    data class KinoNotification(
        val id: Long,
        val timestamp: Long,
        val title: String,
        val message: String,
        val posterUrl: String? = null,
        val deepLinkUrl: String? = null,
        val apiName: String? = null,
        val kind: String = "info",
        val read: Boolean = false
    )

    fun add(
        title: String,
        message: String,
        posterUrl: String? = null,
        deepLinkUrl: String? = null,
        apiName: String? = null,
        kind: String = "info"
    ): KinoNotification {
        val item = KinoNotification(
            id = System.currentTimeMillis(),
            timestamp = unixTimeMS,
            title = title,
            message = message,
            posterUrl = posterUrl,
            deepLinkUrl = deepLinkUrl,
            apiName = apiName,
            kind = kind
        )
        setKey("$FOLDER/${item.id}", item)
        trim()
        return item
    }

    fun getAll(): List<KinoNotification> =
        getKeys(FOLDER)
            ?.mapNotNull { getKey<KinoNotification>(it) }
            ?.sortedByDescending { it.timestamp }
            ?: emptyList()

    fun unreadCount(): Int = getAll().count { !it.read }

    fun markRead(id: Long) {
        val item = getKey<KinoNotification>("$FOLDER/$id") ?: return
        if (!item.read) {
            setKey("$FOLDER/$id", item.copy(read = true))
        }
    }

    fun markAllRead() {
        getAll().filter { !it.read }.forEach { markRead(it.id) }
    }

    private fun trim() {
        getAll().drop(MAX_ITEMS).forEach { removeKey("$FOLDER/${it.id}") }
    }
}
