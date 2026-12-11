package com.ipvio.stream

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.TimeZone

/**
 * Texts for the provider's added date (B-051): the date entries of the "Sort" menu and "Added …" on a title.
 * The rules are in [AddedDateLogic]; this part adds the clock, the week start and the words of the app language.
 */
object AddedDates {
    private val UTC: TimeZone = TimeZone.getTimeZone("UTC")

    /** Now, in the frame of [Item.added] (see [AddedDateLogic.wallNow]). */
    fun now(): Long {
        val ms = System.currentTimeMillis()
        return AddedDateLogic.wallNow(ms, TimeZone.getDefault().getOffset(ms).toLong())
    }

    /** First day of the week on this TV (1 = Sunday, 2 = Monday …). */
    fun firstDay(): Int = Calendar.getInstance().firstDayOfWeek

    private fun format(pattern: String, sec: Long): String =
        SimpleDateFormat(pattern, Lang.locale()).apply { timeZone = UTC }.format(Date(sec * 1000L))
            .replaceFirstChar { it.titlecase(Lang.locale()) }

    /** Name of a date entry in the "Sort" menu, already in the app language. */
    fun choiceLabel(key: String): String = when (key) {
        AddedDateLogic.TODAY -> Lang.tr("Heute hinzugefügt")
        AddedDateLogic.YESTERDAY -> Lang.tr("Gestern hinzugefügt")
        AddedDateLogic.THIS_WEEK -> Lang.tr("Diese Woche hinzugefügt")
        AddedDateLogic.LAST_WEEK -> Lang.tr("Letzte Woche hinzugefügt")
        else -> AddedDateLogic.monthOf(key)?.let { (y, m) ->
            Lang.tr("Hinzugefügt im") + " " + format("LLLL yyyy", AddedDateLogic.daysFromCivil(y, m, 1) * 86_400L)
        } ?: key
    }

    /** "Added today", "Added yesterday" or "Added Dec 10" (with the year when it is not this year); null without a date. */
    fun text(item: Item): String? = text(item.added)

    fun text(added: Long): String? {
        val now = now()
        return when (AddedDateLogic.kind(added, now) ?: return null) {
            0 -> Lang.tr("Heute hinzugefügt")
            1 -> Lang.tr("Gestern hinzugefügt")
            else -> {
                val sameYear = AddedDateLogic.ymd(added).first == AddedDateLogic.ymd(now).first
                Lang.tr("Hinzugefügt am") + " " + format(if (sameYear) "MMM d" else "MMM d, yyyy", added)
            }
        }
    }
}
