package io.github.rickybrent.minimal_symlayer_keyboard

import android.accessibilityservice.AccessibilityService
import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NavSwapTest {
	@Test
	fun backAndRecentsTradePlaces() {
		assertEquals(AccessibilityService.GLOBAL_ACTION_RECENTS, NavSwap.swappedAction(KeyEvent.KEYCODE_BACK, false))
		assertEquals(AccessibilityService.GLOBAL_ACTION_BACK, NavSwap.swappedAction(KeyEvent.KEYCODE_APP_SWITCH, false))
	}

	@Test
	fun otherKeysAreLeftAlone() {
		assertNull(NavSwap.swappedAction(KeyEvent.KEYCODE_HOME, false))
		assertNull(NavSwap.swappedAction(KeyEvent.KEYCODE_Q, false))
		assertNull(NavSwap.swappedAction(KeyEvent.KEYCODE_DEL, false))
	}

	@Test
	fun keysTheSystemSendsAreNotSwappedAgain() {
		assertNull(NavSwap.swappedAction(KeyEvent.KEYCODE_BACK, true))
		assertNull(NavSwap.swappedAction(KeyEvent.KEYCODE_APP_SWITCH, true))
	}
}
