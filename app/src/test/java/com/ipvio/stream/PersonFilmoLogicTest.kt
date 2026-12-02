package com.ipvio.stream

import org.junit.Assert.assertEquals
import org.junit.Test

class PersonFilmoLogicTest {
    private fun e(title: String, year: Int?, tv: Boolean, owned: Boolean) =
        FilmoEntry(title, year, tv, null, if (owned) Item(title, if (tv) Kind.SERIES else Kind.MOVIE, title, year, "u", null, "g") else null)

    private val all = listOf(
        e("Old film", 1990, false, true),
        e("New film", 2020, false, false),
        e("Show", 2015, true, true),
        e("No year", null, false, false)
    )

    @Test fun allTitlesAreShownNewestFirst() {
        assertEquals(listOf("New film", "Show", "Old film", "No year"), PersonFilmoLogic.visible(all, 0).map { it.title })
    }

    @Test fun kindFilterMoviesAndSeries() {
        assertEquals(listOf("New film", "Old film", "No year"), PersonFilmoLogic.visible(all, 1).map { it.title })
        assertEquals(listOf("Show"), PersonFilmoLogic.visible(all, 2).map { it.title })
    }

    @Test fun countsTitlesInThePlaylist() {
        assertEquals(2, PersonFilmoLogic.inPlaylist(all))
    }

    private fun it(id: String, title: String, year: Int?, kind: Kind = Kind.MOVIE, q: String? = null) =
        Item(id, kind, title, year, "u$id", null, "g", quality = q)

    @Test fun findsProviderCopyWithTagsAndYearInTheName() {
        val c = listOf(it("1", "Heart of the Beast (2026) 4K", null), it("2", "Heartbeat", 2026))
        assertEquals("1", PersonFilmoLogic.findCopy("Heart of the Beast", 2026, false, c)?.id)
    }

    @Test fun yearMayDifferByOneButNotMore() {
        assertEquals("1", PersonFilmoLogic.findCopy("Fury", 2014, false, listOf(it("1", "Fury", 2015)))?.id)
        assertEquals(null, PersonFilmoLogic.findCopy("Fury", 2014, false, listOf(it("1", "Fury", 2019))))
    }

    @Test fun kindMustMatch() {
        assertEquals(null, PersonFilmoLogic.findCopy("Fury", 2014, true, listOf(it("1", "Fury", 2014))))
        assertEquals("2", PersonFilmoLogic.findCopy("Fury", 2014, true, listOf(it("1", "Fury", 2014), it("2", "Fury", 2014, Kind.SERIES)))?.id)
    }

    @Test fun bestQualityCopyWins() {
        val c = listOf(it("sd", "Troy", 2004, q = "SD"), it("uhd", "Troy", 2004, q = "4K"), it("hd", "Troy", 2004, q = "HD"))
        assertEquals("uhd", PersonFilmoLogic.findCopy("Troy", 2004, false, c)?.id)
    }

    @Test fun keyWordIsTheLongestWord() {
        assertEquals("Hollywood", PersonFilmoLogic.keyWord("Once Upon a Time in Hollywood"))
    }
}
