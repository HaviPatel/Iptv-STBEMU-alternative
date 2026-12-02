package com.ipvio.stream

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.util.Calendar

/**
 * "Top picks for you" on the Apple-style home ([RecoLogic] has the scoring rules).
 *
 * Names first: TMDB says which titles fit the taste (popular titles in the favourite genres, plus what is trending).
 * Those names are matched against the loaded playlist. For a Stalker portal a name that is not loaded yet is looked up
 * on the portal by name ([StalkerApi.searchVod]), at most [MAX_SEARCHES] per round, so only these few titles are
 * fetched instead of the whole catalogue. The rest of the row is filled with the best loaded titles for the same taste,
 * and without any title info with the newest titles. A result is kept for [KEEP_MS] or until the history changes.
 */
/**
 * Search screen: also ask the provider (Stalker portal) for the typed name, so titles that are not loaded yet show up.
 * Matching titles are added to the playlist (they then appear in the normal results and play like any other title).
 * Each query is asked once per playlist and session.
 */
object ProviderSearch {
    private val done = HashSet<String>()

    /**
     * Blocking; call off the main thread. Returns the titles that were new to the playlist. [kind] = only that list
     * (movie page: movies, series page: series) with 2 pages; null = movies and series (search screen).
     */
    fun run(ctx: Context, u: String, src: StalkerLogic.Source, q: String, kind: Kind? = null): List<Item> {
        val key = u + "|" + (kind?.name ?: "") + "|" + LibMatch.norm(q)
        synchronized(done) { if (!done.add(key)) return emptyList() }
        val types = when (kind) { Kind.MOVIE -> listOf("vod"); Kind.SERIES -> listOf("series"); else -> listOf("vod", "series") }
        val m3u = runCatching { StalkerApi.searchVod(src, q, types, if (kind == null) 3 else 2) }.getOrDefault("")
        if (m3u.isBlank()) return emptyList()
        val found = runCatching { M3uParser.parse("#EXTM3U\n$m3u") }.getOrDefault(emptyList())
            .filter { ProviderSearchLogic.matches(it.title, q) }
        if (found.isEmpty()) return emptyList()
        return runCatching { PlaylistStore.appendItems(ctx, u, found) }.getOrDefault(emptyList())
    }
}

/**
 * Preferred movie languages of the current profile: set by hand (Settings), otherwise learned from what was watched
 * (most watched language first). Used for the language choice on the movie page and for the copies shown in rows.
 */
object LangPref {
    private fun prefs(c: Context) = Profiles.sp(c, "ipvio_langpref")

    fun saved(c: Context): List<String> = prefs(c).getString("movie", "").orEmpty().split(",").map { it.trim() }.filter { it.isNotEmpty() }
    fun set(c: Context, langs: List<String>) { prefs(c).edit().putString("movie", langs.joinToString(",")).apply() }

    /** Saved languages, else the languages of the watched titles in [all] (most watched first). */
    fun get(c: Context, all: List<Item>): List<String> {
        saved(c).takeIf { it.isNotEmpty() }?.let { return it }
        val want = History.ids.toList().take(60).toHashSet()
        if (want.isEmpty()) return emptyList()
        return LangVersionsLogic.learnedPrefs(all.filter { it.id in want && it.kind != Kind.LIVE }.map { it.lang })
    }
}

/** Copies by cleaned title for one playlist (built once, off the main thread). */
object VersionIndex {
    @Volatile private var cache: Pair<List<Item>, Map<String, List<Item>>>? = null
    fun get(all: List<Item>): Map<String, List<Item>> {
        cache?.let { if (it.first === all) return it.second }
        val m = LangVersionsLogic.index(all)
        cache = all to m
        return m
    }
}

object Reco {
    const val LIMIT = 20
    private const val MAX_SEARCHES = 12
    private const val KEEP_MS = 30 * 60_000L
    private val client = Net.base

    private class Result(val sig: String, val at: Long, val items: List<Item>)
    @Volatile private var last: Result? = null
    private val tmdbCache = HashMap<String, List<Ref>>()
    /** Titles already asked on the portal this session (asked again every round before: up to 72 requests). */
    private val portalTried = HashSet<String>()

    /** The last result (shown at once when the home screen opens again). */
    fun cached(): List<Item>? = last?.items

    /** [all] = the whole loaded playlist, [hist] = watched movies/series, most recent first. */
    suspend fun picks(ctx: Context, all: List<Item>, hist: List<Item>): List<Item> {
        val seen = HashSet(History.ids.toList())
        val sig = (PlaylistStore.shownUrl ?: "") + "|" + hist.take(10).joinToString(",") { it.id } + "|" + MetaRepo.enabled()
        last?.let { if (it.sig == sig && System.currentTimeMillis() - it.at < KEEP_MS && it.items.isNotEmpty()) return it.items }
        return withContext(Dispatchers.Default) {
            val nowYear = Calendar.getInstance().get(Calendar.YEAR)
            val weights = RecoLogic.genreWeights(hist.mapNotNull { MetaRepo.cached(it)?.genreIds })
            val out = LinkedHashMap<String, Item>()
            fun add(i: Item) { if (i.kind != Kind.LIVE && i.id !in seen) out.putIfAbsent(keyOf(i), i) }

            // 1. Names from TMDB, matched against what is loaded
            val refs = if (MetaRepo.enabled()) candidates(RecoLogic.topGenres(weights, 2)) else emptyList()
            val idx = LibMatch.indexFor(all)
            val misses = ArrayList<Ref>()
            for (r in refs) {
                if (out.size >= LIMIT) break
                val h = idx.find(r)
                if (h != null) add(h) else misses.add(r)
            }
            // 2. Names that are not loaded: ask the portal for exactly those titles
            if (out.size < LIMIT && misses.isNotEmpty()) for (i in fromPortal(ctx, misses, LIMIT - out.size)) add(i)
            // 3. Fill with the best loaded titles for this taste
            if (out.size < LIMIT) {
                val cands = ArrayList<RecoLogic.Cand>()
                val byKey = HashMap<String, Item>()
                for (i in all) {
                    if (i.kind == Kind.LIVE || i.id in seen) continue
                    val m = MetaRepo.cached(i) ?: continue
                    val k = keyOf(i)
                    if (byKey.containsKey(k)) continue
                    byKey[k] = i
                    cands.add(RecoLogic.Cand(k, m.genreIds, m.rating, m.votes, m.year?.take(4)?.toIntOrNull() ?: i.year))
                }
                for (c in RecoLogic.rank(cands, weights, nowYear, LIMIT * 2)) {
                    if (out.size >= LIMIT) break
                    byKey[c.key]?.let { add(it) }
                }
            }
            // 4. Nothing known about the titles yet (no TMDB key, no info loaded): the newest titles
            if (out.size < LIMIT) {
                for (i in RecentSortLogic.newestN(all.filter { it.kind != Kind.LIVE }, LIMIT * 2) { it.added }) {
                    if (out.size >= LIMIT) break
                    add(i)
                }
            }
            // Languages the profile watches (dubbed copies count as their language); without any, everything
            val langs = LangPref.get(ctx, all)
            val kidsOk = hist.any { RecoLogic.isKids(MetaRepo.cached(it)?.genreIds.orEmpty(), it.group, it.title) }
            val pool = out.values.filter { kidsOk || !RecoLogic.isKids(MetaRepo.cached(it)?.genreIds.orEmpty(), it.group, it.title) }
            val inLang = if (langs.isEmpty()) pool else LangVersionsLogic.preferCopies(pool, VersionIndex.get(all), langs).filter { it.lang in langs }
            val items = (if (inLang.size >= 8) inLang else pool).take(LIMIT)
            last = Result(sig, System.currentTimeMillis(), items)
            items
        }
    }

    private fun simOf(i: Item, m: Meta?): RecoLogic.Sim = RecoLogic.Sim(
        key = keyOf(i), lang = i.lang, group = i.group, genres = m?.genreIds.orEmpty(),
        year = m?.year?.take(4)?.toIntOrNull() ?: i.year, rating = m?.score(), votes = m?.votes ?: 0,
        tmdb = if (i.tmdb > 0) i.tmdb else (m?.tmdbId ?: 0),
        kids = RecoLogic.isKids(m?.genreIds.orEmpty(), i.group, i.title), franchise = RecoLogic.franchise(LangVersionsLogic.searchName(i.title))
    )

    /**
     * Own "More like this" for [item]: loaded titles of the same language and genres ([RecoLogic.similarTo]); TMDB's
     * similar list only adds a bonus, it no longer decides on its own. Each title once.
     */
    suspend fun similar(ctx: Context, item: Item, all: List<Item>, limit: Int = 20): List<Item> {
        val m = MetaRepo.extended(ctx, item)
        val simIds = m?.takeIf { it.tmdbId > 0 }?.let { CreditsRepo.credits(ctx, it) }?.similar?.map { it.tmdbId }?.toHashSet() ?: emptySet<Int>()
        val seen = HashSet(History.ids.toList())
        return withContext(Dispatchers.Default) {
            val nowYear = Calendar.getInstance().get(Calendar.YEAR)
            val src = simOf(item, m)
            val srcKey = LangVersionsLogic.titleKey(item.title)
            val byKey = HashMap<String, Item>()
            val cands = ArrayList<RecoLogic.Sim>()
            for (i in all) {
                if (i.kind == Kind.LIVE || i.id == item.id || i.id in seen) continue
                if (LangVersionsLogic.titleKey(i.title) == srcKey) continue
                val s = simOf(i, MetaRepo.cached(i))
                if (byKey.containsKey(s.key)) continue
                byKey[s.key] = i
                cands.add(s)
            }
            RecoLogic.similarTo(src, cands, simIds, nowYear, limit).mapNotNull { byKey[it.key] }
        }
    }

    /** Own "Because you watched": the first of [srcs] (recently watched) with at least 2 similar titles. */
    suspend fun because(ctx: Context, all: List<Item>, srcs: List<Item>): Pair<Item, List<Item>>? {
        for (src in srcs) {
            val l = similar(ctx, src, all)
            if (BecauseLogic.show(l.size)) return src to l
        }
        return null
    }

    /** One entry per title: the TMDB id when known, otherwise kind, cleaned name and year. */
    private fun keyOf(i: Item): String {
        val t = if (i.tmdb > 0) i.tmdb else (MetaRepo.cached(i)?.tmdbId ?: 0)
        return if (t > 0) i.kind.name + "#" + t else i.kind.name + "|" + LibMatch.norm(i.title) + "|" + (i.year ?: 0)
    }

    /** Title names that fit the taste: popular movies of the favourite genres and this week's trending titles, taken in turns. */
    private suspend fun candidates(genres: List<Int>): List<Ref> = withContext(Dispatchers.IO) {
        val ck = genres.joinToString(",")
        val hit = synchronized(tmdbCache) { tmdbCache[ck] }
        if (hit != null) return@withContext hit
        val key = Config.TMDB_KEY
        val base = "https://api.themoviedb.org/3"
        val lists = ArrayList<List<Ref>>()
        for (g in genres) lists.add(fetch("$base/discover/movie?api_key=$key&language=en-US&sort_by=popularity.desc&vote_count.gte=150&with_genres=$g", false))
        lists.add(fetch("$base/trending/all/week?api_key=$key&language=en-US", null))
        if (genres.isEmpty()) lists.add(fetch("$base/trending/all/week?api_key=$key&language=en-US&page=2", null))
        val refs = RecoLogic.interleave(lists)
        if (refs.isNotEmpty()) synchronized(tmdbCache) { tmdbCache[ck] = refs }
        refs
    }

    /** A TMDB result list as references; [tv] null = read the type per entry (trending mixes movies and series). */
    private fun fetch(url: String, tv: Boolean?): List<Ref> {
        val body = try {
            client.newCall(Request.Builder().url(url).build()).execute().use { r -> if (r.isSuccessful) r.body?.string() else null }
        } catch (e: Exception) {
            null
        } ?: return emptyList()
        val a = runCatching { JSONObject(body).optJSONArray("results") }.getOrNull() ?: return emptyList()
        val out = ArrayList<Ref>()
        for (n in 0 until a.length()) {
            val o = a.optJSONObject(n) ?: continue
            val type = o.optString("media_type")
            if (tv == null && type != "movie" && type != "tv") continue
            val isTv = tv ?: (type == "tv")
            val title = o.optString(if (isTv) "name" else "title")
            if (title.isBlank()) continue
            val alt = o.optString(if (isTv) "original_name" else "original_title").takeIf { it.isNotBlank() && it != title }
            val year = o.optString(if (isTv) "first_air_date" else "release_date").take(4).takeIf { it.length == 4 }
            out.add(Ref(o.optInt("id"), isTv, title, alt, year, o.optString("poster_path").takeIf { it.isNotBlank() }))
        }
        return out
    }

    /** Stalker portal: look the missing names up one by one and add the exact matches to the playlist. */
    private suspend fun fromPortal(ctx: Context, misses: List<Ref>, want: Int): List<Item> = withContext(Dispatchers.IO) {
        val u = PlaylistStore.shownUrl ?: return@withContext emptyList<Item>()
        val src = StalkerLogic.parse(u) ?: return@withContext emptyList<Item>()
        val got = ArrayList<Item>()
        val todo = misses.filter { r -> synchronized(portalTried) { (u + "|" + r.isTv + "|" + LibMatch.norm(r.title)) !in portalTried } }
        for (r in todo.take(MAX_SEARCHES)) {
            if (got.size >= want) break
            synchronized(portalTried) { portalTried.add(u + "|" + r.isTv + "|" + LibMatch.norm(r.title)) }
            val m3u = runCatching { StalkerApi.searchVod(src, r.title, listOf(if (r.isTv) "series" else "vod"), 1) }.getOrDefault("")
            if (m3u.isNotBlank()) {
                val found = runCatching { M3uParser.parse("#EXTM3U\n$m3u") }.getOrDefault(emptyList())
                val hit = LibMatch.Index(found).find(r)
                if (hit != null) {
                    val fresh = runCatching { PlaylistStore.appendItems(ctx, u, listOf(hit)) }.getOrDefault(emptyList())
                    got.add(fresh.firstOrNull() ?: hit)
                }
            }
            delay(150)
        }
        got
    }
}
