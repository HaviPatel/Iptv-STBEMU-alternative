package com.ipvio.stream

import org.junit.Assert.assertEquals
import org.junit.Test

class RefreshLogicTest {
    @Test
    fun keyIgnoresCaseAndExtraSpaces() {
        assertEquals(RefreshLogic.key("MOVIE", "Pushpa 2"), RefreshLogic.key("MOVIE", "  pushpa   2 "))
    }

    @Test
    fun sameTitleOfAnotherKindIsADifferentKey() {
        assert(RefreshLogic.key("MOVIE", "Drishyam") != RefreshLogic.key("SERIES", "Drishyam"))
    }

    @Test
    fun countsOnlyTitlesThatWereNotThereBefore() {
        val before = setOf(RefreshLogic.key("MOVIE", "Leo"), RefreshLogic.key("MOVIE", "RRR"))
        val after = listOf(RefreshLogic.key("MOVIE", "Leo"), RefreshLogic.key("MOVIE", "RRR"), RefreshLogic.key("MOVIE", "Devara"), RefreshLogic.key("MOVIE", "devara"))
        assertEquals(1, RefreshLogic.added(before, after))
    }

    @Test
    fun messageWhenNothingIsNew() {
        assertEquals("Lists are up to date · nothing new", RefreshLogic.message(0, 0))
    }

    @Test
    fun messageWithMoviesAndSeries() {
        assertEquals("Lists updated · 12 new movies · 1 new series", RefreshLogic.message(12, 1))
        assertEquals("Lists updated · 1 new movie", RefreshLogic.message(1, 0))
    }
}
