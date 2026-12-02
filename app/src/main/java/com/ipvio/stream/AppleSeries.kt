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
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Apple-style series page (prototype SeriesDetail.dc.html). Series that are only a placeholder (Stalker / Xtream,
 * see [LazySeries]) load their episodes first. Episode progress, resume and My list are the existing stores.
 */
@Composable
internal fun AppleSeries(
    item: Item, all: List<Item>,
    onPlay: (Item, String, String, Long) -> Unit,
    onPerson: (PersonRef) -> Unit, onOpenItem: (Item) -> Unit, onBack: () -> Unit
) {
    val ctx = LocalContext.current
    var tryNo by remember(item.id) { mutableIntStateOf(0) }
    val need = LazySeries.isStub(item)
    var full by remember(item.id) { mutableStateOf(LazySeries.full(item).takeIf { it !== item }) }
    var failed by remember(item.id) { mutableStateOf(false) }
    if (need && full == null) {
        LaunchedEffect(item.id, tryNo) {
            failed = false
            // Season by season: the season list and the season to continue (or the first); the rest when it is opened
            val w = WatchStore.entries.firstOrNull { it.itemId == item.id }?.let { e -> if (e.season > 0) e.season else ResumeLogic.seasonEp(e.title)?.first }
            val r = LazySeries.loadLazy(ctx, item, w)
            if (r != null) full = r else failed = true
        }
        BackHandler(onBack = onBack)
        val retry = remember { FocusRequester() }
        LaunchedEffect(failed) { if (failed) { delay(120); runCatching { retry.requestFocus() } } }
        Box(Modifier.fillMaxSize().background(ApBg), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(ax(22))) {
                Text(raw = true, text = item.title, color = Color.White, fontSize = axs(64), fontFamily = Bebas, maxLines = 1)
                if (!failed) {
                    Spinner(Color.White, Modifier.size(ax(48)))
                    Text(raw = true, text = "Loading episodes…", color = Color(0x99FFFFFF), fontSize = axs(22))
                } else {
                    Text(raw = true, text = "The episodes could not be loaded. Check the connection and try again.", color = Color(0x99FFFFFF), fontSize = axs(22))
                    Row(horizontalArrangement = Arrangement.spacedBy(ax(16))) {
                        ApButton("Try again", primary = true, modifier = Modifier.focusRequester(retry)) { tryNo++ }
                        ApButton("Back", primary = false) { onBack() }
                    }
                }
            }
        }
        return
    }
    AppleSeriesFull(if (need) full ?: item else item, all, onPlay, onPerson, onOpenItem, onBack)
}

@Composable
private fun AppleSeriesFull(
    item: Item, all: List<Item>,
    onPlay: (Item, String, String, Long) -> Unit,
    onPerson: (PersonRef) -> Unit, onOpenItem: (Item) -> Unit, onBack: () -> Unit
) {
    val ctx = LocalContext.current
    var meta by remember(item.id) { mutableStateOf(MetaRepo.cached(item)) }
    LaunchedEffect(item.id) { MetaRepo.extended(ctx, item, needAge = true)?.let { meta = it } }
    val m = meta
    val credits by produceState<Credits?>(null, m?.tmdbId) { val mm = m; if (mm != null && mm.tmdbId > 0) value = CreditsRepo.credits(ctx, mm) }
    // The series as far as it is loaded: big shows get their seasons one at a time ([LazySeries.loadMore])
    var cur by remember(item.id) { mutableStateOf(item) }
    LaunchedEffect(item) { if (item.episodes.size >= cur.episodes.size) cur = item }
    var seasonBusy by remember(item.id) { mutableStateOf(false) }
    // Season whose last fetch failed: no automatic retry (it would ask the provider every half second); OK on the card retries
    var seasonFailed by remember(item.id) { mutableIntStateOf(Int.MIN_VALUE) }

    val seasons = remember(cur) { LazySeries.seasonsOf(cur).ifEmpty { cur.episodes.map { it.season }.distinct().sorted() } }
    val resume = WatchStore.entries.firstOrNull { it.itemId == item.id }
    val resumeSE = remember(resume) { resume?.let { r -> if (r.season > 0 || r.ep > 0) r.season to r.ep else ResumeLogic.seasonEp(r.title) } }
    // Back from the player: open at the episode that played last
    val retVer = DetailReturn.version
    val retSE = remember(item.id, retVer) { DetailReturn.take(item.id)?.takeIf { it.first > 0 || it.second > 0 } }
    val startSE = retSE ?: resumeSE
    var season by remember(item.id) { mutableIntStateOf(startSE?.first?.takeIf { it in seasons } ?: seasons.firstOrNull() ?: 1) }
    val eps = remember(cur, season) { cur.episodes.filter { it.season == season }.sortedBy { it.num } }
    val more = LazySeries.hasMore(cur, season)
    fun fetchMore() {
        if (seasonBusy || seasonFailed == season || !LazySeries.hasMore(cur, season)) return
        seasonBusy = true
    }
    // A season that is not loaded yet: fetch its first part when it is shown; later parts near the end of the row
    LaunchedEffect(season, seasonBusy, eps.isEmpty()) {
        // Short pause: moving across the season buttons does not fetch every season on the way
        if (eps.isEmpty() && LazySeries.hasMore(cur, season) && !seasonBusy && seasonFailed != season) { delay(450); seasonBusy = true }
        if (seasonBusy) {
            val r = LazySeries.loadMore(ctx, cur, season)
            if (r != null) cur = r else seasonFailed = season
            seasonBusy = false
        }
    }
    var progVer by remember(item.id) { mutableIntStateOf(0) }
    val progress = remember(item.id, progVer, retVer) { EpProgress.of(ctx, item.id).toMap() }

    // Language: other copies of the series (dubs in other categories) or languages inside the episodes
    LaunchedEffect(item.id) {
        val u = PlaylistStore.shownUrl ?: return@LaunchedEffect
        val src = StalkerLogic.parse(u) ?: return@LaunchedEffect
        delay(600)
        withContext(Dispatchers.IO) { ProviderSearch.run(ctx, u, src, LangVersionsLogic.searchName(item.title), Kind.SERIES) }
    }
    val copies by produceState(listOf(item), item, all) { value = withContext(Dispatchers.Default) { LangVersionsLogic.versionsIn(item, VersionIndex.get(all)) } }
    val copyOpts = remember(copies) { LangVersionsLogic.options(copies) }
    val saved = remember(item.id) { VariantPref.get(ctx, item.id) }
    var prefLang by remember(item.id) { mutableStateOf(saved.second) }
    val epLangs = remember(cur) { cur.episodes.flatMap { it.variants }.mapNotNull { it.lang }.distinct().sorted() }
    val qCap = remember { PlaybackPrefs.cap(ctx) }
    fun pick(ep: Episode) = pickVariant(ep, saved.first, prefLang, saved.third, qCap)
    val curCopyLang = copyOpts.firstOrNull { o -> o.copies.any { it.id == item.id } }?.lang

    val tmdbId = m?.tmdbId
    val isTv = m?.isTv == true
    val epMetas by produceState(emptyList<EpMeta>(), tmdbId, isTv, season) {
        value = emptyList()
        val id = tmdbId
        if (isTv && id != null && id > 0) value = runCatching { MetaRepo.season(id, season, m?.imdbId) }.getOrDefault(emptyList())
    }

    fun epTitle(ep: Episode) = item.title + " S" + ep.season + "E" + ep.num
    fun playEp(ep: Episode, fromStart: Boolean = false) {
        val p = progress[ResumeLogic.key(ep.season, ep.num)]
        val at = if (!fromStart && p != null && !p.done && p.pos > 30) p.pos * 1000L else 0L
        val local = DownloadStore.localUrlFor(ctx, episodeDownloadItem(item, ep))
        onPlay(item, epTitle(ep), local ?: pick(ep).url, at)
    }

    var langOpen by remember { mutableStateOf(false) }
    val playFocus = remember { FocusRequester() }
    val firstLang = remember { FocusRequester() }
    BackHandler(enabled = langOpen) { langOpen = false; runCatching { playFocus.requestFocus() } }
    BackHandler(enabled = !langOpen) { onBack() }
    LaunchedEffect(item.id) { repeat(10) { delay(80); if (runCatching { playFocus.requestFocus() }.isSuccess) return@LaunchedEffect } }
    LaunchedEffect(langOpen) { if (langOpen) { delay(60); runCatching { firstLang.requestFocus() } } }

    val epRow = rememberLazyListState()
    // On a season change (and on opening) the row starts at the episode to continue, otherwise at episode 1. Only once per
    // season: when more episodes arrive while scrolling, the row stays where it is (it jumped back to the start before)
    var placedFor by remember(item.id) { mutableIntStateOf(Int.MIN_VALUE) }
    LaunchedEffect(season, eps.isEmpty()) {
        if (eps.isEmpty() || placedFor == season) return@LaunchedEffect
        placedFor = season
        val want = startSE?.takeIf { it.first == season }?.second
        val idx = if (want != null) eps.indexOfFirst { it.num == want }.coerceAtLeast(0) else 0
        epRow.scrollToItem(idx)
    }
    var focusedEp by remember(item.id, season) { mutableIntStateOf(-1) }

    Box(Modifier.fillMaxSize().background(ApBg)) {
        Box(Modifier.fillMaxWidth().height(ax(640))) {
            val url = m?.backdrop ?: m?.poster ?: item.logo
            if (url != null) ArtImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = Alignment.TopEnd)
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color(0xEB07090D), 0.4f to Color(0x8C07090D), 0.7f to Color.Transparent)))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Transparent, 0.5f to Color.Transparent, 1f to ApBg)))
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = ax(160)), verticalArrangement = Arrangement.spacedBy(ax(40))) {
            item(key = "top") {
                Column(Modifier.fillMaxWidth().padding(top = ax(48))) {
                    ApBackPill(Modifier.padding(start = ax(96)), onBack)
                    Column(Modifier.padding(start = ax(96), top = ax(28)).widthIn(max = ax(900)), verticalArrangement = Arrangement.spacedBy(ax(16))) {
                        Text(raw = true, text = item.title, color = Color.White, fontSize = axs(112), lineHeight = axs(104), fontFamily = Bebas, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val facts = listOfNotNull(
                            m?.year?.take(4) ?: item.year?.toString(),
                            if (seasons.size > 1) "${seasons.size} seasons" else "${cur.episodes.size}${if (more) "+" else ""} episodes",
                            m?.genres?.firstOrNull(),
                            m?.age?.takeIf { it.isNotBlank() },
                            m?.score()?.takeIf { it > 0 }?.let { "★ " + String.format(java.util.Locale.US, "%.1f", it) }
                        )
                        if (facts.isNotEmpty()) Text(raw = true, text = facts.joinToString(" · "), color = Color.White.copy(alpha = .82f), fontSize = axs(22), maxLines = 1)
                        m?.overview?.takeIf { it.isNotBlank() }?.let {
                            Text(raw = true, text = it, color = Color.White.copy(alpha = .86f), fontSize = axs(24), lineHeight = axs(35), maxLines = 3, overflow = TextOverflow.Ellipsis)
                        }
                        Row(Modifier.padding(top = ax(6)), horizontalArrangement = Arrangement.spacedBy(ax(16)), verticalAlignment = Alignment.CenterVertically) {
                            val rs = resumeSE
                            val rEp = rs?.let { (s, n) -> cur.episodes.firstOrNull { it.season == s && it.num == n } }
                            if (resume != null && (rEp != null || rs != null)) {
                                val label = (if (resume.next) "Play" else "Resume") + (rs?.let { " S${it.first} E${it.second}" } ?: "")
                                ApButton(label, primary = true, icon = AIcon.Play, modifier = Modifier.focusRequester(playFocus)) {
                                    val t = WatchStore.target(ctx, item, resume)
                                    onPlay(item, t.first, t.second, resume.pos)
                                }
                            } else {
                                val first = cur.episodes.minWithOrNull(compareBy({ it.season }, { it.num }))
                                ApButton(first?.let { "Play S${it.season} E${it.num}" } ?: "Play", primary = true, icon = AIcon.Play, modifier = Modifier.focusRequester(playFocus)) {
                                    first?.let { playEp(it, fromStart = true) }
                                }
                            }
                            val langLabel = when {
                                copyOpts.size > 1 -> curCopyLang?.let { LangVersionsLogic.langName(it) }
                                epLangs.size > 1 -> prefLang?.let { LangVersionsLogic.langName(it) }
                                else -> null
                            }
                            if (copyOpts.size > 1 || epLangs.size > 1) ApButton((langLabel ?: "Language") + "  ▾", primary = false) { langOpen = !langOpen }
                            if (TrailerLogic.validKey(m?.trailerKey)) ApButton("Trailer", primary = false) { openTrailer(ctx, m?.trailerKey, item.title) }
                            val inList = Library.isWatch(item.id)
                            ApButton(if (inList) "✓ In My list" else "+ My list", primary = false) { Library.toggleWatch(ctx, item.id) }
                        }
                        if (langOpen) Row(horizontalArrangement = Arrangement.spacedBy(ax(12))) {
                            if (copyOpts.size > 1) copyOpts.forEachIndexed { i, o ->
                                val label = LangVersionsLogic.langName(o.lang) + " · " + (if (o.dubbed) "Dubbed" else "Original")
                                ApChip(label, selected = o.lang == curCopyLang, modifier = if (i == 0) Modifier.focusRequester(firstLang) else Modifier) {
                                    langOpen = false
                                    if (o.lang == curCopyLang) runCatching { playFocus.requestFocus() } else onOpenItem(o.best)
                                }
                            } else epLangs.forEachIndexed { i, l ->
                                ApChip(LangVersionsLogic.langName(l), selected = l == prefLang, modifier = if (i == 0) Modifier.focusRequester(firstLang) else Modifier) {
                                    prefLang = l
                                    VariantPref.set(ctx, item.id, saved.first, l, saved.third)
                                    langOpen = false
                                    runCatching { playFocus.requestFocus() }
                                }
                            }
                        }
                    }
                }
            }
            item(key = "seasons") {
                Row(Modifier.fillMaxWidth().padding(horizontal = ax(96)), verticalAlignment = Alignment.CenterVertically) {
                    if (seasons.size > 1) LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(ax(10))) {
                        items(seasons, key = { it }) { s ->
                            ApSeasonPill(if (s == 0) "Specials" else "Season $s", s == season) { season = s }
                        }
                    } else Box(Modifier.weight(1f)) {
                        Text(raw = true, text = if (seasons.firstOrNull()?.let { it > 0 } == true) "Season ${seasons.first()}" else "Episodes", color = Color.White, fontSize = axs(28), fontWeight = FontWeight.Bold)
                    }
                    val total = eps.size.toString() + if (more) "+" else ""
                    val shown = if (eps.isEmpty() && seasonBusy) "Loading episodes…" else if (focusedEp >= 0) "Episode ${focusedEp + 1} of $total" else "$total episodes"
                    Text(raw = true, text = shown, color = Color(0x99FFFFFF), fontSize = axs(20), maxLines = 1)
                }
            }
            item(key = "eps") {
                LazyRow(state = epRow, contentPadding = PaddingValues(horizontal = ax(96), vertical = ax(14)), horizontalArrangement = Arrangement.spacedBy(ax(32))) {
                    itemsIndexed(eps, key = { _, ep -> "e${ep.season}_${ep.num}" }) { i, ep ->
                        val em = epMetas.firstOrNull { it.num == ep.num }
                        val k = ResumeLogic.key(ep.season, ep.num)
                        ApEpisodeCard(
                            ep, em, m?.backdrop ?: item.logo, progress[k],
                            // Near the end of what is loaded: fetch the next part of the season
                            onFocus = { focusedEp = i; if (i >= eps.size - 4) fetchMore() },
                            onToggleSeen = {
                                val seen = progress[k]?.done == true
                                EpProgress.mark(ctx, item.id, listOf(k), !seen)
                                if (!seen && resumeSE?.let { ResumeLogic.key(it.first, it.second) } == k) WatchStore.remove(ctx, item.id)
                                progVer++
                            }
                        ) { playEp(ep) }
                    }
                    if (more || (eps.isEmpty() && seasonBusy)) item(key = "more") {
                        val failed = seasonFailed == season && !seasonBusy
                        var f by remember { mutableStateOf(false) }
                        Box(
                            Modifier.width(ax(400)).height(ax(225)).clip(RoundedCornerShape(ax(16)))
                                .background(if (f) Color.White else Color(0x14FFFFFF))
                                .onFocusChanged { f = it.isFocused }
                                .clickable { if (failed) { seasonFailed = Int.MIN_VALUE; seasonBusy = true } },
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(ax(12))) {
                                if (!failed) Spinner(if (f) Color.Black else Color.White, Modifier.size(ax(36)))
                                Text(raw = true, text = if (failed) "Could not load. Press OK to try again" else "Loading more episodes…",
                                    color = if (f) Color.Black else Color(0xB3FFFFFF), fontSize = axs(18))
                            }
                        }
                    }
                }
            }
            val cast = credits?.cast?.take(10).orEmpty()
            if (cast.isNotEmpty()) item(key = "cast") {
                Column {
                    Text(raw = true, text = "Cast", color = Color.White, fontSize = axs(28), fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = ax(96), bottom = ax(18)))
                    LazyRow(contentPadding = PaddingValues(horizontal = ax(96), vertical = ax(10)), horizontalArrangement = Arrangement.spacedBy(ax(36))) {
                        items(cast, key = { it.id }) { p -> ApPerson(p) { onPerson(PersonRef(p.id, p.name, p.photo, item.title)) } }
                    }
                }
            }
        }
    }
}

@Composable
private fun ApSeasonPill(label: String, selected: Boolean, onPick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    Box(
        Modifier.clip(RoundedCornerShape(50))
            .background(if (selected || f) Color.White else Color(0x1FFFFFFF))
            .border(if (f && selected) ax(3) else 0.dp, Color(0x66FFFFFF), RoundedCornerShape(50))
            // Moving onto a season shows its episodes right away (no extra OK press)
            .onFocusChanged { f = it.isFocused; if (it.isFocused) onPick() }
            .clickable(onClick = onPick)
            .padding(horizontal = ax(26), vertical = ax(12))
    ) {
        Text(raw = true, text = label, color = if (selected || f) Color.Black else Color.White, fontSize = axs(22), fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun ApEpisodeCard(
    ep: Episode, em: EpMeta?, fallback: String?, prog: ResumeLogic.EpPos?,
    onFocus: () -> Unit, onToggleSeen: () -> Unit, onClick: () -> Unit
) {
    var f by remember { mutableStateOf(false) }
    val s by animateFloatAsState(if (f) 1.04f else 1f, label = "apep")
    val shape = RoundedCornerShape(ax(16))
    Column(Modifier.width(ax(400)), verticalArrangement = Arrangement.spacedBy(ax(8))) {
        Box(
            Modifier.width(ax(400)).height(ax(225))
                .graphicsLayer { scaleX = s; scaleY = s; shadowElevation = if (f) 30f else 0f; this.shape = shape }
                .clip(shape).background(Color(0xFF1B1E26))
                .border(if (f) ax(4) else 0.dp, Color.White, shape)
                .onFocusChanged { f = it.isFocused; if (it.isFocused) onFocus() }
                .favKeys(onToggleSeen)
                .clickable(onClick = onClick)
        ) {
            val url = em?.still ?: fallback
            if (url != null) ArtImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (em?.still == null) Text(raw = true, text = "E${ep.num}", color = Color.White, fontSize = axs(54), fontFamily = Bebas,
                modifier = Modifier.align(Alignment.Center))
            val frac = when { prog == null -> 0f; prog.done -> 1f; else -> prog.fraction }
            if (frac > 0f) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(ax(14)).height(ax(6)).clip(RoundedCornerShape(50)).background(Color(0x40FFFFFF))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(frac).background(Color.White))
            }
        }
        val label = listOfNotNull(
            if (ep.season == 0) "Special ${ep.num}" else "Episode ${ep.num}",
            em?.runtime?.takeIf { it > 0 }?.let { "$it min" },
            if (prog?.done == true) "Watched" else null
        ).joinToString(" · ")
        Text(raw = true, text = label, color = Color(0x8CFFFFFF), fontSize = axs(17), fontWeight = FontWeight.SemiBold, maxLines = 1, modifier = Modifier.padding(top = ax(6)))
        Text(raw = true, text = em?.name ?: ep.title, color = Color.White, fontSize = axs(24), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        em?.overview?.takeIf { it.isNotBlank() }?.let {
            Text(raw = true, text = it, color = Color(0xB3FFFFFF), fontSize = axs(18), lineHeight = axs(25), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
