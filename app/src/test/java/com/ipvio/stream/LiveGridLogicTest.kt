package com.ipvio.stream

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveGridLogicTest {
    // 2026-12-09 20:00:00 UTC
    private val t20 = 1_796_846_400L
    private fun at(h: Int, m: Int) = t20 + (h - 20) * 3600L + m * 60L
    private fun show(title: String, h1: Int, m1: Int, h2: Int, m2: Int) = EpgEntry(title, "", at(h1, m1), at(h2, m2))

    private val row = listOf(
        show("A", 20, 0, 20, 30),
        show("B", 20, 30, 21, 0),
        show("C", 21, 0, 21, 30),
        show("D", 21, 30, 22, 30),
        show("E", 22, 30, 23, 0)
    )

    @Test
    fun windowStartsOnTheHalfHourBeforeNow() {
        assertEquals(at(20, 30), LiveGridLogic.windowStart(at(20, 42), 0L))
        assertEquals(at(20, 0), LiveGridLogic.windowStart(at(20, 29), 0L))
    }

    @Test
    fun halfHourUsesTheLocalOffset() {
        // Nepal is 5:45 ahead: the local half hours fall on :15 and :45 UTC
        val nepal = 5 * 3600L + 45 * 60L
        assertEquals(at(20, 15), LiveGridLogic.halfHour(at(20, 42), nepal))
        // India is 5:30 ahead: the half hours stay on :00 and :30 UTC
        assertEquals(at(20, 30), LiveGridLogic.halfHour(at(20, 42), 5 * 3600L + 30 * 60L))
    }

    @Test
    fun windowStaysWhileTheSelectedShowIsNearNow() {
        val now = at(20, 42)
        assertEquals(at(20, 30), LiveGridLogic.windowStart(now, at(21, 30)))
        assertEquals(at(20, 30), LiveGridLogic.windowStart(now, at(21, 59)))
    }

    @Test
    fun windowFollowsAShowFurtherRightInHalfHourSteps() {
        val now = at(20, 42)
        assertEquals(at(21, 0), LiveGridLogic.windowStart(now, at(22, 0)))
        assertEquals(at(21, 30), LiveGridLogic.windowStart(now, at(22, 30)))
    }

    @Test
    fun selectedShowIsAlwaysInsideTheWindow() {
        val now = at(20, 42)
        var t = now
        while (t < now + 24 * 3600L) {
            val w = LiveGridLogic.windowStart(now, t)
            assertTrue(t >= w && t < w + LiveGridLogic.SPAN - 1800L)
            t += 300L
        }
    }

    @Test
    fun focusTimeIsNowForZeroAndPastTimes() {
        val now = at(20, 42)
        assertEquals(now, LiveGridLogic.focusTime(now, 0L))
        assertEquals(now, LiveGridLogic.focusTime(now, at(20, 30)))
        assertEquals(at(21, 0), LiveGridLogic.focusTime(now, at(21, 0)))
    }

    @Test
    fun upcomingDropsFinishedAndBrokenShows() {
        val now = at(20, 42)
        val broken = EpgEntry("X", "", at(21, 0), at(21, 0))
        val list = LiveGridLogic.upcoming(row + broken, now)
        assertEquals(listOf("B", "C", "D", "E"), list.map { it.title })
    }

    @Test
    fun pickFindsTheRunningShowThenTheNextThenTheLast() {
        val list = LiveGridLogic.upcoming(row, at(20, 42))
        assertEquals(0, LiveGridLogic.pick(list, at(20, 42)))
        // list = B, C, D, E (A is over)
        assertEquals(1, LiveGridLogic.pick(list, at(21, 0)))
        assertEquals(2, LiveGridLogic.pick(list, at(22, 0)))
        assertEquals(1, LiveGridLogic.pick(list.take(2), at(23, 30)))
        assertEquals(-1, LiveGridLogic.pick(emptyList(), at(20, 42)))
    }

    @Test
    fun pickTakesTheFirstShowAfterAGap() {
        val gap = listOf(row[1], row[3])   // 20:30-21:00, then 21:30-22:30
        assertEquals(1, LiveGridLogic.pick(gap, at(21, 10)))
    }

    @Test
    fun stepRightStoresTheStartOfALaterShow() {
        val now = at(20, 42)
        val list = LiveGridLogic.upcoming(row, now)
        assertEquals(at(21, 0), LiveGridLogic.step(list, 0, 1, now))
        assertNull(LiveGridLogic.step(list, list.lastIndex, 1, now))
    }

    @Test
    fun stepLeftBackToTheShowOnNowStoresZero() {
        val now = at(20, 42)
        val list = LiveGridLogic.upcoming(row, now)
        assertEquals(0L, LiveGridLogic.step(list, 1, -1, now))
        assertNull(LiveGridLogic.step(list, 0, -1, now))
        assertNull(LiveGridLogic.step(emptyList(), -1, 1, now))
    }

    @Test
    fun showGeometryIsClippedToTheWindow() {
        val w = at(20, 30)
        assertEquals(0f, LiveGridLogic.leftMin(row[0], w))
        assertEquals(0f, LiveGridLogic.lengthMin(row[0], w))
        assertFalse(LiveGridLogic.visible(row[0], w))
        assertEquals(30f, LiveGridLogic.leftMin(row[2], w))
        assertEquals(30f, LiveGridLogic.lengthMin(row[2], w))
        // 22:30-23:00 starts exactly at the window end
        assertFalse(LiveGridLogic.visible(row[4], w))
        // 21:30-22:30 is cut at 22:30 = window end
        assertEquals(60f, LiveGridLogic.lengthMin(row[3], w))
        val long = show("L", 19, 0, 23, 0)
        assertEquals(0f, LiveGridLogic.leftMin(long, w))
        assertEquals(120f, LiveGridLogic.lengthMin(long, w))
    }

    @Test
    fun nowLineOnlyInsideTheWindow() {
        assertEquals(12f, LiveGridLogic.nowMin(at(20, 42), at(20, 30)))
        assertNull(LiveGridLogic.nowMin(at(20, 42), at(21, 0)))
    }

    @Test
    fun fiveTicksEveryHalfHour() {
        assertEquals(listOf(at(20, 30), at(21, 0), at(21, 30), at(22, 0), at(22, 30)), LiveGridLogic.ticks(at(20, 30)))
    }

    @Test
    fun progressAndMinutesLeft() {
        val b = row[1]   // 20:30-21:00
        assertEquals(0.4f, LiveGridLogic.progress(b, at(20, 42)), 0.001f)
        assertEquals(18L, LiveGridLogic.minutesLeft(b, at(20, 42)))
        assertEquals(1L, LiveGridLogic.minutesLeft(b, at(20, 59) + 30))
        assertEquals(0L, LiveGridLogic.minutesLeft(b, at(21, 5)))
        assertEquals(1f, LiveGridLogic.progress(b, at(21, 5)))
    }
}
