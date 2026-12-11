package com.ipvio.stream

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/**
 * One tile of the tvOS-style home screen. Exactly one of [menuIcon] (a [MenuIcon] id), [icon] or [text] draws its face.
 * [onClick] opens the area; tiles with nothing behind them are left out by the caller.
 */
internal class TvTile(
    val key: String, val label: String, val c1: Color, val c2: Color,
    val menuIcon: Int? = null, val icon: AIcon? = null, val text: String? = null, val onClick: () -> Unit
)

/**
 * tvOS-style home screen (prototype "IPVIO tvOS prototype", Main): a Top Shelf that shows what the focused dock tile
 * holds, a glass dock with the five main areas and two more rows of tiles below. [dock] are the first five tiles
 * (For You, Movies, Series, Live TV, Search); [more] the rest. The shelves come from the existing home data.
 */
@Composable
internal fun TvHome(
    dock: List<TvTile>, more: List<TvTile>,
    heroes: List<Item>, heroWhy: (Item) -> String,
    resumeMovies: List<Pair<Entry, Item>>, seriesShelf: List<Item>, liveShelf: List<Item>,
    recentSearches: List<String>, trending: List<Item>,
    onOpen: (Item) -> Unit, onPlay: (Item) -> Unit, onResume: (Entry, Item) -> Unit, onSearch: (String) -> Unit,
    onExit: () -> Unit, backEnabled: Boolean = true
) {
    // Row of the focused tile: -1 = Top Shelf, 0 = dock, 1.. = rows below (the page slides up for them)
    var row by remember { mutableIntStateOf(0) }
    var dockSel by remember { mutableIntStateOf(0) }
    var focusedKey by remember { mutableStateOf("") }
    val firstTile = remember { FocusRequester() }
    val slide by animateFloatAsState(
        when { row <= 0 -> 0f; row == 1 -> -600f; else -> -860f }, tween(320), label = "tvslide"
    )
    // B-052: on the Top Shelf (row -1) the dock and the rows below slide down out of the picture, so they never cover
    // the title and the Play button; Down brings them back
    val drop by animateFloatAsState(if (row == -1) 520f else 0f, tween(320), label = "tvdock")
    LaunchedEffect(Unit) {
        if (LastFocus.pending != null) return@LaunchedEffect
        repeat(12) { delay(80); if (runCatching { firstTile.requestFocus() }.getOrDefault(false)) return@LaunchedEffect }
    }
    // Back: from anywhere to the first tile, from there out of the app (with the usual "press again" when that is on)
    BackHandler(enabled = backEnabled) {
        if (row != 0 || focusedKey != dock.firstOrNull()?.key) { row = 0; runCatching { firstTile.requestFocus() } } else onExit()
    }
    val moreRows = more.chunked(5)

    Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color(0xFF1C2B4D), Color(0xFF0A1020), Color(0xFF04060B)), radius = 2200f, center = androidx.compose.ui.geometry.Offset(300f, 0f)))) {
        Box(Modifier.fillMaxWidth().height(ax(1600)).graphicsLayer { translationY = ax(slide.toInt()).toPx() }) {
            // Top Shelf: what the focused dock tile holds
            Box(Modifier.fillMaxWidth().height(ax(780))) {
                Crossfade(dockSel, label = "shelf") { d ->
                    when (d) {
                        0 -> TvHeroShelf(heroes, heroWhy, row == -1, onFocus = { row = -1 }, onPlay = onPlay)
                        1 -> if (resumeMovies.isNotEmpty()) TvCardShelf("Continue watching", resumeMovies.map { it.second }, wide = true,
                            progressOf = { i -> resumeMovies.firstOrNull { it.second.id == i.id }?.first?.let { e -> if (e.dur > 0) (e.pos.toFloat() / e.dur).coerceIn(0f, 1f) else 0f } ?: 0f },
                            subOf = { i -> resumeMovies.firstOrNull { it.second.id == i.id }?.first?.let { e -> if (e.dur > 0) ((e.dur - e.pos) / 60000).coerceAtLeast(1).let { m -> if (m >= 60) "${m / 60} h ${m % 60} min left" else "$m min left" } else "" } ?: "" },
                            onFocus = { row = -1 }) { i -> resumeMovies.firstOrNull { it.second.id == i.id }?.let { onResume(it.first, it.second) } }
                        else TvCardShelf("Top picks for you", trending, wide = false, onFocus = { row = -1 }, onClick = onOpen)
                        2 -> TvHeroShelf(seriesShelf, { "Series for you" }, row == -1, onFocus = { row = -1 }, onPlay = onOpen)
                        3 -> TvCardShelf(if (liveShelf.isEmpty()) "Live TV" else "Your channels", liveShelf, wide = true, live = true, onFocus = { row = -1 }, onClick = onOpen)
                        else -> TvSearchShelf(recentSearches, trending, onFocus = { row = -1 }, onSearch = onSearch, onOpen = onOpen)
                    }
                }
                Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(ax(220)).background(Brush.verticalGradient(listOf(Color.Transparent, Color(0x8C04060B)))))
            }
            Box(Modifier.fillMaxSize().graphicsLayer { translationY = ax(drop.toInt()).toPx(); alpha = 1f - drop / 520f * 0.85f }) {
                // The glass dock behind the first row
                Box(
                    Modifier.offset(x = ax(64), y = ax(600)).width(ax(1792)).height(ax(296)).clip(RoundedCornerShape(ax(44)))
                        .background(Color(0x17FFFFFF)).border(1.dp, Color(0x24FFFFFF), RoundedCornerShape(ax(44)))
                ) { Box(Modifier.fillMaxWidth().height(1.5.dp).background(Color(0x66FFFFFF))) }
                TvTileRow(dock, ax(636), 0, firstTile, focusedKey, onFocus = { t, i -> focusedKey = t.key; row = 0; dockSel = i })
                moreRows.forEachIndexed { r, tiles ->
                    TvTileRow(tiles, ax(940 + r * 260), r + 1, null, focusedKey, onFocus = { t, _ -> focusedKey = t.key; row = r + 1 })
                }
            }
        }
    }
}

@Composable
private fun TvTileRow(tiles: List<TvTile>, top: androidx.compose.ui.unit.Dp, rowIdx: Int, first: FocusRequester?, focusedKey: String, onFocus: (TvTile, Int) -> Unit) {
    Row(Modifier.offset(x = ax(106), y = top), horizontalArrangement = Arrangement.spacedBy(ax(52))) {
        tiles.forEachIndexed { i, t ->
            Box(Modifier.width(ax(300)).height(ax(240))) {
                TvTileFace(t, focusedKey == t.key, (if (i == 0 && first != null) Modifier.focusRequester(first) else Modifier).restoreFocus("tile:" + t.key)) { onFocus(t, i) }
                if (focusedKey == t.key) Text(raw = true, text = t.label, color = Color.White, fontSize = axs(26), fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                    maxLines = 1, modifier = Modifier.offset(y = ax(204)).width(ax(300)))
            }
        }
    }
}

@Composable
private fun TvTileFace(t: TvTile, focused: Boolean, modifier: Modifier, onFocus: () -> Unit) {
    val s by animateFloatAsState(if (focused) 1.12f else 1f, tween(260), label = "tile")
    val lift by animateFloatAsState(if (focused) -14f else 0f, tween(260), label = "lift")
    val shape = RoundedCornerShape(ax(26))
    Box(
        modifier.width(ax(300)).height(ax(180))
            .graphicsLayer { scaleX = s; scaleY = s; translationY = ax(lift.toInt()).toPx(); shadowElevation = if (focused) 36f else 8f; this.shape = shape; clip = true }
            .background(Brush.linearGradient(listOf(t.c1, t.c2)))
            .border(1.5.dp, Color(0x47FFFFFF), shape)
            .onFocusChanged { if (it.isFocused) onFocus() }
            .trackFocus()
            .clickable(onClick = t.onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(Modifier.fillMaxSize().background(Brush.linearGradient(0f to Color(0x38FFFFFF), 0.42f to Color.Transparent)))
        when {
            t.menuIcon != null -> MenuIcon(t.menuIcon, Color.White, Modifier.size(ax(76)))
            t.icon == AIcon.Refresh -> RefreshGlyph(Color.White, ax(76))
            t.icon != null -> AppIcon(t.icon, Color.White, size = ax(76))
            t.text != null -> Text(raw = true, text = t.text, color = Color.White, fontSize = axs(54), fontWeight = FontWeight.ExtraBold, letterSpacing = (-1).sp, maxLines = 1)
        }
        // Specular sweep on the focused tile (tvOS shine)
        if (focused) Box(Modifier.fillMaxSize().background(Brush.linearGradient(0.25f to Color.Transparent, 0.45f to Color(0x47FFFFFF), 0.65f to Color.Transparent)))
    }
}

/** Big picture with title, why it is here and page dots; Left/Right on it switch, OK plays (tvOS Top Shelf carousel). */
@Composable
private fun TvHeroShelf(list: List<Item>, why: (Item) -> String, focusedRow: Boolean, onFocus: () -> Unit, onPlay: (Item) -> Unit) {
    if (list.isEmpty()) return
    var idx by remember(list) { mutableIntStateOf(0) }
    var f by remember { mutableStateOf(false) }
    val item = list[idx.coerceIn(0, list.lastIndex)]
    val zoom by animateFloatAsState(if (f) 1.03f else 1f, tween(320), label = "hero")
    Box(
        Modifier.fillMaxSize()
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (e.key) {
                    Key.DirectionLeft -> { if (idx > 0) idx--; true }
                    Key.DirectionRight -> { if (idx < list.lastIndex) idx++; true }
                    else -> false
                }
            }
            .onFocusChanged { f = it.isFocused; if (it.isFocused) onFocus() }
            .clickable { onPlay(item) }
    ) {
        Crossfade(item, label = "heroimg") { it ->
            val m = rememberMeta(it)
            val url = m?.backdrop ?: m?.poster ?: it.logo
            Box(Modifier.fillMaxSize().graphicsLayer { scaleX = zoom; scaleY = zoom }) {
                if (url != null) ArtImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopEnd)
            }
        }
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color(0xD103050A), 0.42f to Color(0x5903050A), 0.7f to Color.Transparent)))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color(0xE603050A))))
        val m = rememberMeta(item)
        Column(Modifier.padding(start = ax(106), top = ax(150)).widthIn(max = ax(960)), verticalArrangement = Arrangement.spacedBy(ax(16))) {
            Text(raw = true, text = why(item).uppercase(), color = Color(0xBFFFFFFF), fontSize = axs(22), fontWeight = FontWeight.Bold, letterSpacing = 3.sp, maxLines = 1)
            Text(raw = true, text = item.title, color = Color.White, fontSize = axs(120), lineHeight = axs(112), fontFamily = Bebas, letterSpacing = 4.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val facts = listOfNotNull(m?.year?.take(4) ?: item.year?.toString(), m?.genres?.firstOrNull(), m?.runtime?.takeIf { it > 0 }?.let { if (it >= 60) "${it / 60} h ${it % 60} min" else "$it min" })
            if (facts.isNotEmpty()) Text(raw = true, text = facts.joinToString(" · "), color = Color(0xD9FFFFFF), fontSize = axs(26), maxLines = 1)
            Row(horizontalArrangement = Arrangement.spacedBy(ax(10))) {
                listOfNotNull(qualityOf(item)?.takeIf { it.isNotBlank() }?.uppercase(), item.lang?.takeIf { it != LangTagLogic.UNKNOWN }?.let { LangVersionsLogic.langName(it) }).forEach { tag ->
                    Box(Modifier.clip(RoundedCornerShape(ax(10))).background(Color(0x24FFFFFF)).border(1.dp, Color(0x2EFFFFFF), RoundedCornerShape(ax(10))).padding(horizontal = ax(14), vertical = ax(6))) {
                        Text(raw = true, text = tag, color = Color.White, fontSize = axs(18), fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }
            }
            if (f) Row(Modifier.padding(top = ax(10)), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ax(14))) {
                Row(Modifier.clip(RoundedCornerShape(ax(18))).background(Color.White).padding(horizontal = ax(30), vertical = ax(16)), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ax(12))) {
                    AppIcon(AIcon.Play, Color.Black, size = ax(22))
                    Text(raw = true, text = "Play", color = Color.Black, fontSize = axs(26), fontWeight = FontWeight.Bold)
                }
                Text(raw = true, text = "Press to play · left and right for more", color = Color(0xB3FFFFFF), fontSize = axs(20))
            }
        }
        if (list.size > 1) Row(Modifier.align(Alignment.TopEnd).padding(end = ax(106), top = ax(548)), horizontalArrangement = Arrangement.spacedBy(ax(10))) {
            list.indices.forEach { j ->
                Box(Modifier.width(if (j == idx) ax(34) else ax(10)).height(ax(10)).clip(RoundedCornerShape(50)).background(if (j == idx) Color.White else Color(0x66FFFFFF)))
            }
        }
    }
}

/** Title and one row of cards in the Top Shelf (Continue watching, channels, picks). */
@Composable
private fun TvCardShelf(
    title: String, list: List<Item>, wide: Boolean, live: Boolean = false,
    progressOf: (Item) -> Float = { 0f }, subOf: (Item) -> String = { "" },
    onFocus: () -> Unit, onClick: (Item) -> Unit
) {
    Box(Modifier.fillMaxSize()) {
        list.firstOrNull()?.let { first ->
            val m = rememberMeta(first)
            val url = m?.backdrop ?: m?.poster
            if (url != null && !live) ArtImage(url, null, Modifier.fillMaxSize().graphicsLayer { alpha = .3f }, contentScale = ContentScale.Crop)
            if (live) Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color(0x47FF7828), Color.Transparent), radius = 1400f, center = androidx.compose.ui.geometry.Offset(1300f, 80f))))
        }
        Row(Modifier.padding(start = ax(106), top = ax(150)), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ax(14))) {
            if (live) Box(Modifier.size(ax(14)).clip(RoundedCornerShape(50)).background(Color(0xFFFF3B30)))
            Text(raw = true, text = title, color = Color.White, fontSize = axs(30), fontWeight = FontWeight.Bold)
        }
        if (list.isEmpty()) Text(raw = true, text = "Nothing here yet", color = Color(0x99FFFFFF), fontSize = axs(24), modifier = Modifier.padding(start = ax(106), top = ax(214)))
        LazyRow(Modifier.padding(top = ax(200)), contentPadding = PaddingValues(horizontal = ax(106), vertical = ax(14)), horizontalArrangement = Arrangement.spacedBy(ax(40))) {
            items(list.distinctBy { it.id }.take(12), key = { it.id }) { i -> TvShelfCard(i, wide, live, progressOf(i), subOf(i), onFocus) { onClick(i) } }
        }
    }
}

@Composable
private fun TvShelfCard(item: Item, wide: Boolean, live: Boolean, progress: Float, sub: String, onFocus: () -> Unit, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val s by animateFloatAsState(if (f) 1.08f else 1f, tween(260), label = "shelfcard")
    val w = if (wide) ax(400) else ax(180)
    val h = if (wide) ax(225) else ax(270)
    val shape = RoundedCornerShape(ax(18))
    val m = rememberMeta(item)
    Column(Modifier.width(w), verticalArrangement = Arrangement.spacedBy(ax(12))) {
        Box(
            Modifier.width(w).height(h)
                .graphicsLayer { scaleX = s; scaleY = s; translationY = if (f) -ax(10).toPx() else 0f; shadowElevation = if (f) 34f else 8f; this.shape = shape; clip = true }
                .background(Color(0xFF1B1E26))
                .onFocusChanged { f = it.isFocused; if (it.isFocused) onFocus() }
                .restoreFocus(item.id)
                .clickable(onClick = onClick)
        ) {
            val url = if (live) item.logo else if (wide) (m?.backdrop ?: m?.poster ?: item.logo) else (m?.poster ?: item.logo)
            if (url != null) ArtImage(url, null, if (live) Modifier.align(Alignment.Center).size(ax(140)) else Modifier.fillMaxSize(), contentScale = if (live) ContentScale.Fit else ContentScale.Crop)
            else Text(raw = true, text = item.title, color = Color.White, fontSize = axs(24), fontWeight = FontWeight.Bold, maxLines = 3, modifier = Modifier.align(Alignment.Center).padding(ax(16)))
            if (live) Box(Modifier.padding(ax(16)).clip(RoundedCornerShape(ax(8))).background(Color(0xFFFF3B30)).padding(horizontal = ax(10), vertical = ax(4))) {
                Text(raw = true, text = "LIVE", color = Color.White, fontSize = axs(16), fontWeight = FontWeight.ExtraBold)
            }
            if (progress > 0f) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(ax(16)).height(ax(6)).clip(RoundedCornerShape(50)).background(Color(0x4DFFFFFF))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(progress).background(Color.White))
            }
            if (f) Box(Modifier.fillMaxSize().background(Brush.linearGradient(0.3f to Color.Transparent, 0.46f to Color(0x42FFFFFF), 0.62f to Color.Transparent)))
        }
        if (wide) {
            Text(raw = true, text = item.title, color = Color.White, fontSize = axs(22), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub.isNotEmpty()) Text(raw = true, text = sub, color = Color(0xA6FFFFFF), fontSize = axs(18), maxLines = 1, modifier = Modifier.offset(y = -ax(6)))
        }
    }
}

/** Search tile's shelf: recent searches as chips and popular titles. */
@Composable
private fun TvSearchShelf(recent: List<String>, trending: List<Item>, onFocus: () -> Unit, onSearch: (String) -> Unit, onOpen: (Item) -> Unit) {
    Box(Modifier.fillMaxSize()) {
        Text(raw = true, text = if (recent.isEmpty()) "Popular right now" else "Recently searched", color = Color.White, fontSize = axs(30), fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = ax(106), top = ax(140)))
        if (recent.isNotEmpty()) Row(Modifier.padding(start = ax(106), top = ax(196)), horizontalArrangement = Arrangement.spacedBy(ax(14))) {
            recent.take(6).forEach { q -> ApChip(q, selected = false, modifier = Modifier.onFocusChanged { if (it.isFocused) onFocus() }) { onSearch(q) } }
        }
        LazyRow(Modifier.padding(top = ax(if (recent.isEmpty()) 200 else 284)), contentPadding = PaddingValues(horizontal = ax(106), vertical = ax(10)), horizontalArrangement = Arrangement.spacedBy(ax(36))) {
            itemsIndexed(trending.take(10), key = { _, it -> it.id }) { _, i -> TvShelfCard(i, wide = false, live = false, progress = 0f, sub = "", onFocus = onFocus) { onOpen(i) } }
        }
    }
}
