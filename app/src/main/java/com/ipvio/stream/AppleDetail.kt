package com.ipvio.stream

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Apple-style movie page (prototype MovieDetail.dc.html): full-screen picture, title, facts, Play / Resume,
 * the language choice (copies of the movie across categories and dubs, [LangVersionsLogic]), trailer, My list,
 * cast and "More like this" (own rules, [Reco.similar]). Playback, resume and My list are the existing code.
 */
@Composable
internal fun AppleMovie(
    item: Item, all: List<Item>,
    onPlay: (Item, String, String, Long) -> Unit,
    onPerson: (PersonRef) -> Unit, onOpenItem: (Item) -> Unit, onBack: () -> Unit
) {
    val ctx = LocalContext.current
    var meta by remember(item.id) { mutableStateOf(MetaRepo.cached(item)) }
    LaunchedEffect(item.id) { MetaRepo.extended(ctx, item, needAge = true)?.let { meta = it } }
    val m = meta
    val credits by produceState<Credits?>(null, m?.tmdbId) { val mm = m; if (mm != null && mm.tmdbId > 0) value = CreditsRepo.credits(ctx, mm) }

    // Find every copy: one quiet search for this title on the provider (Stalker), saved for the session
    LaunchedEffect(item.id) {
        val u = PlaylistStore.shownUrl ?: return@LaunchedEffect
        val src = StalkerLogic.parse(u) ?: return@LaunchedEffect
        delay(400)
        withContext(Dispatchers.IO) { ProviderSearch.run(ctx, u, src, LangVersionsLogic.searchName(item.title), Kind.MOVIE) }
    }
    // Copies from the shared index (built once per playlist) instead of a pass over the whole playlist
    val versions by produceState(listOf(item), item, all) { value = withContext(Dispatchers.Default) { LangVersionsLogic.versionsIn(item, VersionIndex.get(all)) } }
    val options = remember(versions) { LangVersionsLogic.options(versions) }
    val prefs = remember(item.id) { LangPref.get(ctx, all) }
    var chosen by remember(item.id) { mutableStateOf(VariantPref.get(ctx, item.id).second) }
    val opt = LangVersionsLogic.choose(options, chosen, prefs)
    val playItem = opt?.best ?: item
    val resume = WatchStore.entries.firstOrNull { e -> versions.any { it.id == e.itemId } }
    val resumeItem = resume?.let { e -> versions.firstOrNull { it.id == e.itemId } }
    // Once per movie (before: again after every title the provider search added)
    val more by produceState(emptyList<Item>(), item.id) { value = Reco.similar(ctx, item, all, 16) }
    var langOpen by remember { mutableStateOf(false) }
    val playFocus = remember { FocusRequester() }
    val firstLang = remember { FocusRequester() }
    BackHandler(enabled = langOpen) { langOpen = false; runCatching { playFocus.requestFocus() } }
    BackHandler(enabled = !langOpen) { onBack() }
    LaunchedEffect(item.id) { repeat(10) { delay(80); if (runCatching { playFocus.requestFocus() }.isSuccess) return@LaunchedEffect } }
    LaunchedEffect(langOpen) { if (langOpen) { delay(60); runCatching { firstLang.requestFocus() } } }

    Box(Modifier.fillMaxSize().background(ApBg)) {
        Box(Modifier.fillMaxWidth().height(ax(1080))) {
            val url = m?.backdrop ?: m?.poster ?: item.logo
            if (url != null) ArtImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopEnd)
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color(0xF204060A), 0.35f to Color(0xBF04060A), 0.65f to Color.Transparent)))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x8004060A), 0.2f to Color.Transparent, 0.55f to Color.Transparent, 1f to ApBg)))
        }
        LazyColumn(Modifier.fillMaxSize(), state = rememberLazyListState(), contentPadding = PaddingValues(bottom = ax(200)), verticalArrangement = Arrangement.spacedBy(ax(60))) {
            item(key = "top") {
                Box(Modifier.fillMaxWidth().height(ax(800))) {
                    ApBackPill(Modifier.align(Alignment.TopStart).padding(start = ax(96), top = ax(48)), onBack)
                    Column(Modifier.align(Alignment.BottomStart).padding(start = ax(96), bottom = ax(20)).widthIn(max = ax(960)), verticalArrangement = Arrangement.spacedBy(ax(18))) {
                        Text(raw = true, text = item.title, color = Color.White, fontSize = axs(104), lineHeight = axs(104), fontFamily = Playfair, fontWeight = FontWeight.Bold,
                            letterSpacing = (-1.5).sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        ApFacts(playItem, m)
                        if (!m?.genres.isNullOrEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(ax(10))) {
                            m?.genres?.take(3)?.forEach { g ->
                                Box(Modifier.clip(RoundedCornerShape(50)).background(Color(0x1FFFFFFF)).padding(horizontal = ax(14), vertical = ax(6))) {
                                    Text(raw = true, text = g, color = Color.White, fontSize = axs(18), maxLines = 1)
                                }
                            }
                        }
                        m?.overview?.takeIf { it.isNotBlank() }?.let {
                            Text(raw = true, text = it, color = Color.White.copy(alpha = .86f), fontSize = axs(25), lineHeight = axs(36), maxLines = 3, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.widthIn(max = ax(900)))
                        }
                        credits?.let { c ->
                            val dir = c.directors.firstOrNull()?.name
                            val stars = c.cast.take(3).joinToString(", ") { it.name }
                            val line = listOfNotNull(dir?.let { "Director: $it" }, stars.takeIf { it.isNotBlank() }?.let { "Starring $it" }).joinToString("  ·  ")
                            if (line.isNotBlank()) Text(raw = true, text = line, color = Color.White.copy(alpha = .6f), fontSize = axs(20), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Row(Modifier.padding(top = ax(6)), horizontalArrangement = Arrangement.spacedBy(ax(16)), verticalAlignment = Alignment.CenterVertically) {
                            if (resume != null && resumeItem != null && resume.pos > 0) {
                                val left = ((resume.dur - resume.pos) / 60000).coerceAtLeast(1)
                                val label = if (resume.dur > 0) "Resume · " + (if (left >= 60) "${left / 60} h ${left % 60} min left" else "$left min left") else "Resume"
                                ApButton(label, primary = true, icon = AIcon.Play, modifier = Modifier.focusRequester(playFocus)) {
                                    val t = WatchStore.target(ctx, resumeItem, resume)
                                    onPlay(resumeItem, t.first, t.second, resume.pos)
                                }
                                ApButton("From the start", primary = false) { onPlay(playItem, item.title, DownloadStore.localUrlFor(ctx, playItem) ?: playItem.url, 0L) }
                            } else {
                                ApButton("Play", primary = true, icon = AIcon.Play, modifier = Modifier.focusRequester(playFocus)) { onPlay(playItem, item.title, DownloadStore.localUrlFor(ctx, playItem) ?: playItem.url, 0L) }
                            }
                            if (options.size > 1) ApButton((opt?.let { LangVersionsLogic.langName(it.lang) } ?: "Language") + "  ▾", primary = false) { langOpen = !langOpen }
                            if (TrailerLogic.validKey(m?.trailerKey)) ApButton("Trailer", primary = false) { openTrailer(ctx, m?.trailerKey, item.title) }
                            val inList = Library.isWatch(item.id)
                            ApCircleButton(if (inList) AIcon.Check else AIcon.Plus) { Library.toggleWatch(ctx, item.id) }
                        }
                        if (langOpen) Row(horizontalArrangement = Arrangement.spacedBy(ax(12))) {
                            options.forEachIndexed { i, o ->
                                val label = LangVersionsLogic.langName(o.lang) + " · " + (if (o.dubbed) "Dubbed" else "Original") + (o.best.quality?.let { " · $it" } ?: "")
                                ApChip(label, selected = o.lang == opt?.lang, modifier = if (i == 0) Modifier.focusRequester(firstLang) else Modifier) {
                                    chosen = o.lang
                                    VariantPref.set(ctx, item.id, null, o.lang, null)
                                    langOpen = false
                                    runCatching { playFocus.requestFocus() }
                                }
                            }
                        } else {
                            val note = when {
                                options.size <= 1 -> "Best quality picked automatically"
                                chosen != null -> "Remembered for this movie · best quality picked automatically"
                                opt != null && opt.lang in prefs -> "Plays in " + LangVersionsLogic.langName(opt.lang) + " on this profile · best quality picked automatically"
                                else -> "Best quality picked automatically"
                            }
                            Text(raw = true, text = note, color = Color.White.copy(alpha = .5f), fontSize = axs(18), maxLines = 1)
                        }
                    }
                }
            }
            val cast = credits?.let { (it.directors.take(1) + it.cast).distinctBy { p -> p.id }.take(10) }.orEmpty()
            if (cast.isNotEmpty()) item(key = "cast") {
                Column {
                    Text(raw = true, text = "Cast and crew", color = Color.White, fontSize = axs(28), fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = ax(96), bottom = ax(18)))
                    LazyRow(contentPadding = PaddingValues(horizontal = ax(96), vertical = ax(10)), horizontalArrangement = Arrangement.spacedBy(ax(36))) {
                        items(cast, key = { it.id }) { p -> ApPerson(p) { onPerson(PersonRef(p.id, p.name, p.photo, item.title)) } }
                    }
                }
            }
            if (more.isNotEmpty()) item(key = "more") {
                Column {
                    Text(raw = true, text = "More like this", color = Color.White, fontSize = axs(28), fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = ax(96), bottom = ax(18)))
                    LazyRow(contentPadding = PaddingValues(horizontal = ax(96), vertical = ax(14)), horizontalArrangement = Arrangement.spacedBy(ax(28))) {
                        items(more, key = { it.id }) { x -> ApPosterCard(x) { onOpenItem(x) } }
                    }
                }
            }
        }
    }
}

@Composable
private fun ApFacts(item: Item, m: Meta?) {
    val parts = ArrayList<String>()
    (m?.year?.take(4) ?: item.year?.toString())?.let { parts.add(it) }
    m?.runtime?.takeIf { it > 0 }?.let { parts.add(if (it >= 60) "${it / 60} h ${it % 60} min" else "$it min") }
    m?.age?.takeIf { it.isNotBlank() }?.let { parts.add(it) }
    Row(horizontalArrangement = Arrangement.spacedBy(ax(14)), verticalAlignment = Alignment.CenterVertically) {
        if (parts.isNotEmpty()) Text(raw = true, text = parts.joinToString("  ·  "), color = Color.White.copy(alpha = .8f), fontSize = axs(22), maxLines = 1)
        qualityOf(item)?.takeIf { it.isNotBlank() }?.let { q ->
            Box(Modifier.border(1.5.dp, Color(0x99FFFFFF), RoundedCornerShape(ax(6))).padding(horizontal = ax(9), vertical = ax(3))) {
                Text(raw = true, text = q.uppercase(), color = Color.White, fontSize = axs(16), fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
        m?.score()?.takeIf { it > 0 }?.let { r ->
            Text(raw = true, text = "★ " + String.format(java.util.Locale.US, "%.1f", r), color = Color.White, fontSize = axs(22), fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

@Composable
internal fun ApBackPill(modifier: Modifier, onBack: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    Row(
        modifier.clip(RoundedCornerShape(50)).background(if (f) Color.White else Color(0x24FFFFFF))
            .onFocusChanged { f = it.isFocused }.clickable(onClick = onBack)
            .padding(start = ax(16), end = ax(24), top = ax(12), bottom = ax(12)),
        horizontalArrangement = Arrangement.spacedBy(ax(10)), verticalAlignment = Alignment.CenterVertically
    ) {
        AppIcon(AIcon.Left, if (f) Color.Black else Color.White, size = ax(24))
        Text(raw = true, text = "Back", color = if (f) Color.Black else Color.White, fontSize = axs(22), fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun ApChip(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val s by animateFloatAsState(if (f) 1.05f else 1f, label = "apchip")
    Box(
        modifier.graphicsLayer { scaleX = s; scaleY = s }.clip(RoundedCornerShape(ax(14)))
            .background(if (f) Color.White else if (selected) Color(0x3DFFFFFF) else Color(0x1AFFFFFF))
            .onFocusChanged { f = it.isFocused }.clickable(onClick = onClick)
            .padding(horizontal = ax(22), vertical = ax(14))
    ) {
        Text(raw = true, text = (if (selected) "✓ " else "") + text, color = if (f) Color.Black else Color.White, fontSize = axs(21), fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
internal fun ApPerson(p: Person, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    Column(Modifier.width(ax(140)), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(ax(10))) {
        Box(
            Modifier.size(ax(110)).clip(CircleShape).background(Color(0xFF2A2D36))
                .border(if (f) ax(4) else 0.dp, Color.White, CircleShape)
                .onFocusChanged { f = it.isFocused }.clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            val photo = p.photo
            if (photo != null) ArtImage(photo, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Text(raw = true, text = p.name.split(' ').mapNotNull { it.firstOrNull()?.toString() }.take(2).joinToString(""), color = Color.White, fontSize = axs(34), fontWeight = FontWeight.Bold)
        }
        Text(raw = true, text = p.name, color = Color.White, fontSize = axs(18), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        p.role?.takeIf { it.isNotBlank() }?.let { Text(raw = true, text = it, color = Color(0x8CFFFFFF), fontSize = axs(15), maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center) }
    }
}

/** Poster card for detail pages (same look as the home rows). */
@Composable
internal fun ApPosterCard(item: Item, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val s by animateFloatAsState(if (f) 1.06f else 1f, label = "apposter")
    val m = rememberMeta(item)
    val shape = RoundedCornerShape(ax(16))
    Column(Modifier.width(ax(200)), verticalArrangement = Arrangement.spacedBy(ax(12))) {
        Box(
            Modifier.width(ax(200)).height(ax(300))
                .graphicsLayer { scaleX = s; scaleY = s; shadowElevation = if (f) 30f else 0f; this.shape = shape }
                .clip(shape).background(Color(0xFF1B1E26))
                .border(if (f) ax(4) else 0.dp, Color.White, shape)
                .onFocusChanged { f = it.isFocused }.clickable(onClick = onClick)
        ) {
            val url = m?.poster ?: item.logo
            if (url != null) ArtImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Text(raw = true, text = item.title, color = Color.White, fontSize = axs(22), fontWeight = FontWeight.SemiBold, maxLines = 3, modifier = Modifier.align(Alignment.Center).padding(ax(16)))
        }
        Text(raw = true, text = item.title, color = if (f) Color.White else Color(0xB3FFFFFF), fontSize = axs(19), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
