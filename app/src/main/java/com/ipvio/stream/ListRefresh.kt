package com.ipvio.stream

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Refresh button (tvOS look): downloads the movie, series and channel lists from the provider again right now, then
 * says how many new titles came in. The saved list stays on screen while it runs. Started from the top bar, the
 * Control Center or the Refresh tile on the home screen.
 */
object ListRefresh {
    sealed interface State
    object Idle : State
    object Running : State
    class Done(val text: String) : State
    class Failed(val text: String) : State

    var state by mutableStateOf<State>(Idle)
        private set
    val running: Boolean get() = state === Running

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var hideJob: Job? = null

    fun start(c: Context) {
        if (state === Running) return
        val app = c.applicationContext
        if (PlaylistStore.savedUrl(app) == null) { show(Failed("Add a playlist first")); return }
        hideJob?.cancel()
        state = Running
        scope.launch {
            val before = withContext(Dispatchers.Default) { keys(PlaylistStore.channels) }
            // Episodes of opened series are fetched again too
            LazySeries.clear()
            val ok = try { PlaylistStore.refreshNow(app) } catch (e: CancellationException) { throw e } catch (e: Exception) { false }
            val err = PlaylistStore.refreshError ?: PlaylistStore.error
            if (!ok || err != null) {
                show(Failed("Couldn't refresh" + (err?.let { ": " + Lang.tr(it) } ?: "") + ". Your saved lists are still here."))
                return@launch
            }
            val (m, s) = withContext(Dispatchers.Default) {
                val after = PlaylistStore.channels
                RefreshLogic.added(before, after.filter { it.kind == Kind.MOVIE }.map { key(it) }) to
                    RefreshLogic.added(before, after.filter { it.kind == Kind.SERIES }.map { key(it) })
            }
            show(Done(RefreshLogic.message(m, s)))
        }
    }

    private fun key(i: Item) = RefreshLogic.key(i.kind.name, i.title)
    private fun keys(l: List<Item>): Set<String> = l.asSequence().filter { it.kind != Kind.LIVE }.map { key(it) }.toHashSet()

    /** Shows the result for a few seconds, then the banner goes away. */
    private fun show(s: State) {
        state = s
        hideJob?.cancel()
        hideJob = scope.launch { delay(7000); if (state === s) state = Idle }
    }
}

/** Refresh icon that turns while the lists are being refreshed. */
@Composable
fun RefreshGlyph(color: Color, size: androidx.compose.ui.unit.Dp) {
    if (ListRefresh.running) {
        val t = rememberInfiniteTransition(label = "refresh")
        val a by t.animateFloat(0f, 360f, infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Restart), label = "spin")
        Box(Modifier.graphicsLayer { rotationZ = a }) { AppIcon(AIcon.Refresh, color, size = size) }
    } else AppIcon(AIcon.Refresh, color, size = size)
}

/** Glass banner at the top right: "Refreshing lists…" with the current step, then the result. */
@Composable
fun RefreshBanner(modifier: Modifier = Modifier) {
    val st = ListRefresh.state
    AnimatedVisibility(st !== ListRefresh.Idle, modifier, enter = fadeIn() + slideInVertically { -it / 2 }, exit = fadeOut() + slideOutVertically { -it / 2 }) {
        val shape = RoundedCornerShape(ax(28))
        Row(
            Modifier.widthIn(max = ax(760)).clip(shape).background(Color(0xE61A1D26)).border(1.dp, Color(0x33FFFFFF), shape)
                .padding(horizontal = ax(26), vertical = ax(18)),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ax(18))
        ) {
            when (st) {
                is ListRefresh.Done -> AppIcon(AIcon.Check, Color(0xFF34D27A), size = ax(30))
                is ListRefresh.Failed -> AppIcon(AIcon.Warning, Color(0xFFFF9F0A), size = ax(30))
                else -> RefreshGlyph(Color.White, ax(30))
            }
            Column(verticalArrangement = Arrangement.spacedBy(ax(4))) {
                val title = when (st) { is ListRefresh.Done -> st.text; is ListRefresh.Failed -> st.text; else -> "Refreshing your lists…" }
                Text(raw = true, text = title, color = Color.White, fontSize = axs(24), fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (st === ListRefresh.Running) {
                    val phase = PlaylistStore.phase
                    val mb = PlaylistStore.bytesRead / 1_048_576
                    val sub = listOfNotNull(phase.takeIf { it.isNotBlank() }?.let { Lang.tr(it) }, if (mb > 0) "$mb MB" else null).joinToString(" · ")
                    Text(raw = true, text = sub.ifEmpty { "Asking your provider…" }, color = Color(0xB3FFFFFF), fontSize = axs(19), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
