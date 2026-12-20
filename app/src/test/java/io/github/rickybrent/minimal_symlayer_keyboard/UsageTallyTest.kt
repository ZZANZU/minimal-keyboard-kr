package io.github.rickybrent.minimal_symlayer_keyboard

import io.github.rickybrent.minimal_symlayer_keyboard.UsageTally.Event
import io.github.rickybrent.minimal_symlayer_keyboard.UsageTally.Type.PAUSED
import io.github.rickybrent.minimal_symlayer_keyboard.UsageTally.Type.RESUMED
import io.github.rickybrent.minimal_symlayer_keyboard.UsageTally.Type.SCREEN_OFF
import org.junit.Assert.assertEquals
import org.junit.Test

class UsageTallyTest {
	private val min = 60_000L

	@Test
	fun addsUpSeparateVisits() {
		val events = listOf(
			Event("talk", "Main", 10 * min, RESUMED), Event("talk", "Main", 15 * min, PAUSED),
			Event("book", "Read", 15 * min, RESUMED), Event("book", "Read", 45 * min, PAUSED),
			Event("talk", "Main", 50 * min, RESUMED), Event("talk", "Main", 53 * min, PAUSED),
		)
		assertEquals(mapOf("talk" to 8 * min, "book" to 30 * min), UsageTally.tally(events, 0, 60 * min))
	}

	@Test
	fun movingBetweenScreensOfOneAppIsOneVisit() {
		val events = listOf(
			Event("talk", "List", 0, RESUMED),
			Event("talk", "Chat", 5 * min, RESUMED), // the next screen comes up before the first one goes
			Event("talk", "List", 5 * min + 100, PAUSED),
			Event("talk", "Chat", 9 * min, PAUSED),
		)
		assertEquals(mapOf("talk" to 9 * min), UsageTally.tally(events, 0, 60 * min))
	}

	@Test
	fun appStillOpenCountsUpToNow() {
		val events = listOf(Event("book", "Read", 10 * min, RESUMED))
		assertEquals(mapOf("book" to 20 * min), UsageTally.tally(events, 0, 30 * min))
	}

	@Test
	fun appOpenSinceBeforeTheDayBeganCountsFromItsStart() {
		val events = listOf(Event("book", "Read", 7 * min, PAUSED))
		assertEquals(mapOf("book" to 7 * min), UsageTally.tally(events, 0, 30 * min))
	}

	@Test
	fun screenOffEndsTheVisit() {
		val events = listOf(
			Event("book", "Read", 10 * min, RESUMED),
			Event("", "", 12 * min, SCREEN_OFF),
		)
		assertEquals(mapOf("book" to 2 * min), UsageTally.tally(events, 0, 60 * min))
	}

	@Test
	fun formatsDurations() {
		assertEquals("1분 미만", UsageTally.format(59_000))
		assertEquals("22분", UsageTally.format(22 * min))
		assertEquals("1시간", UsageTally.format(60 * min))
		assertEquals("1시간 21분", UsageTally.format(81 * min))
	}

	@Test
	fun tallerWidgetsShowMoreApps() {
		// Heights as the launcher reports them for one, two and three rows.
		assertEquals("one row: the total only", 0, MiniWidgets.usageRowsFor(100f))
		assertEquals("two rows", 5, MiniWidgets.usageRowsFor(211f))
		assertEquals("three rows", 10, MiniWidgets.usageRowsFor(318f))
	}
}
