package io.github.rickybrent.minimal_symlayer_keyboard

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * What the 일정 widget shows: the rest of today's calendar events as short lines, or tomorrow's
 * when today has none left. Pure logic (no Android classes) so it can be tested on the JVM.
 */
object EventLines {
	/** [begin]/[end] in epoch ms; all-day events run from UTC midnight to UTC midnight, as the calendar stores them. */
	data class Event(val title: String, val begin: Long, val end: Long, val allDay: Boolean)

	/** [time] is null for an all-day event; [tomorrow] marks lines shown because today is empty. */
	data class Line(val title: String, val time: Long?, val tomorrow: Boolean = false)

	/** [more] counts events left out for lack of room; [nextChange] is when the list next needs redrawing. */
	data class Result(val lines: List<Line>, val more: Int, val todayIsEmpty: Boolean, val nextChange: Long)

	fun build(events: List<Event>, now: Long, zone: ZoneId, maxLines: Int): Result {
		val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
		val startOfTomorrow = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
		val startOfDayAfter = today.plusDays(2).atStartOfDay(zone).toInstant().toEpochMilli()

		fun covers(event: Event, day: LocalDate): Boolean {
			val utc = day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
			return event.begin <= utc && utc < event.end
		}

		val order = compareBy<Event>({ !it.allDay }, { it.begin }, { it.title })
		val todays = events.filter {
			if (it.allDay) covers(it, today) else it.end > now && it.begin < startOfTomorrow
		}.sortedWith(order)
		val tomorrows = events.filter {
			if (it.allDay) covers(it, today.plusDays(1)) && !covers(it, today)
			else it.begin >= startOfTomorrow && it.begin < startOfDayAfter
		}.sortedWith(order)

		// Redraw when an event starts or ends, and at midnight.
		var next = startOfTomorrow
		for (event in events) {
			if (event.allDay) continue
			if (event.begin in (now + 1) until next) next = event.begin
			if (event.end in (now + 1) until next) next = event.end
		}

		val shown = if (todays.isNotEmpty()) todays else tomorrows
		// Today empty: the first line says so, leaving one fewer for tomorrow's events.
		val room = if (todays.isNotEmpty()) maxLines else maxOf(0, maxLines - 1)
		// When they don't all fit, the last line is given to "+N more".
		val fit = if (shown.size > room) maxOf(0, room - 1) else shown.size
		val lines = shown.take(fit).map { Line(it.title, if (it.allDay) null else it.begin, tomorrow = todays.isEmpty()) }
		return Result(lines, shown.size - fit, todays.isEmpty(), next)
	}
}
