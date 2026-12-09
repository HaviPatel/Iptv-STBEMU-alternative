package com.ipvio.stream

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.zIndex
import android.content.Context
import android.widget.Toast
import coil.compose.AsyncImage

/*
 * Apple-style Live TV in the tvOS look (prototype docs/design/tvos-prototype/Live.dc.html): category chips on top, the
 * live preview with the selected show next to it, and a glass guide grid with half-hour labels and a red "now" line.
 * Only the look: LiveTab keeps every list, key rule, menu and focus target and passes them in.
 */

private val LIVE_RED = Color(0xFFFF3B30)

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


/** Thin upright line between groups of category chips. */
@Composable
internal fun ApLiveDivider() {
    Box(Modifier.padding(horizontal = ax(8)).width(ax(2)).height(ax(30)).background(Color(0x26FFFFFF)))
}

/**
 * Category chip of the tvOS Live TV (prototype Live.dc.html): white when focused, light glass when it is the shown
 * category. Down enters the guide or the search keys ([onDown]); holding OK opens the category menu as before.
 */
@Composable
internal fun ApLiveChip(
    label: String, selected: Boolean, modifier: Modifier,
    onFocus: () -> Unit, onDown: () -> Unit, onFav: () -> Unit, raw: Boolean, floating: Boolean, onClick: () -> Unit
) {
    var f by remember { mutableStateOf(false) }
    val s by animateFloatAsState(if (f || floating) 1.06f else 1f, label = "apchip")
    Box(
        modifier.height(ax(54))
            .graphicsLayer { scaleX = s; scaleY = s }
            .clip(RoundedCornerShape(ax(28)))
            .background(if (floating) Color(0x4DFFFFFF) else if (f) Color.White else if (selected) Color(0x2EFFFFFF) else Color(0x0FFFFFFF))
            .onFocusChanged { f = it.isFocused; if (it.isFocused) onFocus() }
            .onPreviewKeyEvent { e ->
                // Down always belongs to the chip: a held key must not slide the focus into the grid row by row
                if (e.key != Key.DirectionDown) false
                else { if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) onDown(); true }
            }
            .favKeys { onFav() }
            .clickable(onClick = onClick)
            .padding(horizontal = ax(24)),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = if (f && !floating) Color.Black else if (selected || floating) Color.White else Color(0xBFFFFFFF),
            fontSize = axs(22), fontWeight = FontWeight.SemiBold, maxLines = 1, raw = raw)
    }
}

/**
 * State of the guide grid, shared by the rows, the time line and the info panel. Each reads only what it shows, so
 * moving through the shows of one row recomposes the focused row and the info panel, not the whole Live TV tab.
 */
@Stable
internal class ApGuide {
    /** Now in seconds; moved on every 30 s by the tab. */
    var now by mutableLongStateOf(System.currentTimeMillis() / 1000)
    /** Start of the selected show when it is a later one; 0 = the show on now (every row then selects its show on now). */
    var at by mutableLongStateOf(0L)
    /** First time shown in the grid; changes only when the selected show moves far enough to the right. */
    val window: Long by derivedStateOf { LiveGridLogic.windowStart(now, at, zoneOffset(now)) }
    /** Time whose show is selected in the focused row. */
    val focusTime: Long get() = LiveGridLogic.focusTime(now, at)
    /** OK on a later show sets a reminder; off while channels are added to an own list and for recordings. Set by the tab. */
    var remindOk = true
    /** The rows are recordings (no programme info expected). Set by the tab. */
    var rec = false
}

private fun zoneOffset(now: Long): Long = epgZone().getOffset(now * 1000) / 1000L

/** Prototype grid: channel cell 290 px, 20 px gap, then 1410 px for the two hours (11.75 px per minute). */
private const val CELL_PX = 290
private const val SHOWS_X = 310
private const val SHOWS_W = 1410
private const val PX_PER_MIN = SHOWS_W / 120f

/** Left/Right in a guide row: previous/next show. Always used up, so the focus never leaves the row sideways. */
internal fun apGuideKey(g: ApGuide, epg: List<EpgEntry>?, e: KeyEvent): Boolean {
    if (e.key != Key.DirectionLeft && e.key != Key.DirectionRight) return false
    if (e.type != KeyEventType.KeyDown) return true
    val list = LiveGridLogic.upcoming(epg.orEmpty(), g.now)
    LiveGridLogic.step(list, LiveGridLogic.pick(list, g.focusTime), if (e.key == Key.DirectionRight) 1 else -1, g.now)?.let { g.at = it }
    return true
}

/** OK in a guide row: a later show sets or deletes its reminder (true = handled); otherwise the row plays the channel. */
internal fun apGuideOk(ctx: Context, item: Item, epg: List<EpgEntry>?, g: ApGuide): Boolean {
    if (!g.remindOk) return false
    val list = LiveGridLogic.upcoming(epg.orEmpty(), g.now)
    val e = list.getOrNull(LiveGridLogic.pick(list, g.focusTime)) ?: return false
    if (!ReminderLogic.canRemind(e.start, System.currentTimeMillis() / 1000)) return false
    val on = Reminders.toggle(ctx, Reminder(item.id, item.title, e.title, e.start, e.end))
    if (on) Reminders.askPermission(ctx as? android.app.Activity)
    Toast.makeText(ctx, if (on) "Reminder set · ${Reminders.leadMin} min before" else "Reminder deleted", Toast.LENGTH_SHORT).show()
    return true
}

/** Square channel logo, or the first two letters of the name. */
@Composable
private fun ApLogo(logo: String?, title: String, size: Dp, radius: Dp, font: TextUnit) {
    Box(Modifier.size(size).clip(RoundedCornerShape(radius)).background(Color(0x1AFFFFFF)), contentAlignment = Alignment.Center) {
        if (logo != null) AsyncImage(logo, null, Modifier.fillMaxSize().padding(size / 8), contentScale = ContentScale.Fit)
        else Text(raw = true, text = title.take(2).uppercase(), color = Color.White, fontSize = font, fontWeight = FontWeight.ExtraBold, maxLines = 1)
    }
}

/**
 * One channel of the guide grid: number, logo and name, then its shows in the time window. The row is the focus target
 * ([modifier] carries focus, keys and OK); in the focused row the selected show is white.
 */
@Composable
internal fun ApGuideRow(item: Item, num: Int, epg: List<EpgEntry>?, focused: Boolean, g: ApGuide, modifier: Modifier) {
    Row(modifier.fillMaxWidth().height(ax(64)), verticalAlignment = Alignment.CenterVertically) {
        ApGuideCell(item, num, focused)
        Spacer(Modifier.width(ax(SHOWS_X - CELL_PX)))
        ApGuideShows(item.id, epg, focused, g, Modifier.width(ax(SHOWS_W)).fillMaxHeight())
    }
}

@Composable
private fun ApGuideCell(item: Item, num: Int, focused: Boolean) {
    Row(
        Modifier.width(ax(CELL_PX)).fillMaxHeight().clip(RoundedCornerShape(ax(16)))
            .background(if (focused) Color(0x2EFFFFFF) else Color(0x0AFFFFFF)).padding(horizontal = ax(14)),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ax(12))
    ) {
        Text(raw = true, text = if (num > 0) "$num" else "", color = Color(0x99FFFFFF), fontSize = axs(18), fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.width(ax(48)))
        ApLogo(item.logo, item.title, ax(40), ax(10), axs(14))
        Text(raw = true, text = item.title, color = if (focused) Color.White else Color(0xD9FFFFFF), fontSize = axs(21), fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (Library.isFav(item.id)) AppIcon(AIcon.Star, DS.Gold, size = ax(18))
    }
}

/** The shows of one row inside the window; without programme info one bar over the whole window. */
@Composable
private fun ApGuideShows(chId: String, epg: List<EpgEntry>?, focused: Boolean, g: ApGuide, modifier: Modifier) {
    val now = g.now
    val win = g.window
    val list = remember(epg, now) { LiveGridLogic.upcoming(epg.orEmpty(), now) }
    // Only the focused row reads the selection time: moving Left/Right does not recompose the other rows
    val sel = if (focused) LiveGridLogic.pick(list, g.focusTime) else -1
    val shape = RoundedCornerShape(ax(14))
    Box(modifier.clipToBounds()) {
        val shown = list.withIndex().filter { LiveGridLogic.visible(it.value, win) }
        if (shown.isEmpty()) Box(
            Modifier.fillMaxSize().padding(end = ax(8)).clip(shape).background(if (focused) Color.White else Color(0x0FFFFFFF)).padding(horizontal = ax(16)),
            contentAlignment = Alignment.CenterStart
        ) {
            // null = still loading: an empty bar instead of a text that changes a moment later
            if (epg != null) Text(raw = true, text = if (g.rec) "Recording" else "No programme info", color = if (focused) Color.Black else Color(0x80FFFFFF),
                fontSize = axs(20), fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
        for ((i, e) in shown) key(e.start) {
            val w = LiveGridLogic.lengthMin(e, win) * PX_PER_MIN - 8f
            val isSel = i == sel
            val fg = if (isSel) Color.Black else Color.White
            Box(
                Modifier.offset(x = ax(LiveGridLogic.leftMin(e, win) * PX_PER_MIN)).width(ax(w.coerceAtLeast(4f))).fillMaxHeight()
                    .zIndex(if (isSel) 1f else 0f)
                    .graphicsLayer { if (isSel) { scaleX = 1.03f; scaleY = 1.03f } }
                    .clip(shape)
                    .background(if (isSel) Color.White else if (e.start <= now) Color(0x29FFFFFF) else Color(0x14FFFFFF))
                    .padding(horizontal = ax(16), vertical = ax(8)),
                contentAlignment = Alignment.CenterStart
            ) {
                if (w >= 70f) Column(verticalArrangement = Arrangement.Center) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ax(8))) {
                        if (Reminders.isSet(chId, e.start)) AppIcon(AIcon.Bell, fg, size = ax(18))
                        Text(raw = true, text = e.title, color = fg, fontSize = axs(20), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(raw = true, text = hhmm(e.start) + " – " + hhmm(e.end), color = fg.copy(alpha = .65f), fontSize = axs(16), maxLines = 1)
                }
            }
        }
    }
}

/** Half-hour labels above the grid and the time of now in a red tag. */
@Composable
internal fun ApGuideTimes(g: ApGuide, modifier: Modifier) {
    val win = g.window
    val now = g.now
    Box(modifier) {
        LiveGridLogic.ticks(win).forEachIndexed { i, t ->
            val x = SHOWS_X + i * 30 * PX_PER_MIN
            // The last label ends at the window end instead of starting there
            Box(Modifier.align(Alignment.CenterStart).offset(x = ax(if (i < 4) x else x - 180f)).width(ax(180)), contentAlignment = if (i < 4) Alignment.CenterStart else Alignment.CenterEnd) {
                Text(raw = true, text = hhmm(t), color = Color(0x99FFFFFF), fontSize = axs(19), fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
        LiveGridLogic.nowMin(now, win)?.let { m ->
            Box(Modifier.align(Alignment.CenterStart).offset(x = ax(SHOWS_X + m * PX_PER_MIN - 60f)).width(ax(120)).zIndex(1f), contentAlignment = Alignment.Center) {
                Box(Modifier.clip(RoundedCornerShape(ax(6))).background(LIVE_RED).padding(horizontal = ax(8), vertical = ax(2))) {
                    Text(raw = true, text = hhmm(now), color = Color.White, fontSize = axs(15), fontWeight = FontWeight.ExtraBold, maxLines = 1)
                }
            }
        }
    }
}

/** Red "now" line over the rows; gone when the window has moved past now. */
@Composable
internal fun ApGuideNowLine(g: ApGuide, modifier: Modifier) {
    val m = LiveGridLogic.nowMin(g.now, g.window) ?: return
    Box(modifier) {
        Box(Modifier.offset(x = ax(SHOWS_X + m * PX_PER_MIN - 1.5f)).width(ax(3)).fillMaxHeight().background(LIVE_RED))
    }
}

/** Live picture of the focused channel with sound (only while the focus is in the guide), otherwise its logo. */
@Composable
internal fun ApLivePreview(ch: Item?, num: Int, preview: Boolean, live: Boolean, modifier: Modifier) {
    Box(modifier.clip(RoundedCornerShape(ax(26))).background(Color(0xFF151821))) {
        if (ch == null) return@Box
        if (preview) SecondStream(ch, split = false, audioOn = true, modifier = Modifier.fillMaxSize(), small = true, startDelayMs = 700L)
        else ch.logo?.let { AsyncImage(it, null, Modifier.align(Alignment.Center).size(ax(150)), contentScale = ContentScale.Fit) }
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(.4f).background(Brush.verticalGradient(listOf(Color.Transparent, Color(0x99000000)))))
        if (live) Box(Modifier.align(Alignment.TopStart).padding(ax(20)).clip(RoundedCornerShape(ax(8))).background(LIVE_RED).padding(horizontal = ax(12), vertical = ax(5))) {
            Text(raw = true, text = "LIVE", color = Color.White, fontSize = axs(17), fontWeight = FontWeight.ExtraBold, letterSpacing = axs(1), maxLines = 1)
        }
        if (preview) Box(Modifier.align(Alignment.TopEnd).padding(ax(20)).clip(RoundedCornerShape(ax(8))).background(Color(0x66000000)).padding(horizontal = ax(12), vertical = ax(5))) {
            Text(raw = true, text = "Preview · sound on", color = Color.White, fontSize = axs(17), fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
        Text(raw = true, text = (if (num > 0) "$num · " else "") + ch.title, color = Color.White, fontSize = axs(22), fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.align(Alignment.BottomStart).padding(start = ax(22), bottom = ax(18), end = ax(22)))
    }
}

/**
 * Next to the preview: the channel, then the selected show of the focused row (on now with progress and minutes left,
 * or later with its reminder), its description and what comes next. Without programme info: the channel and what OK does.
 * [compact] leaves out the description (room for the own-list buttons above).
 */
@Composable
internal fun ApLiveInfo(ch: Item?, num: Int, g: ApGuide, compact: Boolean, modifier: Modifier) {
    if (ch == null) return
    // A new state per channel: the previous channel's shows are never shown for this one
    val st = remember(ch.id) { mutableStateOf(Epg.peek(ch)) }
    LaunchedEffect(ch.id) { if (st.value == null) st.value = Epg.now(ch) }
    val now = g.now
    val list = remember(st.value, now) { LiveGridLogic.upcoming(st.value.orEmpty(), now) }
    val i = LiveGridLogic.pick(list, g.focusTime)
    val e = list.getOrNull(i)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(ax(12))) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ax(16))) {
            ApLogo(ch.logo, ch.title, ax(64), ax(16), axs(22))
            Column {
                Text(raw = true, text = ch.title, color = Color.White, fontSize = axs(22), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(raw = true, text = listOfNotNull(if (num > 0) "Channel $num" else null, ch.group.takeIf { it.isNotBlank() }).joinToString(" · "),
                    color = Color(0x99FFFFFF), fontSize = axs(18), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (e == null) {
            Text(raw = true, text = if (g.rec) "RECORDING" else "LIVE", color = if (g.rec) Color(0xFF64D2FF) else Color(0xFFFF453A), fontSize = axs(19),
                fontWeight = FontWeight.ExtraBold, letterSpacing = axs(1.5), maxLines = 1, modifier = Modifier.padding(top = ax(6)))
            Text(raw = true, text = if (g.rec) "Press OK to play the recording." else "No programme info for this channel. Press OK to watch full screen.",
                color = Color(0xC7FFFFFF), fontSize = axs(22), lineHeight = axs(32), maxLines = 2, overflow = TextOverflow.Ellipsis)
            return@Column
        }
        val isNow = e.start <= now
        val reminded = Reminders.isSet(ch.id, e.start)
        Text(raw = true, text = if (isNow) "ON NOW" else if (reminded) "REMINDER SET" else "LATER", color = if (isNow) Color(0xFFFF453A) else Color(0xFF64D2FF),
            fontSize = axs(19), fontWeight = FontWeight.ExtraBold, letterSpacing = axs(1.5), maxLines = 1, modifier = Modifier.padding(top = ax(6)))
        Text(raw = true, text = e.title, color = Color.White, fontSize = axs(46), fontWeight = FontWeight.Bold, letterSpacing = axs(-0.5), lineHeight = axs(50),
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ax(16))) {
            if (isNow) Box(Modifier.width(ax(360)).height(ax(6)).clip(RoundedCornerShape(50)).background(Color(0x38FFFFFF))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(LiveGridLogic.progress(e, now)).background(Color.White))
            }
            Text(raw = true, text = hhmm(e.start) + " – " + hhmm(e.end) + if (isNow) " · " + LiveGridLogic.minutesLeft(e, now) + " min left" else "",
                color = Color(0xBFFFFFFF), fontSize = axs(20), maxLines = 1)
        }
        val desc = e.desc.trim().ifEmpty { if (isNow) "On now. Press OK to watch full screen; the preview already plays with sound." else "" }
        if (!compact && desc.isNotEmpty()) Text(raw = true, text = desc, color = Color(0xC7FFFFFF), fontSize = axs(22), lineHeight = axs(32), maxLines = 2, overflow = TextOverflow.Ellipsis)
        val next = list.getOrNull(i + 1)
        Text(raw = true, color = Color(0x9EFFFFFF), fontSize = axs(20), maxLines = 1, overflow = TextOverflow.Ellipsis,
            text = when {
                !isNow && g.remindOk -> if (reminded) "OK · delete the reminder" else "OK · remind me ${Reminders.leadMin} min before it starts"
                next != null -> "Next · " + hhmm(next.start) + " · " + next.title
                else -> ""
            })
    }
}

/** Channel search in the tvOS look: what was typed, one row of keys, then Space, Delete (hold to clear) and 123. */
@Composable
internal fun ApLiveSearch(query: String, onQuery: (String) -> Unit, firstKey: FocusRequester, modifier: Modifier) {
    var digits by remember { mutableStateOf(false) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(ax(18))) {
        Text(raw = true, text = query.ifEmpty { "Search channels" }, color = if (query.isEmpty()) Color(0x66FFFFFF) else Color.White,
            fontSize = axs(44), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(horizontalArrangement = Arrangement.spacedBy(ax(4))) {
            (if (digits) "1234567890" else "ABCDEFGHIJKLMNOPQRSTUVWXYZ").forEachIndexed { i, c ->
                ApKey(c.toString(), Modifier.width(if (digits) ax(110) else ax(56)).then(if (i == 0) Modifier.focusRequester(firstKey) else Modifier)) {
                    onQuery((query + c.lowercaseChar()).take(40))
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ax(14))) {
            ApKey("Space", Modifier.width(ax(200))) { if (query.isNotEmpty() && !query.endsWith(" ")) onQuery("$query ") }
            ApKey("Delete", Modifier.width(ax(200)).favKeys { onQuery("") }) { onQuery(query.dropLast(1)) }
            ApKey(if (digits) "ABC" else "123", Modifier.width(ax(130))) { digits = !digits }
            Text(raw = true, text = "Hold Delete to clear", color = Color(0x80FFFFFF), fontSize = axs(19), modifier = Modifier.padding(start = ax(10)))
        }
    }
}
