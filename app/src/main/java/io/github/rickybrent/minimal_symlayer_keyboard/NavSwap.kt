package io.github.rickybrent.minimal_symlayer_keyboard

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent

/**
 * 뒤로 / 최근 앱 버튼 바꾸기: the MP01's touch buttons under the screen are real keys (Back on the
 * left, Recents on the right) and the system has no setting to swap them. Without root the only
 * way is an accessibility service that takes those two keys and does the other one's action.
 *
 * The switch in the app is the service itself: on means the service is turned on in system settings.
 */
object NavSwap {
	const val PREF_ENABLED = "pref_nav_swap"

	/**
	 * What a key should do instead (an AccessibilityService.GLOBAL_ACTION_*), or null to leave it alone.
	 * Keys the system made up itself (e.g. the Back that a global action sends) are never touched,
	 * otherwise the swapped Back would be swapped again.
	 */
	fun swappedAction(keyCode: Int, fromVirtualDevice: Boolean): Int? = when {
		fromVirtualDevice -> null
		keyCode == KeyEvent.KEYCODE_BACK -> AccessibilityService.GLOBAL_ACTION_RECENTS
		keyCode == KeyEvent.KEYCODE_APP_SWITCH -> AccessibilityService.GLOBAL_ACTION_BACK
		else -> null
	}

	/** Whether the service is turned on in system settings (설정 → 접근성). */
	fun isEnabled(context: Context): Boolean {
		val me = ComponentName(context, NavSwapService::class.java)
		val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
		return enabled.orEmpty().split(':').any { ComponentName.unflattenFromString(it) == me }
	}

	/** Turn the service off from inside the app. False if it isn't running (then only system settings can). */
	fun turnOff(): Boolean {
		val service = NavSwapService.running ?: return false
		service.disableSelf()
		return true
	}
}

class NavSwapService : AccessibilityService() {
	override fun onServiceConnected() {
		running = this
	}

	override fun onDestroy() {
		if (running === this) running = null
		super.onDestroy()
	}

	/** Every hardware key passes through here, typing included; all but Back and Recents go straight on. */
	override fun onKeyEvent(event: KeyEvent): Boolean {
		val action = NavSwap.swappedAction(event.keyCode, event.deviceId == KeyCharacterMap.VIRTUAL_KEYBOARD)
			?: return false
		// Like the buttons themselves: act when the finger lifts.
		if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) performGlobalAction(action)
		return true
	}

	override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

	override fun onInterrupt() {}

	companion object {
		@Volatile
		var running: NavSwapService? = null
			private set
	}
}
