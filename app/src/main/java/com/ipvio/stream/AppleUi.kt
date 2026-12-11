package com.ipvio.stream

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/*
 * Apple-style UI (the HTML prototype, rebuilt in Compose). Measurements are the prototype's pixels on a 1920-wide
 * screen, converted with [ax] / [axs] onto the app's design scale, so the screens match the prototype.
 * Only the look is new: data, playback, focus memory and navigation use the existing code.
 */

/** Prototype pixels (1920 wide) → dp. */
fun ax(v: Number): Dp = dpx(v.toFloat() * (Design.WIDTH / 1920f))

/** Prototype pixels (1920 wide) → font size. */
fun axs(v: Number): TextUnit = spx(v.toFloat() * (Design.WIDTH / 1920f))

/** Serif for the big titles (Playfair Display, SIL OFL, licenses/OFL_PlayfairDisplay.txt). */
val Playfair: FontFamily by lazy { FontFamily(Font(R.font.playfair_bold, FontWeight.Bold)) }

/** Tall display face for series titles (Bebas Neue, SIL OFL, licenses/OFL_BebasNeue.txt). */
val Bebas: FontFamily by lazy { FontFamily(Font(R.font.bebas_neue, FontWeight.Normal)) }

val ApBg = Color(0xFF07090D)
private val ApWarm = Color(0xFFF2B46D)
private val ApStar = Color(0xFFF5C518)
private val ApMuted = Color(0xB3FFFFFF)

/** Height of the Apple-style top bar area (content of other screens starts below it). */
val AppleBarH: Dp get() = ax(150)

/** Tabs of the top bar, in order (tvOS look): Home, Movies, Series, Live TV. */
val APPLE_TABS = listOf(MenuLogic.HOME, 1, 2, 3)
private fun appleLabel(id: Int) = when (id) { MenuLogic.HOME -> "Home"; 3 -> "Live TV"; 1 -> "Movies"; 2 -> "Series"; else -> "" }

// ---------------------------------------------------------------------------------------------------------------------
// Top bar (prototype: Nav.dc.html)

@Composable
internal fun AppleTopBar(tab: Int, barFocused: Boolean, modifier: Modifier, anchorId: Int?, activeFocus: FocusRequester, onPick: (Int) -> Unit) {
    val ctx = LocalContext.current
    Box(
        modifier.fillMaxWidth().height(ax(172))
            .background(Brush.verticalGradient(0f to ApBg.copy(alpha = .85f), 0.7f to ApBg.copy(alpha = .35f), 1f to Color.Transparent))
            .padding(start = ax(96), end = ax(96), top = ax(48))
    ) {
        Row(Modifier.fillMaxWidth().height(ax(76)), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(ax(300))) { ApClock() }
            Spacer(Modifier.weight(1f))
            val pill = RoundedCornerShape(50)
            // tvOS glass tab bar: frosted pill with a light top edge
            Row(
                Modifier.clip(pill).background(Color(0x24FFFFFF)).border(1.dp, Color(0x29FFFFFF), pill)
                    .drawBehind { drawLine(Color(0x73FFFFFF), androidx.compose.ui.geometry.Offset(size.height / 2, 1f), androidx.compose.ui.geometry.Offset(size.width - size.height / 2, 1f), 1.5f) }
                    .padding(ax(8)),
                horizontalArrangement = Arrangement.spacedBy(ax(6)), verticalAlignment = Alignment.CenterVertically
            ) {
                for (id in APPLE_TABS) {
                    ApTab(appleLabel(id), id == tab, barFocused, if (id == anchorId) Modifier.focusRequester(activeFocus) else Modifier) { onPick(id) }
                }
                ApRound(MenuLogic.SEARCH, tab == MenuLogic.SEARCH, barFocused, ax(58), if (anchorId == MenuLogic.SEARCH) Modifier.focusRequester(activeFocus) else Modifier) { onPick(MenuLogic.SEARCH) }
            }
            Spacer(Modifier.weight(1f))
            Row(Modifier.width(ax(300)), horizontalArrangement = Arrangement.spacedBy(ax(16), Alignment.End), verticalAlignment = Alignment.CenterVertically) {
                // Refresh: downloads the lists from the provider again (ListRefresh)
                ApRefreshRound(barFocused) { ListRefresh.start(ctx) }
                ApRound(MenuLogic.SETTINGS, tab == MenuLogic.SETTINGS, barFocused, ax(52), if (anchorId == MenuLogic.SETTINGS) Modifier.focusRequester(activeFocus) else Modifier) { onPick(MenuLogic.SETTINGS) }
                // Profile circle: opens the Control Center (profiles, sleep timer, subtitles, language, refresh)
                ApAvatar { ControlCenter.open = true }
            }
        }
    }
}

@Composable
private fun ApTab(label: String, active: Boolean, barFocused: Boolean, modifier: Modifier, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    // Selected tab: white pill (as in the prototype). While the bar has the focus only the focused tab is white.
    val white = f || (active && !barFocused)
    val s by animateFloatAsState(if (f) 1.06f else 1f, label = "aptab")
    Box(
        modifier.graphicsLayer { scaleX = s; scaleY = s }.clip(RoundedCornerShape(50))
            .background(if (white) Color.White else if (active) Color(0x2EFFFFFF) else Color.Transparent)
            .onFocusChanged { f = it.isFocused }
            .clickable(onClick = onClick)
            .padding(horizontal = ax(30), vertical = ax(14))
    ) {
        Text(raw = true, text = label, color = if (white) Color.Black else Color.White.copy(alpha = if (active) 1f else .82f), fontSize = axs(24), fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun ApRound(menuId: Int, active: Boolean, barFocused: Boolean, size: Dp, modifier: Modifier, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val white = f || (active && !barFocused)
    val s by animateFloatAsState(if (f) 1.08f else 1f, label = "apround")
    Box(
        modifier.size(size).graphicsLayer { scaleX = s; scaleY = s }.clip(CircleShape)
            .background(if (white) Color.White else Color.Transparent)
            .onFocusChanged { f = it.isFocused }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { MenuIcon(menuId, if (white) Color.Black else Color.White.copy(alpha = .82f), Modifier.size(size * 0.46f)) }
}

@Composable
private fun ApRefreshRound(barFocused: Boolean, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val s by animateFloatAsState(if (f) 1.08f else 1f, label = "aprefresh")
    Box(
        Modifier.size(ax(52)).graphicsLayer { scaleX = s; scaleY = s }.clip(CircleShape)
            .background(if (f) Color.White else Color(0x1FFFFFFF))
            .onFocusChanged { f = it.isFocused }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { RefreshGlyph(if (f) Color.Black else Color.White.copy(alpha = if (barFocused) .9f else .82f), ax(24)) }
}

@Composable
private fun ApAvatar(onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val name = Profiles.list.firstOrNull { it.id == Profiles.active }?.name ?: Profiles.list.firstOrNull()?.name ?: "Y"
    Box(
        Modifier.size(ax(52)).clip(CircleShape).background(Color(0xFF7F77DD))
            .border(if (f) 3.dp else 0.dp, Color.White, CircleShape)
            .onFocusChanged { f = it.isFocused }.clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Text(raw = true, text = name.take(1).uppercase(), color = Color.White, fontSize = axs(22), fontWeight = FontWeight.Bold) }
}

@Composable
private fun ApClock() {
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(15_000); now = System.currentTimeMillis() } }
    val txt = remember(now) { java.text.SimpleDateFormat("h:mm a", java.util.Locale.US).format(java.util.Date(now)) }
    Text(raw = true, text = txt, color = Color.White.copy(alpha = .8f), fontSize = axs(24), fontWeight = FontWeight.Medium, maxLines = 1)
}

// ---------------------------------------------------------------------------------------------------------------------
// Home (prototype: Main.dc.html + Rows.dc.html)

/** One row of the Apple-style home. [wide] = landscape cards (backdrop), otherwise posters. */
class ApRow(val key: String, val title: String, val items: List<Item>, val wide: Boolean = false, val onAll: (() -> Unit)? = null)

@Composable
internal fun AppleHome(
    state: LazyListState,
    heroes: List<Item>,
    heroWhy: (Item) -> String,
    resume: List<Pair<Entry, Item>>,
    rows: List<ApRow>,
    onOpen: (Item) -> Unit, onPlay: (Item) -> Unit, onResume: (Entry, Item) -> Unit,
    chips: List<Pair<String, () -> Unit>> = emptyList()
) {
    var idx by remember { mutableIntStateOf(0) }
    LaunchedEffect(heroes.size) { while (heroes.size > 1) { delay(8_000); idx = (idx + 1) % heroes.size } }
    val hero = heroes.getOrNull(idx.coerceIn(0, (heroes.size - 1).coerceAtLeast(0)))
    Box(Modifier.fillMaxSize().background(ApBg)) {
        // Backdrop of the hero over the whole screen; moves up with the page and disappears below the first row
        if (hero != null) Box(
            Modifier.fillMaxWidth().height(ax(1080)).graphicsLayer {
                val top = state.firstVisibleItemIndex == 0
                translationY = if (top) -state.firstVisibleItemScrollOffset * 0.6f else 0f
                alpha = if (top) 1f else 0f
            }
        ) { ApBackdrop(hero) }
        LazyColumn(Modifier.fillMaxSize(), state = state, contentPadding = PaddingValues(bottom = ax(260)), verticalArrangement = Arrangement.spacedBy(ax(56))) {
            item(key = "hero") {
                // The hero text fades while the page scrolls up, so it never slides under the top bar
                Box(Modifier.fillMaxWidth().height(ax(780)).graphicsLayer {
                    alpha = if (state.firstVisibleItemIndex == 0) (1f - state.firstVisibleItemScrollOffset / ax(140).toPx()).coerceIn(0f, 1f) else 0f
                }) {
                    if (hero != null) ApHeroText(hero, heroWhy(hero), onOpen, onPlay)
                    if (heroes.size > 1) Row(Modifier.align(Alignment.BottomEnd).padding(end = ax(96), bottom = ax(30)), horizontalArrangement = Arrangement.spacedBy(ax(10))) {
                        heroes.indices.forEach { i ->
                            Box(Modifier.width(if (i == idx) ax(36) else ax(10)).height(ax(10)).clip(RoundedCornerShape(50))
                                .background(if (i == idx) Color.White else Color(0x66FFFFFF)).clickable { idx = i })
                        }
                    }
                }
            }
            // Movies/Series: ways into the whole catalogue (categories, all titles, new, top rated)
            if (chips.isNotEmpty()) item(key = "chips") {
                LazyRow(contentPadding = PaddingValues(horizontal = ax(96), vertical = ax(8)), horizontalArrangement = Arrangement.spacedBy(ax(14))) {
                    itemsIndexed(chips, key = { _, c -> c.first }) { i, (label, act) ->
                        ApChip(label, selected = false, modifier = (if (i == 0 && hero == null) Modifier.focusRequester(ContentFocus.req) else Modifier).restoreFocus("chip:$label")) { act() }
                    }
                }
            }
            if (resume.isNotEmpty()) item(key = "resume") { ApResumeRow(resume, onResume) }
            for (r in rows) if (r.items.isNotEmpty()) item(key = r.key) { ApItemRow(r, onOpen) }
        }
    }
}

@Composable
private fun ApBackdrop(item: Item) {
    Crossfade(item, animationSpec = tween(900), label = "apbg") { c ->
        val m = rememberMeta(c)
        Box(Modifier.fillMaxSize()) {
            val url = m?.backdrop ?: m?.poster ?: c.logo
            if (url != null) ArtImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopEnd)
        }
    }
    // Prototype scrims: dark from the left (text side) and from the bottom into the page
    Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color(0xEB04060A), 0.32f to Color(0xB304060A), 0.62f to Color.Transparent)))
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x6604060A), 0.18f to Color.Transparent, 0.6f to Color.Transparent, 1f to ApBg)))
}

@Composable
private fun BoxScope.ApHeroText(item: Item, why: String, onOpen: (Item) -> Unit, onPlay: (Item) -> Unit) {
    val ctx = LocalContext.current
    Column(
        Modifier.align(Alignment.BottomStart).padding(start = ax(96), bottom = ax(28)).widthIn(max = ax(900)),
        verticalArrangement = Arrangement.spacedBy(ax(34))
    ) {
        // Text crossfades between titles; the buttons below stay put and follow the text's height
        Crossfade(item, animationSpec = tween(500), label = "aptext") { c ->
            val m = rememberMeta(c)
            Column(verticalArrangement = Arrangement.spacedBy(ax(20))) {
                if (why.isNotEmpty()) Text(raw = true, text = why, color = ApWarm, fontSize = axs(22), fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text(raw = true, text = c.title, color = Color.White, fontSize = axs(120), lineHeight = axs(108), fontFamily = Bebas,
                    letterSpacing = 5.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                ApMetaLine(c, m)
                m?.overview?.takeIf { it.isNotBlank() }?.let {
                    Text(raw = true, text = it, color = Color.White.copy(alpha = .86f), fontSize = axs(26), lineHeight = axs(37), maxLines = 2, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = ax(800)))
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(ax(18)), verticalAlignment = Alignment.CenterVertically) {
            ApButton("Play", primary = true, icon = AIcon.Play, modifier = Modifier.focusRequester(ContentFocus.req)) { onPlay(item) }
            ApButton("More info", primary = false, modifier = Modifier.focusRequester(HeroFocus.second)) { onOpen(item) }
            val inList = Library.isWatch(item.id)
            ApCircleButton(if (inList) AIcon.Check else AIcon.Plus) { Library.toggleWatch(ctx, item.id) }
        }
    }
}

@Composable
private fun ApMetaLine(item: Item, m: Meta?) {
    val parts = ArrayList<String>()
    (m?.year?.take(4) ?: item.year?.toString())?.let { parts.add(it) }
    m?.genres?.take(2)?.takeIf { it.isNotEmpty() }?.let { parts.add(it.joinToString(" · ")) }
    m?.runtime?.takeIf { it > 0 }?.let { parts.add(if (it >= 60) "${it / 60} h ${it % 60} min" else "$it min") }
    if (item.kind == Kind.SERIES && item.episodes.isNotEmpty()) {
        val seasons = item.episodes.map { it.season }.distinct().size
        parts.add(if (seasons == 1) "1 season" else "$seasons seasons")
    }
    AddedDates.text(item)?.let { parts.add(it) }   // B-051: when the provider added it
    Row(horizontalArrangement = Arrangement.spacedBy(ax(14)), verticalAlignment = Alignment.CenterVertically) {
        Text(raw = true, text = parts.joinToString("  ·  "), color = Color.White.copy(alpha = .8f), fontSize = axs(22), maxLines = 1)
        qualityOf(item)?.takeIf { it.isNotBlank() }?.let { q ->
            Box(Modifier.border(1.5.dp, Color(0x99FFFFFF), RoundedCornerShape(ax(6))).padding(horizontal = ax(9), vertical = ax(3))) {
                Text(raw = true, text = q.uppercase(), color = Color.White, fontSize = axs(16), fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
        m?.rating?.takeIf { it > 0 }?.let { r ->
            Row(horizontalArrangement = Arrangement.spacedBy(ax(6)), verticalAlignment = Alignment.CenterVertically) {
                AppIcon(AIcon.Star, ApStar, size = ax(20))
                Text(raw = true, text = String.format(java.util.Locale.US, "%.1f", r), color = Color.White, fontSize = axs(22), fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** Prototype button: white "Play", glass "More info"; rounded rectangle, larger and lifted when focused. */
@Composable
fun ApButton(text: String, primary: Boolean, modifier: Modifier = Modifier, icon: AIcon? = null, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val s by animateFloatAsState(if (f) 1.06f else 1f, label = "apbtn")
    val shape = RoundedCornerShape(ax(16))
    val bg = if (primary || f) Color.White else Color(0x2EFFFFFF)
    val ink = if (primary || f) Color.Black else Color.White
    Row(
        modifier.graphicsLayer { scaleX = s; scaleY = s; shadowElevation = if (f) 24f else 0f; this.shape = shape }
            .clip(shape).background(bg)
            .onFocusChanged { f = it.isFocused }.trackFocus()
            .clickable(onClick = onClick)
            .padding(horizontal = ax(if (primary) 46 else 40), vertical = ax(20)),
        horizontalArrangement = Arrangement.spacedBy(ax(14)), verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) AppIcon(icon, ink, size = ax(26))
        Text(raw = true, text = text, color = ink, fontSize = axs(28), fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
fun ApCircleButton(icon: AIcon, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val s by animateFloatAsState(if (f) 1.08f else 1f, label = "apcircle")
    Box(
        modifier.size(ax(76)).graphicsLayer { scaleX = s; scaleY = s }.clip(CircleShape)
            .background(if (f) Color.White else Color(0x2EFFFFFF))
            .onFocusChanged { f = it.isFocused }.clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { AppIcon(icon, if (f) Color.Black else Color.White, size = ax(30)) }
}

@Composable
private fun ApRowTitle(title: String, onAll: (() -> Unit)?) {
    Row(Modifier.padding(start = ax(96), end = ax(96), bottom = ax(18)), verticalAlignment = Alignment.CenterVertically) {
        Text(raw = true, text = title, color = Color.White, fontSize = axs(30), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ApResumeRow(list: List<Pair<Entry, Item>>, onResume: (Entry, Item) -> Unit) {
    val ctx = LocalContext.current
    // One card per title: the same movie watched from several categories or languages shows once (most recent first)
    val keyOf = { i: Item -> i.kind.name + "|" + LangVersionsLogic.titleKey(i.title).ifEmpty { i.id } }
    val shown = remember(list) { list.distinctBy { keyOf(it.second) } }
    Column {
        ApRowTitle("Continue watching", null)
        LazyRow(state = RowStates.get("ap|resume"), contentPadding = PaddingValues(horizontal = ax(96), vertical = ax(14)), horizontalArrangement = Arrangement.spacedBy(ax(28))) {
            items(shown, key = { it.second.id }) { (e, item) ->
                val se = if (e.season > 0 || e.ep > 0) e.season to e.ep else ResumeLogic.seasonEp(e.title)
                val left = if (e.dur > 0) ((e.dur - e.pos) / 60000).coerceAtLeast(1) else 0L
                val sub = listOfNotNull(
                    if (item.kind == Kind.SERIES && se != null) "S${se.first} E${se.second}" else null,
                    if (left > 0) (if (left >= 60) "${left / 60} h ${left % 60} min left" else "$left min left") else null
                ).joinToString(" · ")
                val prog = if (e.dur > 0) (e.pos.toFloat() / e.dur).coerceIn(0f, 1f) else 0f
                ApCard(item, wide = false, sub = sub, progress = prog,
                    modifier = Modifier.restoreFocus(item.id).favKeys {
                        // Removes every copy of the title, so a hidden duplicate does not take its place
                        list.filter { keyOf(it.second) == keyOf(item) }.forEach { WatchStore.remove(ctx, it.first.itemId) }
                        android.widget.Toast.makeText(ctx, Lang.tr("Aus „Weiterschauen“ entfernt"), android.widget.Toast.LENGTH_SHORT).show()
                    }) { onResume(e, item) }
            }
        }
    }
}

@Composable
private fun ApItemRow(r: ApRow, onOpen: (Item) -> Unit) {
    Column {
        ApRowTitle(r.title, r.onAll)
        LazyRow(state = RowStates.get("ap|" + r.key), contentPadding = PaddingValues(horizontal = ax(96), vertical = ax(14)), horizontalArrangement = Arrangement.spacedBy(ax(if (r.wide) 32 else 28))) {
            items(r.items.distinctBy { it.id }, key = { it.id }) { item ->
                ApCard(item, wide = r.wide, sub = null, progress = -1f, modifier = Modifier.restoreFocus(item.id)) { onOpen(item) }
            }
            r.onAll?.let { all -> item(key = "all") { ApMoreCard(r.wide, Modifier.restoreFocus("all:" + r.key), all) } }
        }
    }
}

/** Last card of a row: opens the whole list (glass tile with an arrow). */
@Composable
private fun ApMoreCard(wide: Boolean, modifier: Modifier, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(ax(16))
    Box(
        modifier.width(if (wide) ax(400) else ax(200)).height(if (wide) ax(225) else ax(300))
            .tvLift(f, shape).background(if (f) Color.White else Color(0x1AFFFFFF))
            .onFocusChanged { f = it.isFocused }.clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(ax(12))) {
            AppIcon(AIcon.Right, if (f) Color.Black else Color.White, size = ax(40))
            Text(raw = true, text = "See all", color = if (f) Color.Black else Color.White, fontSize = axs(24), fontWeight = FontWeight.Bold)
        }
    }
}

/**
 * Card of the prototype: poster 200×300 or landscape 400×225, rounded, white ring and lifted when focused.
 * Posters show title and year below while focused (space is kept so the row does not jump); landscape cards always
 * show a line below ([sub] or the title).
 */
@Composable
private fun ApCard(item: Item, wide: Boolean, sub: String?, progress: Float, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val m = rememberMeta(item)
    val w = if (wide) ax(400) else ax(200)
    val h = if (wide) ax(225) else ax(300)
    val shape = RoundedCornerShape(if (wide) ax(18) else ax(16))
    Column(modifier.width(w), verticalArrangement = Arrangement.spacedBy(ax(12))) {
        Box(
            Modifier.width(w).height(h)
                .tvLift(f, shape).background(Color(0xFF1B1E26))
                .onFocusChanged { f = it.isFocused }
                .trackFocus()
                .clickable(onClick = onClick)
        ) {
            val url = if (wide) (m?.backdrop ?: m?.poster ?: item.logo) else (m?.poster ?: item.logo)
            if (url != null) ArtImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Text(raw = true, text = item.title, color = Color.White, fontSize = axs(if (wide) 26 else 22), fontWeight = FontWeight.SemiBold, maxLines = 3,
                modifier = Modifier.align(Alignment.Center).padding(ax(16)))
            if (progress >= 0f) Box(Modifier.align(Alignment.BottomStart).padding(start = ax(if (wide) 24 else 14), end = ax(if (wide) 24 else 14), bottom = ax(14)).fillMaxWidth().height(ax(6)).clip(RoundedCornerShape(50)).background(Color(0x4DFFFFFF))) {
                Box(Modifier.fillMaxWidth(progress.coerceAtLeast(0.02f)).height(ax(6)).clip(RoundedCornerShape(50)).background(Color.White))
            }
            TvShine(f)
        }
        if (wide) Text(raw = true, text = sub ?: item.title, color = ApMuted, fontSize = axs(20), maxLines = 1, overflow = TextOverflow.Ellipsis)
        else if (sub != null) Column(Modifier.height(ax(52)), verticalArrangement = Arrangement.spacedBy(ax(4))) {
            // Continue watching: title and what is left are always shown
            Text(raw = true, text = item.title, color = if (f) Color.White else Color(0xD9FFFFFF), fontSize = axs(20), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (sub.isNotEmpty()) Text(raw = true, text = sub, color = Color(0xA6FFFFFF), fontSize = axs(16), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        else Column(Modifier.height(ax(52)).graphicsLayer { alpha = if (f) 1f else 0f }, verticalArrangement = Arrangement.spacedBy(ax(4))) {
            Text(raw = true, text = item.title, color = Color.White, fontSize = axs(20), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val yr = m?.year?.take(4) ?: item.year?.toString()
            val meta = listOfNotNull(yr, m?.genres?.firstOrNull(), m?.rating?.takeIf { it > 0 }?.let { "★ " + String.format(java.util.Locale.US, "%.1f", it) }).joinToString(" · ")
            if (meta.isNotEmpty()) Text(raw = true, text = meta, color = Color(0xA6FFFFFF), fontSize = axs(16), maxLines = 1)
        }
    }
}

/** Colours of the profile circles (tvOS prototype Profiles), one gradient per profile slot. */
private val PROFILE_GRADIENTS = listOf(
    Color(0xFF9F7AEA) to Color(0xFF5A3FD1), Color(0xFF4FD1C5) to Color(0xFF2B6CB0), Color(0xFFFF8A5B) to Color(0xFFD6336C),
    Color(0xFFFFD84A) to Color(0xFFF08C1A), Color(0xFF34D27A) to Color(0xFF0E8A45)
)

/** Background of the circle of profile [id]. */
internal fun profileBrush(id: Int): Brush = PROFILE_GRADIENTS[id.mod(PROFILE_GRADIENTS.size)].let { (a, b) -> Brush.linearGradient(listOf(a, b)) }

/** Apple-style "Who's watching?": [start] = index of the active profile (gets [first] focus), [pick] = profile id. */
@Composable
internal fun ApProfilePicker(start: Int, first: FocusRequester, pick: (Int) -> Unit) {
    val ctx = LocalContext.current
    Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color(0xFF26304F), Color(0xFF0B0E18), Color(0xFF05070C)), radius = 2000f, center = androidx.compose.ui.geometry.Offset(960f, 200f)))) {
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(ax(72))) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(ax(14))) {
                Text(raw = true, text = "Who's watching?", color = Color.White, fontSize = axs(72), fontWeight = FontWeight.Bold, letterSpacing = (-1.5).sp)
                Text(raw = true, text = "Each person gets their own Continue Watching, My List and recommendations", color = Color(0xA6FFFFFF), fontSize = axs(24))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(ax(64)), verticalAlignment = Alignment.Top) {
                Profiles.list.forEachIndexed { i, p ->
                    var f by remember { mutableStateOf(false) }
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(ax(22))) {
                        Box(Modifier.size(ax(244)), contentAlignment = Alignment.Center) {
                            Box(
                                Modifier.size(ax(220)).tvLift(f, CircleShape, 1.12f)
                                    .background(profileBrush(p.id))
                                    .then(if (i == start) Modifier.focusRequester(first) else Modifier)
                                    .onFocusChanged { f = it.isFocused }
                                    .clickable { pick(p.id) },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(raw = true, text = Profiles.displayName(p).take(1).uppercase(), color = Color.White, fontSize = axs(96), fontWeight = FontWeight.Bold)
                                TvShine(f)
                            }
                            // The profile in use carries a white check
                            if (p.id == Profiles.active) Box(
                                Modifier.align(Alignment.BottomEnd).padding(end = ax(14), bottom = ax(18)).size(ax(50)).clip(CircleShape).background(Color.White),
                                contentAlignment = Alignment.Center
                            ) { AppIcon(AIcon.Check, Color.Black, size = ax(26)) }
                        }
                        Text(raw = true, text = Profiles.displayName(p), color = if (f) Color.White else Color(0xBFFFFFFF), fontSize = axs(30), fontWeight = if (f) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1)
                    }
                }
                if (Profiles.list.size < Profiles.MAX) {
                    var f by remember { mutableStateOf(false) }
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(ax(22))) {
                        Box(
                            Modifier.size(ax(244)).padding(ax(12)).clip(CircleShape)
                                .background(if (f) Color(0x33FFFFFF) else Color.Transparent)
                                .border(ax(2), Color(0x73FFFFFF), CircleShape)
                                .onFocusChanged { f = it.isFocused }
                                .clickable { Profiles.add(ctx) },
                            contentAlignment = Alignment.Center
                        ) { AppIcon(AIcon.Plus, Color.White, size = ax(64)) }
                        Text(raw = true, text = "Add profile", color = if (f) Color.White else Color(0xBFFFFFFF), fontSize = axs(30), fontWeight = FontWeight.Medium, maxLines = 1)
                    }
                }
            }
        }
        // Hint at the bottom (tvOS prototype): profiles can be switched any time from the Control Center
        Row(
            Modifier.align(Alignment.BottomCenter).padding(bottom = ax(80)).clip(RoundedCornerShape(50)).background(Color(0x1AFFFFFF))
                .padding(horizontal = ax(26), vertical = ax(14)),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ax(12))
        ) {
            AppIcon(AIcon.Lists, Color(0xCCFFFFFF), size = ax(24))
            Text(raw = true, text = "Press the menu button any time to switch profiles in Control Center", color = Color(0xCCFFFFFF), fontSize = axs(20))
        }
    }
}
