@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.lagradost.cloudstream3.ui.home

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import android.util.Log
import android.os.SystemClock
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.ui.res.painterResource
import com.lagradost.cloudstream3.services.KinoNotificationCenter
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.zIndex
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.lagradost.cloudstream3.api.MovieResult
import com.lagradost.cloudstream3.CloudStreamApp
import com.lagradost.cloudstream3.utils.PREFERENCES_NAME
import java.util.Locale
import kotlin.math.abs
import kotlin.math.round
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val KinoBackground = Color(0xFF080808)
private val KinoSurface = Color(0xFF14161C)
private val KinoRed = Color(0xFFE50914)

// V92 (Raj's reference screenshot — a genuine 3D Coverflow): the hero is
// FIVE posters arranged in three layers of depth, all sharing one central
// horizontal axis, OVERLAPPING like a deck of cards — not arranged side by
// side. The layers, from the foreground back:
//   CENTER — the active poster, the largest card, perfectly centred, fully
//     visible, fully lit, the highest z-index, the deepest shadow.
//   INNER sides (one immediately left, one right) — sit BEHIND the center
//     card, heavily overlapped by it, clearly visible. Smaller (76% of the
//     center's size), turned 40 degrees in perspective (outer edges toward
//     the viewer), dimmed to 55% alpha, z-index below the center.
//   OUTER sides (one beyond each inner) — sit BEHIND the inner pair,
//     further toward the screen edges, partially visible and visually
//     recessed. Smaller still (58%), turned 50 degrees, dimmed to 22%,
//     z-index below the inner pair — they read as receding into the
//     background, not merely shrinking.
// The center card is 60% of the screen width (dominant without being
// excessive); the pager's slot is the center card's width, and the side
// padding centres the active page. The layer transforms below move the
// side cards in and out from there — the inner cards slide 62% of a slot
// toward the front (heavy overlap under the center card), the outer cards
// 78% (carrying their outer ends toward the screen edge).
private const val HERO_CENTER_WIDTH_FRACTION = 0.60f
private const val HERO_INNER_SCALE = 0.76f
private const val HERO_OUTER_SCALE = 0.58f
private const val HERO_INNER_ALPHA = 0.55f
private const val HERO_OUTER_ALPHA = 0.22f
// the inner cards turn 40 degrees, the outer cards 50 — progressive
// perspective: each layer back is turned more, so the cards READ as
// receding into the background. Applied as rotation * offset (the signed
// slot distance), so the LEFT card and the RIGHT card mirror: the left
// card's outer LEFT edge comes toward the viewer, the right card's outer
// RIGHT edge comes toward the viewer.
private const val HERO_INNER_ROTATION_DEGREES = 40f
private const val HERO_OUTER_ROTATION_DEGREES = 50f
// the perspective camera's distance from the card, in card widths: 2.0 is
// CLOSE, so the near edge of a turned poster grows markedly and its far
// edge shrinks — the turn reads as real 3D depth, not a flat skew.
private const val HERO_CAMERA_DISTANCE = 2.0f
// how far each layer slides toward the front, per CARD SLOT: the inner
// cards slide 62% of a slot (a 76%-size card at 62% tuck overlaps the
// center card by ~half its width — heavy overlap, as in the reference);
// the outer cards slide 78% of a slot, carrying their outer ends to the
// screen edge while they stay clear of the inner pair.
private const val HERO_INNER_TUCK_FRACTION = 0.62f
private const val HERO_OUTER_TUCK_FRACTION = 0.78f
// the deck turns by itself every 4.5s; one turn takes 0.7s
private const val HERO_FLIP_DWELL_MS = 4_500L
private const val HERO_FLIP_ANIM_MS = 700
private const val HERO_INFO_FADE_MS = 260

@Composable
fun KinoHomeScreen(
    viewModel: KinoHomeViewModel = viewModel(),
    onMovieClick: (MovieResult) -> Unit = {},
    onGenreClick: (GenrePick) -> Unit = {},
    onSearchClick: () -> Unit = {},
    onNotificationsClick: () -> Unit = {},
    showNotificationsPanel: Boolean = false,
    onDismissNotificationsPanel: () -> Unit = {},
    notifications: List<KinoNotificationCenter.KinoNotification> = emptyList(),
    unreadNotificationCount: Int = 0,
    onNotificationRead: (Long) -> Unit = {}
) {
    val rows by viewModel.homeRows.collectAsState()
    // V97: keep the lazy item list and its key map tied to one immutable
    // snapshot; LazyColumn can briefly request a boundary key while it
    // rebuilds its nearest-range map during a refresh list swap.
    val rowSnapshot = remember(rows) { rows.toList() }
    val heroItems by viewModel.heroBannerItems.collectAsState()
    val loading by viewModel.isLoading.collectAsState()
    val networkState by viewModel.networkState.collectAsState()
    LaunchedEffect(loading, rowSnapshot.size) {
        if (loading && rowSnapshot.isEmpty()) {
            Log.d("KINO_HOME_LOOP", "elapsedRealtime=${SystemClock.elapsedRealtime()} skeleton branch loading=$loading rows.size=${rowSnapshot.size}")
        }
    }
    // V87: the status-bar inset height in px — the pinned band over the
    // list's top is exactly this tall.
    val statusBarTopPx = WindowInsets.statusBars.getTop(LocalDensity.current).toFloat()

    // V50: the poster-colour wash is GONE — the whole home is the plain
    // dark KinoBackground again, and the hero now blends by fading ITS OWN
    // edges to that same colour (see HeroBanner). A dark screen is the one
    // background a bright poster can always melt into.
    Surface(color = KinoBackground, modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier.fillMaxSize()
        ) {
            if (loading && rowSnapshot.isEmpty()) {
                LoadingHome()
            } else {
                // V81: pull-to-refresh, the normal-app gesture — scroll
                // down at the top of the home and release to re-fetch
                // (Raj: "add refresh that can be done by scrolling down
                // the home like normal apps"). isRefreshing mirrors the
                // pull; onRefresh hands the re-fetch to the ViewModel.
                androidx.compose.material3.pulltorefresh.PullToRefreshBox(
                    isRefreshing = viewModel.isRefreshing.collectAsState().value,
                    onRefresh = { viewModel.refreshNow() },
                    modifier = Modifier.fillMaxSize()
                ) {
                // V85: 84 -> 104dp — the host is full-bleed now, so the
                // list's tail must clear the FLOATING pill (52dp capsule +
                // 16dp clearance above the gesture inset) or the last row
                // would rest behind the capsule.
                // V88: position-free row keys. The old key started with the
                // row INDEX, so the moment the early provider home was
                // replaced by the full TMDB home every row got a new key
                // and the whole list was torn down and rebuilt — the
                // visible flash and scroll hitch (Raj: "it shows HDHub4u
                // home screen then again instantly switch to tmdb").
                // A key is now the row's type + title + first item, so a
                // row that moves keeps its identity; a duplicate base key
                // gets a #n suffix so LazyColumn can never crash on twins.
                val rowKeys = remember(rowSnapshot) {
                    val seen = HashMap<String, Int>()
                    rowSnapshot.map { row ->
                        val base = "${row.sectionType.name}:${row.title}:" +
                            (row.items.firstOrNull()?.let { "${it.providerApiName}:${it.providerUrl ?: it.id}" } ?: "")
                        val duplicates = seen[base] ?: 0
                        seen[base] = duplicates + 1
                        if (duplicates == 0) base else "$base#$duplicates"
                    }
                }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .drawWithContent {
                            drawContent()
                            // V87: the pinned STATUS BAND — an opaque strip
                            // of the Kino background painted over the top of
                            // the list EVERY frame, with a soft edge line at
                            // its bottom. Posters scrolling up slide UNDER
                            // it, so the clock/battery row always sits on its
                            // own dark band, visually separate from the app
                            // (Raj: the V86 hairline "just added a thin white
                            // line" — this band is the separator he asked
                            // for, and it never scrolls away).
                            drawRect(
                                color = KinoBackground,
                                size = Size(size.width, statusBarTopPx)
                            )
                            drawRect(
                                color = Color(0x2EFFFFFF),
                                topLeft = Offset(0f, statusBarTopPx),
                                size = Size(size.width, 1f)
                            )
                        },
                    contentPadding = PaddingValues(bottom = 104.dp)
                ) {
                    item { HomeHeader(onSearchClick, onNotificationsClick, unreadNotificationCount) }
                    if (heroItems.isNotEmpty()) {
                        item {
                            HeroBanner(heroItems, onMovieClick)
                        }
                    }
                    if (networkState != KinoHomeViewModel.NetworkState.Online && !loading) {
                        item { NetworkHint(networkState) }
                    }
                    itemsIndexed(rowSnapshot, key = { index, row ->
                        rowKeys.getOrNull(index)
                            ?: "boundary:$index:${row.sectionType.name}:${row.title}:${row.items.firstOrNull()?.id ?: "empty"}"
                    }) { _, row ->
                        when (row.sectionType) {
                            HomeSectionType.TOP10_TODAY -> Top10Section(row, onMovieClick)
                            // V77: GENRE_PICKS no longer emitted (see the
                            // ViewModel) — every remaining row is a movie row.
                            else -> MovieSection(row, onMovieClick)
                        }
                    }
                }
                }
            }

            // V83: the in-app NOTIFICATION CENTER panel over the home.
            if (showNotificationsPanel) {
                KinoNotificationsCenter(
                    items = notifications,
                    onDismiss = onDismissNotificationsPanel,
                    onMarkRead = onNotificationRead
                )
            }
        }
    }
}

@Composable
private fun HomeHeader(
    onSearchClick: () -> Unit,
    onNotificationsClick: () -> Unit = {},
    unreadCount: Int = 0
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            // V50: the header is FLUSH under the status bar — 0dp gap, as
            // high as it physically goes. (V50 was asked for another 0.1cm
            // up, but the V49 position was already 3dp under the status
            // bar; the only space left is the status bar itself, where the
            // clock and battery icons live.)
            // V87: the status separation moved to the pinned band on the
            // list itself (see the LazyColumn's drawWithContent) — the
            // header stays the plain V50 row.
            .padding(start = 20.dp, end = 20.dp, top = 0.dp, bottom = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("KINO", color = KinoRed, fontSize = 30.sp, fontWeight = FontWeight.Black)
            // V70: the build chip leaves the home header — the identity plate
            // was clutter Raj did not want next to the logo.
            // V86: the NOTIFICATION BELL is REMOVED from the home header
            // (Raj: "remove the notification button from the home
            // screen") — only the search button remains at the corner.
            IconButton(onClick = onSearchClick) { Icon(Icons.Filled.Search, "Search", tint = Color.White) }
    }
}

/**
 * V88: the 3D STACKED POSTER DECK (Raj: "replace the traditional
 * horizontal carousel with a 3D overlapping poster deck" — reference
 * screenshot). The movie in front sits centred and large; the previous
 * and the next movie stand BEHIND it, one on each side — smaller, dimmed
 * and turned in perspective so the edge nearest the front poster is the
 * closer one — and slide under it. A swipe (or the 4.5s auto-turn) brings
 * the right poster forward to the centre while the front poster shrinks
 * and tucks behind to the left: position, scale, rotation and alpha all
 * follow the pager offset every frame, so it is a real cover-flow turn,
 * never a flat slide.
 * The movie information lives OUTSIDE the poster now, centred under the
 * deck: year, title, then genre / duration / star-rating pills that
 * crossfade over to the movie in front. A tap on a poster opens it.
 * V83 kept: the pager loops forever (a huge virtual page count mapped
 * onto the items by modulo), so the first poster always has the last one
 * behind it on the left and the last has the first on its right.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun HeroBanner(
    items: List<HeroBannerItem>,
    onMovieClick: (MovieResult) -> Unit
) {
    // V97: the pager count, page reads, and information-row selection all
    // use this same immutable list snapshot across banner refreshes.
    val heroSnapshot = remember(items) { items.toList() }
    if (heroSnapshot.isEmpty()) return

    // V83 kept: the pager LOOPS forever — a huge virtual page count maps
    // onto the items by modulo and starts in the middle, so the first
    // poster always has the last behind it on the left and the last has
    // the first on its right; swipes and auto-turns never wrap-jump.
    val loopMultiple = 400
    val virtualCount = heroSnapshot.size * loopMultiple
    val pagerState = rememberPagerState(initialPage = virtualCount / 2, pageCount = { virtualCount })
    val context = LocalContext.current
    val heroAutoTurnDisabled = remember {
        mutableStateOf(CloudStreamApp.getKey<Boolean>(KINO_DEBUG_HERO_AUTOTURN_OFF) ?: false)
    }
    val preferences = remember(context) {
        context.getSharedPreferences(PREFERENCES_NAME, android.content.Context.MODE_PRIVATE)
    }
    DisposableEffect(preferences) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == KINO_DEBUG_HERO_AUTOTURN_OFF) {
                val disabled = preferences.getBoolean(KINO_DEBUG_HERO_AUTOTURN_OFF, false)
                if (heroAutoTurnDisabled.value != disabled) {
                    heroAutoTurnDisabled.value = disabled
                    Log.d("KINO_HOME_LOOP", "elapsedRealtime=${SystemClock.elapsedRealtime()} debug switch observed disabled=$disabled")
                }
            }
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        heroAutoTurnDisabled.value = CloudStreamApp.getKey<Boolean>(KINO_DEBUG_HERO_AUTOTURN_OFF) ?: false
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    // V88: the deck turns by itself every 4.5s (Raj: "advance every ~4–5
    // seconds"). A finger on the pager pauses the clock — the loop waits
    // for the scroll to settle — and the whole dwell restarts after the
    // swipe, so the deck never jumps under the user's thumb.
    // V90: the first touch STOPS the self-turning for the rest of this
    // visit (Raj: "when I touch any poster from auto scroll header it
    // stops auto scrolling"). heroAutoTurnStopped latches on the first
    // finger down anywhere on the deck (the pointerInput on the box below)
    // and from then on the loop only waits; the deck turns by itself
    // again the next time the home is opened.
    // V92 (Raj: "when I open the app [and] don't touch any poster for 2 to
    // 3 seconds then it relaunches KINO from start or splash screen"): the
    // relaunch window matched this loop's 4.5s clock, and a poster tap
    // (which latches the loop OFF) prevented it — so the animated turn
    // itself is now wrapped in runCatching: whatever the pager throws
    // during a turn is logged and the clock ticks on; nothing from this
    // loop can reach the crash handler.
    val heroAutoTurnStopped = remember { mutableStateOf(false) }
    fun stopHeroAutoTurn(reason: String) {
        if (!heroAutoTurnStopped.value) {
            heroAutoTurnStopped.value = true
            Log.d("KINO_HOME_LOOP", "elapsedRealtime=${SystemClock.elapsedRealtime()} heroAutoTurnStopped=true source=$reason")
        }
    }
    LaunchedEffect(items.size, heroAutoTurnDisabled.value) {
        Log.d("KINO_HOME_LOOP", "elapsedRealtime=${SystemClock.elapsedRealtime()} auto-turn effect start items.size=${items.size} heroAutoTurnStopped=${heroAutoTurnStopped.value} disabled=${heroAutoTurnDisabled.value}")
        try {
            if (!heroAutoTurnDisabled.value && items.size > 1) {
                while (true) {
                    if (heroAutoTurnStopped.value) {
                        delay(HERO_FLIP_DWELL_MS)
                        continue
                    }
                    if (pagerState.isScrollInProgress) {
                        delay(120)
                        continue
                    }
                    delay(HERO_FLIP_DWELL_MS)
                    if (!heroAutoTurnStopped.value && !pagerState.isScrollInProgress) {
                        val currentPage = pagerState.currentPage
                        Log.d("KINO_HOME_LOOP", "elapsedRealtime=${SystemClock.elapsedRealtime()} auto-turn tick currentPage=$currentPage")
                        runCatching {
                            pagerState.animateScrollToPage(
                                currentPage + 1,
                                animationSpec = tween(HERO_FLIP_ANIM_MS)
                            )
                        }.onFailure { turnError ->
                            Log.e("KinoHero", "auto-turn failed; the clock ticks on", turnError)
                        }
                    }
                }
            }
        } finally {
            Log.d("KINO_HOME_LOOP", "elapsedRealtime=${SystemClock.elapsedRealtime()} auto-turn effect cancelled-or-completed items.size=${items.size} heroAutoTurnStopped=${heroAutoTurnStopped.value} disabled=${heroAutoTurnDisabled.value}")
        }
    }
    // V88: the front card is most of the screen width (a 2:3 poster —
    // V90: 64%). The pager's side padding is exactly the rest, so every
    // page slot is the card's width and the two neighbours are centred
    // under the left and the right edge of the screen, peeking out beside
    // the front card.
    val screenWidth = LocalConfiguration.current.screenWidthDp
    // V92: the COVERFLOW's geometry. The center card is 60% of the screen
    // width (dominant without being excessive); the inner cards are 76% of
    // its size and the outer cards 58%. The pager's slot is the CENTER
    // card's width; the side padding centres the active page, and the
    // layer transforms below move the side cards in and out from there —
    // the inner cards slide under the center card, the outer cards beyond
    // them, all sharing one central horizontal axis.
    val cardWidth = (screenWidth * HERO_CENTER_WIDTH_FRACTION).dp
    val sidePeek = (screenWidth * (1f - HERO_CENTER_WIDTH_FRACTION) / 2f).dp
    val cardShape = RoundedCornerShape(22.dp)
    // V87 kept: derivedStateOf — only this read (and the dots below) re-run
    // when the front page changes; the pager and its cards never
    // recompose for a page flip.
    // V88: keyed on the list. fillHeroRuntimes replaces the list once the
    // durations arrive, and a remembered lambda would otherwise keep reading
    // the OLD list — the information row would never show a duration.
    val current by remember(heroSnapshot) {
        derivedStateOf { heroSnapshot[pagerState.currentPage % heroSnapshot.size] }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp, bottom = 12.dp)
    ) {
        // V90: any finger down on the deck — on a poster or on the gap
        // beside one — latches the auto-turn off (heroAutoTurnStopped). It
        // watches in the Initial pass and consumes nothing, so the pager
        // still swipes and a poster still opens on tap exactly as before.
        // V92: the scope the tap-to-select below scrolls with, and the
        // ATMOSPHERE of the reference — a soft red radial glow behind the
        // stack, brightest under the center poster, melting into the
        // AMOLED black. It is drawn BEHIND the pager, so the cards and
        // their own shadows sit on top of it.
        val scope = rememberCoroutineScope()
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .drawBehind {
                    drawRoundRect(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                Color(0x26E50914),
                                Color(0x0DE50914),
                                Color(0x00E50914),
                            ),
                            center = Offset(size.width / 2f, size.height * 0.42f),
                            radius = size.width * 0.75f,
                        ),
                        topLeft = Offset(0f, -size.height * 0.15f),
                        size = Size(size.width, size.height * 1.3f),
                        cornerRadius = CornerRadius(0f),
                    )
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        stopHeroAutoTurn("touch-down")
                    }
                }
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = sidePeek),
                pageSpacing = 0.dp,
                beyondViewportPageCount = 2
            ) { page ->
                val item = heroSnapshot[page % heroSnapshot.size]
                Box(
                    modifier = Modifier
                        // V92: z-index STRICTLY BY DEPTH — the center card
                        // is highest (3), the inner sides next (2), the
                        // outer slivers lowest (1), so every card tucks
                        // under the ones nearer the center. Read live from
                        // the page offset, so a swipe raises and lowers
                        // the layers as the cards travel.
                        .zIndex(3f - abs(pagerState.currentPage + pagerState.currentPageOffsetFraction - page).coerceAtMost(2f))
                        .graphicsLayer {
                            // V92: the signed, LIVE distance of this card
                            // from the front of the deck, in card slots.
                            // +1 = the card immediately LEFT of the front,
                            // -1 = immediately right, +2/-2 = the outer
                            // slivers. It changes continuously while the
                            // pager settles, so every layer property below
                            // is a smooth function of the swipe — cards
                            // morph between the outer, inner and center
                            // states as they travel, never stepping.
                            val offset = ((pagerState.currentPage +
                                pagerState.currentPageOffsetFraction) - page).coerceIn(-2f, 2f)
                            val depth = abs(offset)
                            // how far past the inner rung this card is:
                            // 0 at the inner state, 1 at the outer state.
                            val sideFraction = (depth - 1f).coerceIn(0f, 1f)
                            cameraDistance = size.width * HERO_CAMERA_DISTANCE
                            // the SIZE ladder: center 100%, inner sides
                            // 76%, outer sides 58%, interpolated continuously
                            // between the rungs so a swipe morphs the cards
                            // between layers.
                            val scale = when {
                                depth >= 1f -> HERO_INNER_SCALE -
                                    (HERO_INNER_SCALE - HERO_OUTER_SCALE) * sideFraction
                                else -> 1f - (1f - HERO_INNER_SCALE) * depth
                            }
                            scaleX = scale
                            scaleY = scale
                            // the ROTATION ladder: the inner cards turn 40
                            // degrees with their OUTER edges toward the
                            // viewer and their inner edges receding behind
                            // the center card; the outer slivers turn 50 —
                            // more, so they read as receding further into
                            // the background. The SIGN of the offset mirrors
                            // the side (left card positive, right card
                            // negative); the magnitude is the ladder value,
                            // NOT offset times it (that would double the
                            // outer card to 100 degrees).
                            val rotation = when {
                                depth >= 1f -> HERO_INNER_ROTATION_DEGREES +
                                    (HERO_OUTER_ROTATION_DEGREES - HERO_INNER_ROTATION_DEGREES) * sideFraction
                                else -> HERO_INNER_ROTATION_DEGREES * depth
                            }
                            rotationY = rotation * (if (offset >= 0f) 1f else -1f)
                            // the TUCK ladder: the inner cards slide 62% of
                            // a slot toward the front (heavy overlap under
                            // the center card — they read as BEHIND it); the
                            // outer cards slide 78% of a slot, carrying
                            // their outer ends toward the screen edge while
                            // the inner pair stays clearly visible. The sign
                            // mirrors the side: the LEFT card slides right
                            // (under the center), the RIGHT card slides left.
                            val tuck = when {
                                depth >= 1f -> HERO_INNER_TUCK_FRACTION +
                                    (HERO_OUTER_TUCK_FRACTION - HERO_INNER_TUCK_FRACTION) * sideFraction
                                else -> HERO_INNER_TUCK_FRACTION * depth
                            }
                            translationX = offset * size.width * tuck
                            // the BRIGHTNESS ladder: the center is fully
                            // lit, the inner sides dim to 55%, the outer
                            // slivers to 22% — the unmistakable hierarchy
                            // of the reference, the outer cards receding
                            // into shadow.
                            val alpha = when {
                                depth >= 1f -> HERO_INNER_ALPHA -
                                    (HERO_INNER_ALPHA - HERO_OUTER_ALPHA) * sideFraction
                                else -> 1f - (1f - HERO_INNER_ALPHA) * depth
                            }
                            this.alpha = alpha
                            shape = cardShape
                            clip = true
                            // the SHADOW ladder: the center card casts the
                            // deepest shadow (18dp), each layer behind it
                            // casts less — another depth cue.
                            shadowElevation = (18f - 6f * depth).dp.toPx()
                        }
                        .width(cardWidth)
                        .aspectRatio(2f / 3f)
                        .background(Color(0xFF101014))
                        .clickable {
                            // V92 (Raj: "support tapping visible posters to
                            // select them"): a tap on a card that is not at
                            // the front scrolls IT to the front instead of
                            // opening it; the front card opens as before.
                            if (pagerState.currentPage == page) {
                                onMovieClick(item.movie)
                            } else {
                                stopHeroAutoTurn("side-card-tap-selection")
                                scope.launch {
                                    runCatching {
                                        pagerState.animateScrollToPage(
                                            page,
                                            animationSpec = tween(HERO_FLIP_ANIM_MS)
                                        )
                                    }
                                }
                            }
                        }
                ) {
                    // V89: the sharpest poster THIS card can show (Raj:
                    // "make the poster 4k or the highest quality it can
                    // show for poster"). The card's own pixel width picks
                    // the TMDB file — w780 on a phone, original on a wide
                    // screen — instead of the w500 file the section rows
                    // share, which the front card had to enlarge. Coil still
                    // decodes the file down to the card's size, so the deck
                    // turns as smoothly as before (V87).
                    val cardWidthPx = with(LocalDensity.current) { cardWidth.toPx() }.toInt()
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(
                                com.lagradost.cloudstream3.api.TMDBApi.posterUrlForWidth(
                                    item.movie.poster_path ?: item.backdropUrl ?: item.movie.backdrop_path,
                                    cardWidthPx
                                )
                            )
                            .crossfade(300)
                            .build(),
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
        // V88: the movie information OUTSIDE the poster, centred under the
        // deck (Raj: "move info outside the poster; below the active
        // poster, centered: release year, movie title, genre, duration
        // when available, rating with a star icon; update smoothly").
        // It crossfades from the movie leaving the front to the one
        // taking its place. The duration pill appears only when the
        // runtime is known (KinoHomeViewModel.fillHeroRuntimes).
        Crossfade(
            targetState = current,
            animationSpec = tween(HERO_INFO_FADE_MS),
            label = "heroInfo"
        ) { shown ->
            val runtimeText = formatHeroRuntime(shown.runtime, shown.movie)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 16.dp, start = 20.dp, end = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                shown.year?.let { year ->
                    Text(
                        year,
                        color = Color.White.copy(alpha = 0.6f),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
                Text(
                    shown.title,
                    color = Color.White,
                    fontSize = 22.sp,
                    lineHeight = 27.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp)
                )
                if (shown.genre != null || runtimeText != null || shown.rating != null) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(top = 10.dp)
                    ) {
                        shown.genre?.let { genre ->
                            HeroInfoPill {
                                Text(
                                    genre,
                                    color = Color.White.copy(alpha = 0.88f),
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        runtimeText?.let { runtime ->
                            HeroInfoPill {
                                Text(
                                    runtime,
                                    color = Color.White.copy(alpha = 0.88f),
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        shown.rating?.let { rating ->
                            HeroInfoPill {
                                Icon(Icons.Filled.Star, null, tint = Color(0xFFFFC53D), modifier = Modifier.size(13.dp))
                                Text(
                                    "  $rating",
                                    color = Color.White.copy(alpha = 0.88f),
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
        }
        // V53 kept: the ONLY indicator, like the reference — dots centred
        // under the deck, the active page a wide white pill, the rest
        // small dim circles.
        // V87 kept: the dots read the page through derivedStateOf too —
        // only the dots recompose when a page lands.
        val currentPage by remember(items.size) { derivedStateOf { pagerState.currentPage % items.size } }
        if (items.size > 1) {
            Row(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                repeat(items.size) { index ->
                    val active = index == currentPage
                    Box(
                        modifier = Modifier
                            // V90: the active page keeps its white pill; the
                            // other dots are smaller and fainter (Raj: "make
                            // the inactive dots smaller and more subtle")
                            .size(width = if (active) 20.dp else 4.dp, height = if (active) 6.dp else 4.dp)
                            .clip(RoundedCornerShape(if (active) 3.dp else 2.dp))
                            .background(
                                if (active) Color.White
                                else Color.White.copy(alpha = 0.18f)
                            )
                    )
                }
            }
        }
    }
}

/** V88: one dark rounded pill of the hero information row under the deck. */
@Composable
private fun HeroInfoPill(content: @Composable RowScope.() -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(Color(0x1FFFFFFF))
            .border(0.8.dp, Color(0x33FFFFFF), RoundedCornerShape(50))
            .padding(horizontal = 11.dp, vertical = 5.dp),
        content = content
    )
}

/** V88: minutes -> "1h 58min" / "2h" / "45min"; a series gets "45min / ep". */
private fun formatHeroRuntime(minutes: Int?, movie: MovieResult): String? {
    if (minutes == null || minutes <= 0) return null
    val hours = minutes / 60
    val rest = minutes % 60
    val core = when {
        hours > 0 && rest > 0 -> "${hours}h ${rest}min"
        hours > 0 -> "${hours}h"
        else -> "${rest}min"
    }
    val isSeries = movie.media_type == "tv" || (movie.media_type == null && movie.title == null)
    return if (isSeries) "$core / ep" else core
}

@Composable
private fun MovieSection(row: HomeRow, onMovieClick: (MovieResult) -> Unit) {
    SectionShell(row.title, row.isPersonalized) {
        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(row.items, key = { "${it.providerApiName}:${it.providerUrl ?: it.id}" }) { movie -> MovieCard(movie, onMovieClick) }
        }
    }
}

@Composable
private fun Top10Section(row: HomeRow, onMovieClick: (MovieResult) -> Unit) {
    SectionShell(row.title, row.isPersonalized) {
        LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(row.items.take(10), key = { index, movie -> "top:${movie.providerApiName}:${movie.providerUrl ?: movie.id}:$index" }) { index, movie ->
                Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.width(142.dp)) {
                    Text((index + 1).toString(), color = Color.White.copy(alpha = .9f), fontSize = 58.sp, fontWeight = FontWeight.Black, modifier = Modifier.offset(x = 4.dp, y = 6.dp))
                    MovieCard(movie, onMovieClick, Modifier.width(104.dp))
                }
            }
        }
    }
}

/** V45: category navigation — compact genre cards, not another poster row. */
private val GenrePickGradients = listOf(
    Brush.linearGradient(listOf(Color(0xFF6D102A), Color(0xFF2A0B14))),
    Brush.linearGradient(listOf(Color(0xFF8A5A12), Color(0xFF2B1C07))),
    Brush.linearGradient(listOf(Color(0xFF6E1F42), Color(0xFF2A0C1C))),
    Brush.linearGradient(listOf(Color(0xFF1F2E5A), Color(0xFF0A1020))),
    Brush.linearGradient(listOf(Color(0xFF3A0D0D), Color(0xFF150505)))
)

@Composable
private fun GenrePicksRow(onGenreClick: (GenrePick) -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
        Text(
            "Genre Picks",
            color = Color.White,
            fontSize = 19.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            itemsIndexed(KinoGenrePicks) { index, genre ->
                Column(
                    modifier = Modifier
                        .width(132.dp)
                        .height(64.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(GenrePickGradients.getOrNull(index % GenrePickGradients.size) ?: GenrePickGradients.first())
                        .clickable { onGenreClick(genre) }
                        .padding(horizontal = 14.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(genre.name, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "Explore",
                        color = Color.White.copy(alpha = 0.6f),
                        fontSize = 11.sp,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionShell(title: String, isPersonalized: Boolean, content: @Composable () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
        Row(modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            if (isPersonalized) {
                Text("  FOR YOU", color = KinoRed, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
        }
        content()
    }
}

@Composable
private fun MovieCard(movie: MovieResult, onClick: (MovieResult) -> Unit, modifier: Modifier = Modifier) {
    val view = LocalView.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .94f else 1f, label = "cardScale")
    Column(modifier = modifier.width(112.dp).scale(scale).clickable(interactionSource = interaction, indication = null) {
        view.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
        onClick(movie)
    }) {
        Box {
            // V73: provider posters (HDHub4u / ani.pm) are hotlink-
            // protected — without a Referer they fail and the card falls
            // to the KinoSurface background. Same treatment as the V69
            // search screen: the poster's own origin as Referer plus a
            // browser UA. Only provider items get the headers; TMDB
            // image CDN needs none.
            // V87: the ImageRequest is REMEMBERED per movie — it was rebuilt
            // on every recomposition of every visible card, adding allocation
            // churn mid-scroll (part of Raj's "the scroll isn't smooth").
            val cardContext = LocalContext.current
            val posterModel = remember(movie.providerUrl, movie.poster_path) {
                if (movie.providerUrl != null) {
                    ImageRequest.Builder(cardContext)
                        .data(movie.poster_path)
                        .httpHeaders(
                            NetworkHeaders.Builder().also { headers ->
                                runCatching {
                                    val host = java.net.URI(movie.poster_path ?: "").host
                                    if (!host.isNullOrBlank()) headers["Referer"] = "https://$host/"
                                }
                                headers["User-Agent"] = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
                            }.build()
                        )
                        .crossfade(150)
                        .build()
                } else {
                    ImageRequest.Builder(cardContext).data(movie.poster_path).crossfade(150).build()
                }
            }
            AsyncImage(
                model = posterModel,
                contentDescription = movie.displayTitle(),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().height(164.dp).clip(RoundedCornerShape(10.dp)).background(KinoSurface)
            )
            // V48: every section poster carries a rating chip — one digit or
            // one decimal at most ("8.2", "7.9", "8"), never longer, and
            // hidden when the rating is unknown or under 1.0.
            ratingBadgeOrNull(movie.vote_average)?.let { rating ->
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(5.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xCC0A0B10))
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.Star, null, tint = Color(0xFFFFC53D), modifier = Modifier.size(10.dp))
                    Text(
                        rating,
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(start = 2.dp)
                    )
                }
            }
        }
        Text(movie.displayTitle(), color = Color.White.copy(alpha = .9f), fontSize = 12.sp, maxLines = 2, modifier = Modifier.padding(top = 6.dp, start = 2.dp))
    }
}

/** V48: poster rating chip text — at most one decimal and two digits
 *  ("8.2", "7.9", "8", "9"); null (chip hidden) below 1.0 or when unknown. */
private fun ratingBadgeOrNull(vote: Double?): String? {
    if (vote == null || vote < 1.0) return null
    val capped = round(vote.coerceAtMost(9.9) * 10.0) / 10.0
    return if (capped == capped.toInt().toDouble()) {
        capped.toInt().toString()
    } else {
        String.format(Locale.US, "%.1f", capped)
    }
}

@Composable
private fun NetworkHint(state: KinoHomeViewModel.NetworkState) {
    val text = if (state == KinoHomeViewModel.NetworkState.Offline) "Offline mode · Showing what is cached" else "Connection is slow · Showing available releases"
    Text(text, color = Color.White.copy(alpha = .6f), fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
}

@Composable
private fun LoadingHome() {
    // V81: a skeleton shimmer — the home's own shape (a hero block, then
    // three poster rows) pulsing instead of a spinner + "Curating your
    // home" (Raj asked for the skeleton). The pulse is a single infinite
    // alpha wave; no text anywhere.
    val transition = androidx.compose.animation.core.rememberInfiniteTransition(label = "skeleton")
    val pulse by transition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            animation = androidx.compose.animation.core.tween(durationMillis = 700),
            repeatMode = androidx.compose.animation.core.RepeatMode.Reverse
        ),
        label = "skeletonPulse"
    )
    val bone = Color(0xFF232329).copy(alpha = pulse)

    Column(modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Spacer(Modifier.height(12.dp))
        // V82: the hero skeleton mirrors the coverflow — a center
        // poster-card slab (2:3 portrait, 68% width, 24dp corners) with
        // the two side peeks, so the skeleton loads into exactly the
        // shape the real header will occupy.
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.60f)
                    .aspectRatio(2f / 3f)
                    .clip(RoundedCornerShape(24.dp))
                    .background(bone)
            )
        }
        Spacer(Modifier.height(22.dp))
        // three section rows: a title bar + a scrolling run of poster slabs
        repeat(3) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.42f)
                    .height(18.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(bone)
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                repeat(3) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .aspectRatio(2f / 3f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(bone)
                    )
                }
            }
            Spacer(Modifier.height(22.dp))
        }
    }
}
