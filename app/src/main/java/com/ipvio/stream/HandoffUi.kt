package com.ipvio.stream

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** T-091: Compose side of the phone/TV handoff (see [Handoff]). */
object HandoffUi {
    /** Bumped on every handoff change, so screens that read it recompose. */
    var tick by mutableIntStateOf(0)

    /** Phone: the app was opened by the pairing link of the TV's QR code. */
    var link by mutableStateOf<String?>(null)

    fun attach() { Handoff.onChange = { tick++ } }
}

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

/**
 * Above every screen: the lock card on the paired device that does not hold the login ("Watch on TV" / "Watch on phone"),
 * the home Wi-Fi card on the phone, and the pairing card while the phone pairs from the QR link.
 */
@Composable
fun HandoffHost() {
    val ctx = LocalContext.current
    @Suppress("UNUSED_VARIABLE") val t = HandoffUi.tick
    val link = HandoffUi.link
    when {
        link != null -> PairingCard(link)
        !Handoff.paired -> Unit
        Handoff.isPhone && !Handoff.localNetworkAllowed(ctx) -> NearbyCard()
        !Handoff.holdsKey -> LockCard()
        Handoff.isPhone && !Handoff.wifiOk -> HandoffCard(
            title = "Connect to your home Wi-Fi",
            text = "The phone plays only on the same Wi-Fi as the TV. Mobile data and other Wi-Fi networks are not used.",
            button = "Open Wi-Fi settings",
            busy = false, message = null
        ) { runCatching { ctx.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
    }
}

@Composable
private fun LockCard() {
    val tv = Handoff.isTv
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val other = Handoff.peerName.takeIf { it.isNotBlank() }
    HandoffCard(
        title = if (tv) "Playing on Mom's phone" else "Playing on the TV",
        text = if (busy) (if (tv) "Stopping the phone first. Nothing plays on two devices at once." else "Stopping the TV first. Nothing plays on two devices at once.")
        else if (tv) "The TV stays off the provider while the phone is watching." + (other?.let { " ($it)" } ?: "")
        else "Press the button to watch here. The TV stops first, then the phone continues where it left off.",
        button = if (tv) "Watch on TV" else "Watch on phone",
        busy = busy, message = message
    ) {
        if (busy) return@HandoffCard
        busy = true; message = null
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { Handoff.takeHere() }.getOrElse { "Switching failed. Try again." } }
            busy = false
            message = r.ifEmpty { null }
        }
    }
}

@Composable
private fun PairingCard(link: String) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember(link) { mutableStateOf(true) }
    var message by remember(link) { mutableStateOf<String?>(null) }
    var round by remember(link) { mutableIntStateOf(0) }
    var asked by remember(link) { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { round++ }
    LaunchedEffect(link, round) {
        busy = true; message = null
        // Android 17+: the TV can only be reached once "Nearby devices" is allowed; ask once, then show why it failed
        if (!Handoff.localNetworkAllowed(ctx)) {
            if (!asked) { asked = true; runCatching { ask.launch(HandoffLogic.LOCAL_NETWORK_PERMISSION) }.onSuccess { return@LaunchedEffect } }
            busy = false; message = Handoff.LOCAL_NETWORK_TEXT + " If no question appears, allow it in the app settings."
            return@LaunchedEffect
        }
        val r = withContext(Dispatchers.IO) { runCatching { Handoff.pairWith(ctx.applicationContext, link) }.getOrElse { "Pairing failed. Try again." } }
        if (r.isEmpty()) {
            HandoffUi.link = null
            // Start again with the copied login and lists
            Profiles.restart(ctx)
        } else { busy = false; message = r }
    }
    HandoffCard(
        title = if (busy) "Pairing with the TV…" else "Pairing didn't work",
        text = if (busy) "Copying the login and the lists from the TV. This takes a few seconds." else "Check that the TV still shows the code, then try again.",
        button = if (busy) "Please wait…" else "Try again",
        busy = false, message = message,
        second = if (busy) null else "Cancel",
        onSecond = { HandoffUi.link = null }
    ) {
        if (busy) return@HandoffCard
        if (!Handoff.localNetworkAllowed(ctx) && asked) openAppSettings(ctx)
        scope.launch { round++ }
    }
}

/** Phone: paired, but "Nearby devices" was turned off later; without it the phone can't reach the TV. */
@Composable
private fun NearbyCard() {
    val ctx = LocalContext.current
    var asked by remember { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { HandoffUi.tick++ }
    // Coming back from the app settings: close the card as soon as it is allowed
    LaunchedEffect(Unit) { while (!Handoff.localNetworkAllowed(ctx)) delay(1_000); HandoffUi.tick++ }
    HandoffCard(
        title = "Allow Nearby devices",
        text = "The phone needs \"Nearby devices\" to reach the TV on your home Wi-Fi.",
        button = if (asked) "Open app settings" else "Allow",
        busy = false, message = null
    ) {
        if (!asked) { asked = true; runCatching { ask.launch(HandoffLogic.LOCAL_NETWORK_PERMISSION) }.onFailure { openAppSettings(ctx) } }
        else openAppSettings(ctx)
    }
}

private fun openAppSettings(ctx: Context) {
    runCatching {
        ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

/** Full-screen card that takes all input; Back sends the app to the background instead of reaching the screen below. */
@Composable
private fun HandoffCard(
    title: String, text: String, button: String, busy: Boolean, message: String?,
    second: String? = null, onSecond: () -> Unit = {}, onClick: () -> Unit
) {
    val ctx = LocalContext.current
    val first = remember { FocusRequester() }
    BackHandler { ctx.activity()?.moveTaskToBack(true) }
    // The screen below may ask for focus (rows, player); keep it on the card
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(150)
        while (true) { if (!focused) runCatching { first.requestFocus() }; delay(800) }
    }
    val swallow = remember { MutableInteractionSource() }
    Box(
        Modifier.fillMaxSize().background(Color(0xF205070C)).focusProperties { canFocus = false }.clickable(interactionSource = swallow, indication = null) {},
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier.widthIn(max = ax(900)).clip(RoundedCornerShape(ax(36))).background(Color(0x1AFFFFFF))
                .border(1.dp, Color(0x29FFFFFF), RoundedCornerShape(ax(36))).padding(ax(56)),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(ax(20))
        ) {
            Box(Modifier.size(ax(110)).clip(CircleShape).background(Color(0x1FFFFFFF)), contentAlignment = Alignment.Center) {
                AppIcon(if (Handoff.isTv) AIcon.Phone else AIcon.Live, Color.White, size = ax(52))
            }
            Text(raw = true, text = title, color = Color.White, fontSize = axs(44), fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Text(raw = true, text = text, color = Color.White.copy(alpha = .75f), fontSize = axs(26), textAlign = TextAlign.Center)
            Row(Modifier.onFocusChanged { focused = it.hasFocus }, horizontalArrangement = Arrangement.spacedBy(ax(18)), verticalAlignment = Alignment.CenterVertically) {
                val lock = Modifier.focusProperties { left = FocusRequester.Cancel; up = FocusRequester.Cancel; down = FocusRequester.Cancel; if (second == null) right = FocusRequester.Cancel }
                ApButton(if (busy) "Switching…" else button, primary = true,
                    modifier = Modifier.focusRequester(first).then(lock), onClick = onClick)
                if (second != null) ApButton(second, primary = false,
                    modifier = Modifier.focusProperties { right = FocusRequester.Cancel; up = FocusRequester.Cancel; down = FocusRequester.Cancel },
                    onClick = onSecond)
            }
            if (message != null) Text(raw = true, text = message, color = Color(0xFFFFD27A), fontSize = axs(24), textAlign = TextAlign.Center)
        }
    }
}
