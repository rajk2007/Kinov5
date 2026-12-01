package com.lagradost.cloudstream3.ui.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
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
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.palette.graphics.Palette
import coil3.SingletonImageLoader
import coil3.asDrawable
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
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

    // V48: the current hero poster's dominant colour washes the WHOLE home
    // screen top to bottom — behind the header and every section (Trending,
    // Latest, Top 10 ...). It only ever paints the background: KINO stays
    // red, the search icon stays white, every text keeps its colour.
    var ambient by remember { mutableStateOf(Color(0xFF15151F)) }
    val animatedAmbient by animateColorAsState(ambient, tween(durationMillis = 700), label = "ambient")

    Surface(color = KinoBackground, modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to animatedAmbient.copy(alpha = 0.55f),
                        0.4f to animatedAmbient.copy(alpha = 0.28f),
                        1f to animatedAmbient.copy(alpha = 0.10f)
                    )
                )
        ) {
            if (loading && rows.isEmpty()) {
                LoadingHome()
            } else {
                LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
                    item { HomeHeader(onSearchClick) }
                    if (heroItems.isNotEmpty()) {
                        item {
                            HeroBanner(
                                heroItems,
                                onMovieClick,
                                onDominantChange = { ambient = it }
                            )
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
            // V49: the header sits as high as it can — 3dp under the
            // status bar (~2mm above the V48 position) — and the hero
            // starts just 2dp below it (~2mm higher than V48). Nothing
            // touches the status bar and nothing touches the other one.
            .padding(start = 20.dp, end = 20.dp, top = 3.dp, bottom = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("KINO", color = KinoRed, fontSize = 30.sp, fontWeight = FontWeight.Black)
        IconButton(onClick = onSearchClick) { Icon(Icons.Filled.Search, "Search", tint = Color.White) }
    }
}

/**
 * V48: the hero is a PORTRAIT poster — a vertical 2:3 rectangle now
 * covering 55% of the screen height (V47: 45%), centered, and ALL FOUR of
 * its edges (left, right, top, bottom) dissolve into the poster's own
 * dominant colour (Palette) — no border-like hard edges anywhere. The
 * band's colour is also reported up to the screen, which washes the whole
 * home top to bottom. The flip is vertical (VerticalPager). There is NO
 * text on the poster — no title, year or rating — and the only indicator
 * is ONE slim progress bar at the bottom centre that fills over the 6s
 * dwell.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HeroBanner(
    items: List<HeroBannerItem>,
    onMovieClick: (MovieResult) -> Unit,
    onDominantChange: (Color) -> Unit = {}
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
    // V49: the band keeps 55% of the screen height, but the poster is
    // WIDER now — 3:4 instead of V48's 2:3, which read too tall and
    // narrow — and it melts into its own blurred backdrop.
    val context = LocalContext.current
    val bandHeight = (LocalConfiguration.current.screenHeightDp * 0.55f).dp
    val posterWidth = bandHeight * 3f / 4f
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
            // V47: the band's background IS the poster's dominant colour
            // (darkened so white text stays readable). Falls back to a dark
            // tone until Palette answers.
            var dominant by remember(item.movie.poster_path) {
                mutableStateOf(Color(0xFF15151F))
            }
            LaunchedEffect(item.movie.poster_path) {
                val posterUrl = item.movie.poster_path ?: return@LaunchedEffect
                runCatching {
                    val result = SingletonImageLoader.get(context).execute(
                        ImageRequest.Builder(context)
                            .data(posterUrl)
                            .size(48, 72)
                            .allowHardware(false)
                            .build()
                    )
                    val bitmap = (result as? SuccessResult)?.image
                        ?.asDrawable(context.resources)
                        ?.toBitmap()
                    val swatch = bitmap?.let {
                        Palette.from(it).maximumColorCount(24).generate().dominantSwatch
                    }
                    if (swatch != null) {
                        val c = Color(swatch.rgb)
                        dominant = Color(c.red * 0.72f, c.green * 0.72f, c.blue * 0.72f)
                    }
                }
            }
            // V48: whenever THIS page is the one on screen, its colour
            // becomes the whole screen's ambient wash.
            LaunchedEffect(dominant, pagerState.currentPage) {
                if (pagerState.currentPage == page) onDominantChange(dominant)
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(dominant)
                    .clickable { onMovieClick(item.movie) }
            ) {
                // V49: the backdrop is the poster ITSELF, blurred and
                // stretched to fill the band — the poster melts into its
                // own colours. V48's flat dominant wash over a bright
                // poster edge is exactly what read like a border.
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(item.movie.poster_path ?: item.backdropUrl ?: "")
                        .crossfade(300)
                        .build(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha(0.85f)
                        .blur(40.dp)
                )
                // the centred vertical poster (3:4 now) — its own alpha
                // feathers away over the last 44dp of every edge, so the
                // blurred backdrop shows through: no hard cut anywhere.
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(width = posterWidth, height = bandHeight)
                        .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen) {
                            translationY = pageOffset * 40.dp.toPx()
                        }
                        .drawWithCache {
                            val feather = 44.dp.toPx()
                            val w = size.width
                            val h = size.height
                            val horizontal = Brush.horizontalGradient(
                                colorStops = listOf(
                                    0f to Color.Transparent,
                                    (feather / w) to Color.Black,
                                    (1f - feather / w) to Color.Black,
                                    1f to Color.Transparent
                                )
                            )
                            val vertical = Brush.verticalGradient(
                                colorStops = listOf(
                                    0f to Color.Transparent,
                                    (feather / h) to Color.Black,
                                    (1f - feather / h) to Color.Black,
                                    1f to Color.Transparent
                                )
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
                // V49: the band's own edges melt too — the top into the
                // header wash (the dominant colour at ~50% over the
                // near-black background) and the bottom into the section
                // wash (~28%) — so the band itself has no hard cut above
                // or below either.
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(40.dp)
                        .background(
                            Brush.verticalGradient(
                                0f to Color(
                                    dominant.red * 0.50f + 0.50f * 0.031f,
                                    dominant.green * 0.50f + 0.50f * 0.035f,
                                    dominant.blue * 0.50f + 0.50f * 0.047f
                                ),
                                1f to Color.Transparent
                            )
                        )
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(70.dp)
                        .background(
                            Brush.verticalGradient(
                                0f to Color.Transparent,
                                1f to Color(
                                    dominant.red * 0.28f + 0.72f * 0.031f,
                                    dominant.green * 0.28f + 0.72f * 0.035f,
                                    dominant.blue * 0.28f + 0.72f * 0.047f
                                )
                            )
                        )
                )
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
