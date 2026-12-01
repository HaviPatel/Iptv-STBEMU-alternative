package com.ipvio.stream

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/*
 * Apple-style player controls (prototype Player.dc.html). Only the look: PlayerScreen keeps every action,
 * focus target and key rule of the classic control bar and passes them in.
 */

/** Round button (-10 / +10, previous / next episode): grey glass, white when focused. */
@Composable
internal fun ApCtlRound(
    modifier: Modifier = Modifier, enabled: Boolean = true, small: Boolean = false,
    text: String? = null, icon: PIcon? = null, onClick: () -> Unit
) {
    var f by remember { mutableStateOf(false) }
    val s by animateFloatAsState(if (f) 1.1f else 1f, label = "apctl")
    val d = if (small) ax(64) else ax(76)
    Box(
        modifier.size(d).graphicsLayer { scaleX = s; scaleY = s }.alpha(if (enabled) 1f else .35f)
            .clip(CircleShape).background(if (f) Color.White else Color(0x29FFFFFF))
            .onFocusChanged { f = it.isFocused }
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        val c = if (f) Color.Black else Color.White
        if (icon != null) PlayerIcon(icon, c, size = ax(30))
        if (text != null) Text(raw = true, text = text, color = c, fontSize = axs(20), fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/** The big white play / pause button in the middle. */
@Composable
internal fun ApCtlPlay(modifier: Modifier, playing: Boolean, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val s by animateFloatAsState(if (f) 1.08f else 1f, label = "applay")
    Box(
        modifier.size(ax(104)).graphicsLayer { scaleX = s; scaleY = s }
            .border(if (f) ax(4) else 0.dp, Color(0x80FFFFFF), CircleShape)
            .padding(if (f) ax(6) else 0.dp)
            .clip(CircleShape).background(Color.White)
            .onFocusChanged { f = it.isFocused }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { PlayerIcon(if (playing) PIcon.Pause else PIcon.Play, Color.Black, size = ax(40)) }
}

/** Text pill on the right ("Audio and subtitles", "Episodes"). */
@Composable
internal fun ApCtlPill(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    Box(
        modifier.clip(RoundedCornerShape(ax(14))).background(if (f) Color.White else Color(0x29FFFFFF))
            .onFocusChanged { f = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = ax(24), vertical = ax(16))
    ) { Text(raw = true, text = text, color = if (f) Color.Black else Color.White, fontSize = axs(21), fontWeight = FontWeight.SemiBold, maxLines = 1) }
}
