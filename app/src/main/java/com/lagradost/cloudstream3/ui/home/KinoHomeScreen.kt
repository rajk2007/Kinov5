@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.lagradost.cloudstream3.ui.home

import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.lagradost.cloudstream3.api.MovieResult
import java.util.Locale
import kotlin.math.round
import kotlinx.coroutines.delay

private val KinoBackground = Color(0xFF08090C)
private val KinoSurface = Color(0xFF14161C)
private val KinoRed = Color(0xFFE50914)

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
    val heroItems by viewModel.heroBannerItems.collectAsState()
    val loading by viewModel.isLoading.collectAsState()
    val networkState by viewModel.networkState.collectAsState()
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
            if (loading && rows.isEmpty()) {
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
                    itemsIndexed(rows, key = { index, row -> "${index}:${row.sectionType.name}:${row.title}" }) { _, row ->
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
 * V57/V61: the header is FULL-BLEED — no side margins, no rounded
 * corners — and the banner's TOP and BOTTOM edges FADE AWAY into the
 * Kino black page background (a vertical scrim: fully Kino black at
 * both edges, clear through the middle). V60/V61: the header shows
 * the SAME POSTER the section rows use (movie.poster_path), now
 * CROPPED TO FILL the whole banner — edge to edge, NO empty side
 * spaces — and the banner is 50% of the screen tall (the user asked
 * for between 45% and 55%). The details stay ON the banner: the
 * current movie's NAME, YEAR, GENRE and RATING in
 * curved frosted-glass chips (GlassChip) pinned to the BOTTOM-LEFT
 * corner, following the movie on show. Auto-flip every 6s, white-pill
 * dots directly under the banner. A tap opens it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HeroBanner(
    items: List<HeroBannerItem>,
    onMovieClick: (MovieResult) -> Unit
) {
    if (items.isEmpty()) return

    // V83: the LOOPING pager (Raj: when the first poster shows, the left
    // side is empty — "instead of left that empty place there the last
    // poster and when the last poster appear it's right side is empty place
    // the first poster there"). A huge virtual page count maps onto items
    // by modulo and starts in the middle, so the FIRST poster always has
    // the LAST peeking on its left and the LAST always has the FIRST
    // peeking on its right — no empty peek anywhere, and swipes plus the
    // auto-scroll run forever without a wrap jump.
    val loopMultiple = 400
    val virtualCount = items.size * loopMultiple
    val pagerState = rememberPagerState(initialPage = virtualCount / 2, pageCount = { virtualCount })
    // V46 clock kept, reshaped for the carousel: dwell 6s on a page, then
    // flip to the next; a user drag settles first, then the clock restarts.
    LaunchedEffect(items.size) {
        if (items.size > 1) {
            while (true) {
                if (pagerState.isScrollInProgress) {
                    delay(120)
                    continue
                }
                delay(6_000)
                if (!pagerState.isScrollInProgress) {
                    pagerState.animateScrollToPage(pagerState.currentPage + 1)
                }
            }
        }
    }
    val context = LocalContext.current
    // V82: the COVERFLOW carousel, the reference app's movie-chart header
    // (Raj: "curved poster that are original movie poster but a little
    // smaller with two sides covering two sides where it shows previous
    // and upcoming poster"). The height comes from the CARD itself — a
    // 2:3 portrait poster at 68% of the screen width — so the banner is
    // "a little smaller" than the old full-bleed 50% slab, and every page
    // is one ORIGINAL portrait poster on a big-rounded card.
    val posterCardWidthFraction = 0.78f
    val cardWidth = (LocalConfiguration.current.screenWidthDp * posterCardWidthFraction).dp
    // V84: the peek SHRINKS with the bigger card (Raj: "make the auto
    // scroll header little bigger so right and left side upcoming and
    // previous movie doesn't get much space") — 68%→78% card, 16%→11%
    // side peek, so the neighbours barely cover the sides.
    val sidePeek = (LocalConfiguration.current.screenWidthDp * 0.11f).dp
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp, bottom = 12.dp)
    ) {
        // V82: the pager gets horizontal content padding so the CENTER
        // card sits at 68% width while the PREVIOUS poster peeks from the
        // left edge and the UPCOMING poster peeks from the right edge —
        // the two sides covered by their neighbours, exactly like the
        // reference. pageSpacing keeps a small dark gap between cards.
        Box {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = sidePeek),
                pageSpacing = 10.dp
            ) { page ->
                val item = items[page % items.size]
                Box(
                    modifier = Modifier
                        .width(cardWidth)
                        .aspectRatio(2f / 3f)
                        .clip(RoundedCornerShape(24.dp))
                        .background(KinoBackground)
                        .clickable { onMovieClick(item.movie) }
                ) {
                    // V82: POSTER FIRST, CROPPED — the card is 2:3 portrait
                    // like an original poster, so the portrait poster fills it
                    // edge to edge with Crop (the landscape backdrop would
                    // letterbox inside a portrait card). The provider items'
                    // own poster is the fallback exactly as before. The V70
                    // top/bottom fade scrim below is untouched.
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(item.movie.poster_path ?: item.backdropUrl ?: item.movie.backdrop_path ?: "")
                            .crossfade(300)
                            .build(),
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    // V57: the fade scrim, exactly the details screen
                    // poster's fade: fully Kino black at the very top and
                    // bottom edges, clear through the middle third — the
                    // art blends into the page above and below, and the
                    // bottom-left chips keep their contrast.
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .background(
                                Brush.verticalGradient(
                                    // V70: the fade is MINIMAL — Raj wants the full
                                    // poster visible. 12% at the top, 14% at the bottom,
                                    // edge colors only 85% opaque so the art shows
                                    // through the fade (the poster is Fit, the whole
                                    // art is already on screen).
                                    colorStops = arrayOf(
                                        0.0f to KinoBackground.copy(alpha = 0.85f),
                                        0.12f to Color.Transparent,
                                        0.86f to Color.Transparent,
                                        1.0f to KinoBackground.copy(alpha = 0.85f),
                                    )
                                )
                            )
                    )
                }
            }
            // V83: the TITLE IS GONE from the hero — it overlapped the
            // poster's own art (Raj: "remove the name from the auto scroll
            // header because it's over lapping"). The year · genre · ★
            // rating chips stay exactly as they were ("the rating, genre
            // and year are looking so good"), shifted a little lower
            // (18dp → 8dp from the card bottom) but still clear of the
            // dots indicator (the dots row carries its own 12dp top
            // padding under the pager). A tap anywhere on the art opens
            // details.
            // V87: derivedStateOf — this page read used to recompose the
            // WHOLE hero (glass chips, pager, dots) on every flip and
            // settle frame; now only the chips re-read the page.
            val current by remember { derivedStateOf { items[pagerState.currentPage % items.size] } }
            // V60: the chips blur the poster — the same art the banner shows.
            val glassArt = current.movie.poster_path ?: current.backdropUrl
            // V82: the overlay sits INSIDE the center card's footprint —
            // horizontal padding the width of the side peek plus a little
            // more, so the chips read as pinned to the center card, clear
            // of the peeking neighbours.
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = sidePeek + 8.dp)
                    .padding(bottom = 5.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (current.year != null || current.genre != null || current.rating != null) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        current.year?.let { year ->
                            GlassChip(glassArt, 50.dp) {
                                Text(year, color = Color.White.copy(alpha = 0.88f), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        current.genre?.let { genre ->
                            GlassChip(glassArt, 50.dp) {
                                Text(genre, color = Color.White.copy(alpha = 0.88f), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        current.rating?.let { rating ->
                            GlassChip(glassArt, 50.dp) {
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
        // V53: the ONLY indicator, like the reference: dots centred directly
        // under the card — the active page a wide white pill, the rest small
        // dim circles. No progress bar any more.
        // V87: the dots read the page through derivedStateOf too — only the
        // dots recompose when a page lands, never the whole banner.
        val currentPage by remember { derivedStateOf { pagerState.currentPage % items.size } }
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
                            .size(width = if (active) 20.dp else 6.dp, height = 6.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(
                                if (active) Color.White
                                else Color.White.copy(alpha = 0.28f)
                            )
                    )
                }
            }
        }
    }
}

// V54 (GlassChip restored from V52): one curved frosted-glass chip for the
// hero details. A page cannot blur what renders BEHIND a composable, so
// the glass is honest about it: the SAME art is re-drawn inside the chip,
// cropped to its bottom-left and blurred — under a dark tint, with a
// bright curved rim on top. The blur needs Android 12 (API 31); older
// devices keep the translucent chip without the blur.
@Composable
private fun GlassChip(
    poster: Any?,
    corner: Dp,
    content: @Composable RowScope.() -> Unit
) {
    val context = LocalContext.current
    Box(modifier = Modifier.clip(RoundedCornerShape(corner))) {
        AsyncImage(
            model = ImageRequest.Builder(context)
                .data(poster ?: "")
                .crossfade(200)
                .build(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alignment = Alignment.BottomStart,
            modifier = Modifier
                .matchParentSize()
                .blur(14.dp)
                .alpha(0.6f)
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(Color(0x66000000))
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .border(0.8.dp, Color(0x73FFFFFF), RoundedCornerShape(corner))
                .padding(horizontal = 12.dp, vertical = 6.dp),
            content = content
        )
    }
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
                        .background(GenrePickGradients[index % GenrePickGradients.size])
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
                    .fillMaxWidth(0.78f)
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
