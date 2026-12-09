package com.ipvio.stream

/**
 * Time window of the Apple-style Live TV guide grid (tvOS prototype Live.dc.html): two hours, starting on the half hour
 * before now, following the selected show to the right. Times are seconds since 1970. Pure logic, no Android imports,
 * so it can be tested on the JVM.
 */
object LiveGridLogic {
    /** Length of the window in seconds (two hours). */
    const val SPAN = 7200L
    private const val HALF_HOUR = 1800L

    /** Start of the half hour that contains [t]; [offset] = local time zone offset in seconds (e.g. +19800 for India). */
    fun halfHour(t: Long, offset: Long = 0L): Long = t - Math.floorMod(t + offset, HALF_HOUR)

    /**
     * Window start: the half hour before now, or later when the selected show starts at [at] far enough to the right.
     * The window then moves on in half hour steps and keeps one hour before the selected show in view.
     */
    fun windowStart(now: Long, at: Long, offset: Long = 0L): Long {
        val base = halfHour(now, offset)
        return maxOf(base, halfHour(at, offset) - 2 * HALF_HOUR)
    }

    /** Point in time whose show is selected: [at] when it lies in the future, otherwise now (0 = now). */
    fun focusTime(now: Long, at: Long): Long = if (at > now) at else now

    /** Shows of a row that can be selected: those not over yet, in start order. */
    fun upcoming(list: List<EpgEntry>, now: Long): List<EpgEntry> = list.filter { it.end > now && it.end > it.start }.sortedBy { it.start }

    /** Index of the show selected at [t]: the one running at [t], else the first after it, else the last one; -1 when empty. */
    fun pick(list: List<EpgEntry>, t: Long): Int {
        if (list.isEmpty()) return -1
        val on = list.indexOfFirst { it.start <= t && it.end > t }
        if (on >= 0) return on
        val after = list.indexOfFirst { it.start > t }
        return if (after >= 0) after else list.lastIndex
    }

    /**
     * New selection time after Left ([dir] = -1) or Right (+1) from show [i], or null when there is no show in that
     * direction. The show on now is stored as 0, so other rows also select their show on now.
     */
    fun step(list: List<EpgEntry>, i: Int, dir: Int, now: Long): Long? {
        val j = i + dir
        if (i < 0 || j < 0 || j > list.lastIndex) return null
        return if (list[j].start <= now) 0L else list[j].start
    }

    /** Whether a show overlaps the window starting at [win]. */
    fun visible(e: EpgEntry, win: Long): Boolean = e.end > win && e.start < win + SPAN

    /** Left edge of a show in the window, in minutes from the window start (shows that began earlier start at 0). */
    fun leftMin(e: EpgEntry, win: Long): Float = (maxOf(e.start, win) - win) / 60f

    /** Visible length of a show in the window, in minutes. */
    fun lengthMin(e: EpgEntry, win: Long): Float = ((minOf(e.end, win + SPAN) - maxOf(e.start, win)).coerceAtLeast(0L)) / 60f

    /** Position of the "now" line in minutes from the window start, or null when now lies outside the window. */
    fun nowMin(now: Long, win: Long): Float? = if (now >= win && now < win + SPAN) (now - win) / 60f else null

    /** Times of the five labels above the grid: every half hour of the window, including its end. */
    fun ticks(win: Long): List<Long> = (0..4).map { win + it * HALF_HOUR }

    /** Progress of a show at [now], 0..1. */
    fun progress(e: EpgEntry, now: Long): Float =
        if (e.end <= e.start) 0f else ((now - e.start).toFloat() / (e.end - e.start)).coerceIn(0f, 1f)

    /** Minutes left of a show at [now], at least 0, rounded up. */
    fun minutesLeft(e: EpgEntry, now: Long): Long = ((e.end - now).coerceAtLeast(0L) + 59) / 60
}
