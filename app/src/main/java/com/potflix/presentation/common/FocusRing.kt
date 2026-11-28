package com.potflix.presentation.common

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Clear D-pad focus indicator for TV remotes: a white ring plus a slight zoom while focused.
 * Material's default focus state is a faint grey wash that is nearly invisible on dark screens
 * and over video. Put it before the component's own clickable (it watches child focus).
 */
fun Modifier.focusRing(
    shape: Shape = CircleShape,
    color: Color = Color.White,
    width: Dp = 2.5.dp,
    focusedScale: Float = 1.08f
): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) focusedScale else 1f, label = "focusScale")
    this
        .onFocusChanged { focused = it.hasFocus }
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .then(if (focused) Modifier.border(width, color, shape) else Modifier)
}
