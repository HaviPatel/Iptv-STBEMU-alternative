package com.ipvio.stream

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Apple-style settings (prototype Settings.dc.html): six plain sections for everyday use. "Advanced" (behind the
 * parental PIN when one is set) opens the complete classic settings, so nothing is lost. Every row uses the
 * existing stores (profiles, movie languages, subtitles, parental controls, updates).
 */
@Composable
internal fun AppleSettings(tab: Int, onAdd: () -> Unit, reload: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    SideEffect { NavState.tab = tab; ContentFocus.tab = tab }
    // The profile circle opens the Profiles section here; any other page request opens the classic settings at that page
    var sec by remember { mutableIntStateOf(0) }
    var classic by remember { mutableStateOf(SettingsNav.openPage >= 0 && SettingsNav.openPage != SettingsNav.PROFILES) }
    LaunchedEffect(SettingsNav.openPage) {
        val p = SettingsNav.openPage
        if (p == SettingsNav.PROFILES && !classic) { SettingsNav.openPage = -1; sec = 0 }
        else if (p >= 0) classic = true
    }
    var unlocked by remember { mutableStateOf(false) }
    var toast by remember { mutableStateOf("") }
    LaunchedEffect(toast) { if (toast.isNotEmpty()) { delay(3500); toast = "" } }
    LaunchedEffect(sec) { toast = "" }

    if (classic) {
        BackHandler { classic = false }
        Box(Modifier.fillMaxSize().background(ApBg)) {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = ax(96), end = ax(96), top = ax(26), bottom = ax(80))) {
                item { SettingsHub(onAdd, reload) }
            }
        }
        return
    }

    val sections = listOf("Profiles", "Language", "Subtitles", "Parental controls", "Updates", "Mom's phone", "Advanced")   // T-091: Mom's phone
    val secReqs = remember { List(sections.size) { if (it == 0) ContentFocus.req else FocusRequester() } }
    LaunchedEffect(Unit) {
        if (LastFocus.pending != null) return@LaunchedEffect
        AppNav.focusTab = -1
        repeat(10) { delay(90); if (runCatching { secReqs[sec].requestFocus() }.getOrDefault(false)) return@LaunchedEffect }
    }
    val all = PlaylistStore.channels

    // tvOS look (prototype Settings): a big coloured icon for the section in focus above the list
    val secIcons = listOf(AIcon.Person, AIcon.Globe, AIcon.Lists, AIcon.Lock, AIcon.Download, AIcon.Phone, AIcon.Gear)
    val secColors = listOf(
        Color(0xFF9F7AEA) to Color(0xFF5A3FD1), Color(0xFF3AA0FF) to Color(0xFF1456C4), Color(0xFF1FC8B0) to Color(0xFF0B7B78),
        Color(0xFFFF9F2E) to Color(0xFFD4520C), Color(0xFF34D27A) to Color(0xFF0E8A45), Color(0xFFFF6B8B) to Color(0xFFC2245A), Color(0xFF9AA0AB) to Color(0xFF4B505B)
    )
    Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color(0xFF1D2236), Color(0xFF0B0D16), Color(0xFF05060B)), radius = 2000f, center = androidx.compose.ui.geometry.Offset(480f, 320f)))) {
        Row(Modifier.fillMaxSize().padding(start = ax(96), end = ax(96), top = ax(26)), horizontalArrangement = Arrangement.spacedBy(ax(104))) {
            Column(Modifier.width(ax(420)), verticalArrangement = Arrangement.spacedBy(ax(8))) {
                Box(
                    Modifier.padding(start = ax(20), bottom = ax(24)).size(ax(150)).clip(RoundedCornerShape(ax(36)))
                        .background(Brush.linearGradient(listOf(secColors[sec].first, secColors[sec].second))),
                    contentAlignment = Alignment.Center
                ) { AppIcon(secIcons[sec], Color.White, size = ax(72)) }
                sections.forEachIndexed { i, s ->
                    val mark = if (i == sections.lastIndex) (if (Parental.pinSet && !unlocked) "PIN" else "›") else "›"
                    ApSection(s, mark, i == sec, Modifier.focusRequester(secReqs[i])) { sec = i }
                }
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(bottom = ax(80))) {
                Text(raw = true, text = sections[sec], color = Color.White, fontSize = axs(38), fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = ax(28)))
                when (sec) {
                    0 -> ApGroup {
                        Profiles.init(ctx)
                        Profiles.list.forEach { p ->
                            val active = p.id == Profiles.active
                            ApRowAction(Profiles.displayName(p), if (active) "In use on this TV" else "Own history, recommendations and My list",
                                if (active) "In use" else "Switch", enabled = !active) { Profiles.switchTo(ctx, p.id) }
                        }
                        if (Profiles.list.size < Profiles.MAX) ApRowAction("Add a profile", "Own history, recommendations and My list", "Add") {
                            if (Profiles.add(ctx)) toast = "New profile added" else toast = "No more profiles possible"
                        }
                        ApRowAction("Names, PIN per profile", "Rename or remove profiles", "Open") { classic = true; SettingsNav.openPage = SettingsNav.PROFILES }
                    }
                    1 -> ApGroup {
                        val langs = remember(all.size) { movieLangs(all) }
                        var cur by remember { mutableStateOf(LangPref.saved(ctx)) }
                        val first = cur.getOrNull(0)
                        val second = cur.getOrNull(1)
                        ApRowValue("Movie language", "Plays this version when a movie has several", first?.let { LangVersionsLogic.langName(it) } ?: "Automatic") {
                            val opts = listOf<String?>(null) + langs
                            val next = opts[(opts.indexOf(first) + 1) % opts.size]
                            cur = if (next == null) emptyList() else listOfNotNull(next, second?.takeIf { it != next })
                            LangPref.set(ctx, cur)
                        }
                        if (first != null) ApRowValue("If that is missing", "Second choice", second?.let { LangVersionsLogic.langName(it) } ?: "Any") {
                            val opts = listOf<String?>(null) + langs.filter { it != first }
                            val next = opts[(opts.indexOf(second) + 1) % opts.size]
                            cur = listOfNotNull(first, next)
                            LangPref.set(ctx, cur)
                        }
                        ApRowAction("Menus", "Language of the app itself", "Open") { SettingsNav.openPage = 1; classic = true }
                    }
                    2 -> ApGroup {
                        var mode by remember { mutableIntStateOf(AppSettings.subMode) }
                        ApRowToggle("Show subtitles", "When the movie has them", mode != TrackLogic.SUB_OFF) { on ->
                            mode = if (on) TrackLogic.SUB_ALWAYS else TrackLogic.SUB_OFF
                            AppSettings.setTrackExtra(ctx, AppSettings.audioLang2, mode, AppSettings.ccPref)
                        }
                        var size by remember { mutableIntStateOf(AppSettings.subSize) }
                        ApRowValue("Text size", "Easier to read from the sofa", listOf("Small", "Normal", "Large", "Extra large", "Huge").getOrElse(size) { "Normal" }) {
                            size = (size + 1) % SubStyle.SIZES.size
                            AppSettings.setSub(ctx, size, AppSettings.subColor, AppSettings.subBg, AppSettings.subEdge)
                        }
                        var sl by remember { mutableStateOf(AppSettings.subLang) }
                        val subOpts = listOf("", "en", "hi", "ta", "te", "ml", "kn", "pa", "ur", "bn", "mr", "gu")
                        ApRowValue("Subtitle language", "Used when subtitles are on", if (sl.isEmpty()) "Same as the app" else LangVersionsLogic.langName(sl)) {
                            sl = subOpts[(subOpts.indexOf(sl).coerceAtLeast(0) + 1) % subOpts.size]
                            AppSettings.setLangs(ctx, AppSettings.audioLang, sl)
                        }
                        ApRowAction("Subtitle style and audio", "Colours, background, audio languages", "Open") { SettingsNav.openPage = 6; classic = true }
                    }
                    3 -> ApGroup {
                        Parental.init(ctx)
                        ApRowAction("PIN", "Asked for adult content and advanced settings", if (Parental.pinSet) "Change" else "Set") { SettingsNav.openPage = 12; classic = true }
                        ApRowToggle("Hide adult categories", "Anything named XXX, 18+ and similar", Parental.hideAdult) { Parental.setHide(ctx, it) }
                    }
                    4 -> ApGroup {
                        var auto by remember { mutableStateOf(AppUpdate.auto(ctx)) }
                        var busy by remember { mutableStateOf(false) }
                        ApRowValue("Version", "Your own build", AppUpdate.currentName(ctx)) { }
                        ApRowAction("Check for updates", "Also checked when the app starts", if (busy) "Checking…" else "Check now") {
                            if (busy) return@ApRowAction
                            busy = true
                            scope.launch {
                                AppUpdate.check(ctx)
                                    .onSuccess { r -> if (r == null) toast = "You have the latest version" else { toast = "New version ${r.name} found"; AppUpdate.promptDismissed = false } }
                                    .onFailure { toast = "Could not check: " + (it.message ?: "no connection") }
                                busy = false
                            }
                        }
                        ApRowToggle("Check automatically", "Looks for a new version when the app starts", auto) { auto = it; AppUpdate.setAuto(ctx, it) }
                    }
                    5 -> ApMomPhone { toast = it }
                    else -> if (Parental.pinSet && !unlocked) ApPinPad(onOk = { pin ->
                        if (Parental.verify(ctx, pin)) { unlocked = true; true } else { toast = Parental.pinError().ifBlank { "Wrong PIN" }; false }
                    }) else ApGroup {
                        ApRowAction("Playlist", "Portal address, MAC address, device IDs", "Open") { SettingsNav.openPage = 9; classic = true }
                        ApRowAction("Reload playlist", "Fetches the categories again", "Reload") { reload(); toast = "Reloading in the background" }
                        ApRowAction("TMDB key", "Banners, genres, recommendations", "Open") { SettingsNav.openPage = 11; classic = true }
                        ApRowAction("Player and buffer", "Seeking, intro, quality, broken links", "Open") { SettingsNav.openPage = 5; classic = true }
                        ApRowAction("Diagnostics", "Why something did not play", "Open") { SettingsNav.openPage = 14; classic = true }
                        ApRowToggle("Apple-style look", "Off = the classic IPVIO screens", General.appleHome) { General.setAppleHome(ctx, it) }
                        ApRowAction("All settings", "Everything the app can do", "Open") { classic = true }
                    }
                }
                if (toast.isNotEmpty()) Box(Modifier.padding(top = ax(24)).clip(RoundedCornerShape(50)).background(Color(0xFF1D9E75)).padding(horizontal = ax(24), vertical = ax(14))) {
                    Text(raw = true, text = toast, color = Color.White, fontSize = axs(21), fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

/** Languages of the movies in the playlist, most common first (for the movie language choice). */
internal fun movieLangs(all: List<Item>): List<String> {
    val n = HashMap<String, Int>()
    for (x in all) if (x.kind == Kind.MOVIE) { val l = x.lang ?: continue; if (l != LangTagLogic.UNKNOWN) n[l] = (n[l] ?: 0) + 1 }
    return n.entries.sortedByDescending { it.value }.map { it.key }.take(12)
}

@Composable
private fun ApSection(label: String, mark: String, selected: Boolean, modifier: Modifier, onPick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    Row(
        modifier.fillMaxWidth().clip(RoundedCornerShape(ax(16)))
            .background(if (f) Color.White else if (selected) Color(0x24FFFFFF) else Color.Transparent)
            .onFocusChanged { f = it.isFocused; if (it.isFocused) onPick() }
            .clickable(onClick = onPick)
            .padding(horizontal = ax(22), vertical = ax(20)),
        horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
    ) {
        val fg = if (f) Color.Black else if (selected) Color.White else Color(0xD1FFFFFF)
        Text(raw = true, text = label, color = fg, fontSize = axs(26), fontWeight = FontWeight.Medium, maxLines = 1)
        Text(raw = true, text = mark, color = fg.copy(alpha = .6f), fontSize = axs(if (mark == "›") 26 else 18), fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/**
 * T-091: pair Mom's phone with this TV (QR code), see who is watching, unpair. On the phone: the paired TV and unpair.
 */
@Composable
private fun ApMomPhone(say: (String) -> Unit) {
    val ctx = LocalContext.current
    @Suppress("UNUSED_VARIABLE") val t = HandoffUi.tick
    var code by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf(false) }
    LaunchedEffect(confirm) { if (confirm) { delay(5_000); confirm = false } }
    // The code is valid for a few minutes; the TV pairs by itself when the phone scans it
    LaunchedEffect(code, HandoffUi.tick) {
        if (code == null) return@LaunchedEffect
        if (Handoff.isTv) { code = null; say("Mom's phone is paired"); return@LaunchedEffect }
        val left = Handoff.pairUntil - System.currentTimeMillis()
        if (left <= 0L) { Handoff.cancelPairing(); code = null; say("The code expired. Show a new one."); return@LaunchedEffect }
        delay(left); if (!Handoff.isTv) { Handoff.cancelPairing(); code = null; say("The code expired. Show a new one.") }
    }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { if (!Handoff.paired) Handoff.cancelPairing() } }
    val where = if (Handoff.holdsKey) (if (Handoff.isTv) "This TV" else "This phone") else (if (Handoff.isTv) "Mom's phone" else "The TV")
    val unpair: () -> Unit = {
        if (!confirm) confirm = true
        else {
            confirm = false
            val wasPhone = Handoff.isPhone
            Handoff.unpair(ctx)
            if (wasPhone) Profiles.restart(ctx) else say("Unpaired. The phone can no longer use the login.")
        }
    }
    val c = code
    when {
        Handoff.isPhone -> ApGroup {
            ApRowValue("Paired TV", "This phone takes turns with it", Handoff.peerName.ifBlank { "TV" }) { }
            ApRowValue("Watching on", "Only one of them uses the login at a time", where) { }
            ApRowAction(if (confirm) "Press again to unpair" else "Unpair", "Removes the copied login and lists from this phone", "Unpair", onClick = unpair)
        }
        c != null -> Column(verticalArrangement = Arrangement.spacedBy(ax(22))) {
            Row(horizontalArrangement = Arrangement.spacedBy(ax(40)), verticalAlignment = Alignment.CenterVertically) {
                QrImage(c, ax(320))
                Column(verticalArrangement = Arrangement.spacedBy(ax(14))) {
                    listOf(
                        "1. Open the camera on Mom's phone and point it at the code.",
                        "2. Tap the link that appears. Install IPVIO Stream there if the phone does not have it yet.",
                        "3. Tap Open IPVIO Stream. The phone copies the login and the lists from this TV."
                    ).forEach { Text(raw = true, text = it, color = Color.White, fontSize = axs(24)) }
                }
            }
            Text(raw = true, color = Color(0x8CFFFFFF), fontSize = axs(20),
                text = "The phone and the TV must be on the same home Wi-Fi, not a guest network. If the phone can't reach the TV, the router may keep devices apart (AP or client isolation): turn that off. Tip: reserve this TV's address in the router so the phone finds it faster.")
            ApGroup { ApRowAction("Cancel", "The code stops working", "Cancel") { Handoff.cancelPairing(); code = null } }
        }
        Handoff.isTv -> ApGroup {
            ApRowValue("Paired phone", "Takes turns with this TV on your home Wi-Fi", Handoff.peerName.ifBlank { "Phone" }) { }
            ApRowValue("Watching on", "Only one of them uses the login at a time", where) { }
            ApRowAction(if (confirm) "Press again to unpair" else "Unpair", "The phone can no longer use the login", "Unpair", onClick = unpair)
        }
        else -> ApGroup {
            ApRowAction("Pair Mom's phone", "Show a code to scan with the phone's camera", "Pair") {
                if (PlaylistStore.allUrls(ctx).none { StalkerLogic.isSource(it) }) say("Add the portal login on this TV first")
                else code = Handoff.startPairing(ctx) ?: run { say("Connect the TV to your home Wi-Fi first"); null }
            }
        }
    }
}

/** Rounded group of rows (like the grouped lists on Apple TV). */
@Composable
private fun ApGroup(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(ax(24))).background(Color(0x0FFFFFFF))) { content() }
}

@Composable
private fun ApRowFrame(label: String, desc: String, onClick: (() -> Unit)?, trailing: @Composable (Boolean) -> Unit) {
    var f by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().heightIn(min = ax(108))
            .background(if (f) Color(0x1FFFFFFF) else Color.Transparent)
            .then(if (onClick != null) Modifier.onFocusChanged { f = it.isFocused }.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = ax(32), vertical = ax(18)),
        horizontalArrangement = Arrangement.spacedBy(ax(30)), verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ax(6))) {
            Text(raw = true, text = label, color = Color.White, fontSize = axs(27), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(raw = true, text = desc, color = Color(0x8CFFFFFF), fontSize = axs(20), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        trailing(f)
    }
    Box(Modifier.fillMaxWidth().height(ax(1)).background(Color(0x12FFFFFF)))
}

@Composable
private fun ApRowToggle(label: String, desc: String, on: Boolean, onChange: (Boolean) -> Unit) {
    ApRowFrame(label, desc, { onChange(!on) }) {
        Box(
            Modifier.width(ax(84)).height(ax(48)).clip(RoundedCornerShape(50)).background(if (on) Color(0xFF30D158) else Color(0x40FFFFFF)).padding(ax(4)),
            contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart
        ) { Box(Modifier.size(ax(40)).clip(CircleShape).background(Color.White)) }
    }
}

@Composable
private fun ApRowValue(label: String, desc: String, value: String, onCycle: () -> Unit) {
    ApRowFrame(label, desc, onCycle) { f ->
        Box(Modifier.clip(RoundedCornerShape(ax(12))).background(if (f) Color.White else Color(0x1AFFFFFF)).padding(horizontal = ax(22), vertical = ax(12))) {
            Text(raw = true, text = "$value ›", color = if (f) Color.Black else Color.White, fontSize = axs(24), fontWeight = FontWeight.Medium, maxLines = 1)
        }
    }
}

@Composable
private fun ApRowAction(label: String, desc: String, action: String, enabled: Boolean = true, onClick: () -> Unit) {
    ApRowFrame(label, desc, if (enabled) onClick else null) { f ->
        Box(Modifier.clip(RoundedCornerShape(ax(14))).background(if (!enabled) Color(0x1AFFFFFF) else if (f) Color.White else Color(0xE6FFFFFF)).padding(horizontal = ax(28), vertical = ax(16))) {
            Text(raw = true, text = action, color = if (enabled) Color.Black else Color(0x99FFFFFF), fontSize = axs(22), fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

/** Four-digit PIN pad for the advanced settings. [onOk] returns false when the PIN is wrong (the dots clear). */
@Composable
private fun ApPinPad(onOk: (String) -> Boolean) {
    var pin by remember { mutableStateOf("") }
    val first = remember { FocusRequester() }
    Column(verticalArrangement = Arrangement.spacedBy(ax(28))) {
        Text(raw = true, text = "These are technical settings for setting up the app. Enter the PIN to open them.", color = Color(0xBFFFFFFF), fontSize = axs(26), lineHeight = axs(38),
            modifier = Modifier.width(ax(820)))
        Row(horizontalArrangement = Arrangement.spacedBy(ax(18))) {
            repeat(4) { i ->
                Box(Modifier.size(ax(26)).clip(CircleShape).background(if (i < pin.length) Color.White else Color.Transparent)
                    .then(Modifier.padding(ax(2))).background(if (i < pin.length) Color.White else Color(0x33FFFFFF), CircleShape))
            }
        }
        Column(Modifier.width(ax(560)), verticalArrangement = Arrangement.spacedBy(ax(12))) {
            "1234567890".chunked(5).forEachIndexed { r, row ->
                Row(horizontalArrangement = Arrangement.spacedBy(ax(12))) {
                    row.forEachIndexed { c, d ->
                        var f by remember { mutableStateOf(false) }
                        Box(
                            Modifier.width(ax(102)).height(ax(84)).clip(RoundedCornerShape(ax(16)))
                                .background(if (f) Color.White else Color(0x1AFFFFFF))
                                .then(if (r == 0 && c == 0) Modifier.focusRequester(first) else Modifier)
                                .onFocusChanged { f = it.isFocused }
                                .clickable {
                                    val p = (pin + d).take(4)
                                    pin = if (p.length == 4) { if (onOk(p)) "" else "" } else p
                                },
                            contentAlignment = Alignment.Center
                        ) { Text(raw = true, text = d.toString(), color = if (f) Color.Black else Color.White, fontSize = axs(32), fontWeight = FontWeight.SemiBold) }
                    }
                }
            }
        }
    }
}
