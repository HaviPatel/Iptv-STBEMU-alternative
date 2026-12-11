package com.ipvio.stream

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference

/** Control Center (tvOS look): opened with the menu button or the profile circle in the top bar. */
object ControlCenter {
    var open by mutableStateOf(false)
}

/** Sleep timer of the Control Center: closes the app when the time is up (the TV's own sleep then takes over). */
object SleepTimer {
    val OPTIONS = listOf(0, 15, 30, 60, 90)
    var minutes by mutableIntStateOf(0)
        private set
    var endAt by mutableLongStateOf(0L)
        private set
    private var job: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun next(act: Activity?) = set(act, OPTIONS[(OPTIONS.indexOf(minutes) + 1) % OPTIONS.size])

    fun set(act: Activity?, m: Int) {
        job?.cancel()
        if (m <= 0 || act == null) { minutes = 0; endAt = 0L; return }
        minutes = m
        endAt = System.currentTimeMillis() + m * 60_000L
        val ref = WeakReference(act)
        job = scope.launch {
            delay(m * 60_000L)
            minutes = 0; endAt = 0L
            ref.get()?.finishAffinity()
        }
    }

    fun label(now: Long): String = if (minutes == 0) "Off" else ((endAt - now) / 60_000L).coerceAtLeast(1).let { "$it min left" }
}

private fun activityOf(c: android.content.Context): Activity? =
    generateSequence(c) { (it as? android.content.ContextWrapper)?.baseContext }.filterIsInstance<Activity>().firstOrNull()

/** The Control Center panel at the right (prototype Control): time, profiles and quick settings. */
@Composable
fun ControlCenterPanel(all: List<Item>, onTab: (Int) -> Unit) {
    val ctx = LocalContext.current
    val first = remember { FocusRequester() }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(10_000); now = System.currentTimeMillis() } }
    LaunchedEffect(Unit) { repeat(12) { delay(60); if (runCatching { first.requestFocus() }.getOrDefault(false)) return@LaunchedEffect } }
    BackHandler { ControlCenter.open = false }
    fun close() { ControlCenter.open = false }

    Box(
        Modifier.fillMaxSize().background(Brush.horizontalGradient(0.35f to Color(0x33000000), 1f to Color(0xB3000000)))
    ) {
        val shape = RoundedCornerShape(ax(48))
        Column(
            Modifier.align(Alignment.TopEnd).padding(ax(56)).width(ax(640)).fillMaxHeight()
                .clip(shape).background(Color(0xF0222631)).border(1.dp, Color(0x2EFFFFFF), shape)
                .focusProperties { exitTo { FocusRequester.Cancel } }.focusGroup()
                .verticalScroll(rememberScrollState())
                .padding(ax(40)),
            verticalArrangement = Arrangement.spacedBy(ax(30))
        ) {
            // Time and date
            Column(verticalArrangement = Arrangement.spacedBy(ax(8))) {
                val d = java.util.Date(now)
                Text(raw = true, text = java.text.SimpleDateFormat("h:mm a", java.util.Locale.US).format(d), color = Color.White, fontSize = axs(60), fontWeight = FontWeight.Bold, letterSpacing = (-1.5).sp)
                Text(raw = true, text = java.text.SimpleDateFormat("EEEE, MMMM d", java.util.Locale.US).format(d), color = Color(0xB3FFFFFF), fontSize = axs(22))
            }
            // Profiles: OK switches (the app restarts into the other profile)
            if (Profiles.list.size > 1) Column(verticalArrangement = Arrangement.spacedBy(ax(16))) {
                CcLabel("Profile")
                Row(horizontalArrangement = Arrangement.spacedBy(ax(26))) {
                    Profiles.list.forEachIndexed { i, p ->
                        var f by remember { mutableStateOf(false) }
                        Column(Modifier.width(ax(112)), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(ax(10))) {
                            Box(Modifier.size(ax(104)), contentAlignment = Alignment.Center) {
                                Box(
                                    Modifier.size(ax(96)).tvLift(f, CircleShape, 1.12f).background(profileBrush(p.id))
                                        .then(if (i == 0) Modifier.focusRequester(first) else Modifier)
                                        .onFocusChanged { f = it.isFocused }
                                        .clickable { if (p.id != Profiles.active) Profiles.switchTo(ctx, p.id) else close() },
                                    contentAlignment = Alignment.Center
                                ) { Text(raw = true, text = Profiles.displayName(p).take(1).uppercase(), color = Color.White, fontSize = axs(42), fontWeight = FontWeight.Bold) }
                                if (p.id == Profiles.active) Box(
                                    Modifier.align(Alignment.BottomEnd).size(ax(32)).clip(CircleShape).background(Color.White),
                                    contentAlignment = Alignment.Center
                                ) { AppIcon(AIcon.Check, Color.Black, size = ax(18)) }
                            }
                            Text(raw = true, text = Profiles.displayName(p), color = if (f) Color.White else Color(0xD9FFFFFF), fontSize = axs(20), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(ax(10))) {
                val single = Profiles.list.size <= 1
                // Refresh lists: downloads movies, series and channels from the provider again
                val rs = ListRefresh.state
                val rv = when (rs) { is ListRefresh.Done -> "Done"; is ListRefresh.Failed -> "Failed"; ListRefresh.Running -> "Refreshing…"; else -> "" }
                CcRow("Refresh lists", rv, AIcon.Refresh, if (single) Modifier.focusRequester(first) else Modifier, spin = ListRefresh.running) { ListRefresh.start(ctx) }
                CcRow("Sleep timer", SleepTimer.label(now), AIcon.History) { SleepTimer.next(activityOf(ctx)) }
                var subOn by remember { mutableStateOf(AppSettings.subMode != TrackLogic.SUB_OFF) }
                CcRow("Subtitles", "", AIcon.Lists, toggle = subOn) {
                    subOn = !subOn
                    AppSettings.setTrackExtra(ctx, AppSettings.audioLang2, if (subOn) TrackLogic.SUB_ALWAYS else TrackLogic.SUB_OFF, AppSettings.ccPref)
                }
                val langs = remember(all.size) { movieLangs(all) }
                var cur by remember { mutableStateOf(LangPref.saved(ctx)) }
                val firstLang = cur.getOrNull(0)
                CcRow("Movie language", firstLang?.let { LangVersionsLogic.langName(it) } ?: "Automatic", AIcon.Globe) {
                    val opts = listOf<String?>(null) + langs
                    val next = opts[(opts.indexOf(firstLang) + 1) % opts.size]
                    cur = if (next == null) emptyList() else listOfNotNull(next, cur.getOrNull(1)?.takeIf { it != next })
                    LangPref.set(ctx, cur)
                }
                Parental.init(ctx)
                var hide by remember { mutableStateOf(Parental.hideAdult) }
                CcRow("Kids lock", "", AIcon.Lock, toggle = hide) {
                    if (hide && Parental.pinSet) {
                        // Turning it off needs the PIN: that check lives in Settings
                        android.widget.Toast.makeText(ctx, "Turn it off in Settings › Parental (PIN)", android.widget.Toast.LENGTH_SHORT).show()
                    } else { hide = !hide; Parental.setHide(ctx, hide) }
                }
                CcRow("Search", "", AIcon.Up, icon2 = MenuLogic.SEARCH) { close(); onTab(MenuLogic.SEARCH) }
                CcRow("Settings", "", AIcon.Gear) { close(); onTab(MenuLogic.SETTINGS) }
            }
        }
    }
}

@Composable
private fun CcLabel(text: String) {
    Text(raw = true, text = text.uppercase(), color = Color(0x99FFFFFF), fontSize = axs(20), fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
}

/** One row of the Control Center: round icon, label, value or switch; white when focused. */
@Composable
private fun CcRow(
    label: String, value: String, icon: AIcon, modifier: Modifier = Modifier,
    toggle: Boolean? = null, spin: Boolean = false, icon2: Int? = null, onClick: () -> Unit
) {
    var f by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(ax(26))
    val ink = if (f) Color.Black else Color.White
    Row(
        modifier.fillMaxWidth().height(ax(74)).clip(shape).background(if (f) Color.White else Color(0x14FFFFFF))
            .onFocusChanged { f = it.isFocused }.clickable(onClick = onClick).padding(horizontal = ax(22)),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ax(18))
    ) {
        Box(Modifier.size(ax(48)).clip(CircleShape).background(if (f) Color(0x14000000) else Color(0x1FFFFFFF)), contentAlignment = Alignment.Center) {
            when {
                spin -> RefreshGlyph(ink, ax(24))
                icon2 != null -> MenuIcon(icon2, ink, Modifier.size(ax(24)))
                else -> AppIcon(icon, ink, size = ax(24))
            }
        }
        Text(raw = true, text = label, color = ink, fontSize = axs(26), fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f))
        if (value.isNotEmpty()) Text(raw = true, text = value, color = ink.copy(alpha = .7f), fontSize = axs(22), fontWeight = FontWeight.Medium, maxLines = 1)
        if (toggle != null) Box(
            Modifier.width(ax(64)).height(ax(38)).clip(RoundedCornerShape(50))
                .background(if (toggle) Color(0xFF34C759) else if (f) Color(0x33000000) else Color(0x33FFFFFF)).padding(ax(3)),
            contentAlignment = if (toggle) Alignment.CenterEnd else Alignment.CenterStart
        ) { Box(Modifier.size(ax(32)).clip(CircleShape).background(Color.White)) }
    }
}
