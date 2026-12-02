package com.potflix.presentation.home.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import com.potflix.presentation.common.focusRing
import androidx.compose.runtime.getValue
import androidx.compose.animation.animateContentSize
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.potflix.domain.model.Movie

@Composable
fun HeroBanner(
    movie: Movie,
    onPlayClick: () -> Unit,
    onInfoClick: () -> Unit,
    onMyListClick: () -> Unit = {},
    isMyList: Boolean = false,
    rank: Int = 1,
    playFocusRequester: androidx.compose.ui.focus.FocusRequester? = null,
    modifier: Modifier = Modifier
) {
    // Landscape phones and TVs: keep the hero within the screen so its buttons stay visible and
    // reachable with a D-pad (a fixed 520dp pushed them below the edge on TV).
    val config = androidx.compose.ui.platform.LocalConfiguration.current
    val heroHeight = if (config.screenWidthDp > config.screenHeightDp)
        (config.screenHeightDp * 0.72f).dp.coerceIn(300.dp, 520.dp) else 520.dp
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(heroHeight)
    ) {
        // Backdrop Image
        AsyncImage(
            model = movie.poster ?: movie.backdrop ?: "https://via.placeholder.com/1280x720?text=${movie.title}",
            contentDescription = movie.title,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop
        )

        // Top Gradient for App Bar contrast
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(140.dp)
                .background(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color.Black.copy(alpha = 0.85f),
                            Color.Black.copy(alpha = 0.4f),
                            Color.Transparent
                        )
                    )
                )
        )

        // Bottom Gradient overlay fading into pure background color (#0A0A0A)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color.Transparent,
                            Color(0xFF0A0A0A).copy(alpha = 0.6f),
                            Color(0xFF0A0A0A).copy(alpha = 0.95f),
                            Color(0xFF0A0A0A)
                        ),
                        startY = 150f
                    )
                )
        )

        // Banner Overlay Content
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 20.dp, vertical = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // "TRENDING #1" Badge
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color(0xFFE50914).copy(alpha = 0.9f))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text(
                    text = "TRENDING #$rank",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 11.sp,
                        letterSpacing = 1.sp
                    ),
                    color = Color.White
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Title: the movie's own logo artwork when TMDB has one, plain text otherwise
            if (!movie.logoUrl.isNullOrBlank()) {
                coil.compose.AsyncImage(
                    model = movie.logoUrl,
                    contentDescription = movie.title,
                    contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth(0.72f)
                        .heightIn(max = 110.dp)
                )
            } else {
                Text(
                    text = movie.title,
                    style = MaterialTheme.typography.headlineLarge.copy(
                        fontWeight = FontWeight.Black,
                        fontSize = 32.sp,
                        textAlign = TextAlign.Center
                    ),
                    color = Color.White,
                    maxLines = 2
                )
            }

            if (!movie.genres.isNullOrEmpty()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = movie.genres.joinToString(" • "),
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 12.sp
                    ),
                    color = Color.White.copy(alpha = 0.9f)
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Metadata Row: Year • Rating • Quality
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (movie.rating != null && movie.rating > 0) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Star,
                            contentDescription = "Rating",
                            tint = Color(0xFFFFC107),
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = String.format("%.1f", movie.rating),
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text("•", color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp)
                }

                if (movie.year != null && movie.year > 0) {
                    Text(
                        text = movie.year.toString(),
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Text("•", color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp)
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(3.dp))
                        .background(Color.White.copy(alpha = 0.2f))
                        .padding(horizontal = 4.dp, vertical = 1.dp)
                ) {
                    Text(
                        text = movie.quality?.uppercase() ?: "4K ULTRA HD",
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Action Buttons: My List | Play | Info
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // My List Button
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .focusRing(RoundedCornerShape(14.dp))
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onMyListClick() }
                        .padding(8.dp)
                ) {
                    Icon(
                        imageVector = if (isMyList) Icons.Default.Check else Icons.Default.Add,
                        contentDescription = "My List",
                        tint = Color.White,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text("My List", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                }

                // Play Button (Primary CTA)
                Button(
                    onClick = onPlayClick,
                    modifier = Modifier
                        .then(if (playFocusRequester != null) Modifier.focusRequester(playFocusRequester) else Modifier)
                        .focusRing(RoundedCornerShape(8.dp), color = Color(0xFFE50914), width = 3.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White),
                    shape = RoundedCornerShape(6.dp),
                    contentPadding = PaddingValues(horizontal = 28.dp, vertical = 10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.PlayArrow,
                        contentDescription = "Play",
                        tint = Color.Black,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Play",
                        color = Color.Black,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 16.sp
                    )
                }

                // Info Button
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .focusRing(RoundedCornerShape(14.dp))
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onInfoClick() }
                        .padding(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = "Info",
                        tint = Color.White,
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text("Info", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

/**
 * Trending slideshow: swipe between the top trending titles, auto-advances every 6 seconds
 * (paused while the user is swiping), with page dots. Each slide is a [HeroBanner].
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HeroCarousel(
    movies: List<Movie>,
    onOpen: (Movie) -> Unit,
    onMyListClick: (Movie) -> Unit,
    isInMyList: (Movie) -> Boolean,
    playFocusRequester: androidx.compose.ui.focus.FocusRequester? = null,
    modifier: Modifier = Modifier
) {
    val items = movies.take(10)
    if (items.isEmpty()) return
    val pagerState = rememberPagerState(pageCount = { items.size })
    val isDragged by pagerState.interactionSource.collectIsDraggedAsState()
    // TV remote: while a slide button has focus, don't auto-advance (moving the slide would
    // remove the focused button and the remote would seem to stop working).
    var hasFocusInside by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    val isTv = remember { com.potflix.util.TvUtils.isTelevision(context) }
    val playFocus = playFocusRequester ?: remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(isTv) {
        if (isTv) {
            delay(300)
            try { playFocus.requestFocus() } catch (_: IllegalStateException) {}
        }
    }

    LaunchedEffect(pagerState, items.size, isDragged, hasFocusInside) {
        if (items.size <= 1 || isDragged || hasFocusInside) return@LaunchedEffect
        while (true) {
            delay(6_000)
            pagerState.animateScrollToPage((pagerState.currentPage + 1) % items.size)
        }
    }

    Box(modifier = modifier.fillMaxWidth().onFocusChanged { hasFocusInside = it.hasFocus }) {
        HorizontalPager(state = pagerState, key = { items[it].url }) { page ->
            val movie = items[page]
            HeroBanner(
                movie = movie,
                rank = page + 1,
                playFocusRequester = if (page == pagerState.currentPage) playFocus else null,
                onPlayClick = { onOpen(movie) },
                onInfoClick = { onOpen(movie) },
                onMyListClick = { onMyListClick(movie) },
                isMyList = isInMyList(movie)
            )
        }

        if (items.size > 1) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items.indices.forEach { i ->
                    val selected = i == pagerState.currentPage
                    Box(
                        modifier = Modifier
                            .animateContentSize()
                            .height(6.dp)
                            .width(if (selected) 18.dp else 6.dp)
                            .clip(CircleShape)
                            .background(if (selected) Color(0xFFE50914) else Color.White.copy(alpha = 0.35f))
                    )
                }
            }
        }
    }
}
