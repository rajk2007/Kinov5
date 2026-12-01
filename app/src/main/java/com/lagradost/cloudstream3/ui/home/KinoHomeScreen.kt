package com.lagradost.cloudstream3.ui.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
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
    onSearchClick: () -> Unit = {}
) {
    val rows by viewModel.homeRows.collectAsState()
    val heroItems by viewModel.heroBannerItems.collectAsState()
    val loading by viewModel.isLoading.collectAsState()
    val networkState by viewModel.networkState.collectAsState()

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
                LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
                    item { HomeHeader(onSearchClick) }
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
                            HomeSectionType.GENRE_PICKS -> GenrePicksRow(onGenreClick)
                            else -> MovieSection(row, onMovieClick)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeHeader(onSearchClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            // V50: the header is FLUSH under the status bar — 0dp gap, as
            // high as it physically goes. (V50 was asked for another 0.1cm
            // up, but the V49 position was already 3dp under the status
            // bar; the only space left is the status bar itself, where the
            // clock and battery icons live.)
            .padding(start = 20.dp, end = 20.dp, top = 0.dp, bottom = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("KINO", color = KinoRed, fontSize = 30.sp, fontWeight = FontWeight.Black)
        IconButton(onClick = onSearchClick) { Icon(Icons.Filled.Search, "Search", tint = Color.White) }
    }
}

/**
 * V51: the hero poster is a rectangle stretched a little from top to
 * bottom — 7:10 (V50: 3:4, which read too square; V48's 2:3 was too
 * narrow) — in a band covering 58% of the screen height, fetched at
 * FULL-HD+ quality (TMDB "original" — see the ViewModel). The blend is
 * BLACK, not poster-coloured: the band is plain KinoBackground, the poster
 * sits on a dark blurred copy of itself, its own edges feather away, and
 * the band's four edges fade to KinoBackground — the EXACT colour of the
 * screen around the band — so there is no border-like brightness step
 * anywhere and no palette extraction at all. The flip is vertical
 * (VerticalPager). The NAME, YEAR, GENRE and RATING sit at the band's
 * bottom-LEFT corner, each in its own curved frosted-glass chip (V52 —
 * GlassChip re-draws the artwork inside the chip, blurred); the only
 * indicator is ONE slim progress bar at the bottom centre that fills over
 * the 6s dwell.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HeroBanner(
    items: List<HeroBannerItem>,
    onMovieClick: (MovieResult) -> Unit
) {
    if (items.isEmpty()) return

    val pagerState = rememberPagerState(pageCount = { items.size })
    // V46 clock kept: one Animatable drives both the auto-advance and the
    // single progress bar — the fill runs linearly over 6s, flips the page
    // and resets. A user swipe settles first, then the fill restarts.
    val progress = remember { Animatable(0f) }
    LaunchedEffect(items.size) {
        if (items.size > 1) {
            while (true) {
                if (pagerState.isScrollInProgress) {
                    delay(120)
                    continue
                }
                progress.snapTo(0f)
                progress.animateTo(1f, tween(durationMillis = 6_000, easing = LinearEasing))
                if (!pagerState.isScrollInProgress) {
                    pagerState.animateScrollToPage((pagerState.currentPage + 1) % items.size)
                }
            }
        }
    }
    // V51: the poster is now a rectangle stretched a little from top to
    // bottom — 7:10 instead of V50's 3:4, which read too square; V48's
    // 2:3 was too narrow. The band keeps its 58% of the screen height.
    val context = LocalContext.current
    val bandHeight = (LocalConfiguration.current.screenHeightDp * 0.58f).dp
    val posterWidth = bandHeight * 7f / 10f
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(bandHeight)
    ) {
        VerticalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize()
        ) { page ->
            val item = items[page % items.size]
            val pageOffset = (pagerState.currentPage - page) + pagerState.currentPageOffsetFraction
            // V50: no colour extraction at all and nothing to report up —
            // the band is plain KinoBackground and the poster melts into it
            // by FADING (the dark backdrop below + the four edge scrims),
            // not by colour-matching.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(KinoBackground)
                    .clickable { onMovieClick(item.movie) }
            ) {
                // V50: the backdrop is still the poster itself, blurred,
                // but MUCH darker now (55% alpha over the black band; V49:
                // 85%) — colour still bleeds out around the poster, but it
                // reads as a dark vignette, not a bright framed panel.
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(item.movie.poster_path ?: item.backdropUrl ?: "")
                        .crossfade(300)
                        .build(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha(0.55f)
                        .blur(40.dp)
                )
                // the centred vertical poster (7:10 now) — its own alpha
                // feathers away over the last 44dp of every edge, so the
                // blurred backdrop shows through: no hard cut anywhere.
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(width = posterWidth, height = bandHeight)
                        .graphicsLayer {
                            compositingStrategy = CompositingStrategy.Offscreen
                            translationY = pageOffset * 40.dp.toPx()
                        }
                        .drawWithCache {
                            val feather = 44.dp.toPx()
                            val w = size.width
                            val h = size.height
                            val horizontal = Brush.horizontalGradient(
                                0f to Color.Transparent,
                                (feather / w) to Color.Black,
                                (1f - feather / w) to Color.Black,
                                1f to Color.Transparent
                            )
                            val vertical = Brush.verticalGradient(
                                0f to Color.Transparent,
                                (feather / h) to Color.Black,
                                (1f - feather / h) to Color.Black,
                                1f to Color.Transparent
                            )
                            onDrawWithContent {
                                drawContent()
                                drawRect(horizontal, blendMode = BlendMode.DstIn)
                                drawRect(vertical, blendMode = BlendMode.DstIn)
                            }
                        }
                ) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(item.movie.poster_path ?: item.backdropUrl ?: "")
                            .crossfade(200)
                            .build(),
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                }
                // V50: the band's own FOUR edges fade to KinoBackground —
                // the EXACT colour of the screen around the band — top and
                // bottom (V49's colour-tinted fades were exactly what read
                // as a border: the bright band stepped hard onto the darker
                // wash) and now the left and right too. Nothing in the band
                // can cut off against the home anywhere.
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(36.dp)
                        .background(
                            Brush.verticalGradient(
                                0f to KinoBackground,
                                1f to Color.Transparent
                            )
                        )
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(56.dp)
                        .background(
                            Brush.verticalGradient(
                                0f to Color.Transparent,
                                1f to KinoBackground
                            )
                        )
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .fillMaxHeight()
                        .width(32.dp)
                        .background(
                            Brush.horizontalGradient(
                                0f to KinoBackground,
                                1f to Color.Transparent
                            )
                        )
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .fillMaxHeight()
                        .width(32.dp)
                        .background(
                            Brush.horizontalGradient(
                                0f to Color.Transparent,
                                1f to KinoBackground
                            )
                        )
                )
                // V52: the name and EVERY detail (year, genre, rating) sit
                // at the hero's bottom-LEFT corner, each in its own curved
                // frosted-glass chip — GlassChip re-draws the artwork
                // inside the chip, blurred, so the glass reads on any
                // artwork.
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 20.dp, end = 12.dp, bottom = 26.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GlassChip(item.movie.poster_path ?: item.backdropUrl, 18.dp) {
                        Text(
                            item.title,
                            color = Color.White,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        item.year?.let { year ->
                            GlassChip(item.movie.poster_path ?: item.backdropUrl, 50.dp) {
                                Text(year, color = Color.White.copy(alpha = 0.88f), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        item.genre?.let { genre ->
                            GlassChip(item.movie.poster_path ?: item.backdropUrl, 50.dp) {
                                Text(genre, color = Color.White.copy(alpha = 0.88f), fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        item.rating?.let { rating ->
                            GlassChip(item.movie.poster_path ?: item.backdropUrl, 50.dp) {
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
                // V47: ONE indicator — a slim bar at the poster's bottom
                // centre. It fills while the current poster is on screen
                // and flips with it; it never counts the posters. (V49: it
                // sits one layer up — outside the feathered poster box —
                // same spot on screen, so the mask cannot fade it out.)
                if (items.size > 1) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 10.dp)
                            .width(56.dp)
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(Color.White.copy(alpha = 0.25f))
                    ) {
                        Box(
                            Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(progress.value)
                                .clip(RoundedCornerShape(2.dp))
                                .background(KinoRed)
                        )
                    }
                }
            }
        }
    }
}

// V52: one curved frosted-glass chip for the hero details. A page cannot
// blur what renders BEHIND a composable, so the glass is honest about it:
// the SAME poster art is re-drawn inside the chip, cropped to its
// bottom-left (the very corner the chips sit on) and blurred — under a
// dark tint, with a bright curved rim on top. The blur needs Android 12
// (API 31); older devices keep the translucent chip without the blur.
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
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current).data(movie.poster_path).crossfade(150).build(),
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
    Column(modifier = Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator(color = KinoRed)
        Spacer(Modifier.height(14.dp))
        Text("Curating your home", color = Color.White.copy(alpha = .7f))
    }
}
