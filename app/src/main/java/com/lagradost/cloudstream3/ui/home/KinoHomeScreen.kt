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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.lagradost.cloudstream3.api.MovieResult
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

    Surface(color = KinoBackground, modifier = Modifier.fillMaxSize()) {
        if (loading && rows.isEmpty()) {
            LoadingHome()
        } else {
            LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
                item { HomeHeader(onSearchClick) }
                if (heroItems.isNotEmpty()) item { HeroBanner(heroItems, onMovieClick) }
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

@Composable
private fun HomeHeader(onSearchClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            // V46: the subtitle is gone; the KINO mark and the search
            // button shift down 2mm (~13dp) into the freed space.
            .padding(start = 20.dp, end = 20.dp, top = 25.dp, bottom = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("KINO", color = KinoRed, fontSize = 30.sp, fontWeight = FontWeight.Black)
        IconButton(onClick = onSearchClick) { Icon(Icons.Filled.Search, "Search", tint = Color.White) }
    }
}

/**
 * V46: the hero is a true cinematic RECTANGLE — exactly 16:9, and since TMDB
 * backdrops are themselves 16:9 the artwork is shown uncropped and pixel
 * sharp (no upscaling, no blurred edges). The outer edges are hard and
 * crisp: no dissolve into the page background. A compact scrim INSIDE the
 * rectangle (ending at its bottom edge) keeps the title block readable
 * without softening the banner's own boundary. The auto-advance indicator
 * is a story-style segmented bar on the PLAY row that fills over the full
 * 6s slide duration — the page dots are gone.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HeroBanner(items: List<HeroBannerItem>, onMovieClick: (MovieResult) -> Unit) {
    if (items.isEmpty()) return

    val pagerState = rememberPagerState(pageCount = { items.size })
    // V46: one clock drives both the auto-advance and the progress bar —
    // the bar fills linearly over 6s, flipping the page and resetting the
    // fill. A user swipe settles first, then the fill restarts.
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
    // V46: exactly 16:9 — a wide cinematic rectangle, never a square.
    val heroHeight = (LocalConfiguration.current.screenWidthDp * 9f / 16f).dp
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(heroHeight)
    ) {
        HorizontalPager(
            state = pagerState,
            modifier = Modifier.fillMaxSize()
        ) { page ->
            val item = items[page % items.size]
            val pageOffset = (pagerState.currentPage - page) + pagerState.currentPageOffsetFraction
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable { onMovieClick(item.movie) }
            ) {
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current)
                        .data(item.backdropUrl ?: item.movie.poster_path ?: "")
                        .crossfade(200)
                        .build(),
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { translationX = pageOffset * 40.dp.toPx() }
                )
                // V46: sharp edges — no dissolve. Only this compact scrim
                // INSIDE the rectangle keeps the text readable; it ends at
                // the banner's bottom edge so the boundary stays crisp.
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(heroHeight * 0.38f)
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                0f to Color.Transparent,
                                1f to Color.Black.copy(alpha = 0.62f)
                            )
                        )
                )
                // content integrated over the scrim, at the very bottom
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 20.dp, bottom = 18.dp)
                ) {
                    Text(item.title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black)
                    val meta = listOfNotNull(item.year, item.rating?.let { "★ $it" }).joinToString("  ·  ")
                    if (meta.isNotBlank()) {
                        Text(
                            meta,
                            color = Color.White.copy(alpha = 0.72f),
                            fontSize = 13.sp,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(22.dp))
                                .background(Color.Black.copy(alpha = 0.55f))
                                .border(1.dp, Color.White.copy(alpha = 0.65f), RoundedCornerShape(22.dp))
                                .clickable { onMovieClick(item.movie) }
                                .padding(horizontal = 22.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Filled.PlayArrow, null, tint = KinoRed, modifier = Modifier.size(18.dp))
                            Text("  PLAY", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        }
                        if (items.size > 1) {
                            // V46: story-style auto-advance indicator on the
                            // PLAY row — replaces the old page dots.
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(start = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                repeat(items.size) { index ->
                                    val fraction = when {
                                        index < pagerState.currentPage -> 1f
                                        index > pagerState.currentPage -> 0f
                                        else -> progress.value
                                    }
                                    Box(
                                        Modifier
                                            .weight(1f)
                                            .height(3.dp)
                                            .clip(RoundedCornerShape(2.dp))
                                            .background(Color.White.copy(alpha = 0.22f))
                                    ) {
                                        Box(
                                            Modifier
                                                .fillMaxHeight()
                                                .fillMaxWidth(fraction)
                                                .background(KinoRed)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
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
        AsyncImage(
            model = ImageRequest.Builder(LocalContext.current).data(movie.poster_path).crossfade(150).build(),
            contentDescription = movie.displayTitle(),
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxWidth().height(164.dp).clip(RoundedCornerShape(10.dp)).background(KinoSurface)
        )
        Text(movie.displayTitle(), color = Color.White.copy(alpha = .9f), fontSize = 12.sp, maxLines = 2, modifier = Modifier.padding(top = 6.dp, start = 2.dp))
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
