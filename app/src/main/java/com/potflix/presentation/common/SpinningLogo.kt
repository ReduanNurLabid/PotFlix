package com.potflix.presentation.common

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.potflix.R
import kotlinx.coroutines.delay

private val PotFlixRedGlow = Color(0xFFE50914)

/**
 * The PotFlix logo spinning with a soft pulsing red glow. Use it anywhere something loads.
 * Each turn eases in and out, so it feels like a quick "whoosh" rather than a mechanical spinner.
 */
@Composable
fun SpinningLogo(size: Dp = 48.dp, modifier: Modifier = Modifier, glow: Boolean = true) {
    val transition = rememberInfiniteTransition(label = "logoSpin")
    val rotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(1100, easing = FastOutSlowInEasing)),
        label = "rotation"
    )
    val pulse by transition.animateFloat(
        initialValue = 0.85f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Reverse),
        label = "pulse"
    )
    Box(modifier = modifier.size(size * 1.6f), contentAlignment = Alignment.Center) {
        if (glow) {
            Box(
                modifier = Modifier
                    .size(size * 1.5f)
                    .scale(pulse)
                    .background(
                        Brush.radialGradient(listOf(PotFlixRedGlow.copy(alpha = 0.35f), Color.Transparent)),
                        CircleShape
                    )
            )
        }
        Image(
            painter = painterResource(id = R.drawable.ic_potflix_logo_vector),
            contentDescription = "Loading",
            modifier = Modifier
                .size(size)
                .graphicsLayer { rotationZ = rotation }
        )
    }
}

/**
 * Full-screen launch intro: spinning logo + wordmark for a moment, then fades into the app.
 * Shown once per process start (survives rotation).
 */
@Composable
fun LaunchIntro(durationMs: Long = 1400) {
    var visible by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        delay(durationMs)
        visible = false
    }
    AnimatedVisibility(visible = visible, enter = fadeIn(), exit = fadeOut(tween(450))) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF0A0A0A)),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                SpinningLogo(size = 88.dp)
                Spacer(modifier = Modifier.height(18.dp))
                AnimatedVisibility(
                    visible = true,
                    enter = fadeIn(tween(600, delayMillis = 250)) + scaleIn(tween(600, delayMillis = 250), initialScale = 0.9f)
                ) {
                    Row(horizontalArrangement = Arrangement.Center) {
                        Text("POT", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                        Text("FLIX", color = PotFlixRedGlow, fontSize = 30.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                    }
                }
            }
        }
    }
}
