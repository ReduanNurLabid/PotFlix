package com.potflix.presentation.watchlist

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import com.potflix.domain.model.Movie
import com.potflix.presentation.common.MovieCard
import com.potflix.presentation.downloads.DownloadItemCard
import com.potflix.presentation.downloads.DownloadsViewModel
import com.potflix.presentation.navigation.Screen
import com.potflix.service.DownloadService

private val Red = Color(0xFFE50914)

/**
 * "My List": one place with two clear tabs.
 *  - Saved: titles added with "My List" (long-press to remove)
 *  - Downloads: offline files, with live progress
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WatchlistScreen(
    navController: NavController,
    viewModel: WatchlistViewModel = hiltViewModel(),
    downloadsViewModel: DownloadsViewModel = hiltViewModel()
) {
    val saved by viewModel.watchlist.collectAsState()
    val downloads by downloadsViewModel.downloads.collectAsState()
    val activeDownloads = downloads.count {
        it.status != DownloadService.STATUS_SUCCESSFUL && it.status != DownloadService.STATUS_FAILED
    }

    var tab by rememberSaveable { mutableIntStateOf(LibraryNav.TAB_SAVED) }
    LaunchedEffect(Unit) {
        LibraryNav.requestedTab?.let { tab = it; LibraryNav.requestedTab = null }
    }
    var toRemove by remember { mutableStateOf<Movie?>(null) }

    Scaffold(
        containerColor = Color(0xFF0A0A0A),
        topBar = {
            TopAppBar(
                title = { Text("My List", fontWeight = FontWeight.Bold) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF0A0A0A))
            )
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            // Segmented tabs
            Row(
                modifier = Modifier
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.White.copy(alpha = 0.06f))
                    .padding(4.dp)
            ) {
                SegmentTab("Saved", saved.size, null, tab == LibraryNav.TAB_SAVED, Modifier.weight(1f)) {
                    tab = LibraryNav.TAB_SAVED
                }
                SegmentTab(
                    "Downloads", downloads.size,
                    if (activeDownloads > 0) "$activeDownloads downloading" else null,
                    tab == LibraryNav.TAB_DOWNLOADS, Modifier.weight(1f)
                ) { tab = LibraryNav.TAB_DOWNLOADS }
            }

            Spacer(modifier = Modifier.height(8.dp))

            when (tab) {
                LibraryNav.TAB_SAVED -> if (saved.isEmpty()) {
                    EmptyState(
                        icon = Icons.Outlined.BookmarkBorder,
                        title = "Nothing saved yet",
                        text = "Tap \"+ My List\" on any movie or series to keep it here for later.",
                        action = "Browse movies"
                    ) { navController.navigate(Screen.Home.route) { launchSingleTop = true } }
                } else {
                    Text(
                        "Long-press a title to remove it",
                        color = Color.White.copy(alpha = 0.4f),
                        fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        contentPadding = PaddingValues(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(saved, key = { it.url }) { movie ->
                            MovieCard(
                                movie = movie,
                                onClick = { navController.navigate(Screen.Detail.createRoute(movie)) },
                                onLongClick = { toRemove = movie },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                else -> if (downloads.isEmpty()) {
                    EmptyState(
                        icon = Icons.Outlined.FileDownload,
                        title = "No downloads",
                        text = "Download a movie or episode to watch it later without the BDIX connection.",
                        action = "Find something to download"
                    ) { navController.navigate(Screen.Home.route) { launchSingleTop = true } }
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        items(downloads, key = { it.downloadId }) { download ->
                            DownloadItemCard(download, navController, downloadsViewModel)
                        }
                    }
                }
            }
        }
    }

    toRemove?.let { movie ->
        AlertDialog(
            onDismissRequest = { toRemove = null },
            title = { Text("Remove from My List?") },
            text = { Text(movie.title) },
            confirmButton = {
                TextButton(onClick = { viewModel.remove(movie); toRemove = null }) {
                    Text("Remove", color = Red, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = { TextButton(onClick = { toRemove = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun SegmentTab(
    label: String,
    count: Int,
    sub: String?,
    selected: Boolean,
    modifier: Modifier,
    onClick: () -> Unit
) {
    val bg by animateColorAsState(if (selected) Red else Color.Transparent, label = "segBg")
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(vertical = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = if (count > 0) "$label  $count" else label,
            color = if (selected) Color.White else Color.White.copy(alpha = 0.7f),
            fontWeight = FontWeight.Bold,
            fontSize = 15.sp,
            maxLines = 1
        )
        if (sub != null) {
            Text(sub, color = Color.White.copy(alpha = if (selected) 0.9f else 0.55f), fontSize = 11.sp, maxLines = 1)
        }
    }
}

@Composable
private fun EmptyState(icon: ImageVector, title: String, text: String, action: String, onAction: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            modifier = Modifier
                .size(76.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(Color.White.copy(alpha = 0.06f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = Red, modifier = Modifier.size(36.dp))
        }
        Spacer(modifier = Modifier.height(16.dp))
        Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        Spacer(modifier = Modifier.height(6.dp))
        Text(text, color = Color.White.copy(alpha = 0.6f), fontSize = 14.sp, textAlign = TextAlign.Center)
        Spacer(modifier = Modifier.height(18.dp))
        Button(onClick = onAction, colors = ButtonDefaults.buttonColors(containerColor = Red), shape = RoundedCornerShape(12.dp)) {
            Text(action, fontWeight = FontWeight.Bold)
        }
    }
}
