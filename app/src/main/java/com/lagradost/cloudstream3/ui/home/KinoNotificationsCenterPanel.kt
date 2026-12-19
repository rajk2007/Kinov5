package com.lagradost.cloudstream3.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.services.KinoNotificationCenter

/**
 * V84: the notification center becomes the reference's CARD design —
 * one charcoal rounded card per notification (poster thumb, red unread
 * dot, colored badge pill, title, message, time, chevron), read cards
 * dimmed, filter chips with unread counts, Latest/Earlier sections, the
 * subtitle header. Still a Kino-black bottom sheet; a tap on a card
 * marks it read, "Mark all read" clears the dots, the scrim dismisses.
 */
@Composable
fun KinoNotificationsCenter(
    items: List<KinoNotificationCenter.KinoNotification>,
    onDismiss: () -> Unit,
    onMarkRead: (Long) -> Unit
) {
    val KinoBackground = Color(0xFF00001A)
    val KinoSurface = Color(0xFF14161C)
    val KinoRed = Color(0xFFE50914)
    val KinoPurple = Color(0xFF8B5CF6)
    val KinoGold = Color(0xFF9E9EA6)

    var filter by remember { mutableStateOf("all") }
    // V85: Raj renamed the chips — All stays; Trending becomes SUGGESTED
    // (the TMDB buzz kind) and Episodes becomes SUBSCRIBED (the episode
    // drops of subscribed anime, Raj: "when I subscribe any anime it
    // showed show in the subscribe").
    val filtered = remember(items, filter) {
        when (filter) {
            "suggested" -> items.filter { it.kind == "engagement" }
            "subscribed" -> items.filter { it.kind == "episode" }
            else -> items
        }
    }
    val latest = filtered.filter { System.currentTimeMillis() - it.timestamp < 24 * 60 * 60 * 1000L }
    val earlier = filtered.filter { System.currentTimeMillis() - it.timestamp >= 24 * 60 * 60 * 1000L }
    val unreadByFilter = remember(items) {
        mapOf(
            "all" to items.count { !it.read },
            "suggested" to items.count { !it.read && it.kind == "engagement" },
            "subscribed" to items.count { !it.read && it.kind == "episode" },
        )
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.65f))
            .clickable { onDismiss() }
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .fillMaxHeight(0.68f)
                .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .background(KinoBackground)
                .clickable(
                    interactionSource = androidx.compose.foundation.interaction.MutableInteractionSource(),
                    indication = null
                ) { }
        ) {
            // header: title + subtitle, Mark all read
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(top = 16.dp, bottom = 10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        "Notifications",
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                    if (items.any { !it.read }) {
                        Text(
                            "Mark all read",
                            color = KinoRed,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clickable {
                                KinoNotificationCenter.markAllRead()
                                onDismiss()
                            }
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    "Stay updated with the latest from KINO",
                    color = Color.White.copy(alpha = 0.45f),
                    fontSize = 12.5.sp
                )
            }

            // filter chips: All / Suggested / Subscribed with unread counts
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(
                    "all" to "All",
                    "suggested" to "Suggested",
                    "subscribed" to "Subscribed",
                ).forEach { (key, label) ->
                    val active = filter == key
                    val count = unreadByFilter[key] ?: 0
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                if (active) KinoRed.copy(alpha = 0.18f)
                                else KinoSurface
                            )
                            .clickable { filter = key }
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                    ) {
                        Text(
                            label,
                            color = if (active) KinoRed else Color.White.copy(alpha = 0.7f),
                            fontSize = 12.5.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                        )
                        if (count > 0) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(
                                        if (active) KinoRed else KinoRed.copy(alpha = 0.75f)
                                    )
                                    .padding(horizontal = 5.dp, vertical = 1.dp)
                            ) {
                                Text(
                                    if (count > 99) "99+" else count.toString(),
                                    color = Color.White,
                                    fontSize = 9.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }

            if (items.isEmpty()) {
                // empty state
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        painterResource(R.drawable.baseline_notifications_none_24),
                        contentDescription = "Notifications",
                        tint = Color.White.copy(alpha = 0.25f),
                        modifier = Modifier.size(44.dp)
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "No notifications yet",
                        color = Color.White.copy(alpha = 0.5f),
                        fontSize = 14.sp
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Subscribe to an anime or come back later for what's trending.",
                        color = Color.White.copy(alpha = 0.3f),
                        fontSize = 12.sp
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .navigationBarsPadding(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (latest.isNotEmpty()) {
                        item {
                            Text(
                                "Latest",
                                color = Color.White.copy(alpha = 0.55f),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        items(latest, key = { it.id }) { item ->
                            KinoNotificationCard(item, KinoSurface, KinoRed, KinoPurple, KinoGold) {
                                onMarkRead(item.id)
                            }
                        }
                    }
                    if (earlier.isNotEmpty()) {
                        item {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "Earlier",
                                color = Color.White.copy(alpha = 0.55f),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        items(earlier, key = { it.id }) { item ->
                            KinoNotificationCard(item, KinoSurface, KinoRed, KinoPurple, KinoGold) {
                                onMarkRead(item.id)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * V84: one notification CARD — the reference design. Charcoal slab with
 * 16dp corners; 64dp poster with 12dp corners; a red unread dot at the
 * left edge; a colored badge pill (Trending = red tint, Episodes =
 * purple tint, News/info = gray) before the title; the message and a
 * relative time under; a chevron on the right. Read cards dim to 55%.
 */
@Composable
private fun KinoNotificationCard(
    item: KinoNotificationCenter.KinoNotification,
    surface: Color,
    red: Color,
    purple: Color,
    gray: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (item.read) 0.55f else 1f)
            .clip(RoundedCornerShape(16.dp))
            .background(surface)
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // unread dot at the left edge
        Box(modifier = Modifier.width(6.dp)) {
            if (!item.read) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(red)
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        // poster thumb
        Box(
            modifier = Modifier
                .width(52.dp)
                .aspectRatio(2f / 3f)
                .clip(RoundedCornerShape(12.dp))
                .background(surface.copy(alpha = 0.5f))
        ) {
            item.posterUrl?.let { url ->
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(url)
                        .crossfade(true)
                        .build(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // badge pill by kind
                val (badgeLabel, badgeColor) = when (item.kind) {
                    "engagement" -> "★ Suggested" to red
                    "episode" -> "✓ Subscribed" to purple
                    else -> "📣 News" to gray
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(badgeColor.copy(alpha = 0.18f))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    Text(
                        badgeLabel,
                        color = badgeColor,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
            Text(
                item.title,
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                item.message,
                color = Color.White.copy(alpha = 0.65f),
                fontSize = 12.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                formatNotificationTime(item.timestamp),
                color = Color.White.copy(alpha = 0.35f),
                fontSize = 10.5.sp
            )
        }
        Spacer(Modifier.width(8.dp))
        Icon(
            painterResource(R.drawable.ic_baseline_keyboard_arrow_right_24),
            contentDescription = null,
            tint = Color.White.copy(alpha = 0.3f),
            modifier = Modifier.size(18.dp)
        )
    }
}

/** "2h ago" style relative stamps, honest for days-old items too. */
private fun formatNotificationTime(timestamp: Long): String {
    val minutes = (System.currentTimeMillis() - timestamp) / 60_000
    return when {
        minutes < 1 -> "just now"
        minutes < 60 -> "${minutes}m ago"
        minutes < 60 * 24 -> "${minutes / 60}h ago"
        else -> "${minutes / (60 * 24)}d ago"
    }
}
