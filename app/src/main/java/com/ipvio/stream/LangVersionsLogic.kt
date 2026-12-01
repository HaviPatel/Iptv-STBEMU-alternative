package com.ipvio.stream

/**
 * Apple-style: one poster per movie, its copies grouped by language (without Android, testable).
 *
 * Copies of the same movie: same cleaned title (tags like "4K", "HINDI", "DUB" and brackets removed) and the same
 * year, or a year missing on one side. A copy's language is the item's [Item.lang] (from the provider's category name);
 * "dubbed" = category or title says DUB. Each language offers its best copy (highest quality).
 */
object LangVersionsLogic {
    private val BRACKETS = Regex("""\([^)]*\)|\[[^\]]*]""")
    private val TAGS = Regex(
        """(?i)\b(hindi|tamil|telugu|malayalam|kannada|punjabi|urdu|bengali|marathi|gujarati|english|dub|dubbed|dual audio|multi audio|""" +
            """4k|uhd|2160p|1080p|720p|480p|fhd|hd|sd|hdr|hdr10|dv|hevc|x265|h265|cam|hdcam|hdts|hq|org|original|new)\b"""
    )
    private val DUB = Regex("""(?i)\bdub(bed|b)?\b""")
    private val YEAR = Regex("""\b(19|20)\d{2}\b""")

    /** Comparison key of a title: tags, brackets and the year removed, then letters and digits only. */
    fun titleKey(title: String): String = LibMatch.norm(TAGS.replace(YEAR.replace(BRACKETS.replace(title, " "), " "), " "))

    /** Readable name to look a title up on the provider (tags and brackets removed). */
    fun searchName(title: String): String =
        TAGS.replace(BRACKETS.replace(title, " "), " ").replace(Regex("""[|:\-–]+"""), " ").replace(Regex("""\s+"""), " ").trim()

    fun isDub(i: Item): Boolean = DUB.containsMatchIn(i.group) || DUB.containsMatchIn(i.title)

    private fun sameYear(a: Int?, b: Int?) = a == null || b == null || a == 0 || b == 0 || a == b

    /** The item first, then every other copy of it in [all] (movies with movies, series with series). */
    fun versions(item: Item, all: List<Item>): List<Item> {
        val k = titleKey(item.title)
        if (k.isEmpty()) return listOf(item)
        val out = arrayListOf(item)
        for (x in all) if (x.id != item.id && x.kind == item.kind && sameYear(x.year, item.year) && titleKey(x.title) == k) out.add(x)
        return out
    }

    /** One language choice: [best] = its highest-quality copy, [copies] = all copies in that language, best first. */
    data class LangOption(val lang: String, val dubbed: Boolean, val best: Item, val copies: List<Item>)

    /** Languages of the copies: originals first, then dubs, each sorted by language code. */
    fun options(versions: List<Item>): List<LangOption> =
        versions.groupBy { it.lang }.map { (l, list) ->
            val sorted = list.sortedByDescending { QualityLogic.rank(it.quality) }
            LangOption(l, sorted.all { isDub(it) }, sorted.first(), sorted)
        }.sortedWith(compareBy<LangOption>({ it.dubbed }, { it.lang }))

    /** Choice for playing: the remembered language of this movie, else the profile's languages in order, else the first. */
    fun choose(opts: List<LangOption>, remembered: String?, prefs: List<String>): LangOption? =
        opts.firstOrNull { it.lang == remembered }
            ?: prefs.firstNotNullOfOrNull { p -> opts.firstOrNull { it.lang == p } }
            ?: opts.firstOrNull()

    /** Name shown in the language choice. */
    fun langName(code: String): String = when (code) {
        "hi" -> "Hindi"; "ta" -> "Tamil"; "te" -> "Telugu"; "ml" -> "Malayalam"; "kn" -> "Kannada"; "pa" -> "Punjabi"
        "ur" -> "Urdu"; "bn" -> "Bengali"; "mr" -> "Marathi"; "gu" -> "Gujarati"; "en" -> "English"; "de" -> "German"
        "fr" -> "French"; "es" -> "Spanish"; "it" -> "Italian"; "ar" -> "Arabic"; "tr" -> "Turkish"; "ja" -> "Japanese"
        "ko" -> "Korean"; "zh" -> "Chinese"; "ru" -> "Russian"; "pt" -> "Portuguese"; "tl" -> "Filipino"
        LangTagLogic.UNKNOWN -> "Original"
        else -> LangTagLogic.name(code)
    }

    /**
     * Rows: each title once, shown as the copy in the profile's language when one exists ([index] = copies by
     * [titleKey]). Order of the row is kept.
     */
    fun preferCopies(items: List<Item>, index: Map<String, List<Item>>, prefs: List<String>): List<Item> {
        val seen = HashSet<String>()
        val out = ArrayList<Item>(items.size)
        for (i in items) {
            val k = titleKey(i.title)
            if (k.isNotEmpty() && !seen.add(i.kind.name + k)) continue
            val copies = index[k]?.filter { it.kind == i.kind && sameYear(it.year, i.year) }.orEmpty()
            val pick = prefs.firstNotNullOfOrNull { p -> if (i.lang == p) i else copies.filter { it.lang == p }.maxByOrNull { QualityLogic.rank(it.quality) } } ?: i
            out.add(pick)
        }
        return out
    }

    /** Copies of every movie and series by [titleKey] (built once per playlist, off the main thread). */
    fun index(all: List<Item>): Map<String, List<Item>> {
        val m = HashMap<String, ArrayList<Item>>()
        for (x in all) {
            if (x.kind == Kind.LIVE) continue
            val k = titleKey(x.title)
            if (k.isNotEmpty()) m.getOrPut(k) { ArrayList(2) }.add(x)
        }
        return m
    }

    /** Most watched languages first (from the languages of watched titles, unknown left out). */
    fun learnedPrefs(watchedLangs: List<String>): List<String> =
        watchedLangs.filter { it != LangTagLogic.UNKNOWN && it != LangTagLogic.ADULT }
            .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
}
