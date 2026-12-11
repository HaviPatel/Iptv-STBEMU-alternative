package com.ipvio.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** B-051: the date filters of the Sort menu and the "Added …" text use the provider's calendar date. Synthetic dates. */
class AddedDateLogicTest {
    private fun at(y: Int, m: Int, d: Int, h: Int = 12) = AddedDateLogic.daysFromCivil(y, m, d) * 86_400L + h * 3600L

    // Thursday, 2026-12-10, 18:00 on the TV's wall clock
    private val now = at(2026, 12, 10, 18)
    private val monday = 2
    private val sunday = 1

    @Test fun calendarRoundTrip() {
        assertEquals(0L, AddedDateLogic.daysFromCivil(1970, 1, 1))
        for (d in listOf(-1000L, 0L, 11_016L, 20_797L, 30_000L)) {
            val (y, m, dd) = AddedDateLogic.civilFromDays(d)
            assertEquals(d, AddedDateLogic.daysFromCivil(y, m, dd))
        }
        assertEquals(Triple(2000, 2, 29), AddedDateLogic.ymd(at(2000, 2, 29)))
    }

    @Test fun wallClockAddsTheOffset() {
        // 2026-12-11 02:00 UTC is still 2026-12-10 21:00 at UTC-5
        val utc = at(2026, 12, 11, 2) * 1000L
        assertEquals(at(2026, 12, 10, 21), AddedDateLogic.wallNow(utc, -5 * 3_600_000L))
    }

    @Test fun todayAndYesterday() {
        assertTrue(AddedDateLogic.matches(at(2026, 12, 10, 0), AddedDateLogic.TODAY, now, monday))
        assertTrue(AddedDateLogic.matches(at(2026, 12, 10, 23), AddedDateLogic.TODAY, now, monday))
        assertFalse(AddedDateLogic.matches(at(2026, 12, 9, 23), AddedDateLogic.TODAY, now, monday))
        assertTrue(AddedDateLogic.matches(at(2026, 12, 9, 1), AddedDateLogic.YESTERDAY, now, monday))
        assertFalse(AddedDateLogic.matches(at(2026, 12, 8), AddedDateLogic.YESTERDAY, now, monday))
    }

    @Test fun weeksFollowTheFirstDayOfWeek() {
        // Week starting Monday: 2026-12-07 .. today; last week 2026-11-30 .. 2026-12-06
        assertTrue(AddedDateLogic.matches(at(2026, 12, 7, 0), AddedDateLogic.THIS_WEEK, now, monday))
        assertFalse(AddedDateLogic.matches(at(2026, 12, 6, 23), AddedDateLogic.THIS_WEEK, now, monday))
        assertTrue(AddedDateLogic.matches(at(2026, 12, 6, 23), AddedDateLogic.LAST_WEEK, now, monday))
        assertTrue(AddedDateLogic.matches(at(2026, 11, 30, 0), AddedDateLogic.LAST_WEEK, now, monday))
        assertFalse(AddedDateLogic.matches(at(2026, 11, 29, 23), AddedDateLogic.LAST_WEEK, now, monday))
        // Week starting Sunday: 2026-12-06 belongs to this week
        assertTrue(AddedDateLogic.matches(at(2026, 12, 6), AddedDateLogic.THIS_WEEK, now, sunday))
    }

    @Test fun monthsNewestFirstAndOnlyWithTitles() {
        val added = listOf(at(2026, 12, 1), at(2026, 10, 5), at(2026, 12, 9), at(2025, 1, 31), 0L)
        assertEquals(listOf("m:2026-12", "m:2026-10", "m:2025-01"), AddedDateLogic.months(added))
        assertTrue(AddedDateLogic.matches(at(2026, 10, 31, 23), "m:2026-10", now, monday))
        assertFalse(AddedDateLogic.matches(at(2026, 11, 1, 0), "m:2026-10", now, monday))
        assertTrue(AddedDateLogic.matches(at(2025, 12, 31, 23), "m:2025-12", now, monday))
        assertFalse(AddedDateLogic.matches(at(2026, 1, 1, 0), "m:2025-12", now, monday))
    }

    @Test fun noDatesMeansNoFiltersAndNoText() {
        assertEquals(emptyList<String>(), AddedDateLogic.choices(listOf(0L, 0L)))
        assertFalse(AddedDateLogic.matches(0L, AddedDateLogic.TODAY, now, monday))
        assertNull(AddedDateLogic.kind(0L, now))
        val c = AddedDateLogic.choices(listOf(at(2026, 12, 2)))
        assertEquals(listOf(AddedDateLogic.TODAY, AddedDateLogic.YESTERDAY, AddedDateLogic.THIS_WEEK, AddedDateLogic.LAST_WEEK, "m:2026-12"), c)
    }

    @Test fun kindOfText() {
        assertEquals(0, AddedDateLogic.kind(at(2026, 12, 10, 1), now))
        assertEquals(1, AddedDateLogic.kind(at(2026, 12, 9), now))
        assertEquals(2, AddedDateLogic.kind(at(2026, 11, 2), now))
    }
}
