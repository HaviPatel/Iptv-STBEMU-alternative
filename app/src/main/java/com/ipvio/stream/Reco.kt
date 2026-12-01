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

    /** Blocking; call off the main thread. Returns the titles that were new to the playlist. */
    fun run(ctx: Context, u: String, src: StalkerLogic.Source, q: String): List<Item> {
        val key = u + "|" + LibMatch.norm(q)
        synchronized(done) { if (!done.add(key)) return emptyList() }
        val m3u = runCatching { StalkerApi.searchVod(src, q) }.getOrDefault("")
        if (m3u.isBlank()) return emptyList()
        val found = runCatching { M3uParser.parse("#EXTM3U\n$m3u") }.getOrDefault(emptyList())
            .filter { ProviderSearchLogic.matches(it.title, q) }
        if (found.isEmpty()) return emptyList()
        return runCatching { PlaylistStore.appendItems(ctx, u, found) }.getOrDefault(emptyList())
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
            val items = out.values.take(LIMIT)
            last = Result(sig, System.currentTimeMillis(), items)
            items
        }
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
        for (r in misses.take(MAX_SEARCHES)) {
            if (got.size >= want) break
            val m3u = runCatching { StalkerApi.searchVod(src, r.title) }.getOrDefault("")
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
