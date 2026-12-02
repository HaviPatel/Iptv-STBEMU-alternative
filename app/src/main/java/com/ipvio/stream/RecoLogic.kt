package com.ipvio.stream

/** Search on the provider: keep only titles that contain every word of the query (a portal may ignore the search). */
object ProviderSearchLogic {
    fun words(q: String): List<String> = q.lowercase().split(Regex("\\s+")).map { LibMatch.norm(it) }.filter { it.isNotEmpty() }
    fun matches(title: String, q: String): Boolean {
        val w = words(q)
        if (w.isEmpty()) return false
        val t = LibMatch.norm(title)
        return w.all { t.contains(it) }
    }
}

/**
 * Rules of the "Top picks for you" recommendations (Apple-style home), without Android, testable.
 *
 * Taste = the genres of what was watched, recent titles weigh more. A candidate scores by how well its genres fit
 * that taste, how good it is (rating, votes) and how new it is. Without any history the taste is empty and only
 * quality and age count.
 */
object RecoLogic {
    /** One title to rank: [genres] = TMDB genre ids, [rating] 0..10 or null, [year] or null. */
    data class Cand(val key: String, val genres: List<Int>, val rating: Double?, val votes: Int, val year: Int?)

    /** Genre weights from the watched titles' genre lists, most recent first (the first one counts most). */
    fun genreWeights(history: List<List<Int>>): Map<Int, Double> {
        val w = HashMap<Int, Double>()
        history.forEachIndexed { i, gs ->
            val f = 1.0 / (1.0 + 0.15 * i)
            for (g in gs.distinct()) w[g] = (w[g] ?: 0.0) + f
        }
        return w
    }

    /** The [n] strongest genres of a taste, strongest first. */
    fun topGenres(w: Map<Int, Double>, n: Int): List<Int> =
        w.entries.sortedWith(compareByDescending<Map.Entry<Int, Double>> { it.value }.thenBy { it.key }).take(n).map { it.key }

    /** How well [genres] fit the taste, 0..1 (share of the taste's weight the title's genres cover). */
    fun affinity(genres: List<Int>, w: Map<Int, Double>): Double {
        if (w.isEmpty() || genres.isEmpty()) return 0.0
        val total = w.values.sum()
        if (total <= 0.0) return 0.0
        val top = w.values.maxOrNull() ?: return 0.0
        // Best single genre match counts most, further matches add a little
        val hits = genres.distinct().mapNotNull { w[it] }.sortedDescending()
        if (hits.isEmpty()) return 0.0
        val best = hits.first() / top
        val extra = hits.drop(1).sum() / total
        return (0.8 * best + 0.2 * extra).coerceIn(0.0, 1.0)
    }

    /** Quality 0..1: rating, pulled towards an average 6.0 while there are few votes. */
    fun quality(rating: Double?, votes: Int): Double {
        val r = rating ?: return 0.45
        val v = votes.coerceAtLeast(0).toDouble()
        val trust = v / (v + 400.0)
        val shrunk = trust * r + (1 - trust) * 6.0
        return ((shrunk - 4.0) / 5.0).coerceIn(0.0, 1.0)
    }

    /** Newness 0..1: this or last year = 1, then less each year, nothing after 15 years. */
    fun recency(year: Int?, nowYear: Int): Double {
        val y = year ?: return 0.3
        val age = (nowYear - y).coerceAtLeast(0)
        return (1.0 - (age - 1).coerceAtLeast(0) / 14.0).coerceIn(0.0, 1.0)
    }

    fun score(c: Cand, w: Map<Int, Double>, nowYear: Int): Double {
        val q = quality(c.rating, c.votes)
        val n = recency(c.year, nowYear)
        return if (w.isEmpty()) 0.6 * q + 0.4 * n
        else 0.55 * affinity(c.genres, w) + 0.30 * q + 0.15 * n
    }

    /** Candidates ranked best first, each [Cand.key] once, at most [limit]. */
    fun rank(cands: List<Cand>, w: Map<Int, Double>, nowYear: Int, limit: Int): List<Cand> {
        val seen = HashSet<String>()
        return cands.asSequence()
            .map { it to score(it, w, nowYear) }
            .sortedByDescending { it.second }
            .map { it.first }
            .filter { seen.add(it.key) }
            .take(limit)
            .toList()
    }

    /**
     * A title for "Because you watched" / "More like this". [lang] = provider language ("?" unknown), [group] = provider
     * category, [kids] = animation/family/kids content, [franchise] = first words of the cleaned title.
     */
    data class Sim(
        val key: String, val lang: String, val group: String, val genres: List<Int>, val year: Int?,
        val rating: Double?, val votes: Int, val tmdb: Int, val kids: Boolean, val franchise: String
    )

    private val KIDS_GENRES = setOf(16, 10751, 10762)
    private val KIDS_WORDS = Regex("""(?i)\b(kids?|children|cartoons?|animation|anime|junior|family)\b""")

    /** Kids/animation content: by TMDB genres, else by words in the category or title. */
    fun isKids(genres: List<Int>, group: String, title: String): Boolean =
        genres.any { it in KIDS_GENRES } || KIDS_WORDS.containsMatchIn(group) || KIDS_WORDS.containsMatchIn(title)

    private val NON_WORD = Regex("""[^\p{L}0-9 ]""")
    private val ARTICLES = setOf("the", "a", "an")

    /** First two words of a title (letters and digits, a leading "the"/"a" skipped), to keep one franchise from filling a row. */
    fun franchise(title: String): String =
        NON_WORD.replace(title.lowercase(), " ").split(' ').filter { it.isNotBlank() }
            .let { w -> if (w.size > 2 && w[0] in ARTICLES) w.drop(1) else w }.take(2).joinToString(" ")

    /**
     * Titles like [src], best first. Rules: same language when [src]'s language is known; no kids titles for a grown-up
     * title; at least one shared genre when both genres are known; at most 2 of one franchise. Score: shared genres,
     * same provider category, close year, quality, and a bonus when TMDB lists it as similar ([similarTmdb]).
     */
    fun similarTo(src: Sim, cands: List<Sim>, similarTmdb: Set<Int>, nowYear: Int, limit: Int): List<Sim> {
        val perFranchise = HashMap<String, Int>()
        val srcFr = src.franchise
        return cands.asSequence()
            .filter { it.key != src.key }
            .filter { src.lang == LangTagLogic.UNKNOWN || it.lang == src.lang }
            .filter { src.kids || !it.kids }
            .filter { src.genres.isEmpty() || it.genres.isEmpty() || it.genres.any { g -> g in src.genres } }
            .map { c ->
                val inter = c.genres.count { it in src.genres }.toDouble()
                val union = (c.genres + src.genres).distinct().size.coerceAtLeast(1)
                val genre = if (src.genres.isEmpty() || c.genres.isEmpty()) 0.25 else inter / union
                val sameGroup = if (c.group.isNotBlank() && c.group == src.group) 1.0 else 0.0
                val years = if (c.year != null && src.year != null) (1.0 - kotlin.math.abs(c.year - src.year) / 15.0).coerceIn(0.0, 1.0) else 0.4
                val tm = if (c.tmdb > 0 && c.tmdb in similarTmdb) 1.0 else 0.0
                c to (0.40 * genre + 0.12 * sameGroup + 0.13 * years + 0.15 * quality(c.rating, c.votes) + 0.05 * recency(c.year, nowYear) + 0.25 * tm)
            }
            .sortedByDescending { it.second }
            .map { it.first }
            .filter { c ->
                val f = c.franchise
                if (f.isEmpty()) true
                else if (f == srcFr) (perFranchise.merge(f, 1, Int::plus) ?: 1) <= 1
                else (perFranchise.merge(f, 1, Int::plus) ?: 1) <= 2
            }
            .take(limit)
            .toList()
    }

    /** Lists taken in turns (a, b, c, a, b, c …), so each source gets places near the top. */
    fun <T> interleave(lists: List<List<T>>): List<T> {
        val out = ArrayList<T>()
        val max = lists.maxOfOrNull { it.size } ?: 0
        for (i in 0 until max) for (l in lists) if (i < l.size) out.add(l[i])
        return out
    }
}
