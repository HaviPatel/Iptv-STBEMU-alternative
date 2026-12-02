package com.ipvio.stream

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * Series with a placeholder (round 21): when loading an Xtream playlist via the API, each series has only one
 * entry in the list. The app fetches its episodes here when the series is opened or played – one request instead of
 * tens of thousands while loading. The result is remembered for the session.
 */
object LazySeries {
    /** [plan]/[parts]: Stalker series opened season by season; [parts] = seasons with episodes still to fetch. */
    private class Hit(
        val item: Item, val at: Long,
        val plan: StalkerApi.SeasonPlan? = null, val parts: Map<Int, StalkerApi.SeasonPart> = emptyMap()
    ) { val partial: Boolean get() = parts.values.any { it.nextPage > 0 } }
    private val stepLock = Mutex()

    private val done = ConcurrentHashMap<String, Hit>()
    private const val MAX_AGE = 30 * 60_000L

    fun isStub(i: Item): Boolean = XtreamLogic.isLazy(i) || StalkerLogic.isLazy(i)

    /** The series with its real episodes if already loaded; otherwise the series itself. */
    fun full(i: Item): Item {
        if (!isStub(i)) return i
        val h = done[i.id] ?: return i
        return if (System.currentTimeMillis() - h.at < MAX_AGE) h.item else i
    }

    fun loaded(i: Item): Boolean = !isStub(i) || full(i) !== i

    /** Forget everything (new playlist loaded). */
    fun clear() = done.clear()

    private fun fresh(i: Item): Hit? = done[i.id]?.takeIf { System.currentTimeMillis() - it.at < MAX_AGE }

    /** Seasons of an opened series, also those whose episodes are not fetched yet. */
    fun seasonsOf(i: Item): List<Int> =
        (full(i).episodes.map { it.season } + (fresh(i)?.parts?.keys ?: emptySet())).distinct().sorted()

    /** Season [season] has episodes that are not fetched yet. */
    fun hasMore(i: Item, season: Int): Boolean = (fresh(i)?.parts?.get(season)?.nextPage ?: 0) > 0

    /**
     * Season by season (Apple series page): Stalker series get their season list first and only the episodes of
     * [want] (or of the first season); the rest follows with [loadMore]. Other sources load as [load]. null = no answer.
     */
    /** The series was opened season by season and has seasons still to fetch. */
    fun partial(i: Item): Boolean = fresh(i)?.partial == true

    suspend fun loadLazy(ctx: Context, i: Item, want: Int?): Item? {
        if (fresh(i) == null) {
            if (!isStub(i)) return i
            val sUrls = StalkerLogic.lazyUrls(i)
            // Xtream and series combined from several portals: everything at once, as before
            if (sUrls.size != 1) return load(ctx, i)
            val plan = withContext(Dispatchers.IO) { StalkerApi.seasonPlan(sUrls[0].first) } ?: return null
            done[i.id] = Hit(i.copy(episodes = plan.episodes), System.currentTimeMillis(), plan, plan.pending)
        }
        val h = fresh(i) ?: return null
        val target = want?.takeIf { it in h.parts } ?: if (h.item.episodes.isEmpty()) h.parts.keys.minOrNull() else null
        if (target != null && h.item.episodes.none { it.season == target }) loadMore(ctx, i, target)
        return fresh(i)?.item
    }

    /** Next part of season [season] (about [StalkerApi.SEASON_STEP] episodes). Returns the series with them; null = no answer. */
    suspend fun loadMore(ctx: Context, i: Item, season: Int): Item? = stepLock.withLock {
        val h = fresh(i) ?: return@withLock null
        val plan = h.plan ?: return@withLock h.item
        val part = h.parts[season]?.takeIf { it.nextPage > 0 } ?: return@withLock h.item
        val (eps, np) = withContext(Dispatchers.IO) { StalkerApi.seasonStep(plan, season, part) } ?: return@withLock null
        val merged = (h.item.episodes + eps).distinctBy { (it.season.toLong() shl 32) or (it.num.toLong() and 0xFFFFFFFFL) }
            .sortedWith(compareBy({ it.season }, { it.num }))
        val r = h.item.copy(episodes = merged)
        done[i.id] = Hit(r, System.currentTimeMillis(), plan, h.parts + (season to np))
        r
    }

    /** Load episodes. null = the provider does not respond (network, login). */
    suspend fun load(ctx: Context, i: Item): Item? {
        // Opened season by season before: fetch the remaining seasons (classic page, phone remote)
        fresh(i)?.takeIf { it.partial }?.let { h ->
            for (season in h.parts.keys.toList()) {
                while (hasMore(i, season)) { loadMore(ctx, i, season) ?: return full(i).takeIf { it !== i } }
            }
            return full(i)
        }
        val have = full(i)
        if (have !== i) return have
        // Stalker portal: seasons and episodes via the portal's API
        val sUrls = StalkerLogic.lazyUrls(i)
        if (sUrls.isNotEmpty()) return withContext(Dispatchers.IO) {
            var eps: List<Episode>? = null
            for ((url, label) in sUrls) {
                val l = StalkerApi.episodeList(url) ?: continue
                eps = if (eps == null) l else MultiLogic.mergeEpisodes(eps, l, label.ifBlank { "2" })
            }
            val e = eps ?: return@withContext null
            if (e.isEmpty()) return@withContext null
            val r = i.copy(episodes = e)
            done[i.id] = Hit(r, System.currentTimeMillis())
            r
        }
        val parts = XtreamLogic.lazyParts(i)
        if (parts.isEmpty()) return i
        return withContext(Dispatchers.IO) {
            val api = PlaylistStore.xtreamApi(ctx)
            var eps: List<Episode>? = null
            for ((url, label, season) in parts) {
                val (acct, sid) = XtreamLogic.parseLazy(url) ?: continue
                // #151: a combined series has one placeholder per season; episodes numbered from season 1 move to that season
                val l = SeasonMergeLogic.remap(api.episodeList(acct, sid) ?: continue, season)
                eps = if (eps == null) l else MultiLogic.mergeEpisodes(eps, l, label.ifBlank { "2" })
            }
            val e = eps ?: return@withContext null
            if (e.isEmpty()) return@withContext null
            val r = i.copy(episodes = e)
            done[i.id] = Hit(r, System.currentTimeMillis())
            r
        }
    }
}
