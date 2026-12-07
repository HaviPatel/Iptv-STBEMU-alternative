package com.ipvio.stream

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer

/**
 * tvOS focus (prototype "IPVIO tvOS prototype"): the focused card grows, lifts a little and casts a deeper shadow
 * instead of getting a white ring. Clips to [shape]. Put [TvShine] last inside the card for the light sweep.
 */
fun Modifier.tvLift(focused: Boolean, shape: Shape, scale: Float = 1.1f): Modifier = composed {
    val t by animateFloatAsState(if (focused) 1f else 0f, tween(260), label = "tvlift")
    val lift = ax(10)
    this.graphicsLayer {
        val k = 1f + (scale - 1f) * t
        scaleX = k; scaleY = k
        translationY = -lift.toPx() * t
        shadowElevation = 6f + 30f * t
        this.shape = shape
        clip = true
    }
}

/** Light sweep across the focused card (tvOS "shine"). */
@Composable
fun TvShine(focused: Boolean, modifier: Modifier = Modifier.fillMaxSize()) {
    if (focused) Box(modifier.background(Brush.linearGradient(0.28f to Color.Transparent, 0.46f to Color(0x40FFFFFF), 0.64f to Color.Transparent)))
}
