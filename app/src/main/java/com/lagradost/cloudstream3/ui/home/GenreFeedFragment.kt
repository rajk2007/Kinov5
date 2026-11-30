package com.lagradost.cloudstream3.ui.home

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.Navigation
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.lagradost.cloudstream3.MainActivity
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.api.MovieResult
import com.lagradost.cloudstream3.api.TMDBApi
import com.lagradost.cloudstream3.ui.result.ResultFragment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * V45: Genre Picks cards open this curated feed — a grid of TMDB titles for
 * the tapped genre. Tapping a title resolves it against the providers by
 * name, exactly like the home rows do.
 */
class GenreFeedFragment : Fragment() {

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val genreId = arguments?.getInt("genreId") ?: 28
        val genreName = arguments?.getString("genreName") ?: "Genre"
        return ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                GenreFeedScreen(
                    genreId = genreId,
                    genreName = genreName,
                    onMovieClick = { movie -> openMovie(movie) },
                    onBack = { goBack() }
                )
            }
        }
    }

    private fun goBack() {
        Navigation.findNavController(requireActivity(), R.id.nav_host_fragment).popBackStack()
    }

    private fun openMovie(movie: MovieResult) {
        if (!movie.providerUrl.isNullOrBlank() && !movie.providerApiName.isNullOrBlank()) {
            openDetails(movie.providerUrl!!, movie.providerApiName!!, movie.displayTitle())
            return
        }
        // V46: the shared resolver — cached, parallel, best-name-match. The
        // old private sequential search here was the same >5s tap problem
        // as the home rows had.
        KinoTapResolver.cachedResult(movie)?.let { openDetails(it.url, it.apiName, it.name); return }
        viewLifecycleOwner.lifecycleScope.launch {
            val best = withTimeoutOrNull(9_000L) {
                withContext(Dispatchers.IO) { KinoTapResolver.resolve(movie) }
            }
            if (best != null) {
                openDetails(best.url, best.apiName, best.name)
            } else {
                MainActivity.nextSearchQuery = movie.displayTitle()
                activity?.findViewById<BottomNavigationView>(R.id.nav_view)?.selectedItemId = R.id.navigation_search
            }
        }
    }

    private fun openDetails(url: String, apiName: String, name: String) {
        lifecycleScope.launch(Dispatchers.Main) {
            val bundle = ResultFragment.newInstance(url = url, apiName = apiName, name = name)
            val navController = Navigation.findNavController(requireActivity(), R.id.nav_host_fragment)
            navController.navigate(R.id.navigation_results_phone, bundle)
        }
    }

    // V46: provider resolution moved to the shared KinoTapResolver (in
    // KinoHomeFragment.kt) — cached, parallel, best-name-match.
}

@Composable
private fun GenreFeedScreen(
    genreId: Int,
    genreName: String,
    onMovieClick: (MovieResult) -> Unit,
    onBack: () -> Unit
) {
    var items by remember { mutableStateOf<List<MovieResult>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }

    LaunchedEffect(genreId) {
        loading = true
        failed = false
        val api = TMDBApi.create()
        val fetched = runCatching {
            val movies = api.discoverMovie(
                TMDBApi.API_KEY,
                withGenres = genreId.toString(),
                sortBy = "popularity.desc",
                voteCountGte = 100
            ).results
            val shows = api.discoverTv(
                TMDBApi.API_KEY,
                withGenres = genreId.toString(),
                sortBy = "popularity.desc"
            ).results
            (movies + shows)
                .distinctBy { "${it.media_type}:${it.id}" }
                .map {
                    it.copy(
                        poster_path = it.poster_path?.let { path -> TMDBApi.IMAGE_BASE_URL + path },
                        backdrop_path = it.backdrop_path?.let { path -> TMDBApi.BACKDROP_BASE_URL + path }
                    )
                }
        }
        items = fetched.getOrDefault(emptyList())
        failed = items.isEmpty()
        loading = false
    }

    Surface(color = Color(0xFF08090C), modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Filled.ArrowBack, "Back", tint = Color.White)
                }
                Text(genreName, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            }
            when {
                loading -> Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator(color = Color(0xFFE50914))
                }
                failed -> Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text("Nothing here right now", color = Color.White.copy(alpha = 0.6f))
                }
                else -> LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 96.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    itemsIndexed(items) { _, movie ->
                        Column(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onMovieClick(movie) }
                        ) {
                            AsyncImage(
                                model = ImageRequest.Builder(LocalContext.current)
                                    .data(movie.poster_path)
                                    .crossfade(150)
                                    .build(),
                                contentDescription = movie.displayTitle(),
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(156.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(Color(0xFF14161C))
                            )
                            Text(
                                movie.displayTitle(),
                                color = Color.White.copy(alpha = 0.9f),
                                fontSize = 12.sp,
                                maxLines = 2,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
