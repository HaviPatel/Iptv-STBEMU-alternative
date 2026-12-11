package com.ipvio.stream

/**
 * When the provider added a title (B-051): the date filters of the "Sort" menu (Today, Yesterday, This week, Last week,
 * one entry per month) and the "Added …" text on a title. Pure logic, no Android, testable.
 *
 * A Stalker portal sends the added date as its own wall-clock time ("2026-12-10 14:33:22"); [StalkerLogic.addedSeconds]
 * stores it as if it were UTC. So the date the provider shows is the UTC calendar date of [Item.added], and "today" is
 * the TV's own calendar day expressed in the same frame: [wallNow] adds the TV's offset from UTC to the current time.
 */
object AddedDateLogic {
    const val TODAY = "today"
    const val YESTERDAY = "yesterday"
    const val THIS_WEEK = "week"
    const val LAST_WEEK = "lastweek"
    private const val MONTH = "m:"
    private const val DAY = 86_400L

    /** Current time in the frame of [Item.added] (seconds): the TV's wall clock read as UTC. */
    fun wallNow(nowMs: Long, offsetMs: Long): Long = (nowMs + offsetMs) / 1000L

    fun dayOf(sec: Long): Long = Math.floorDiv(sec, DAY)

    /** Key of a month entry, e.g. "m:2026-12". */
    fun monthKey(year: Int, month: Int): String = MONTH + year + "-" + month.toString().padStart(2, '0')

    /** Year and month (1-12) of a month key; null for every other key. */
    fun monthOf(key: String): Pair<Int, Int>? {
        if (!key.startsWith(MONTH)) return null
        val p = key.removePrefix(MONTH).split("-")
        val y = p.getOrNull(0)?.toIntOrNull() ?: return null
        val m = p.getOrNull(1)?.toIntOrNull()?.takeIf { it in 1..12 } ?: return null
        return y to m
    }

    /**
     * Range of [key] in seconds (start inclusive, end exclusive) at [now] (see [wallNow]). [firstDayOfWeek] as in
     * java.util.Calendar: 1 = Sunday, 2 = Monday … 7 = Saturday. null for an unknown key.
     */
    fun range(key: String, now: Long, firstDayOfWeek: Int): Pair<Long, Long>? {
        val today = dayOf(now)
        val weekStart = today - weekdayIndex(today, firstDayOfWeek)
        return when (key) {
            TODAY -> today * DAY to (today + 1) * DAY
            YESTERDAY -> (today - 1) * DAY to today * DAY
            THIS_WEEK -> weekStart * DAY to (today + 1) * DAY
            LAST_WEEK -> (weekStart - 7) * DAY to weekStart * DAY
            else -> monthOf(key)?.let { (y, m) ->
                val next = if (m == 12) (y + 1) to 1 else y to (m + 1)
                daysFromCivil(y, m, 1) * DAY to daysFromCivil(next.first, next.second, 1) * DAY
            }
        }
    }

    /** Does a title added at [added] (0 = no date) fall into [key]? A title without a date never matches. */
    fun matches(added: Long, key: String, now: Long, firstDayOfWeek: Int): Boolean {
        if (added <= 0L) return false
        val r = range(key, now, firstDayOfWeek) ?: return false
        return added >= r.first && added < r.second
    }

    /** The months that have titles, newest first, at most [max] (keys as [monthKey]). */
    fun months(added: Iterable<Long>, max: Int = 12): List<String> {
        val set = java.util.TreeSet<Long>(compareByDescending { it })
        for (a in added) if (a > 0L) {
            val (y, m, _) = civilFromDays(dayOf(a))
            set.add(y * 100L + m)
        }
        return set.take(max).map { monthKey((it / 100).toInt(), (it % 100).toInt()) }
    }

    /** The date filters to offer: the fixed ones, then the months that have titles. Empty when no title has a date. */
    fun choices(added: Iterable<Long>, max: Int = 12): List<String> {
        val months = months(added, max)
        return if (months.isEmpty()) emptyList() else listOf(TODAY, YESTERDAY, THIS_WEEK, LAST_WEEK) + months
    }

    /** How a title's added date reads: 0 = today, 1 = yesterday, 2 = a date. null without a date. */
    fun kind(added: Long, now: Long): Int? {
        if (added <= 0L) return null
        return when (dayOf(now) - dayOf(added)) {
            0L -> 0
            1L -> 1
            else -> 2
        }
    }

    /** Year, month (1-12) and day of the provider's calendar date of [added]. */
    fun ymd(added: Long): Triple<Int, Int, Int> = civilFromDays(dayOf(added))

    /** 0 = the first day of the week, 6 = the last. */
    private fun weekdayIndex(day: Long, firstDayOfWeek: Int): Int {
        val sun0 = Math.floorMod(day + 4, 7L).toInt()          // 1970-01-01 was a Thursday; 0 = Sunday
        return Math.floorMod(sun0 - (firstDayOfWeek - 1), 7)
    }

    // Days from 1970-01-01 and back (proleptic Gregorian calendar), without java.time (minSdk 24)
    fun daysFromCivil(y0: Int, m: Int, d: Int): Long {
        val y = if (m <= 2) y0 - 1 else y0
        val era = Math.floorDiv(y, 400)
        val yoe = y - era * 400
        val doy = (153 * (if (m > 2) m - 3 else m + 9) + 2) / 5 + d - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146_097L + doe - 719_468L
    }

    fun civilFromDays(z0: Long): Triple<Int, Int, Int> {
        val z = z0 + 719_468L
        val era = Math.floorDiv(z, 146_097L)
        val doe = (z - era * 146_097L).toInt()
        val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
        val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        val mp = (5 * doy + 2) / 153
        val d = doy - (153 * mp + 2) / 5 + 1
        val m = if (mp < 10) mp + 3 else mp - 9
        val y = (yoe + era * 400).toInt() + (if (m <= 2) 1 else 0)
        return Triple(y, m, d)
    }
}
