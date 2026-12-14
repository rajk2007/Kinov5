package com.lagradost.cloudstream3.ui.library

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import androidx.compose.ui.res.painterResource
import java.io.File
import java.io.FileInputStream

import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.utils.downloader.DirectDownloadItem
import com.lagradost.cloudstream3.utils.downloader.DirectDownloadManager
import com.lagradost.cloudstream3.utils.downloader.DirectDownloadStatus
import com.lagradost.cloudstream3.utils.DataStoreHelper

private val KinoBackgroundTop = Color(0xFF0D0D0F)
private val KinoBackgroundBottom = Color(0xFF1A1A2E)
private val KinoSurface = Color(0xCC171827)
private val KinoSurfaceSoft = Color(0x991F2032)
private val KinoRed = Color(0xFFE50914)
private val KinoMuted = Color(0xFF92939D)
private val KinoTrack = Color(0xFF343442)

@Composable
fun KinoLibraryScreen(
    viewModel: KinoLibraryViewModel = viewModel(),
    onMediaClick: (KinoLibraryItem) -> Unit,
    onSearchClick: () -> Unit = {},
    onProfileClick: () -> Unit = {},
) {
    val continueWatching by viewModel.continueWatching.collectAsState()
    // V87: the status-bar inset height in px — the pinned band over the
    // library list's top is exactly this tall.
    val statusBarTopPx = WindowInsets.statusBars.getTop(LocalDensity.current).toFloat()
    val legacyDownloads by viewModel.downloads.collectAsState()
    val directDownloads by DirectDownloadManager.activeDownloads.collectAsState()
    val context = LocalContext.current
    val initialTab = remember { LibraryTabManager.consumeSelectedTab() }
    var selectedTab by remember { mutableIntStateOf(if (initialTab == "downloaded") 1 else 0) }
    var showRemoveDialog by remember { mutableStateOf(false) }
    var itemToRemove by remember { mutableStateOf<KinoLibraryItem?>(null) }
    var openGroup by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) { viewModel.loadData(context) }
    // V80: re-read Continue Watching on every ON_RESUME — returning from
    // the player or an app switch refreshes the row, so a just-watched
    // movie appears immediately (the old code read it once per fragment
    // entry; Raj watched a movie, left before 5 minutes, and it never
    // showed up).
    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                viewModel.loadData(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val directItems = remember(directDownloads) { directDownloads.values.toList() }
    val directTitles = remember(directItems) { directItems.map { it.title }.toSet() }
    val legacyOnly = remember(legacyDownloads, directTitles) {
        legacyDownloads.filterNot { it.name in directTitles }
    }
    val downloading: List<Any> = remember(directItems, legacyOnly) {
        directItems.filter {
            it.status == DirectDownloadStatus.DOWNLOADING ||
                it.status == DirectDownloadStatus.PENDING ||
                it.status == DirectDownloadStatus.PAUSED ||
                it.status == DirectDownloadStatus.FAILED
        } + legacyOnly.filter { it.downloadStatus != DirectDownloadStatus.COMPLETED }
    }
    val downloaded: List<Any> = remember(directItems, legacyOnly) {
        directItems.filter { it.status == DirectDownloadStatus.COMPLETED } +
            legacyOnly.filter {
                it.downloadStatus == DirectDownloadStatus.COMPLETED ||
                    (it.downloadStatus == null && it.localUri != null)
            }
    }
    val downloadedGroups = remember(downloaded) { groupDownloads(downloaded) }
    val availableBytes = remember(context) {
        runCatching { StatFs(context.filesDir.path).availableBytes }.getOrDefault(0L)
    }
    val usedBytes = remember(directItems, legacyDownloads) {
        (directItems.sumOf { it.downloadedBytes } + legacyDownloads.sumOf { it.downloadedBytes })
            .coerceAtLeast(0L)
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(
            Brush.verticalGradient(listOf(KinoBackgroundTop, KinoBackgroundBottom))
        ).drawWithContent {
            drawContent()
            // V87: the same pinned STATUS BAND as the home — an opaque strip
            // over the list's top behind the clock/battery row, with a soft
            // edge line at its bottom (Raj asked for the border in BOTH
            // sections). Content scrolls under it and never mixes with the
            // status icons; the V86 hairline it replaces scrolled away and
            // read as "just a thin white line".
            drawRect(
                color = KinoBackgroundTop,
                size = Size(size.width, statusBarTopPx)
            )
            drawRect(
                color = Color(0x2EFFFFFF),
                topLeft = Offset(0f, statusBarTopPx),
                size = Size(size.width, 1f)
            )
        },
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item {
            LibraryHeader()
        }
        item {
            SectionHeading(
                title = "Continue Watching",
                action = "Clear All",
                onAction = {
                    DataStoreHelper.deleteAllResumeStateIds()
                    viewModel.refreshContinueWatching(context)
                    android.widget.Toast.makeText(context, "Continue Watching cleared", android.widget.Toast.LENGTH_SHORT).show()
                },
            )
        }
        if (continueWatching.isEmpty()) {
            item { EmptyMessage("Your watchlist is empty. Start watching something epic.") }
        } else {
            item {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(continueWatching) { media ->
                        ContinueWatchingCard(
                            media = media,
                            onClick = { onMediaClick(media) },
                            onLongPress = {
                                itemToRemove = media
                                showRemoveDialog = true
                            },
                        )
                    }
                }
            }
        }
        item {
            DownloadsHeader(used = usedBytes, available = availableBytes)
        }
        item {
            DownloadTabs(
                selectedTab = selectedTab,
                downloadingCount = downloading.size,
                downloadedCount = downloaded.size,
                onTabSelected = { selectedTab = it },
            )
        }
        if (selectedTab == 0) {
            if (downloading.isEmpty()) {
                item { EmptyMessage("No active downloads. Download something to watch offline.") }
            } else {
                items(downloading) { item ->
                    when (item) {
                        is DirectDownloadItem -> ActiveDownloadCard(item)
                        is KinoLibraryItem -> QueueDownloadCard(item)
                    }
                }
            }
        } else {
            if (downloaded.isEmpty()) {
                item { EmptyMessage("No downloads yet. Your offline library will appear here.") }
            } else {
                items(downloadedGroups) { group ->
                    DownloadedCard(
                        group = group,
                        onPlay = { openGroup = group.title },
                        onDelete = { group.directIds.forEach(DirectDownloadManager::cancelDownload) },
                    )
                }
            }
        }
        item { SmartDownloadsSection() }
        // V85: the nav host is full-bleed now, so the list's tail must
        // clear the FLOATING pill (gesture inset + 80dp ≈ 104dp total —
        // the 52dp capsule + its 16dp clearance) instead of only the inset.
        item {
            Spacer(
                Modifier.windowInsetsPadding(WindowInsets.navigationBars).height(80.dp)
            )
        }
    }

    if (showRemoveDialog && itemToRemove != null) {
        val item = itemToRemove!!
        AlertDialog(
            onDismissRequest = {
                showRemoveDialog = false
                itemToRemove = null
            },
            title = { Text("Remove from Continue Watching") },
            text = { Text("Remove '${cleanLibraryTitle(item.name)}' from Continue Watching?") },
            confirmButton = {
                TextButton(onClick = {
                    val resumeIds = DataStoreHelper.getAllResumeStateIds().orEmpty()
                    Log.d("REMOVE_DEBUG", "Removing Continue Watching item title=${item.name}, id=${item.id}, idType=${item.id?.let { it::class.simpleName }}, resumeIds=$resumeIds, contains=${item.id?.let(resumeIds::contains) == true}")
                    DataStoreHelper.removeLastWatched(item.id)
                    viewModel.refreshContinueWatching(context)
                    showRemoveDialog = false
                    itemToRemove = null
                    android.widget.Toast.makeText(context, "Removed from Continue Watching", android.widget.Toast.LENGTH_SHORT).show()
                }) {
                    Text("Remove", color = KinoRed)
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showRemoveDialog = false
                    itemToRemove = null
                }) {
                    Text("Cancel")
                }
            },
        )
    }

    downloadedGroups.firstOrNull { it.title == openGroup }?.let { group ->
        DownloadGroupDetail(
            group = group,
            onBack = { openGroup = null },
            onMediaClick = onMediaClick,
        )
    }
}

@Composable
private fun LibraryHeader() {
    Row(
        modifier = Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars)
            .padding(horizontal = 16.dp, vertical = 15.dp),
    ) {
        // V87: the status separation moved to the pinned band on the list
        // itself (see the LazyColumn's drawWithContent) — the header is the
        // plain inset-padded row again.
        Text("KINO", color = KinoRed, fontSize = 28.sp, fontWeight = FontWeight.Bold, letterSpacing = 3.sp)
    }
}

@Composable
private fun SectionHeading(title: String, action: String, onAction: () -> Unit = {}) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(
            action,
            color = KinoRed,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.clickable(onClick = onAction),
        )
    }
}

@Composable
private fun ContinueWatchingCard(
    media: KinoLibraryItem,
    onClick: () -> Unit,
    onLongPress: () -> Unit,
) {
    val view = LocalView.current
    // V88: "Completed" only when the title is REALLY completed — the
    // last minute at most (see isReallyCompleted). The old rule (95%
    // watched) called a 3h25m movie "Completed" with 8 minutes left,
    // while the details screen still offered "Resume · 8 minutes left"
    // (Raj: "don't show completed until it's really completed").
    val completed = isReallyCompleted(media)
    val progress = if (media.duration > 0L) (media.position.toFloat() / media.duration).coerceIn(0f, 1f) else 0f
    val displayedProgress = if (completed) 1f else progress
    Column(Modifier.width(165.dp).combinedClickable(
        onClick = { view.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP); onClick() },
        onLongClick = { view.performHapticFeedback(android.view.HapticFeedbackConstants.CONTEXT_CLICK); onLongPress() },
    )) {
        Box(Modifier.fillMaxWidth().height(224.dp).clip(RoundedCornerShape(14.dp)).background(KinoSurface)) {
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current).data(media.posterUrl ?: "").crossfade(150).build(),
                contentDescription = media.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier = Modifier.align(Alignment.Center).clip(RoundedCornerShape(20.dp))
                    .background(Color.Black.copy(alpha = .62f))
                    .border(1.dp, Color.White.copy(alpha = .35f), RoundedCornerShape(20.dp))
                    .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 7.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (completed) {
                        // V86: a finished movie/episode shows COMPLETED with a
                        // gold check in the center pill (Raj: "when the movie
                        // is completed library section should show completed
                        // in the middle where it shows continue watching").
                        Icon(Icons.Default.CheckCircle, contentDescription = "Completed", tint = Color(0xFFFBBF24), modifier = Modifier.size(16.dp))
                        Text("Completed", color = Color(0xFFFBBF24), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    } else {
                        Icon(Icons.Default.PlayArrow, contentDescription = "Resume Play", tint = Color.White, modifier = Modifier.size(16.dp))
                        Text("Resume Play", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
            Text(
                continueWatchingLabel(media),
                color = if (continueWatchingLabel(media) == "Completed")
                    Color(0xFFFBBF24) else Color.White,
                fontSize = 10.sp,
                fontWeight = if (continueWatchingLabel(media) == "Completed")
                    FontWeight.SemiBold else FontWeight.Normal,
                modifier = Modifier.align(Alignment.BottomStart).padding(8.dp)
                    .background(Color.Black.copy(alpha = .72f), RoundedCornerShape(5.dp))
                    .padding(horizontal = 5.dp, vertical = 3.dp),
            )
            LinearProgressIndicator(
                progress = { displayedProgress },
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(4.dp),
                color = KinoRed,
                trackColor = KinoTrack,
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(cleanLibraryTitle(media.name), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun continueWatchingLabel(media: KinoLibraryItem): String {
    // V85: a fully watched movie/episode shows "Completed" instead of
    // "0m left" (Raj: "if I have completed any movie or episode... instead
    // of that continue watching pill show completed"). Anything in
    // progress keeps the remaining-time label, and it never disappears
    // while even 1 second is left.
    // V88: "fully watched" means REALLY completed (isReallyCompleted) —
    // the old 95% rule marked a 3h25m movie completed at 8 minutes left.
    val remaining = (media.duration - media.position).coerceAtLeast(0L)
    return if (isReallyCompleted(media)) {
        "Completed"
    } else {
        "${formatDuration(remaining)} left"
    }
}

/**
 * V88: REALLY completed — no more than the last minute of the title is
 * left (or the position is at/past the duration). The old rule was
 * "95% watched", which for a 3h25m movie is 10 minutes before the end:
 * the details screen said "Resume · 8 minutes left" while this card said
 * "Completed" (Raj: "don't show completed until it's really completed").
 * The one-minute allowance covers the final seconds a stream reports
 * after its last frame.
 */
private fun isReallyCompleted(media: KinoLibraryItem): Boolean {
    if (media.duration <= 0L) return false
    return media.duration - media.position <= 60_000L
}

@Composable
private fun DownloadsHeader(used: Long, available: Long) {
    val total = (used + available).coerceAtLeast(1L)
    val usage = (used.toFloat() / total).coerceIn(0f, 1f)
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 25.dp)) {
        Text("Downloads", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(5.dp))
        Text("Using ${formatBytes(used)} • ${formatBytes(available)} free", color = KinoMuted, fontSize = 12.sp)
        Spacer(Modifier.height(8.dp))
        LinearProgressIndicator(progress = { usage }, modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)), color = KinoRed, trackColor = KinoTrack)
    }
}

@Composable
private fun DownloadTabs(selectedTab: Int, downloadingCount: Int, downloadedCount: Int, onTabSelected: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        TabItem("Downloading" + if (downloadingCount > 0) " ($downloadingCount)" else "", selectedTab == 0, { onTabSelected(0) }, Modifier.weight(1f))
        TabItem("Downloaded" + if (downloadedCount > 0) " ($downloadedCount)" else "", selectedTab == 1, { onTabSelected(1) }, Modifier.weight(1f))
    }
}

@Composable
private fun TabItem(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    Column(modifier.clickable(onClick = onClick).padding(vertical = 11.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text, color = if (selected) Color.White else KinoMuted, fontSize = 14.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
        Spacer(Modifier.height(7.dp))
        Box(Modifier.fillMaxWidth().height(2.dp).background(if (selected) KinoRed else Color.Transparent))
    }
}

@Composable
private fun ActiveDownloadCard(item: DirectDownloadItem) {
    DownloadCardShell(onClick = {
        when (item.status) {
            DirectDownloadStatus.DOWNLOADING -> DirectDownloadManager.pauseDownload(item.id)
            DirectDownloadStatus.PAUSED, DirectDownloadStatus.FAILED -> DirectDownloadManager.resumeDownload(item.id)
            else -> Unit
        }
    }) {
        AsyncImage(model = ImageRequest.Builder(LocalContext.current).data(item.posterUrl ?: "").crossfade(150).build(), contentDescription = item.title, contentScale = ContentScale.Crop, modifier = Modifier.size(70.dp, 92.dp).clip(RoundedCornerShape(8.dp)).background(KinoSurface))
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text(cleanLibraryTitle(item.title), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(downloadQuality(item), color = KinoMuted, fontSize = 12.sp, maxLines = 1)
            Spacer(Modifier.height(5.dp))
            Text("${formatBytes(item.downloadedBytes)} / ${formatBytes(item.totalBytes)}", color = KinoMuted, fontSize = 12.sp)
            Spacer(Modifier.height(6.dp))
            val animatedProgress by animateFloatAsState((item.progress / 100f).coerceIn(0f, 1f), label = "downloadProgress")
            LinearProgressIndicator(progress = { animatedProgress }, modifier = Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)), color = KinoRed, trackColor = KinoTrack)
            Spacer(Modifier.height(4.dp))
            Text(
                when {
                    item.status == DirectDownloadStatus.PAUSED -> "⏸ PAUSED · ${formatBytes(item.downloadedBytes)} saved"
                    item.speed.isBlank() -> downloadStatusText(item.status)
                    else -> "${item.speed} · ${item.eta.ifBlank { "Calculating..." }}"
                },
                color = KinoMuted,
                fontSize = 11.sp,
            )
            if (item.status == DirectDownloadStatus.FAILED || (item.status == DirectDownloadStatus.PAUSED && item.error != null)) {
                Text(item.error.orEmpty(), color = Color.Red, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        IconButton(
            onClick = { DirectDownloadManager.cancelDownload(item.id) },
            modifier = Modifier.size(36.dp),
        ) {
            Icon(
                Icons.Default.Close,
                contentDescription = "Cancel download",
                tint = KinoMuted,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

@Composable
private fun QueueDownloadCard(item: KinoLibraryItem) {
    DownloadCardShell {
        AsyncImage(model = ImageRequest.Builder(LocalContext.current).data(item.posterUrl ?: "").crossfade(150).build(), contentDescription = item.name, contentScale = ContentScale.Crop, modifier = Modifier.size(54.dp, 70.dp).clip(RoundedCornerShape(7.dp)).background(KinoSurface))
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text(item.name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (item.downloadStatus == DirectDownloadStatus.PAUSED) "Paused" else "Waiting in queue", color = KinoMuted, fontSize = 12.sp)
        }
        Text("✕", color = KinoMuted, fontSize = 17.sp)
    }
}

@Composable
private fun DownloadedCard(group: DownloadGroup, onPlay: () -> Unit, onDelete: () -> Unit) {
    var showMenu by remember { mutableStateOf(false) }
    val context = LocalContext.current
    DownloadCardShell(onClick = onPlay) {
        Box {
            AsyncImage(model = ImageRequest.Builder(LocalContext.current).data(group.posterUrl ?: "").crossfade(150).build(), contentDescription = group.title, contentScale = ContentScale.Crop, modifier = Modifier.size(88.dp, 112.dp).clip(RoundedCornerShape(8.dp)).background(KinoSurface))
            Row(Modifier.align(Alignment.TopStart).padding(4.dp).background(KinoRed, RoundedCornerShape(4.dp)).padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Downloaded", tint = Color.White, modifier = Modifier.size(10.dp))
                Text("Downloaded", color = Color.White, fontSize = 8.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(group.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(downloadGroupSubtitle(group), color = KinoMuted, fontSize = 12.sp, maxLines = 1)
            Spacer(Modifier.height(7.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(Icons.Default.CheckCircle, contentDescription = "Downloaded", tint = KinoRed, modifier = Modifier.size(14.dp))
                Text("Downloaded", color = KinoRed, fontSize = 12.sp)
            }
        }
        Box {
            Icon(
                Icons.Default.MoreVert,
                contentDescription = "Options",
                tint = Color.White,
                modifier = Modifier.size(30.dp).clickable { showMenu = true }.padding(3.dp),
            )
            DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                DropdownMenuItem(text = { Text("Delete") }, onClick = { showMenu = false; onDelete() })
                DropdownMenuItem(text = { Text("Send to Other Device") }, onClick = {
                    showMenu = false
                    group.items.firstOrNull()?.localUri?.let { sendDownload(context, it, group.title) }
                })
                DropdownMenuItem(text = { Text("Save to Gallery") }, onClick = {
                    showMenu = false
                    group.items.firstOrNull()?.localUri?.let { saveDownloadToGallery(context, it, group.title) }
                })
            }
        }
    }
}

@Composable
private fun DownloadGroupDetail(
    group: DownloadGroup,
    onBack: () -> Unit,
    onMediaClick: (KinoLibraryItem) -> Unit,
) {
    val sortedDirectItems = remember(group.directItems) {
        if (group.directItems.any { it.season != null }) {
            group.directItems.sortedWith(compareBy<DirectDownloadItem> { it.season ?: 0 }.thenBy { it.episode ?: 0 })
        } else {
            group.directItems.sortedByDescending { it.selectedHeight }
        }
    }
    val context = LocalContext.current
    val isSeries = sortedDirectItems.any { it.season != null }
    val seasons = sortedDirectItems.mapNotNull { it.season }.distinct().sorted()
    val firstSeason = seasons.firstOrNull() ?: 1
    var selectedSeason by remember(group) { mutableStateOf(firstSeason) }
    var seasonMenuExpanded by remember { mutableStateOf(false) }
    val filteredItems = if (isSeries && seasons.size > 1) {
        sortedDirectItems.filter { it.season == selectedSeason }
    } else sortedDirectItems
    val totalBytes = if (group.directItems.isNotEmpty()) group.directItems.sumOf { it.totalBytes } else group.items.sumOf { it.totalBytes }
    val itemCount = if (group.directItems.isNotEmpty()) group.directItems.size else group.items.size
    val metadata = if (isSeries) {
        val seasonText = if (seasons.size == 1) "" else "${seasons.size} Seasons · "
        "$seasonText$itemCount Episodes"
    } else {
        "Movie · $itemCount Qualities · ${formatBytes(totalBytes)}"
    }
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().background(KinoBackgroundBottom)) {
        Box(Modifier.fillMaxWidth().height(230.dp)) {
            AsyncImage(model = ImageRequest.Builder(LocalContext.current).data(group.posterUrl ?: "").crossfade(150).build(), contentDescription = group.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .5f), Color.Transparent, KinoBackgroundBottom))))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .35f), Color.Transparent))))
            IconButton(
                onClick = onBack,
                modifier = Modifier.windowInsetsPadding(WindowInsets.statusBars).padding(top = 8.dp, start = 12.dp).size(40.dp).clip(RoundedCornerShape(14.dp)).background(Color.Black.copy(alpha = .45f)),
            ) { Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = Color.White) }
            Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 20.dp, vertical = 16.dp)) {
                Text(group.title, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(metadata, color = Color(0xFFB0B0B0), fontSize = 14.sp)
            }
        }
        if (isSeries && seasons.size > 1) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Box {
                    Row(Modifier.clickable { seasonMenuExpanded = true }, verticalAlignment = Alignment.CenterVertically) {
                        Text("Season $selectedSeason", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Select season", tint = Color.White)
                    }
                    DropdownMenu(expanded = seasonMenuExpanded, onDismissRequest = { seasonMenuExpanded = false }) {
                        seasons.forEach { season ->
                            DropdownMenuItem(text = { Text("Season $season") }, onClick = { selectedSeason = season; seasonMenuExpanded = false })
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                Text("${filteredItems.size} Episodes", color = KinoMuted, fontSize = 14.sp)
            }
        }
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(filteredItems, key = { it.id }) { item ->
                DownloadDetailRow(
                    item = item,
                    groupPosterUrl = group.posterUrl,
                    onPlay = { onMediaClick(item.toLibraryItem()) },
                    onDelete = { DirectDownloadManager.cancelDownload(item.id) },
                    onSaveToGallery = { item.filePath?.let { saveDownloadToGallery(context, it, item.title) } },
                    onSend = { item.filePath?.let { sendDownload(context, it, item.title) } },
                )
            }
            if (group.directItems.isEmpty()) {
                items(group.items, key = { "legacy-${it.id}" }) { item ->
                    LegacyDownloadDetailRow(item, onPlay = { onMediaClick(item) })
                }
            }
        }
    }
}

@Composable
private fun DownloadDetailRow(
    item: DirectDownloadItem,
    groupPosterUrl: String?,
    onPlay: () -> Unit,
    onDelete: () -> Unit,
    onSaveToGallery: () -> Unit,
    onSend: () -> Unit,
) {
    var showMenu by remember { mutableStateOf(false) }
    val episodeLabel = if (item.season != null && item.episode != null) "S${item.season} · E${item.episode}" else downloadQuality(item).substringBefore(" ·")
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(16.dp)).background(KinoSurface).border(1.dp, Color.White.copy(alpha = .08f), RoundedCornerShape(16.dp)).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(4.dp).height(72.dp).clip(RoundedCornerShape(10.dp)).background(KinoRed))
        Spacer(Modifier.width(8.dp))
        AsyncImage(model = ImageRequest.Builder(LocalContext.current).data(item.posterUrl ?: groupPosterUrl ?: "").crossfade(150).build(), contentDescription = item.title, contentScale = ContentScale.Crop, modifier = Modifier.size(84.dp, 72.dp).clip(RoundedCornerShape(10.dp)).clickable(onClick = onPlay))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(episodeLabel, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(item.title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.clickable(onClick = onPlay))
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(painterResource(R.drawable.hourglass_24), contentDescription = null, tint = KinoMuted, modifier = Modifier.size(14.dp))
                Text(formatBytes(item.totalBytes), color = KinoMuted, fontSize = 13.sp)
            }
        }
        Box {
            IconButton(onClick = { showMenu = true }, modifier = Modifier.size(30.dp)) {
                Icon(Icons.Default.MoreVert, contentDescription = "Options", tint = Color.White.copy(alpha = .7f), modifier = Modifier.size(20.dp))
            }
            DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                DropdownMenuItem(text = { Text("Delete") }, onClick = { showMenu = false; onDelete() })
                DropdownMenuItem(text = { Text("Save to Gallery") }, onClick = { showMenu = false; onSaveToGallery() })
                DropdownMenuItem(text = { Text("Send to other device") }, onClick = { showMenu = false; onSend() })
            }
        }
    }
}
@Composable
private fun LegacyDownloadDetailRow(item: KinoLibraryItem, onPlay: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(16.dp)).background(KinoSurface).padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
        AsyncImage(model = ImageRequest.Builder(LocalContext.current).data(item.posterUrl ?: "").crossfade(150).build(), contentDescription = item.name, contentScale = ContentScale.Crop, modifier = Modifier.size(110.dp, 96.dp).clip(RoundedCornerShape(12.dp)))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) { Text(item.name, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis); Text(formatBytes(item.totalBytes), color = KinoMuted, fontSize = 13.sp) }
        IconButton(onClick = onPlay, modifier = Modifier.size(48.dp).border(2.dp, KinoRed, androidx.compose.foundation.shape.CircleShape)) { Icon(Icons.Default.PlayArrow, contentDescription = "Play", tint = Color.White) }
    }
}


@Composable
private fun DownloadCardShell(onClick: (() -> Unit)? = null, content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = .08f), KinoSurfaceSoft)))
            .border(1.dp, Color.White.copy(alpha = .14f), RoundedCornerShape(14.dp))
            .clickable(enabled = onClick != null) { onClick?.invoke() }
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

@Composable
private fun SmartDownloadsSection() {
    var nextEpisode by remember { mutableStateOf(true) }
    var personalized by remember { mutableStateOf(false) }
    SectionCard("Smart Downloads") {
        ToggleRow("Download Next Episode", nextEpisode) { nextEpisode = it }
        HorizontalDivider(color = Color(0xFF303142))
        ToggleRow("Downloads for You", personalized) { personalized = it }
    }
}

@Composable
private fun SectionCard(title: String, trailing: String = "", content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clip(RoundedCornerShape(14.dp)).background(KinoSurface).padding(14.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            if (trailing.isNotBlank()) Text(trailing, color = KinoRed, fontSize = 19.sp)
        }
        Spacer(Modifier.height(8.dp))
        content()
    }
}

@Composable
private fun ToggleRow(title: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = Color.White, fontSize = 14.sp)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange, colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = KinoRed))
    }
}

@Composable
private fun SettingRow(title: String, value: String, onClick: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().clickable(enabled = onClick != null) { onClick?.invoke() }.padding(vertical = 9.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = Color.White, fontSize = 13.sp)
        Text(value, color = KinoMuted, fontSize = 12.sp)
    }
}

private fun cleanLibraryTitle(title: String): String = title
    .replace(Regex("\\s*-\\s*Episode\\s+0\\b", RegexOption.IGNORE_CASE), "")
    .replace(Regex("\\s+Episode\\s+0\\b", RegexOption.IGNORE_CASE), "")
    .replace("S0E", "E", ignoreCase = false)
    .trim()

private fun localFile(path: String): File? {
    val uri = Uri.parse(path)
    return if (uri.scheme.isNullOrBlank()) File(path) else if (uri.scheme == "file") uri.path?.let(::File) else null
}

private fun sendDownload(context: Context, path: String, title: String) {
    val file = localFile(path) ?: return
    if (!file.isFile) return
    val uri = runCatching {
        FileProvider.getUriForFile(context, "${context.packageName}.provider", file)
    }.getOrNull() ?: return
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "video/*"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, title))
}

private fun saveDownloadToGallery(context: Context, path: String, title: String) {
    val file = localFile(path) ?: return
    if (!file.isFile) return
    // V63: keep the REAL container. HLS downloads whose playlists have no
    // #EXT-X-MAP are MPEG-TS streams — the downloader names them .ts for
    // exactly that reason — but this save forced <title>.mp4 + video/mp4, so
    // gallery players rejected the copy ("cannot play this video") while
    // Kino's own player sniffs the content and plays it fine. A .ts source
    // now saves as .ts with video/mp2ts, which Android video players
    // support natively.
    val isMpegTs = file.extension.equals("ts", true)
    val safeName = "${cleanLibraryTitle(title).ifBlank { "download" }}${if (isMpegTs) ".ts" else ".mp4"}"
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, safeName)
            put(MediaStore.Video.Media.MIME_TYPE, if (isMpegTs) "video/mp2ts" else "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES)
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return
        runCatching {
            resolver.openOutputStream(uri)?.use { output -> FileInputStream(file).use { it.copyTo(output) } }
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        }.onFailure { resolver.delete(uri, null, null) }
    }
}

private data class DownloadGroup(
    val title: String,
    val posterUrl: String?,
    val items: List<KinoLibraryItem>,
    val directIds: List<String> = emptyList(),
    val directItems: List<DirectDownloadItem> = emptyList(),
)

private fun groupDownloads(items: List<Any>): List<DownloadGroup> = items.mapNotNull { item ->
    when (item) {
        is KinoLibraryItem -> DownloadGroup(item.name, item.posterUrl, listOf(item))
        is DirectDownloadItem -> DownloadGroup(item.parentTitle ?: item.title, item.posterUrl, listOf(item.toLibraryItem()), listOf(item.id), listOf(item))
        else -> null
    }
}.groupBy { it.title }.map { (title, groups) ->
    DownloadGroup(
        title = title,
        posterUrl = groups.firstOrNull { it.posterUrl != null }?.posterUrl,
        items = groups.flatMap { it.items },
        directIds = groups.flatMap { it.directIds },
        directItems = groups.flatMap { it.directItems },
    )
}

private fun DirectDownloadItem.toLibraryItem() = KinoLibraryItem(name = title, url = url, apiName = apiName, posterUrl = posterUrl, downloadedBytes = downloadedBytes, totalBytes = totalBytes, progress = progress / 100f, localUri = filePath, downloadStatus = status)
private fun downloadQuality(item: DirectDownloadItem): String {
    val quality = when {
        item.selectedHeight >= 2160 -> "4K"
        item.selectedHeight >= 1440 -> "1440p"
        item.selectedHeight >= 1080 -> "1080p"
        item.selectedHeight >= 720 -> "720p"
        item.selectedHeight >= 480 -> "480p"
        else -> null
    }
    return quality?.let { "$it · ${item.apiName}" } ?: "Auto · ${item.apiName}"
}
private fun downloadInfo(item: KinoLibraryItem): String {
    val availability = if (item.localUri != null) "Offline" else "Downloaded"
    return "${formatBytes(item.totalBytes)} · $availability"
}
private fun downloadGroupSubtitle(group: DownloadGroup): String {
    val totalBytes = group.items.sumOf { it.totalBytes }.coerceAtLeast(0L)
    return when {
        group.directItems.size > 1 && group.directItems.any { it.season != null } -> "${group.directItems.size} episodes · ${formatBytes(totalBytes)}"
        group.directItems.size > 1 -> "${group.directItems.size} qualities · ${formatBytes(totalBytes)}"
        group.items.size == 1 -> formatBytes(totalBytes)
        else -> "${group.items.size} items · ${formatBytes(totalBytes)}"
    }
}
private fun downloadStatusText(status: DirectDownloadStatus): String = when (status) {
    DirectDownloadStatus.DOWNLOADING -> "Downloading..."
    DirectDownloadStatus.PAUSED -> "Paused"
    DirectDownloadStatus.PENDING -> "Waiting in queue"
    DirectDownloadStatus.FAILED -> "Retry"
    DirectDownloadStatus.COMPLETED -> "Completed"
}
private fun formatDuration(milliseconds: Long): String {
    val minutes = (milliseconds / 60_000L).coerceAtLeast(0L)
    val hours = minutes / 60L
    val remainder = minutes % 60L
    return if (hours > 0) "${hours}h ${remainder}m" else "${remainder}m"
}
private fun formatBytes(bytes: Long): String = when {
    bytes <= 0L -> "?"
    bytes >= 1_000_000_000L -> String.format("%.1f GB", bytes / 1_000_000_000.0)
    bytes >= 1_000_000L -> String.format("%.1f MB", bytes / 1_000_000.0)
    bytes >= 1_000L -> String.format("%.1f KB", bytes / 1_000.0)
    else -> "$bytes B"
}

@Composable
private fun EmptyMessage(text: String) {
    Text(text, color = KinoMuted, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
}
