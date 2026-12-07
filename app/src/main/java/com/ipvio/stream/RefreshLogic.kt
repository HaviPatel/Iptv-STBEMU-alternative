package com.ipvio.stream

/**
 * Refresh button (tvOS look): what changed between the list before and after a refresh. Titles are compared by
 * kind and name, not by entry id, because ids are hashes of the play address and a provider may change those.
 * No Android imports, so JVM tests can cover it.
 */
object RefreshLogic {
    /** Key of one title: kind plus the name in lower case without extra spaces. */
    fun key(kind: String, title: String): String = kind + "|" + title.trim().lowercase().replace(WS, " ")

    /** How many keys of [after] were not in [before]. */
    fun added(before: Set<String>, after: Collection<String>): Int = after.toHashSet().count { it !in before }

    /** Short line shown when the refresh finished. */
    fun message(newMovies: Int, newSeries: Int): String {
        if (newMovies <= 0 && newSeries <= 0) return "Lists are up to date · nothing new"
        val parts = listOfNotNull(
            if (newMovies > 0) count(newMovies, "new movie", "new movies") else null,
            if (newSeries > 0) count(newSeries, "new series", "new series") else null
        )
        return "Lists updated · " + parts.joinToString(" · ")
    }

    private fun count(n: Int, one: String, many: String) = "$n " + if (n == 1) one else many

    private val WS = Regex("\\s+")
}
