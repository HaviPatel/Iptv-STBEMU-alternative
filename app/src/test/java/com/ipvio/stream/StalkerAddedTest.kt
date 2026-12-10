package com.ipvio.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Stalker portals: the "added" date of movies and series reaches the list, so "Recently added" and the category rows
 * show the provider's newest titles first. Synthetic data.
 */
class StalkerAddedTest {
    private val src = StalkerLogic.source("http://portal.tld:8080/c/", "00:1A:79:12:34:56")!!

    @Test fun ministraDateTimeIsRead() {
        assertEquals(1_715_524_402L, StalkerLogic.addedSeconds("2024-05-12 14:33:22"))
        assertEquals(1_715_524_402L, StalkerLogic.addedSeconds("2024-05-12T14:33:22"))
        assertEquals(1_715_472_000L, StalkerLogic.addedSeconds("2024-05-12"))
        assertEquals(951_782_400L, StalkerLogic.addedSeconds("2000-02-29 00:00:00"))
    }

    @Test fun unixSecondsAndMillisAreRead() {
        assertEquals(1_715_524_402L, StalkerLogic.addedSeconds("1715524402"))
        assertEquals(1_715_524_402L, StalkerLogic.addedSeconds("1715524402123"))
    }

    @Test fun dottedDateIsRead() {
        assertEquals(1_715_472_000L, StalkerLogic.addedSeconds("12.05.2024"))
    }

    @Test fun brokenValuesGiveZero() {
        for (v in listOf(null, "", "0", "null", "0000-00-00 00:00:00", "2024-13-01", "yesterday", "12345", "2199-01-01"))
            assertEquals("value $v", 0L, StalkerLogic.addedSeconds(v))
    }

    @Test fun newerDateIsLarger() {
        assertTrue(StalkerLogic.addedSeconds("2024-05-12 14:33:23") > StalkerLogic.addedSeconds("2024-05-12 14:33:22"))
        assertTrue(StalkerLogic.addedSeconds("2025-01-01 00:00:00") > StalkerLogic.addedSeconds("2024-12-31 23:59:59"))
    }

    @Test fun movieCarriesItsAddedDate() {
        val line = StalkerLogic.movieEntry(src, mapOf("cmd" to "/media/1.mpg", "name" to "Example", "added" to "2024-05-12 14:33:22"), "Drama")!!
        assertTrue(line.contains("added=\"1715524402\""))
        assertEquals(1_715_524_402L, M3uParser.parse("#EXTM3U\n$line\n").single().added)
    }

    @Test fun movieWithoutDateHasNone() {
        val line = StalkerLogic.movieEntry(src, mapOf("cmd" to "/media/1.mpg", "name" to "Example"), "Drama")!!
        assertEquals(false, line.contains("added="))
        assertEquals(0L, M3uParser.parse("#EXTM3U\n$line\n").single().added)
    }

    @Test fun seriesCarriesItsAddedDate() {
        val line = StalkerLogic.seriesEntry(src, mapOf("id" to "5", "name" to "Example Show", "added" to "2024-05-12 14:33:22"), "9", "Shows", "s")!!
        val item = M3uParser.parse("#EXTM3U\n$line\n").single()
        assertEquals(Kind.SERIES, item.kind)
        assertEquals(1_715_524_402L, item.added)
    }

    /** The case behind the bug: the list holds the oldest titles of a category first, so a row must not start there. */
    @Test fun newestTitlesOfACategoryComeFirst() {
        val lines = listOf("2024-01-01 10:00:00" to "Old", "2024-06-01 10:00:00" to "Middle", "2024-12-01 10:00:00" to "Newest")
            .mapIndexed { i, (d, n) -> StalkerLogic.movieEntry(src, mapOf("id" to "$i", "cmd" to "/media/$i.mpg", "name" to n, "added" to d), "Drama")!! }
        val items = M3uParser.parse("#EXTM3U\n" + lines.joinToString("\n") + "\n")
        assertEquals(listOf("Newest", "Middle"), RecentSortLogic.newestN(items, 2) { it.added }.map { it.title })
    }
}
