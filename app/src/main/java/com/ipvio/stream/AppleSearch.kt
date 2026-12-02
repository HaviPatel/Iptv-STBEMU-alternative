package com.ipvio.stream

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Apple-style search (prototype Search.dc.html), kept simple for everyone: big A–Z keyboard, Space and Delete
 * (hold Delete to clear), voice search, recently searched, popular titles, and one grid of results. Uses the
 * same search index and the same provider search as the classic search screen.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AppleSearch(tab: Int, onOpen: (Item) -> Unit) {
    val ctx = LocalContext.current
    val all = PlaylistStore.channels.let { PrivateCats.visible(it) }
    val index by produceState(SearchCache.get(all), all) {
        value = withContext(Dispatchers.Default) {
            if (Mem.heapTight(0.6)) Mem.trim(ctx)
            try { SearchCache.build(all) } catch (e: OutOfMemoryError) { Mem.trim(ctx); runCatching { SearchCache.build(all) }.getOrNull() }
        }
    }
    SideEffect { NavState.tab = tab; ContentFocus.tab = tab }
    var canVoice by remember { mutableStateOf(VoiceSearch.available(ctx)) }
    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        res.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.takeIf { it.isNotBlank() }?.let {
            SearchState.query = it.take(40)
            AppSettings.addSearch(ctx, it)
        }
    }
    // Opening the search: the focus goes to the "A" key (not when coming back from a title)
    LaunchedEffect(Unit) {
        if (LastFocus.pending != null) return@LaunchedEffect
        AppNav.focusTab = -1
        repeat(12) { delay(90); if (runCatching { ContentFocus.req.requestFocus() }.getOrDefault(false)) return@LaunchedEffect }
    }

    val q = SearchState.query.trim()
    val found by produceState("" to emptyList<Item>(), q, index) {
        val idx = index ?: return@produceState
        if (q.length < 2) { value = q to emptyList(); return@produceState }
        delay(250)
        value = q to withContext(Dispatchers.Default) {
            idx.find(q).let { (m, s, l) -> PlaylistLogic.firstPerKey(m) { it.mk + "|" + it.lang } + s + l }.take(60)
        }
    }
    var portalBusy by remember { mutableStateOf(false) }
    LaunchedEffect(q) {
        if (q.length < 3) return@LaunchedEffect
        val u = PlaylistStore.shownUrl ?: return@LaunchedEffect
        val src = StalkerLogic.parse(u) ?: return@LaunchedEffect
        delay(600)
        portalBusy = true
        try { withContext(Dispatchers.IO) { ProviderSearch.run(ctx, u, src, q) } } finally { portalBusy = false }
    }
    val searching = q.length >= 2 && found.first != q
    val results = if (q.length >= 2 && !searching) found.second else emptyList()
    val popular = remember(all.size) { (Reco.cached() ?: emptyList()).take(10) }

    fun open(i: Item) { if (q.length >= 2) AppSettings.addSearch(ctx, q); onOpen(i) }

    Box(Modifier.fillMaxSize().background(ApBg)) {
        Row(Modifier.fillMaxSize().padding(start = ax(96), end = ax(96), top = ax(26)), horizontalArrangement = Arrangement.spacedBy(ax(84))) {
            // Left: what was typed, the keyboard, Space and Delete
            Column(Modifier.width(ax(560)), verticalArrangement = Arrangement.spacedBy(ax(22))) {
                Box(Modifier.fillMaxWidth().height(ax(84)).clip(RoundedCornerShape(ax(20))).background(Color(0x1AFFFFFF)).padding(horizontal = ax(26)), contentAlignment = Alignment.CenterStart) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ax(16))) {
                        MenuIcon(MenuLogic.SEARCH, Color(0x99FFFFFF), Modifier.size(ax(30)))
                        Text(raw = true, text = SearchState.query.ifEmpty { "Type or say a name" }, color = if (SearchState.query.isEmpty()) Color(0x66FFFFFF) else Color.White,
                            fontSize = axs(34), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                val keys = "ABCDEFGHIJKLMNOPQRSTUVWXYZ1234567890".map { it.toString() }
                Column(verticalArrangement = Arrangement.spacedBy(ax(10))) {
                    keys.chunked(7).forEachIndexed { r, row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(ax(10))) {
                            row.forEachIndexed { c, k ->
                                ApKey(k, Modifier.width(ax(71)).then(if (r == 0 && c == 0) Modifier.focusRequester(ContentFocus.req) else Modifier)) {
                                    SearchState.query = (SearchState.query + k.lowercase()).take(40)
                                }
                            }
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(ax(10))) {
                    ApKey("Space", Modifier.width(ax(275))) { if (SearchState.query.isNotEmpty() && !SearchState.query.endsWith(" ")) SearchState.query += " " }
                    ApKey("Delete", Modifier.width(ax(275)).favKeys { SearchState.query = "" }) { SearchState.query = SearchState.query.dropLast(1) }
                }
                Text(raw = true, text = "Hold Delete to clear everything.", color = Color(0x80FFFFFF), fontSize = axs(18))
            }
            // Right: help, recent and popular while nothing is typed; the results once something is typed
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(ax(40))) {
                if (q.length < 2) {
                    if (canVoice) ApVoiceCard { runCatching { voice.launch(VoiceSearch.intent()) }.onFailure { canVoice = false } }
                    val recent = AppSettings.searchHistory.take(6)
                    if (recent.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(ax(18))) {
                        Text(raw = true, text = "Recently searched", color = Color.White, fontSize = axs(28), fontWeight = FontWeight.Bold)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(ax(14)), verticalArrangement = Arrangement.spacedBy(ax(14))) {
                            recent.forEach { r -> ApChip(r, selected = false) { SearchState.query = r.take(40) } }
                        }
                    }
                    if (popular.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(ax(18))) {
                        Text(raw = true, text = "Popular right now", color = Color.White, fontSize = axs(28), fontWeight = FontWeight.Bold)
                        LazyRow(contentPadding = PaddingValues(vertical = ax(14)), horizontalArrangement = Arrangement.spacedBy(ax(28))) {
                            items(popular, key = { it.id }) { x -> ApPosterCard(x) { open(x) } }
                        }
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ax(14))) {
                        Text(raw = true, text = "Results", color = Color.White, fontSize = axs(28), fontWeight = FontWeight.Bold)
                        if (searching || portalBusy) Spinner(Color.White, Modifier.size(ax(22)))
                        if (portalBusy) Text(raw = true, text = "Looking on your provider too…", color = Color(0x80FFFFFF), fontSize = axs(18))
                    }
                    if (!searching && results.isEmpty() && !portalBusy) Text(raw = true,
                        text = "Nothing found yet. Try fewer letters" + (if (canVoice) ", or say the name." else "."),
                        color = Color(0xB3FFFFFF), fontSize = axs(26), lineHeight = axs(38))
                    LazyVerticalGrid(
                        GridCells.Fixed(5), Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(top = ax(10), bottom = ax(120)),
                        horizontalArrangement = Arrangement.spacedBy(ax(28)), verticalArrangement = Arrangement.spacedBy(ax(30))
                    ) {
                        items(results, key = { it.id }) { x -> Box(Modifier.restoreFocus(x.id)) { ApPosterCard(x) { open(x) } } }
                    }
                }
            }
        }
    }
}

/** One key of the search keyboard. */
@Composable
private fun ApKey(label: String, modifier: Modifier, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    Box(
        modifier.height(ax(70)).clip(RoundedCornerShape(ax(14)))
            .background(if (f) Color.White else Color(0x14FFFFFF))
            .onFocusChanged { f = it.isFocused }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Text(raw = true, text = label, color = if (f) Color.Black else Color.White, fontSize = axs(if (label.length > 1) 24 else 28), fontWeight = FontWeight.SemiBold, maxLines = 1) }
}

/** "Just say it": OK starts the voice search. */
@Composable
private fun ApVoiceCard(onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(ax(28))).background(if (f) Color(0x29FFFFFF) else Color(0x12FFFFFF))
            .onFocusChanged { f = it.isFocused }.clickable(onClick = onClick)
            .padding(horizontal = ax(40), vertical = ax(36)),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ax(30))
    ) {
        Box(Modifier.size(ax(110)).clip(CircleShape).background(Color.White), contentAlignment = Alignment.Center) {
            AppIcon(AIcon.Mic, Color.Black, size = ax(48))
        }
        Column(verticalArrangement = Arrangement.spacedBy(ax(8))) {
            Text(raw = true, text = "Just say it", color = Color.White, fontSize = axs(36), fontWeight = FontWeight.Bold)
            Text(raw = true, text = "Press OK here and say a movie, series or channel name.", color = Color(0xBFFFFFFF), fontSize = axs(24), lineHeight = axs(34))
        }
    }
}
