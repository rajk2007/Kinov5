package com.lagradost.cloudstream3.ui.search

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.lagradost.cloudstream3.TvType

private val SearchBackground = Color(0xFF08090B)
private val SearchSurface = Color(0xFF17191D)
private val SearchAccent = Color(0xFFE50914)

@Composable
fun KinoSearchScreen(
    viewModel: KinoSearchViewModel = viewModel(),
    initialQuery: String = "",
    onResultClick: (KinoSearchResult) -> Unit = {},
    onExploreAllResults: () -> Unit = {}
) {
    val context = LocalContext.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val query by viewModel.query.collectAsState()
    val results by viewModel.results.collectAsState()
    val trending by viewModel.trending.collectAsState()
    val recentSearches by viewModel.recentSearches.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    val categories = listOf("Movies", "TV Shows", "Anime", "K-Drama")

    LaunchedEffect(initialQuery) {
        if (initialQuery.isNotBlank()) {
            viewModel.query.value = initialQuery
            viewModel.submitQuery()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SearchBackground)
            .statusBarsPadding()
            .padding(horizontal = 24.dp)
    ) {
        Spacer(Modifier.height(22.dp))
        Text("Search", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text("Find movies, shows, anime and more.", color = Color(0xFF9B9DA3), fontSize = 15.sp)
        Spacer(Modifier.height(22.dp))

        TextField(
            value = query,
            onValueChange = { viewModel.query.value = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("What to watch?", color = Color(0xFF777A82), maxLines = 1) },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = "Search", tint = Color(0xFFB6B8BF)) },
            trailingIcon = { if (query.isNotEmpty()) TextButton(onClick = { viewModel.query.value = "" }) { Text("Clear", color = Color(0xFFB6B8BF)) } },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = {
                keyboardController?.hide()
                viewModel.submitQuery()
            }),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = SearchSurface,
                unfocusedContainerColor = SearchSurface,
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                cursorColor = SearchAccent,
                focusedIndicatorColor = Color.Transparent,
                unfocusedIndicatorColor = Color.Transparent
            ),
            shape = RoundedCornerShape(20.dp),
            singleLine = true,
            maxLines = 1
        )
        Spacer(Modifier.height(24.dp))

        if (isLoading && results.isEmpty()) {
            // V74: only the first search of a session (no results yet to
            // keep) shows the big centered spinner. While rows are already
            // on screen, the list stays visible and tappable through the
            // new fan-out — the spinner used to swallow the whole results
            // area on every keystroke, forcing Raj to race it to tap a
            // poster. (Providers stream rows incrementally; the sort in
            // the finally settles the final order.)
            Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = SearchAccent)
            }
        } else if (query.isBlank()) {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(24.dp), contentPadding = PaddingValues(bottom = 24.dp)) {
                if (recentSearches.isNotEmpty()) {
                    item {
                        SectionHeading("Recent Searches", "Clear All") { viewModel.clearRecentSearches() }
                        Spacer(Modifier.height(12.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(recentSearches) { search ->
                                SearchChip(search) {
                                    viewModel.query.value = search
                                    viewModel.submitQuery()
                                }
                            }
                        }
                    }
                }
                item {
                    Text("Browse Categories", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(14.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(categories) { name ->
                            SearchCategoryChip(
                                name = name,
                                selected = query.equals(name, ignoreCase = true),
                                onClick = {
                                    viewModel.query.value = name
                                    viewModel.submitQuery()
                                }
                            )
                        }
                    }
                }
                item {
                    Text("Trending Searches", color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                }
                items(trending) { result ->
                    // V89: a trending title OPENS its details page, like a
                    // search result does (Raj: "when I tap that it instead
                    // of playing that search the same thing in search box
                    // then I had to play that from there"). It used to only
                    // put its name into the search box and run a search.
                    ProviderResultCard(result = result, onClick = { onResultClick(result) })
                }
            }
        } else if (results.isEmpty()) {
            Text("No results found", color = Color(0xFF9B9DA3), fontSize = 16.sp)
        } else {
            LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                items(results) { result -> ProviderResultCard(result = result, onClick = { onResultClick(result) }) }
                item {
                    Spacer(Modifier.height(14.dp))
                    OutlinedButton(onClick = onExploreAllResults, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)) {
                        Text("Explore all results")
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionHeading(title: String, action: String, onAction: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = Color.White, fontSize = 19.sp, fontWeight = FontWeight.Bold)
        TextButton(onClick = onAction) { Text(action, color = SearchAccent, fontSize = 13.sp) }
    }
}

@Composable
private fun SearchCategoryChip(name: String, selected: Boolean, onClick: () -> Unit) {
    val view = LocalView.current
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) SearchAccent else Color.Black)
            .clickable { view.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP); onClick() }
            .padding(horizontal = 18.dp, vertical = 11.dp)
    ) {
        Text(name, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
private fun SearchChip(text: String, onClick: () -> Unit) {
    val view = LocalView.current
    Box(Modifier.clip(RoundedCornerShape(50)).background(SearchSurface).clickable { view.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP); onClick() }.padding(horizontal = 16.dp, vertical = 10.dp)) {
        Text(text, color = Color.White, fontSize = 13.sp)
    }
}

@Composable
fun ProviderResultCard(result: KinoSearchResult, onClick: () -> Unit) {
    val view = LocalView.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(if (isPressed) 0.97f else 1f, label = "result_scale")
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp).scale(scale).clickable(interactionSource = interactionSource, indication = null, onClick = { view.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP); onClick() }), verticalAlignment = Alignment.CenterVertically) {
        // V67: the poster that never retried. Provider hotlinks are slow or
        // dead; a failed load left the row blank FOREVER — until the screen
        // was re-entered, which re-composed the rows and let the second
        // attempt win. Now the row retries failed loads itself: a failed
        // state bumps an attempt counter, the counter changes the URL (a
        // fragment makes Coil treat it as a new request and run it again),
        // and after two failures the row shows a first-letter placeholder.
        var posterAttempt by remember(result.name, result.url) { mutableStateOf(0) }
        val posterUrl = result.posterUrl
        if (posterUrl.isNullOrBlank() || posterAttempt >= 2) {
            // No poster at all, or two failed loads: a neutral placeholder
            // with the title's first letter — never a broken-image look.
            Box(modifier = Modifier.size(80.dp, 120.dp).clip(RoundedCornerShape(10.dp)).background(SearchSurface), contentAlignment = Alignment.Center) {
                Text(result.name.take(1).uppercase(), color = Color.White.copy(alpha = 0.6f), fontSize = 28.sp, fontWeight = FontWeight.Bold)
            }
        } else {
            val posterContext = LocalContext.current
            AsyncImage(
                model = ImageRequest.Builder(posterContext)
                    .data(if (posterAttempt == 0) posterUrl else "$posterUrl#r$posterAttempt")
                    // V69: AniPm/ani.pm poster URLs are hotlink-protected —
                    // without a Referer every load failed twice and the row
                    // fell to the first-letter placeholder. Send the site's
                    // own Referer (and a browser UA) like CloudStream's
                    // image loader does.
                    .httpHeaders(
                        NetworkHeaders.Builder().also { headers ->
                            runCatching {
                                headers["Referer"] = java.net.URI(posterUrl).let { "${it.scheme}://${it.host}/" }
                            }
                            headers["User-Agent"] = "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
                        }.build()
                    )
                    .crossfade(150)
                    .build(),
                onState = { state ->
                    // coil3.compose.AsyncImagePainter.State.Error marks a failed
                    // load — bump the attempt, which changes the request URL
                    // and makes Coil run it again.
                    if (state is coil3.compose.AsyncImagePainter.State.Error && posterAttempt < 2) {
                        posterAttempt++
                    }
                },
                contentDescription = result.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(80.dp, 120.dp).clip(RoundedCornerShape(10.dp)).background(SearchSurface)
            )
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(result.name, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 7.dp)) {
                val typeText = when (result.type) { TvType.Movie -> "Movie"; TvType.TvSeries -> "TV"; TvType.Anime -> "Anime"; TvType.AsianDrama -> "Drama"; else -> result.type?.name ?: "Video" }
                Badge(typeText, Color(0xFF33363D))
                result.quality?.let { Badge(it, SearchAccent) }
            }
        }
    }
}

@Composable
fun Badge(text: String, color: Color) {
    Box(Modifier.clip(RoundedCornerShape(4.dp)).background(color).padding(horizontal = 8.dp, vertical = 3.dp)) {
        Text(text, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Medium)
    }
}
