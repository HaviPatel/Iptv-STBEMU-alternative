package com.ipvio.stream

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import coil.compose.AsyncImage

/*
 * Apple-style Live TV (prototype LiveTV.dc.html): categories, channel rows and the "now" side with the live preview.
 * Only the look: LiveTab keeps every list, key rule, menu and focus target and passes them in.
 */

private val LIVE_RED = Color(0xFFE24B4A)

/** Category row: white when focused, light glass when it is the shown category. */
@Composable
internal fun ApLiveCatRow(
    label: String, count: Int, selected: Boolean, modifier: Modifier,
    onFocus: () -> Unit, onRight: () -> Unit, onFav: () -> Unit, raw: Boolean, floating: Boolean, onClick: () -> Unit
) {
    var f by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(ax(12))
    Row(
        modifier.fillMaxWidth().clip(shape)
            .graphicsLayer { if (floating) { scaleX = 1.04f; scaleY = 1.04f } }
            .background(if (f) Color.White else if (floating) Color(0x4DFFFFFF) else if (selected) Color(0x24FFFFFF) else Color.Transparent)
            .onFocusChanged { f = it.isFocused; if (it.isFocused) onFocus() }
            .onPreviewKeyEvent { e ->
                if (e.type == KeyEventType.KeyDown && e.key == Key.DirectionRight && e.nativeKeyEvent.repeatCount == 0) { onRight(); true } else false
            }
            .favKeys { onFav() }
            .clickable(onClick = onClick)
            .padding(horizontal = ax(18), vertical = ax(13)),
        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
    ) {
        val fg = if (f) Color.Black else if (selected) Color.White else Color(0xD1FFFFFF)
        Text(label, color = fg, fontSize = axs(23), fontWeight = if (selected || f) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1, overflow = TextOverflow.Ellipsis, raw = raw, modifier = Modifier.weight(1f, fill = false))
        if (count >= 0) Text(raw = true, text = "$count", color = fg.copy(alpha = .6f), fontSize = axs(18), maxLines = 1, modifier = Modifier.padding(start = ax(10)))
    }
}

/** Thin line between groups of categories. */
@Composable
internal fun ApLiveDivider() {
    Box(Modifier.fillMaxWidth().padding(horizontal = ax(18), vertical = ax(14)).height(ax(1)).background(Color(0x1FFFFFFF)))
}

/** Channel row content: number, logo, name, what is on and how far it is. [focused] turns it white with dark text. */
@Composable
internal fun ApChannelRow(item: Item, num: Int, epg: List<EpgEntry>, focused: Boolean) {
    val nowE = Epg.current(epg)
    val fg = if (focused) Color.Black else Color.White
    Row(Modifier.fillMaxSize().padding(horizontal = ax(18)), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ax(18))) {
        Text(raw = true, text = if (num > 0) "$num" else "", color = fg.copy(alpha = .55f), fontSize = axs(18), fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.width(ax(44)))
        Box(Modifier.size(ax(58)).clip(RoundedCornerShape(ax(14))).background(if (focused) Color(0xFF1B1E26) else Color(0x1AFFFFFF)), contentAlignment = Alignment.Center) {
            val logo = item.logo
            if (logo != null) AsyncImage(logo, null, Modifier.fillMaxSize().padding(ax(7)), contentScale = ContentScale.Fit)
            else Text(raw = true, text = item.title.take(2).uppercase(), color = Color.White, fontSize = axs(20), fontWeight = FontWeight.ExtraBold)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ax(6))) {
            Text(raw = true, text = item.title, color = fg, fontSize = axs(22), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(raw = true, text = nowE?.title ?: item.group, color = fg.copy(alpha = .7f), fontSize = axs(17), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (Library.isFav(item.id)) AppIcon(AIcon.Star, if (focused) Color(0xFFB8860B) else DS.Gold, size = ax(22))
        if (nowE != null) {
            val frac = ((System.currentTimeMillis() / 1000 - nowE.start).toFloat() / (nowE.end - nowE.start).coerceAtLeast(1)).coerceIn(0f, 1f)
            Box(Modifier.width(ax(80)).height(ax(5)).clip(RoundedCornerShape(50)).background(if (focused) Color(0x26000000) else Color(0x33FFFFFF))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(frac).background(if (focused) Color.Black else Color.White))
            }
        }
    }
}

/**
 * Right side: live preview of the focused channel (only while the focus is in the channel list, so moving through
 * categories opens no stream), then what is on now and next, and "Watch full screen".
 */
@Composable
internal fun ApLiveNow(ch: Item?, num: Int, preview: Boolean, onWatch: (Item) -> Unit) {
    if (ch == null) return
    val loaded by produceState(Epg.peek(ch), ch.id) { if (value == null) value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { Epg.now(ch) } }
    val epg = loaded ?: emptyList()
    val nowE = Epg.current(epg)
    val next = if (nowE != null) epg.firstOrNull { it.start >= nowE.end } else epg.firstOrNull()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ax(22))) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(ax(22))).background(Color(0xFF151821))) {
            if (preview) SecondStream(ch, split = false, audioOn = true, modifier = Modifier.fillMaxSize(), small = true, startDelayMs = 700L)
            else {
                val logo = ch.logo
                if (logo != null) AsyncImage(logo, null, Modifier.align(Alignment.Center).size(ax(160)), contentScale = ContentScale.Fit)
            }
            Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(ax(110)).background(Brush.verticalGradient(listOf(Color.Transparent, Color(0x99000000)))))
            Box(Modifier.align(Alignment.TopStart).padding(ax(22)).clip(RoundedCornerShape(ax(8))).background(LIVE_RED).padding(horizontal = ax(12), vertical = ax(6))) {
                Text(raw = true, text = "LIVE", color = Color.White, fontSize = axs(16), fontWeight = FontWeight.ExtraBold, maxLines = 1)
            }
            if (preview) Box(Modifier.align(Alignment.TopEnd).padding(ax(22)).clip(RoundedCornerShape(ax(8))).background(Color(0x73000000)).padding(horizontal = ax(12), vertical = ax(6))) {
                Text(raw = true, text = "Preview · sound on", color = Color.White, fontSize = axs(16), fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
            Text(raw = true, text = (if (num > 0) "$num · " else "") + ch.title, color = Color.White, fontSize = axs(22), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart).padding(start = ax(22), bottom = ax(20), end = ax(22)))
        }
        Column(verticalArrangement = Arrangement.spacedBy(ax(10))) {
            if (nowE != null) Text(raw = true, text = "Now · " + hhmm(nowE.start) + " – " + hhmm(nowE.end), color = LIVE_RED, fontSize = axs(17), fontWeight = FontWeight.Bold, maxLines = 1)
            Text(raw = true, text = nowE?.title ?: ch.title, color = Color.White, fontSize = axs(34), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (nowE != null) {
                val frac = ((System.currentTimeMillis() / 1000 - nowE.start).toFloat() / (nowE.end - nowE.start).coerceAtLeast(1)).coerceIn(0f, 1f)
                Box(Modifier.fillMaxWidth().height(ax(6)).clip(RoundedCornerShape(50)).background(Color(0x33FFFFFF))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(frac).background(Color.White))
                }
            }
            nowE?.desc?.takeIf { it.isNotBlank() }?.let {
                Text(raw = true, text = it, color = Color(0xBFFFFFFF), fontSize = axs(21), lineHeight = axs(30), maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = ax(4)))
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Text(raw = true, text = next?.let { "Next · " + hhmm(it.start) + " · " + it.title } ?: "", color = Color(0xA6FFFFFF), fontSize = axs(20), maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(end = ax(16)))
            ApButton("Watch full screen", primary = true, icon = AIcon.Play) { onWatch(ch) }
        }
    }
}

/** Frame of a channel row (focus look); the content is [ApChannelRow]. */
@Composable
internal fun ApChannelFrame(modifier: Modifier, focused: Boolean, content: @Composable () -> Unit) {
    val s by animateFloatAsState(if (focused) 1.02f else 1f, label = "apch")
    Box(
        modifier.fillMaxWidth().height(ax(86))
            .graphicsLayer { scaleX = s; scaleY = s; transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0.5f) }
            .clip(RoundedCornerShape(ax(16)))
            .background(if (focused) Color.White else Color(0x0DFFFFFF))
    ) { content() }
}
