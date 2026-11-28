package com.potflix.presentation.tv

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.potflix.presentation.common.focusRing
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.potflix.R
import com.potflix.presentation.home.components.CategoryRow
import com.potflix.presentation.home.components.HeroBanner
import com.potflix.presentation.home.components.Top10Row
import com.potflix.presentation.common.shimmerEffect
import com.potflix.presentation.common.HomeScreenSkeleton
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import com.potflix.presentation.navigation.Screen
import androidx.compose.material3.pulltorefresh.PullToRefreshContainer
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.ui.input.nestedscroll.nestedScroll

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TvSeriesScreen(
    navController: NavController,
    viewModel: TvSeriesViewModel = hiltViewModel()
) {
    val categories by viewModel.categories.collectAsState()
    val distinctCategories = remember(categories) { categories.distinctBy { it.id } }
    val trendingSeries by viewModel.trendingTv.collectAsState()
    val categorySeries by viewModel.categoryTv.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    // D-pad: "down" from the header search button goes to the hero's Play button
    val heroPlayFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    val isHeroInWatchlist by viewModel.isHeroInWatchlist.collectAsState()

    val pullToRefreshState = rememberPullToRefreshState()
    if (pullToRefreshState.isRefreshing) {
        LaunchedEffect(true) {
            viewModel.refresh()
        }
    }
    LaunchedEffect(isLoading) {
        if (!isLoading) {
            pullToRefreshState.endRefresh()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0A0A0A))
            .nestedScroll(pullToRefreshState.nestedScrollConnection)
    ) {
        Crossfade(
            targetState = (isLoading && categories.isEmpty()),
            animationSpec = tween(400),
            label = "TvSeriesScreenCrossfade"
        ) { loadingState ->
            if (loadingState) {
                HomeScreenSkeleton()
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 90.dp, bottom = 100.dp)
                ) {
                    // Hero Banner
                if (trendingSeries.isNotEmpty()) {
                    item {
                        val watchlistUrls by viewModel.watchlistUrls.collectAsState()
                        com.potflix.presentation.home.components.HeroCarousel(
                            movies = trendingSeries,
                            playFocusRequester = heroPlayFocus,
                            onOpen = { movie -> navController.navigate(Screen.Detail.createRoute(movie)) },
                            onMyListClick = { movie -> viewModel.toggleWatchlist(movie) },
                            isInMyList = { movie -> movie.url in watchlistUrls }
                        )
                    }
                }

                // Top 10 Series Row
                if (trendingSeries.size > 1) {
                    item {
                        Top10Row(
                            title = "Trending Now",
                            movies = trendingSeries.drop(1),
                            onMovieClick = { movie ->
                                navController.navigate(Screen.Detail.createRoute(movie))
                            }
                        )
                    }
                }

                // Category Rows
                itemsIndexed(
                    items = distinctCategories,
                    key = { index, category -> "tv_cat_${category.id}_$index" },
                    contentType = { _, _ -> "categoryRow" }
                ) { _, category ->
                    val seriesList = categorySeries[category.id] ?: emptyList()
                    if (seriesList.isNotEmpty()) {
                        CategoryRow(
                            category = category,
                            movies = seriesList,
                            onMovieClick = { movie ->
                                navController.navigate(Screen.Detail.createRoute(movie))
                            },
                            onSeeAllClick = {
                                if (category.id.startsWith("tmdbgenre:")) navController.navigate(Screen.CategoryDetail.createRoute(category.id.removePrefix("tmdbgenre:"), category.name, "tmdbgenre_tv"))
                                else navController.navigate(Screen.CategoryDetail.createRoute(category.id, category.name, "category_tv"))
                            }
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }

                item {
                    Spacer(modifier = Modifier.height(90.dp)) // Extra padding for bottom bar
                }
            }
        }
    }

        // Translucent Header Bar (Overlay on top)
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .background(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color.Black.copy(alpha = 0.95f),
                            Color.Black.copy(alpha = 0.75f),
                            Color.Transparent
                        )
                    )
                )
                .statusBarsPadding()
                .padding(bottom = 4.dp)
        ) {
            // Logo + Title + Actions
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_potflix_logo_vector),
                        contentDescription = "PotFlix",
                        modifier = Modifier.height(40.dp)
                    )
                    Text(
                        text = "TV Series",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Bold,
                            fontSize = 22.sp
                        ),
                        color = Color.White
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IconButton(
                        onClick = { navController.navigate(Screen.Search.route) },
                        modifier = Modifier
                            .focusProperties { if (trendingSeries.isNotEmpty()) down = heroPlayFocus }
                            .focusRing()
                    ) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = "Search",
                            tint = Color.White,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                }
            }
        }

        if (pullToRefreshState.verticalOffset > 0f || pullToRefreshState.isRefreshing) {
            PullToRefreshContainer(
                state = pullToRefreshState,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 70.dp),
                containerColor = Color(0xFF1E1E1E),
                contentColor = MaterialTheme.colorScheme.primary
            )
        }
    }
}


