package com.ipvio.stream

import java.net.URLDecoder
import java.net.URLEncoder

/**
 * B-052: copies of the watched titles, so "History" still shows a title after a restart when the title came from a page the
 * app loaded on demand (Stalker categories load their older pages only when they are opened, so such titles are not in the
 * saved list). Pure, no Android imports. One line per title, fields tab-separated and URL-encoded. Episodes are kept only for
 * short lists (the one placeholder episode of a series that loads its episodes later); a full episode list is not copied.
 */
object HistoryItemsLogic {
    const val MAX_EPISODES = 30

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun dec(s: String) = URLDecoder.decode(s, "UTF-8")
    private fun encN(s: String?) = if (s == null) "" else "=" + enc(s)
    private fun decN(s: String) = if (s.isEmpty()) null else dec(s.substring(1))

    private fun encVariant(v: Variant) = listOf(enc(v.url), encN(v.label), encN(v.quality), encN(v.lang)).joinToString("~")
    private fun decVariant(s: String): Variant? {
        val p = s.split('~')
        if (p.size != 4) return null
        return Variant(dec(p[0]), decN(p[1]) ?: "", decN(p[2]), decN(p[3]))
    }

    private fun encEpisode(e: Episode) = listOf(
        e.season.toString(), e.num.toString(), enc(e.title), enc(e.url), encN(e.quality), enc(e.variants.joinToString("|") { encVariant(it) })
    ).joinToString(",")

    private fun decEpisode(s: String): Episode? {
        val p = s.split(',')
        if (p.size != 6) return null
        val vars = dec(p[5]).split('|').filter { it.isNotEmpty() }.mapNotNull { decVariant(it) }
        return Episode(p[0].toIntOrNull() ?: return null, p[1].toIntOrNull() ?: return null, dec(p[2]), dec(p[3]), vars, decN(p[4]))
    }

    fun encodeItem(i: Item): String {
        val eps = if (i.episodes.size in 1..MAX_EPISODES) i.episodes.joinToString(";") { encEpisode(it) } else ""
        return listOf(
            enc(i.id), i.kind.name, enc(i.title), i.year?.toString() ?: "", enc(i.url), encN(i.logo), enc(i.group),
            encN(i.quality), encN(i.tvgId), enc(i.lang), i.src.toString(), i.added.toString(), i.tmdb.toString(), enc(eps)
        ).joinToString("\t")
    }

    fun decodeItem(line: String): Item? = runCatching {
        val p = line.split('\t')
        if (p.size != 14 || p[0].isEmpty()) return null
        val kind = Kind.values().firstOrNull { it.name == p[1] } ?: return null
        val eps = dec(p[13]).split(';').filter { it.isNotEmpty() }.mapNotNull { decEpisode(it) }
        Item(
            dec(p[0]), kind, dec(p[2]), p[3].toIntOrNull(), dec(p[4]), decN(p[5]), dec(p[6]), eps,
            decN(p[7]), decN(p[8]), dec(p[9]), p[10].toIntOrNull() ?: 0, p[11].toLongOrNull() ?: 0L, p[12].toIntOrNull() ?: 0
        )
    }.getOrNull()

    fun encode(items: Collection<Item>): String = items.joinToString("\n") { encodeItem(it) }

    fun decode(text: String?): List<Item> =
        if (text.isNullOrBlank()) emptyList() else text.lines().mapNotNull { if (it.isBlank()) null else decodeItem(it) }

    /** Keeps only the copies of titles that are still in the history ([ids]), in history order. */
    fun keep(items: Map<String, Item>, ids: List<String>): List<Item> = ids.mapNotNull { items[it] }
}
