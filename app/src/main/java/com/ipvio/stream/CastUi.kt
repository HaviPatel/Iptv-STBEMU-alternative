package com.ipvio.stream

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun PersonCard(p: Person, onClick: () -> Unit, modifier: Modifier = Modifier) {
    var f by remember { mutableStateOf(false) }
    val s by animateFloatAsState(if (f) focusScale(1.08f) else 1f, label = "person")
    Column(
        modifier.width(116.dp).graphicsLayer { scaleX = s; scaleY = s }
            .onFocusChanged { f = it.isFocused }.clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier.size(104.dp).clip(CircleShape).background(Brush.linearGradient(listOf(Surf2, Surf)))
                .border(3.dp, if (f) Accent2 else Color.Transparent, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            if (p.photo != null) AsyncImage(p.photo, p.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Text(raw = true, text = p.name.split(" ").mapNotNull { it.firstOrNull() }.take(2).joinToString("").uppercase(), color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        }
        Text(raw = true, text = p.name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
        p.role?.let { Text(raw = true, text = it, color = Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center) }
    }
}

/**
 * Remembers which card (cast "c:ID" / similar title "s:ID") was last clicked on the detail page, so that
 * Back lands there instead of on "Resume" again. Read once and deleted when the page is reopened.
 */
object DetailFocus {
    val last = HashMap<String, String>()
}

// Row padding: otherwise the enlarged focused card is clipped at the edge of the row
private val RowEdge = 16.dp

@Composable
fun CastRow(
    cast: List<Person>, state: androidx.compose.foundation.lazy.LazyListState = androidx.compose.foundation.lazy.rememberLazyListState(),
    restoreId: Int? = null, restoreReq: FocusRequester? = null, onPerson: (Person) -> Unit
) {
    if (cast.isEmpty()) return
    Column(Modifier.padding(top = 30.dp)) {
        Text("Besetzung", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        LazyRow(
            Modifier.offset(x = -RowEdge), state = state,
            contentPadding = PaddingValues(horizontal = RowEdge, vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            items(cast.distinctBy { it.id }, key = { it.id }) { p ->
                PersonCard(p, { onPerson(p) }, if (restoreReq != null && p.id == restoreId) Modifier.focusRequester(restoreReq) else Modifier)
            }
        }
    }
}

@Composable
fun SimilarRow(
    title: String, list: List<Item>, state: androidx.compose.foundation.lazy.LazyListState = androidx.compose.foundation.lazy.rememberLazyListState(),
    restoreId: String? = null, restoreReq: FocusRequester? = null, onOpen: (Item) -> Unit
) {
    if (list.isEmpty()) return
    Column(Modifier.padding(top = 26.dp)) {
        Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        LazyRow(
            Modifier.offset(x = -RowEdge), state = state,
            contentPadding = PaddingValues(horizontal = RowEdge, vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            items(list.distinctBy { it.id }, key = { it.id }) { i ->
                PosterCard(i, { onOpen(i) }, Modifier.width(150.dp).then(if (restoreReq != null && i.id == restoreId) Modifier.focusRequester(restoreReq) else Modifier))
            }
        }
    }
}

/**
 * Page of a person (T-053b): profile column on the left (photo, name, facts, biography), tabs on the right.
 * "Filmography" shows all titles of the person: titles in the own playlist are normal cards, the others are dimmed and marked
 * "Not in your playlist". Overview lists the titles that are in the playlist.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun PersonScreen(ref: PersonRef, all: List<Item>, onOpen: (Item) -> Unit, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    var info by remember(ref.id) { mutableStateOf<PersonInfo?>(null) }
    var loaded by remember(ref.id) { mutableStateOf(false) }
    LaunchedEffect(ref.id) { info = CreditsRepo.person(ref.id); loaded = true }
    // Every title of the person, with its playlist item when it is in the own playlist
    val entries by produceState(emptyList<FilmoEntry>(), info, all) {
        val i = info ?: return@produceState
        value = withContext(Dispatchers.Default) {
            val idx = LibMatch.indexFor(all)
            // Second try by cleaned title: provider names like "Heart of the Beast (2026) 4K" or "EN - …" that the
            // TMDB match misses (copies by cleaned title, built once per playlist)
            val copies = VersionIndex.get(all)
            val list = i.titles.map { r ->
                val y = r.year?.toIntOrNull()
                FilmoEntry(r.title, y, r.isTv, r.poster, idx.find(r) ?: PersonFilmoLogic.findCopy(r.title, y, r.isTv, copies[LangVersionsLogic.titleKey(r.title)].orEmpty()))
            }
            // The title they came from is always included (TMDB does not know every work for some people)
            val origin = ref.from?.let { id -> all.firstOrNull { it.id == id } }
            if (origin != null && list.none { it.item?.id == origin.id })
                listOf(FilmoEntry(origin.title, origin.year, origin.kind == Kind.SERIES, origin.logo, origin)) + list
            else list
        }
    }
    val owned = entries.mapNotNull { it.item }
    var expanded by remember(ref.id) { mutableStateOf(false) }
    var overflow by remember(ref.id) { mutableStateOf(false) }
    // Tabs: 0 overview, 1 filmography (opens first, like the design)
    var tab by remember(ref.id) { mutableIntStateOf(1) }
    // Filmography filter: 0 all, 1 movies, 2 series
    var kindFilter by remember(ref.id) { mutableIntStateOf(0) }
    val first = remember { FocusRequester() }
    // T-069d: as soon as the first card is laid out (before: after 150 ms). In the filmography every card takes the focus.
    val canFocus = if (tab == 0) owned.isNotEmpty() else entries.isNotEmpty()
    LaunchedEffect(canFocus) { if (canFocus) focusSoon(150) { runCatching { first.requestFocus() }.getOrDefault(false) } }
    // A title that is not loaded yet: OK asks the provider for it (one search), then opens it when it is there
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var finding by remember(ref.id) { mutableStateOf<String?>(null) }
    val notFound = remember(ref.id) { androidx.compose.runtime.mutableStateListOf<String>() }
    val onFind: (FilmoEntry) -> Unit = find@{ e ->
        val key = e.title + "|" + e.year
        if (finding != null || key in notFound) return@find
        finding = key
        scope.launch {
            val u = PlaylistStore.shownUrl
            val src = u?.let { StalkerLogic.parse(it) }
            val fresh = if (u != null && src != null) withContext(Dispatchers.IO) { ProviderSearch.run(ctx, u, src, LangVersionsLogic.searchName(e.title), if (e.isTv) Kind.SERIES else Kind.MOVIE) } else emptyList()
            val hit = PersonFilmoLogic.findCopy(e.title, e.year, e.isTv, fresh) ?: withContext(Dispatchers.Default) {
                val w = PersonFilmoLogic.keyWord(e.title)
                PersonFilmoLogic.findCopy(e.title, e.year, e.isTv, if (w.isEmpty()) emptyList() else PlaylistStore.channels.filter { it.title.contains(w, ignoreCase = true) })
            }
            finding = null
            if (hit != null) onOpen(hit) else notFound.add(key)
        }
    }
    val tabNames = listOf("Übersicht", "Filmografie")

    Box(Modifier.fillMaxSize().background(Bg)) {
        Row(Modifier.fillMaxSize().padding(horizontal = DS.PageX, vertical = 36.dp), horizontalArrangement = Arrangement.spacedBy(36.dp)) {
            // Left: profile, facts and biography
            Column(Modifier.width(380.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Box(Modifier.size(170.dp).clip(CircleShape).background(Surf)) {
                    val ph = info?.photo ?: ref.photo
                    if (ph != null) AsyncImage(ph, ref.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    else Text(raw = true, text = ref.name.take(1), color = Color.White, fontSize = 60.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.align(Alignment.Center))
                }
                Text(raw = true, text = ref.name, color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val i = info
                val dept = i?.dept?.let { when (it) { "Directing" -> "Regie"; "Acting" -> "Schauspiel"; "Writing" -> "Drehbuch"; else -> it } }
                if (dept != null) Text(dept, color = Muted, fontSize = 15.sp)
                // Facts card
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(DS.RadiusM)).background(Surf).padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    i?.born?.let { FactRow("Geboren", it) }
                    i?.place?.let { FactRow("Geburtsort", it) }
                    if (i != null) FactRow("Titel", i.titles.size.toString())
                }
                // Biography card
                val bio = i?.bio
                if (bio != null) Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(DS.RadiusM)).background(Surf).padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("Biografie", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(raw = true, text = bio, color = DS.TextSoft, fontSize = 15.sp, lineHeight = 22.sp,
                        maxLines = if (expanded) Int.MAX_VALUE else 6, overflow = TextOverflow.Ellipsis,
                        onTextLayout = { if (!expanded) overflow = it.hasVisualOverflow })
                    if (overflow || expanded) SmallPill(if (expanded) "Weniger" else "Mehr lesen", trailing = if (expanded) AIcon.Up else AIcon.Down) { expanded = !expanded }
                } else if (loaded && i == null) Text("Infos konnten nicht geladen werden.", color = Muted, fontSize = 15.sp)
            }
            // Right: tabs and the selected tab
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    tabNames.forEachIndexed { n, name ->
                        PillButton(name, light = tab == n, raw = false) { tab = n }
                    }
                }
                when (tab) {
                    0 -> OverviewTab(owned, onOpen, first)
                    else -> FilmographyTab(entries, kindFilter, { kindFilter = it }, onOpen, first, loaded && info == null, finding, notFound, onFind)
                }
            }
        }
    }
}

@Composable
private fun FactRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, color = Muted, fontSize = 14.sp, modifier = Modifier.width(110.dp))
        Text(raw = true, text = value, color = Color.White, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun OverviewTab(owned: List<Item>, onOpen: (Item) -> Unit, first: FocusRequester) {
    Text(
        if (owned.isEmpty()) "Keine Titel in deiner Playlist" else "In deiner Playlist  ·  ${owned.size}",
        color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold
    )
    if (owned.isNotEmpty()) LazyRow(
        Modifier.offset(x = (-14).dp),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 18.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        items(owned.size) { n ->
            val it = owned[n]
            PosterCard(it, { onOpen(it) }, Modifier.width(150.dp).then(if (n == 0) Modifier.focusRequester(first) else Modifier))
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun FilmographyTab(
    entries: List<FilmoEntry>, kindFilter: Int, onFilter: (Int) -> Unit, onOpen: (Item) -> Unit, first: FocusRequester, failed: Boolean,
    finding: String?, notFound: List<String>, onFind: (FilmoEntry) -> Unit
) {
    val shown = PersonFilmoLogic.visible(entries, kindFilter)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            Lang.tr("In deiner Playlist: {0} von {1}").replace("{0}", PersonFilmoLogic.inPlaylist(entries).toString()).replace("{1}", entries.size.toString()),
            color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, raw = true, modifier = Modifier.weight(1f)
        )
        listOf("Alle", "Filme", "Serien").forEachIndexed { n, name ->
            PillButton(name, light = kindFilter == n) { onFilter(n) }
        }
    }
    when {
        entries.isEmpty() && failed -> Text("Keine Titel in deiner Playlist", color = Muted, fontSize = 16.sp)
        shown.isEmpty() -> Text("Keine Titel für diesen Filter.", color = Muted, fontSize = 16.sp)
        else -> LazyVerticalGrid(
            columns = GridCells.Adaptive(150.dp),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            items(shown.size) { n ->
                val e = shown[n]
                val mod = Modifier.fillMaxWidth().then(if (n == 0) Modifier.focusRequester(first) else Modifier)
                val item = e.item
                if (item != null) PosterCard(item, { onOpen(item) }, mod)
                else {
                    val key = e.title + "|" + e.year
                    MissingCard(e, mod, finding == key, key in notFound) { onFind(e) }
                }
            }
        }
    }
}

/**
 * A title of the person that is not in the loaded playlist yet: dimmed but focusable (so the grid scrolls through every
 * title). OK looks for it on the provider ([searching]); [gone] = the provider does not have it.
 */
@Composable
private fun MissingCard(e: FilmoEntry, modifier: Modifier, searching: Boolean, gone: Boolean, onFind: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(DS.RadiusM)
    Column(modifier.graphicsLayer { alpha = if (f) 1f else if (gone) 0.35f else 0.6f }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(shape).background(Surf)
                .border(if (f) 3.dp else 0.dp, Color.White, shape)
                .onFocusChanged { f = it.isFocused }
                .clickable(onClick = onFind),
            contentAlignment = Alignment.Center
        ) {
            if (e.poster != null) AsyncImage(e.poster, e.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(Color(0x88000000)).padding(8.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (searching) Spinner(Color.White, Modifier.size(28.dp))
                    Text(raw = true, text = when {
                        searching -> "Looking on your provider…"
                        gone -> "Not on your provider"
                        else -> "Not loaded yet"
                    }, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    if (f && !searching && !gone) Text(raw = true, text = "Press OK to find it", color = Color(0xCCFFFFFF), fontSize = 12.sp, textAlign = TextAlign.Center)
                }
            }
        }
        Text(raw = true, text = e.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        e.year?.let { Text(raw = true, text = it.toString(), color = Muted, fontSize = 13.sp) }
    }
}
