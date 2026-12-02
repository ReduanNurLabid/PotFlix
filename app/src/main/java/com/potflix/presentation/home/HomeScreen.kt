package com.potflix.presentation.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.potflix.presentation.common.focusRing
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.potflix.R
import com.potflix.domain.model.Category
import com.potflix.domain.model.Movie
import com.potflix.presentation.home.components.CategoryRow
import com.potflix.presentation.home.components.HeroBanner
import com.potflix.presentation.home.components.Top10Row
import com.potflix.presentation.navigation.Screen
import com.potflix.presentation.common.shimmerEffect
import com.potflix.presentation.common.HomeScreenSkeleton
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.material3.pulltorefresh.PullToRefreshContainer
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.ui.input.nestedscroll.nestedScroll

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    navController: NavController,
    viewModel: HomeViewModel = hiltViewModel()
) {
    val categories by viewModel.categories.collectAsState()
    val distinctCategories = remember(categories) { categories.distinctBy { it.id } }
    val trendingMovies by viewModel.trendingMovies.collectAsState()
    val categoryMovies by viewModel.categoryMovies.collectAsState()
    val isLoading by viewModel.isLoading.collectAsState()
    // D-pad: "down" from the header search button goes to the hero's Play button
    val heroPlayFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    val isSyncing by viewModel.isSyncing.collectAsState()
    val syncProgress by viewModel.syncProgress.collectAsState()
    val syncTitle by viewModel.syncTitle.collectAsState()
    val syncPercent by viewModel.syncPercent.collectAsState()
    val syncDoneMessage by viewModel.syncDoneMessage.collectAsState()
    val isHeroInWatchlist by viewModel.isHeroInWatchlist.collectAsState()
    val toastMessage by viewModel.toastMessage.collectAsState()
    val watchHistory by viewModel.watchHistory.collectAsState(initial = emptyList())

    // Automatic daily update prompt (so users don't have to look for "Check for updates").
    val updateAvailable by viewModel.updateAvailable.collectAsState()
    val updateContext = androidx.compose.ui.platform.LocalContext.current
    updateAvailable?.let { update ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { viewModel.dismissUpdate() },
            title = { Text("Update available: v${update.versionName}") },
            text = {
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier.heightIn(max = 360.dp)
                        .verticalScroll(androidx.compose.foundation.rememberScrollState())
                ) {
                    Text(update.releaseNotes)
                }
            },
            confirmButton = {
                androidx.compose.material3.Button(onClick = {
                    try {
                        val intent = android.content.Intent(
                            android.content.Intent.ACTION_VIEW,
                            android.net.Uri.parse(update.getDownloadUrlForDevice())
                        ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                        updateContext.startActivity(intent)
                    } catch (e: Exception) { /* no browser */ }
                    viewModel.dismissUpdate()
                }) { Text("Download") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { viewModel.dismissUpdate() }) { Text("Later") }
            }
        )
    }

    // Email/password sign-in is retired: ask existing users to move to Google (keeps their data).
    val needsGoogleMigration by viewModel.needsGoogleMigration.collectAsState()
    val migrationContext = androidx.compose.ui.platform.LocalContext.current
    if (needsGoogleMigration) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { viewModel.dismissGoogleMigration() },
            title = { Text("Switch to Google sign-in") },
            text = {
                Text(
                    "PotFlix now uses Google sign-in instead of email and password. " +
                        "Connect your Google account once and your watchlist and history stay with you."
                )
            },
            confirmButton = {
                androidx.compose.material3.Button(onClick = { viewModel.migrateToGoogle(migrationContext) }) {
                    Text("Continue with Google")
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { viewModel.dismissGoogleMigration() }) {
                    Text("Later")
                }
            }
        )
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    var movieToDeleteFromHistory by remember { mutableStateOf<Movie?>(null) }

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

    LaunchedEffect(toastMessage) {
        toastMessage?.let {
            android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_LONG).show()
            viewModel.clearToastMessage()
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
            label = "HomeScreenCrossfade"
        ) { loadingState ->
            if (loadingState) {
                HomeScreenSkeleton()
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 90.dp)
                ) {
                    // Hero Banner
                    if (trendingMovies.isNotEmpty()) {
                    item {
                        val watchlistUrls by viewModel.watchlistUrls.collectAsState()
                        com.potflix.presentation.home.components.HeroCarousel(
                            movies = trendingMovies,
                            playFocusRequester = heroPlayFocus,
                            onOpen = { movie -> navController.navigate(Screen.Detail.createRoute(movie)) },
                            onMyListClick = { movie -> viewModel.toggleWatchlist(movie) },
                            isInMyList = { movie -> movie.url in watchlistUrls }
                        )
                    }
                }
                
                // Continue Watching Row
                if (watchHistory.isNotEmpty()) {
                    item {
                        CategoryRow(
                            category = Category("history", "Continue Watching", "", "", "🕒"),
                            movies = watchHistory,
                            onMovieClick = { movie ->
                                if (movie.lastPlayedStreamUrl != null && !movie.isWatched) {
                                    navController.navigate(Screen.Player.createRoute(movie.url, movie.lastPlayedStreamUrl, movie.title, movie.playbackPosition ?: 0L))
                                } else {
                                    navController.navigate(Screen.Detail.createRoute(movie))
                                }
                            },
                            onMovieLongClick = { movie ->
                                movieToDeleteFromHistory = movie
                            },
                            onSeeAllClick = { } // Hide or do nothing for history see all for now
                        )
                    }
                }

                // Top 10 Ranked Row
                if (trendingMovies.size > 1) {
                    item {
                        Top10Row(
                            title = "Trending Now",
                            movies = trendingMovies.drop(1),
                            onMovieClick = { movie ->
                                navController.navigate(Screen.Detail.createRoute(movie))
                            }
                        )
                    }
                }

                // Filtered Categories or All Categories
                itemsIndexed(
                    items = distinctCategories,
                    key = { index, category -> "home_cat_${category.id}_$index" },
                    contentType = { _, _ -> "categoryRow" }
                ) { _, category ->
                    val movies = categoryMovies[category.id] ?: emptyList()
                    if (movies.isNotEmpty()) {
                        CategoryRow(
                            category = category,
                            movies = movies,
                            onMovieClick = { movie ->
                                navController.navigate(Screen.Detail.createRoute(movie))
                            },
                            onSeeAllClick = {
                                navController.navigate(Screen.CategoryDetail.createRoute(category.id, category.name))
                            }
                        )
                    }
                }

                item {
                    Spacer(modifier = Modifier.height(90.dp)) // Extra padding for bottom bar
                }
            }
        }
    }

        // Floating Glassmorphism Header Bar (Overlay on top)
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
            // Logo + Actions Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                // Brand Logo + Title
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_potflix_logo_vector),
                        contentDescription = "PotFlix Logo",
                        modifier = Modifier.height(40.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = buildAnnotatedString {
                            withStyle(style = androidx.compose.ui.text.SpanStyle(color = Color.White)) {
                                append("POT")
                            }
                            withStyle(style = androidx.compose.ui.text.SpanStyle(color = Color(0xFFE50914))) {
                                append("FLIX")
                            }
                        },
                        fontSize = 26.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 0.5.sp
                    )
                }

                // Search Shortcut
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IconButton(
                        onClick = { navController.navigate(Screen.Search.route) },
                        modifier = Modifier
                            .focusProperties { if (trendingMovies.isNotEmpty()) down = heroPlayFocus }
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

        // Library sync status: a compact card floating above the bottom navigation
        SyncStatusBanner(
            visible = isSyncing,
            title = syncTitle,
            message = syncProgress,
            percent = syncPercent,
            doneMessage = syncDoneMessage,
            modifier = Modifier.align(Alignment.BottomCenter)
        )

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

    if (movieToDeleteFromHistory != null) {
        val targetMovie = movieToDeleteFromHistory!!
        AlertDialog(
            onDismissRequest = { movieToDeleteFromHistory = null },
            title = { Text("Remove from Continue Watching?", fontWeight = FontWeight.Bold, color = Color.White) },
            text = { 
                Text(
                    "Are you sure you want to remove \"${targetMovie.title}\" from your continue watching list?",
                    color = Color.White.copy(alpha = 0.8f)
                ) 
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.removeFromWatchHistory(targetMovie)
                        android.widget.Toast.makeText(context, "Removed from Continue Watching", android.widget.Toast.LENGTH_SHORT).show()
                        movieToDeleteFromHistory = null
                    }
                ) {
                    Text("Remove", color = Color(0xFFE50914), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { movieToDeleteFromHistory = null }) {
                    Text("Cancel", color = Color.White.copy(alpha = 0.7f))
                }
            },
            containerColor = Color(0xFF1E1E24)
        )
    }
}

/**
 * Library sync status, floating just above the bottom navigation: what is being updated, a
 * plain-language step, and progress. Shows "done" for a few seconds, then slides away.
 */
@Composable
private fun SyncStatusBanner(
    visible: Boolean,
    title: String,
    message: String,
    percent: Float?,
    doneMessage: String?,
    modifier: Modifier = Modifier
) {
    val show = visible || doneMessage != null
    androidx.compose.animation.AnimatedVisibility(
        visible = show,
        enter = androidx.compose.animation.slideInVertically { it } + androidx.compose.animation.fadeIn(),
        exit = androidx.compose.animation.slideOutVertically { it } + androidx.compose.animation.fadeOut(),
        modifier = modifier
    ) {
        val done = !visible && doneMessage != null
        Surface(
            color = Color(0xFF1C1C22),
            shape = RoundedCornerShape(16.dp),
            shadowElevation = 12.dp,
            modifier = Modifier
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .fillMaxWidth()
        ) {
            Column {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    if (done) {
                        Icon(
                            imageVector = androidx.compose.material.icons.Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = Color(0xFF2ECC71),
                            modifier = Modifier.size(22.dp)
                        )
                    } else {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = MaterialTheme.colorScheme.primary,
                            strokeWidth = 2.5.dp
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (done) doneMessage!! else title,
                            color = Color.White,
                            fontSize = 14.sp,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                        )
                        if (!done) {
                            Text(
                                text = message.ifBlank { "Working in the background — you can keep browsing" },
                                color = Color.White.copy(alpha = 0.6f),
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (!done && percent != null) {
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "${percent.toInt()}%",
                            color = Color.White.copy(alpha = 0.8f),
                            fontSize = 13.sp,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Medium
                        )
                    }
                }
                if (!done) {
                    if (percent != null) {
                        LinearProgressIndicator(
                            progress = { (percent / 100f).coerceIn(0f, 1f) },
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = Color.White.copy(alpha = 0.08f),
                            modifier = Modifier.fillMaxWidth().height(3.dp)
                        )
                    } else {
                        LinearProgressIndicator(
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = Color.White.copy(alpha = 0.08f),
                            modifier = Modifier.fillMaxWidth().height(3.dp)
                        )
                    }
                }
            }
        }
    }
}
