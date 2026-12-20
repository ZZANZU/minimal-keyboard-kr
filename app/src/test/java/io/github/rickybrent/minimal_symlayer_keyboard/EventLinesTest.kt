package io.github.rickybrent.minimal_symlayer_keyboard

import io.github.rickybrent.minimal_symlayer_keyboard.EventLines.Event
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

class EventLinesTest {
	private val seoul = ZoneId.of("Asia/Seoul")
	private fun at(day: Int, hour: Int, minute: Int = 0) =
		LocalDateTime.of(2026, 12, day, hour, minute).atZone(seoul).toInstant().toEpochMilli()
	private fun allDay(title: String, day: Int, days: Long = 1): Event {
		val start = LocalDate.of(2026, 12, day).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
		return Event(title, start, start + days * 86_400_000L, allDay = true)
	}

	@Test
	fun showsWhatIsLeftOfTodayInOrder() {
		val events = listOf(
			Event("저녁", at(20, 19), at(20, 20), false),
			Event("아침 회의", at(20, 9), at(20, 10), false), // already over
			Event("영어 수업", at(20, 14), at(20, 15), false),
			allDay("공휴일", 20),
		)
		val result = EventLines.build(events, at(20, 12), seoul, 4)
		assertEquals(listOf("공휴일", "영어 수업", "저녁"), result.lines.map { it.title })
		assertEquals(null, result.lines[0].time)
		assertEquals(at(20, 14), result.lines[1].time)
		assertFalse(result.todayIsEmpty)
		assertEquals(0, result.more)
		assertEquals("redraw when the next event starts", at(20, 14), result.nextChange)
	}

	@Test
	fun anEventUnderWayStaysUntilItEnds() {
		val events = listOf(Event("영어 수업", at(20, 14), at(20, 15), false))
		val during = EventLines.build(events, at(20, 14, 30), seoul, 4)
		assertEquals(listOf("영어 수업"), during.lines.map { it.title })
		assertEquals(at(20, 15), during.nextChange)
		assertTrue(EventLines.build(events, at(20, 15), seoul, 4).todayIsEmpty)
	}

	@Test
	fun whenTodayIsEmptyShowsTomorrow() {
		val events = listOf(
			Event("영어 수업", at(21, 10), at(21, 11), false),
			allDay("데이트", 21),
			Event("모레 일정", at(22, 10), at(22, 11), false),
		)
		val result = EventLines.build(events, at(20, 22), seoul, 4)
		assertTrue(result.todayIsEmpty)
		assertEquals(listOf("데이트", "영어 수업"), result.lines.map { it.title })
		assertTrue(result.lines.all { it.tomorrow })
		assertEquals("redraw at midnight", at(21, 0), result.nextChange)
	}

	@Test
	fun tooManyEventsLeaveRoomForTheCount() {
		val events = (9..15).map { Event("일정 $it", at(20, it), at(20, it, 30), false) }
		val result = EventLines.build(events, at(20, 8), seoul, 4)
		assertEquals(listOf("일정 9", "일정 10", "일정 11"), result.lines.map { it.title })
		assertEquals(4, result.more)
	}

	@Test
	fun allDayEventSpanningDaysCountsForToday() {
		val result = EventLines.build(listOf(allDay("여행", 19, days = 3)), at(20, 12), seoul, 4)
		assertEquals(listOf("여행"), result.lines.map { it.title })
		assertFalse(result.todayIsEmpty)
	}

	@Test
	fun tallerWidgetsHoldMoreLines() {
		// Heights as the launcher reports them for one, two and three rows.
		assertEquals("one row", 3, EventsWidget.linesFor(107f))
		assertEquals("two rows", 7, EventsWidget.linesFor(215f))
		assertEquals("three rows", 10, EventsWidget.linesFor(322f))
		// Spread so that the last of two rows' seven lines lands on the icon-name line (107.4 + 76).
		val step = EventsWidget.lineTopPaddingDp(1, 215f) + 18.75f
		assertEquals(183.4f, 17f + 6 * step, 0.01f)
	}
}
