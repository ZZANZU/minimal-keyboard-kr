package io.github.rickybrent.minimal_symlayer_keyboard

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.provider.Settings
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.text.InputType
import android.text.TextUtils
import android.util.Log
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethod.SHOW_FORCED
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.Toast
import androidx.preference.PreferenceManager
import java.util.Locale
import android.inputmethodservice.InputMethodService as AndroidInputMethodService

/**
 * MP01 keycode sent instead of KeyEvent.KEYCODE_EMOJI_PICKER.
 */
const val MP01_KEYCODE_EMOJI_PICKER = 666;

/**
 * MP01 keycode sent instead of KeyEvent.KEYCODE_DICTATE.
 */
const val MP01_KEYCODE_DICTATE = 667;
/** Last Korean/English mode, restored when the service restarts. */
const val PREF_KOREAN_MODE_ACTIVE = "korean_mode_active"
/** In number / phone / date fields, letter keys type their Alt character. */
const val PREF_NUMERIC_FIELDS = "pref_numeric_fields"
/** Switch to English in password / e-mail / URL fields. */
const val PREF_AUTO_ENGLISH_FIELDS = "pref_auto_english_fields"

// Only for modifier keys we want to force when using sym+keys to navigate.
val forceModifierPairs = listOf(
		KeyEvent.META_SHIFT_ON to KeyEvent.KEYCODE_SHIFT_LEFT,
		KeyEvent.META_META_ON to KeyEvent.KEYCODE_META_LEFT,
		KeyEvent.META_CTRL_ON to KeyEvent.KEYCODE_CTRL_LEFT,
	)

/**
 * @return true if it is suitable to provide suggestions or text transforms in the given editor.
 */
fun canUseSuggestions(editorInfo: EditorInfo): Boolean {
	if(editorInfo.inputType == InputType.TYPE_NULL) {
		return false
	}

	return when(editorInfo.inputType and InputType.TYPE_MASK_VARIATION) {
		InputType.TYPE_TEXT_VARIATION_PASSWORD -> false
		InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD -> false
		InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD -> false
		InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS -> false
		InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS -> false
		InputType.TYPE_TEXT_VARIATION_URI -> false
		else -> true
	}
}

/**
 * @return A KeyEvent made from the given one, but with the given key code.
 */
fun makeKeyEvent(original: KeyEvent, code: Int): KeyEvent {
	return makeKeyEvent(original, code, original.metaState, original.action, original.source, KeyCharacterMap.VIRTUAL_KEYBOARD)
}

/**
 * @return A KeyEvent made from the given one, but with the given key code, meta state, action, and source.
 */
fun makeKeyEvent(original: KeyEvent, code: Int, metaState: Int, action: Int, source: Int): KeyEvent {
	return makeKeyEvent(original, code, metaState, action, source, KeyCharacterMap.VIRTUAL_KEYBOARD)
}

/**
 * @return A KeyEvent made from the given one, but with the given key code, meta state, action, source, and deviceId.
 */
fun makeKeyEvent(original: KeyEvent, code: Int, metaState: Int, action: Int, source: Int, deviceId: Int): KeyEvent {
	return KeyEvent(original.downTime, original.eventTime, action, code, original.repeatCount, metaState, deviceId, code, 0, source)
}

val templates = hashMapOf(
	"fr" to hashMapOf(
		KeyEvent.KEYCODE_A to arrayOf('`', '^', 'æ', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_E to arrayOf('´', '`', '^', '¨', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_I to arrayOf('^', '¨', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_O to arrayOf('^', 'œ', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_U to arrayOf('`', '^', '¨', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_Y to arrayOf('¨', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_C to arrayOf('ç', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_SPACE to arrayOf(MPSUBST_STR_DOTSPACE)
	),
	"fr-ext" to hashMapOf(
		KeyEvent.KEYCODE_A to arrayOf('`', '^', '´', '¨', 'æ', '~', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_E to arrayOf('´', '`', '^', '¨', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_I to arrayOf('^', '´', '¨', '`', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_O to arrayOf('^', '´', 'œ', '¨', '~', '`', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_U to arrayOf('`', '^', '´', '¨', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_Y to arrayOf('¨', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_C to arrayOf('ç', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_SPACE to arrayOf(MPSUBST_STR_DOTSPACE)
	),
	"es" to hashMapOf(
		KeyEvent.KEYCODE_A to arrayOf('´', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_E to arrayOf('´', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_I to arrayOf('´', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_O to arrayOf('´', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_U to arrayOf('´', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_SPACE to arrayOf(MPSUBST_STR_DOTSPACE)
	),
	"de" to hashMapOf(
		KeyEvent.KEYCODE_A to arrayOf('¨', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_O to arrayOf('¨', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_U to arrayOf('¨', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_S to arrayOf('ß', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_SPACE to arrayOf(MPSUBST_STR_DOTSPACE)
	),
	"pt" to hashMapOf(
		KeyEvent.KEYCODE_A to arrayOf('´', '^', '`', '~', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_E to arrayOf('´', '^', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_I to arrayOf('´', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_O to arrayOf('´', '^', '~', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_U to arrayOf('´', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_C to arrayOf('ç', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_SPACE to arrayOf(MPSUBST_STR_DOTSPACE)
	),
	"hu-de" to hashMapOf(
		KeyEvent.KEYCODE_A to arrayOf('´', '¨', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_E to arrayOf('´', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_I to arrayOf('´', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_O to arrayOf('´', '¨', 'ő', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_U to arrayOf('´', '¨', 'ű', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_S to arrayOf('ß', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_SPACE to arrayOf(MPSUBST_STR_DOTSPACE)
	),
	"pl" to hashMapOf(
		KeyEvent.KEYCODE_A to arrayOf('ą', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_E to arrayOf('ę', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_L to arrayOf('ł', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_O to arrayOf('´', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_C to arrayOf('´', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_N to arrayOf('´', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_S to arrayOf('´', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_Z to arrayOf('ż', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_X to arrayOf('ź', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_SPACE to arrayOf(MPSUBST_STR_DOTSPACE)
	),
	"dk-no" to hashMapOf(
		KeyEvent.KEYCODE_A to arrayOf('å', 'æ', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_O to arrayOf('ø', 'ö', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_S to arrayOf('ß', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_SPACE to arrayOf(MPSUBST_STR_DOTSPACE)
	),
	"se-fi" to hashMapOf(
		KeyEvent.KEYCODE_Q to arrayOf('å', 'ä', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_A to arrayOf('ä', 'å', 'æ', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_O to arrayOf('ö', 'ø', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_S to arrayOf('ß', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_SPACE to arrayOf(MPSUBST_STR_DOTSPACE)
	),
	"rom" to hashMapOf(
		KeyEvent.KEYCODE_A to arrayOf('ă', 'â', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_I to arrayOf('î', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_S to arrayOf('ș', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_T to arrayOf('ț', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_SPACE to arrayOf(MPSUBST_STR_DOTSPACE)
	),
	"order1" to hashMapOf( // áàâäã
		KeyEvent.KEYCODE_A to arrayOf('´', '`', '^', '¨', '~', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_E to arrayOf('´', '`', '^', '¨', '~', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_I to arrayOf('´', '`', '^', '¨', '~', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_O to arrayOf('´', '`', '^', '¨', '~', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_U to arrayOf('´', '`', '^', '¨', '~', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_SPACE to arrayOf(MPSUBST_STR_DOTSPACE)
	),
	"order2" to hashMapOf( // àáâäã
		KeyEvent.KEYCODE_A to arrayOf('`', '´', '^', '¨', '~', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_E to arrayOf('`', '´', '^', '¨', '~', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_I to arrayOf('`', '´', '^', '¨', '~', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_O to arrayOf('`', '´', '^', '¨', '~', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_U to arrayOf('`', '´', '^', '¨', '~', MPSUBST_BYPASS),
		KeyEvent.KEYCODE_SPACE to arrayOf(MPSUBST_STR_DOTSPACE)
	)
)

class InputMethodService : AndroidInputMethodService() {
	private lateinit var vibrator: Vibrator
	private var pickerManager: PickerManager? = null
	private var mainInputView: View? = null
	private var inputViewStrip: View? = null
	private var stripStatusIcon: ImageView? = null

	val shift = Modifier()
	private val alt = Modifier()
	private val sym = SimpleModifier()
	private val dotCtrl = TripleModifier()
	private val emojiMeta = TripleModifier()
	private val caps = Modifier()
	private val cyrillicLayer = CyrillicLayerModifier()
	private val hangulComposer = HangulComposer()
	private val koreanInput = KoreanInputModifier()
	private var koreanInputToggleEnabled = false
	/** Switch to English in password / e-mail / URL fields, and back afterwards. */
	private var autoEnglishFields = true
	/** True while English was switched on by [applyFieldLanguage] rather than by the user. */
	private var autoEnglishRestore = false
	private var smsOtpEnabled = false
	/** Number / phone / date field: letter keys type the digit or symbol printed on them. */
	private var numericField = false
	private var numericFieldsEnabled = true

	private var lastShift = false
	private var lastAlt = false
	private var lastSym = false
	private var lastDotCtrl = false
	private var lastEmojiMeta = false
	private var lastCaps = false
	private var lastCyrillicLayer = false
	private var lastKorean = false
	private var lastInputStarted = false

	private var cyrillicLayerToggleEnabled = false

	private var autoCapitalize = false
	private var showToolbar = false
	private var isInputViewActive = false
	/** A text field is connected (true even when the system shows no input view, e.g. hardware-keyboard-only apps). */
	private var isInputStarted = false
	private var pendingPicker: PickerManager.ViewType? = null
	private val handler = android.os.Handler(android.os.Looper.getMainLooper())
	private val clearPendingPickerRunnable = Runnable { pendingPicker = null }

	enum class DeviceType(val source: Int) {
		TITAN(InputDevice.SOURCE_KEYBOARD),
		MP01(InputDevice.SOURCE_KEYBOARD)
	}
	var lastDeviceId = -1
		private set
	var deviceType = DeviceType.TITAN
		private set

	private val multipress = MultipressController(arrayOf(
		templates["fr-ext"]!!,
		hashMapOf(
			KeyEvent.KEYCODE_Q to arrayOf(MPSUBST_TOGGLE_ALT, '°', MPSUBST_TOGGLE_SHIFT, MPSUBST_BYPASS),
			KeyEvent.KEYCODE_W to arrayOf(MPSUBST_TOGGLE_ALT, '&', '↑', MPSUBST_TOGGLE_SHIFT, MPSUBST_BYPASS),
			KeyEvent.KEYCODE_E to arrayOf(MPSUBST_TOGGLE_ALT, '€', '∃', MPSUBST_TOGGLE_SHIFT, MPSUBST_BYPASS),
			KeyEvent.KEYCODE_R to arrayOf(MPSUBST_TOGGLE_ALT, '®', MPSUBST_TOGGLE_SHIFT, MPSUBST_BYPASS),
			KeyEvent.KEYCODE_T to arrayOf(MPSUBST_TOGGLE_ALT, '[', '{', '<', '≤', '†', '™', MPSUBST_TOGGLE_SHIFT, MPSUBST_BYPASS),
			KeyEvent.KEYCODE_Y to arrayOf(MPSUBST_TOGGLE_ALT, ']', '}', '>', '≥', MPSUBST_TOGGLE_SHIFT, MPSUBST_BYPASS),
			KeyEvent.KEYCODE_U to arrayOf(MPSUBST_TOGGLE_ALT, '—', '–', '∪', MPSUBST_TOGGLE_SHIFT, MPSUBST_BYPASS),
			KeyEvent.KEYCODE_I to arrayOf(MPSUBST_TOGGLE_ALT, '|', MPSUBST_TOGGLE_SHIFT, MPSUBST_BYPASS),
			KeyEvent.KEYCODE_O to arrayOf(MPSUBST_TOGGLE_ALT, '\\', 'œ', 'º', '÷', MPSUBST_TOGGLE_SHIFT, MPSUBST_BYPASS),
			KeyEvent.KEYCODE_P to arrayOf(MPSUBST_TOGGLE_ALT, ';', '¶', MPSUBST_TOGGLE_SHIFT, MPSUBST_BYPASS),
			KeyEvent.KEYCODE_A to arrayOf(MPSUBST_TOGGLE_ALT, 'æ', 'ª', '←', MPSUBST_TOGGLE_SHIFT, MPSUBST_BYPASS),
			KeyEvent.KEYCODE_S to arrayOf(MPSUBST_TOGGLE_ALT, 'ß', '§', '↓', MPSUBST_TOGGLE_SHIFT, MPSUBST_BYPASS),
			KeyEvent.KEYCODE_D to arrayOf(MPSUBST_TOGGLE_ALT, '∂', '→', '⇒', MPSUBST_TOGGLE_SHIFT, MPSUBST_BYPASS),
			KeyEvent.KEYCODE_F to arrayOf(MPSUBST_TOGGLE_ALT, MPSUBST_CIRCUMFLEX, MPSUBST_TOGGLE_SHIFT, MPSUBST_BYPASS),
			KeyEvent.KEYCODE_G to arrayOf(MPSUBST_TOGGLE_ALT, '•', '·', MPSUBST_TOGGLE_SHIFT, MPSUBST_BYPASS),
			KeyEvent.KEYCODE_H to arrayOf(MPSUBST_TOGGLE_ALT, '²', '♯', MPSUBST_TOGGLE_SHIFT, MPSUBST_BYPASS),
			KeyEvent.KEYCODE_J to arrayOf(MPSUBST_TOGGLE_ALT, '=', '≠', '≈', '±', MPSUBST_TOGGLE_SHIFT, MPSUBST_BYPASS),
			KeyEvent.KEYCODE_K to arrayOf(MPSUBST_TOGGLE_ALT, '%', '‰', '‱', MPSUBST_TOGGLE_SHIFT, MPSUBST_BYPASS),
			KeyEvent.KEYCODE_L to arrayOf(MPSUBST_TOGGLE_ALT, MPSUBST_BACKTICK, MPSUBST_TOGGLE_SHIFT, MPSUBST_BYPASS),
			KeyEvent.KEYCODE_Z to arrayOf(MPSUBST_TOGGLE_ALT, '¡', '‽', MPSUBST_TOGGLE_SHIFT, MPSUBST_BYPASS),
			KeyEvent.KEYCODE_X to arrayOf(MPSUBST_TOGGLE_ALT, '×', 'χ', MPSUBST_TOGGLE_SHIFT, MPSUBST_BYPASS),
			KeyEvent.KEYCODE_C to arrayOf(MPSUBST_TOGGLE_ALT, 'ç', '©', '¢', '⊂', '⊄', '⊃', '⊅', MPSUBST_TOGGLE_SHIFT, MPSUBST_BYPASS),
			KeyEvent.KEYCODE_V to arrayOf(MPSUBST_TOGGLE_ALT, '∀', '√', MPSUBST_TOGGLE_SHIFT, MPSUBST_BYPASS),
			KeyEvent.KEYCODE_B to arrayOf(MPSUBST_TOGGLE_ALT, '…', 'ß', '∫', '♭', MPSUBST_TOGGLE_SHIFT, MPSUBST_BYPASS),
			KeyEvent.KEYCODE_N to arrayOf(MPSUBST_TOGGLE_ALT, '~', '¬', '∩', MPSUBST_TOGGLE_SHIFT, MPSUBST_BYPASS),
			KeyEvent.KEYCODE_M to arrayOf(MPSUBST_TOGGLE_ALT, '$', '€', '£', '¿', MPSUBST_TOGGLE_SHIFT, MPSUBST_BYPASS),
			MP01_KEYCODE_EMOJI_PICKER to arrayOf(MPSUBST_TOGGLE_ALT, MPSUBST_BYPASS),
			MP01_KEYCODE_DICTATE to arrayOf(MPSUBST_TOGGLE_ALT, MPSUBST_BYPASS),
			KeyEvent.KEYCODE_SPACE to arrayOf('\t', '⇥', MPSUBST_BYPASS)
		)
	))

	private val unlockReceiver = object : BroadcastReceiver() {
		override fun onReceive(context: Context?, intent: Intent?) {
			if (intent?.action == Intent.ACTION_USER_UNLOCKED) {
				updateFromPreferences()
			}
		}
	}

	override fun onCreate() {
		super.onCreate()
		val context = createDeviceProtectedStorageContext()
		pickerManager = PickerManager(this, this)

		val preferences = PreferenceManager.getDefaultSharedPreferences(context)
		preferences.registerOnSharedPreferenceChangeListener { _, _ ->
			updateFromPreferences()
		}
		updateFromPreferences()
		// Restore the last Korean/English mode so a service restart doesn't silently switch to English
		if (koreanInputToggleEnabled && preferences.getBoolean(PREF_KOREAN_MODE_ACTIVE, false)) {
			koreanInput.activate()
		}
		val filter = IntentFilter(Intent.ACTION_USER_UNLOCKED)
		registerReceiver(unlockReceiver, filter)

		vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
			val mgr = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager
			mgr.defaultVibrator
		} else {
			@Suppress("DEPRECATION")
			getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
		}
	}

	override fun onDestroy() {
		super.onDestroy()
		pickerManager?.hide()
		unregisterReceiver(unlockReceiver)
	}

	override fun onCreateInputView(): View {
		mainInputView = layoutInflater.inflate(R.layout.input_view_container, null)

		val pickerContainer = mainInputView?.findViewById<FrameLayout>(R.id.picker_container_inline)
		pickerManager?.setInlineViewContainer(pickerContainer)

		val inputContainer = mainInputView?.findViewById<FrameLayout>(R.id.input_view_container)
		this.inputViewStrip = layoutInflater.inflate(R.layout.input_view_strip, null)
		stripStatusIcon = this.inputViewStrip?.findViewById(R.id.modifier_icon)
		inputContainer?.addView(this.inputViewStrip)
		this.inputViewStrip?.visibility = if (showToolbar) View.VISIBLE else View.GONE

		return mainInputView!!
	}

	override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
		super.onStartInputView(info, restarting)
		isInputViewActive = true
		updateStatusIconIfNeeded()
		val picker = pendingPicker
		if (picker != null) {
			clearPendingPicker()
			pickerManager?.show(picker)
		} else {
			hideWindowIfEmpty()
		}
	}

	private fun showEmojiPicker() = showPicker(PickerManager.ViewType.EMOJI)

	/**
	 * The keyboard window is only up while it has something to show, so a picker usually has to
	 * bring it up first and open once it is there.
	 */
	private fun showPicker(view: PickerManager.ViewType) {
		hangulComposer.commit(currentInputConnection)
		if (isInputViewActive) {
			pickerManager?.show(view)
			return
		}
		pendingPicker = view
		handler.removeCallbacks(clearPendingPickerRunnable)
		// If the window never comes (no field to attach to), don't leave the request lying around.
		handler.postDelayed(clearPendingPickerRunnable, 2000)
		requestShowSelf(SHOW_FORCED)
	}

	private fun showClipboardHistory() = showPicker(PickerManager.ViewType.CLIPBOARD)

	private fun clearPendingPicker() {
		pendingPicker = null
		handler.removeCallbacks(clearPendingPickerRunnable)
	}

	/** True while the window has something on it: the toolbar strip or a picker. */
	private fun windowHasContent(): Boolean =
		showToolbar || pendingPicker != null || pickerManager?.isShowing() == true

	/**
	 * Take the (empty, invisible) window down. While it is up the system sends Back to the
	 * keyboard first, and apps that use the newer back handling never get it.
	 */
	fun hideWindowIfEmpty() {
		if (isInputViewActive && !windowHasContent()) requestHideSelf(0)
	}

	override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
		super.onStartInput(attribute, restarting)
		isInputStarted = true

		updateFromPreferences()

		// Reset Hangul composer when starting input
		hangulComposer.reset(currentInputConnection)
		applyFieldLanguage(attribute)
		numericField = numericFieldsEnabled && when ((attribute?.inputType ?: 0) and InputType.TYPE_MASK_CLASS) {
			InputType.TYPE_CLASS_NUMBER, InputType.TYPE_CLASS_PHONE, InputType.TYPE_CLASS_DATETIME -> true
			else -> false
		}

		if(!sym.get()) {
			updateAutoCapitalization()
		}
		updateStatusIconIfNeeded()
	}

	/**
	 * Reset the shift/caps state when the InputView is closed and update the icons.
	 * Prevents auto-caps's icon from appearing when no text input is active.
	 */
	override fun onFinishInput() {
		super.onFinishInput()
		isInputStarted = false
		updateStatusIconIfNeeded()
	}

	override fun onFinishInputView(finishingInput: Boolean) {
		super.onFinishInputView(finishingInput)
		isInputViewActive = false
		shift.reset()
		caps.reset()
		// Ensure composer state cleared
		hangulComposer.reset(currentInputConnection)
		updateStatusIconIfNeeded()
		pickerManager?.hide()
	}

	override fun onUpdateSelection(
		oldSelStart: Int,
		oldSelEnd: Int,
		newSelStart: Int,
		newSelEnd: Int,
		candidatesStart: Int,
		candidatesEnd: Int
	) {
		if (hangulComposer.isComposing()) {
			val lostComposing = candidatesStart == -1 || newSelStart != newSelEnd || newSelEnd != candidatesEnd
			if (lostComposing) {
				// May be a stale update from our own edits; the check reads the editor's
				// current text, so a stale update keeps the state.
				hangulComposer.syncWithEditor(currentInputConnection, strict = true)
			}
		}
		if(!sym.get()) {
			updateAutoCapitalization()
		}

		super.onUpdateSelection(
			oldSelStart,
			oldSelEnd,
			newSelStart,
			newSelEnd,
			candidatesStart,
			candidatesEnd
		)
	}

	override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
		if (isInputViewActive && pickerManager?.isShowing() == true) {
			// Eat the key, except while the 자판 preview is open: then typing goes on as usual.
			if (pickerManager!!.handleKeyEvent(event) || !pickerManager!!.passesKeysThrough()) return true
		} else if (event.keyCode == KeyEvent.KEYCODE_BACK) {
			// No window up: Back is the app's own.
			if (!isInputViewActive) return false
			if (event.flags and KeyEvent.FLAG_VIRTUAL_HARD_KEY != 0) {
				// The system's back callback for a keyboard that is up (only the toolbar strip keeps it
				// up). The app can't be handed this one, so close the keyboard like any other does.
				requestHideSelf(0)
				return true
			}
			// directly send to the app instead of dismissing our keyboard.
			sendDownUpKeyEvents(event.keyCode)
			return true
		}

		updateDeviceType(event)
		// Update modifier states
		if(!event.isLongPress && event.repeatCount == 0) {
			when(event.keyCode) {
				KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_ALT_RIGHT -> {
					alt.onKeyDown()
					updateStatusIconIfNeeded(true)
				}
				KeyEvent.KEYCODE_SHIFT_LEFT -> {
					if (caps.get()) {
						caps.reset()
					} else {
						shift.onKeyDown()
					}
					updateStatusIconIfNeeded(true)
				}
				KeyEvent.KEYCODE_SHIFT_RIGHT -> {
					if (caps.get()) {
						caps.reset()
					} else {
						shift.onKeyDown()
					}
					if (cyrillicLayerToggleEnabled)
						cyrillicLayer.onRightShiftDown()
					if (koreanInputToggleEnabled)
						koreanInput.onRightShiftDown()
					updateStatusIconIfNeeded(true)
				}
				KeyEvent.KEYCODE_SYM -> {
					sym.onKeyDown()
					onSymPossiblyChanged()
					updateStatusIconIfNeeded(true)
				}
				MP01_KEYCODE_DICTATE -> {
					dotCtrl.onKeyDown()
					updateStatusIconIfNeeded(true)
				}
				MP01_KEYCODE_EMOJI_PICKER -> {
					emojiMeta.onKeyDown()
					updateStatusIconIfNeeded(true)
				}
			}
		}

		if (koreanInput.isActive() && hangulComposer.isComposing()) {
			// Make sure the editor still holds our composition (cursor moved, field cleared, ...)
			hangulComposer.syncWithEditor(currentInputConnection, strict = false)
		}
		if (hangulComposer.isComposing() && !keyKeepsHangulComposition(event)) {
			// Enter, arrows, Tab, Sym layer, Ctrl shortcuts, punctuation, ...: finish the syllable first
			hangulComposer.commit(currentInputConnection)
		}

		if(event.isCtrlPressed) {
			return super.onKeyDown(keyCode, event)
		}

		// Apply any special logic for triple modifiers that may modify key handling.
		if (tripleModifierOnKeyDown(keyCode, event)) {
			return true
		}

		// Use special behavior when the SYM modifier is enabled
		if(sym.get()) {
			return onSymKey(event, true)
		}

		// Instant toggle for language layers when holding Right Shift and pressing Space
		if (!event.isLongPress && event.repeatCount == 0 && event.keyCode == KeyEvent.KEYCODE_SPACE) {
			var handled = false
			// Prefer Korean if both toggles are enabled and both are tracking right-shift
			if (koreanInputToggleEnabled && koreanInput.isRightShiftPressed()) {
				koreanInput.instantToggle()
				koreanInput.wasJustToggled() // consumed here; avoid a second toast on key up
				// Mutual exclusivity safeguard
				if (koreanInput.isActive() && cyrillicLayer.isActive()) {
					cyrillicLayer.deactivate()
				}
				// Reset composer whenever Korean mode changes
				hangulComposer.reset(currentInputConnection)
				onKoreanModeChanged()
				vibrate()
				updateStatusIconIfNeeded(true)
				handled = true
			} else if (cyrillicLayerToggleEnabled && cyrillicLayer.isRightShiftPressed()) {
				cyrillicLayer.instantToggle()
				// If Cyrillic toggled on, ensure Korean is off
				if (cyrillicLayer.isActive() && koreanInput.isActive()) {
					koreanInput.deactivate()
					// Also reset composer when leaving Korean
					hangulComposer.reset(currentInputConnection)
					saveKoreanMode()
				}
				Toast.makeText(this, if (cyrillicLayer.isActive()) "РУС" else "ENG", Toast.LENGTH_SHORT).show()
				vibrate()
				updateStatusIconIfNeeded(true)
				handled = true
			}
			if (handled) {
				// Prevent the right-shift key-up from arming a one-shot Shift (capitalizing next char)
				shift.suppressNextOnKeyUpOnce()
				// Do not treat this SPACE as input when used for toggling
				return true
			}
		}

		// Apply multipress substitution (disabled in Korean input mode)
		if(!koreanInput.isActive() && (event.isPrintingKey || event.keyCode == KeyEvent.KEYCODE_SPACE)) {
			val char = multipress.process(event, enhancedMetaState(event))
			if(char != MPSUBST_BYPASS) {
				if(char != MPSUBST_NOTHING) {
					currentInputConnection?.deleteSurroundingText(1, 0)
					updateAutoCapitalization()
					when(char) {
						MPSUBST_STR_DOTSPACE -> currentInputConnection?.commitText(". ", 2)
						else -> sendCharacter(char.toString())
					}

					consumeModifierNext()
					vibrate()
				}
				return true
			}
		}

		// Handle backspace/delete
		if(event.keyCode == KeyEvent.KEYCODE_DEL || event.keyCode == KeyEvent.KEYCODE_FORWARD_DEL) {
			multipress.reset()
			if (event.keyCode == KeyEvent.KEYCODE_DEL && (alt.get() || event.isAltPressed)) {
				deleteWordBefore()
				consumeModifierNext()
				return true
			}
			if (koreanInput.isActive() && event.keyCode == KeyEvent.KEYCODE_DEL) {
				// Let Hangul composer handle backspace first; if it consumed, stop here
				if (hangulComposer.backspace(currentInputConnection)) {
					consumeModifierNext()
					return true
				}
			}
			consumeModifierNext()

			return super.onKeyDown(keyCode, event)
		}

		// Ignore all long presses after this point
		if(event.isLongPress || event.repeatCount > 0) {
			return true
		}

		// Number, phone and date fields: a letter key types what Alt would (W → 1, S → 4, …),
		// so digits need no Alt. Keys with nothing printed for Alt do nothing there.
		if (numericField && event.isPrintingKey && event.keyCode != KeyEvent.KEYCODE_SPACE &&
			!sym.get() && !event.isCtrlPressed && event.keyCode in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z) {
			val shifted = shift.get() || caps.get()
			val ch = AltKeyMappings.getAltKeyChar(event.keyCode, shifted)
				?: event.getUnicodeChar(KeyEvent.META_ALT_ON).takeIf { it != 0 }?.toChar()
			hangulComposer.commit(currentInputConnection)
			if (ch != null) currentInputConnection?.commitText(ch.toString(), 1)
			consumeModifierNext()
			return true
		}

		// Print something if it is a simple printing key press
		if((event.isPrintingKey || event.keyCode == KeyEvent.KEYCODE_SPACE || (event.keyCode == KeyEvent.KEYCODE_ENTER && shift.get()))) {
			if (koreanInput.isActive()) {
				// In Korean mode, honor Alt overrides before Hangul composition
				val isShifted = shift.get() || caps.get()
				if (alt.get() && multipress.overrideAltKeys) {
					val altChar = AltKeyMappings.getAltKeyChar(event.keyCode, isShifted)
					if (altChar != null) {
						hangulComposer.reset(currentInputConnection)
						currentInputConnection?.commitText(altChar.toString(), 1)
						consumeModifierNext()
						return true
					}
				}
				when (event.keyCode) {
					KeyEvent.KEYCODE_SPACE -> {
						hangulComposer.handleSpaceOrEnter(currentInputConnection, " ")
						consumeModifierNext()
						return true
					}
					KeyEvent.KEYCODE_ENTER -> {
						hangulComposer.handleSpaceOrEnter(currentInputConnection, "\n")
						consumeModifierNext()
						return true
					}
					else -> {
						// Auto-capitalization works through the caps modifier; it must not turn
						// "r" (ㄱ) into "R" (ㄲ) or "k" (ㅏ) into a Latin "K" at sentence start.
						val meta = enhancedMetaState(event) and KeyEvent.META_CAPS_LOCK_ON.inv()
						val ch = event.getUnicodeChar(meta).toChar()
						hangulComposer.inputLatinChar(ch, currentInputConnection)
						consumeModifierNext()
						return true
					}
				}
			}
			val isShifted = shift.get() || caps.get()
			val str = if (cyrillicLayer.isActive()) {
				if (alt.get() && CyrillicMappings.hasAltCyrillicMapping(event.keyCode)) {
					CyrillicMappings.getAltCyrillicChar(event.keyCode, isShifted)?.toString()
						?: event.getUnicodeChar(enhancedMetaState(event)).toChar().toString()
				} else if (CyrillicMappings.hasCyrillicMapping(event.keyCode)) {
					CyrillicMappings.getCyrillicChar(event.keyCode, isShifted)?.toString()
						?: event.getUnicodeChar(enhancedMetaState(event)).toChar().toString()
				} else {
					// No mapping: fall back to default Latin character
					event.getUnicodeChar(enhancedMetaState(event)).toChar().toString()
				}
			} else if (alt.get() && multipress.overrideAltKeys) {
				// temporary workaround with the latest software update.
				AltKeyMappings.getAltKeyChar(event.keyCode, isShifted)?.toString()
					?: event.getUnicodeChar(enhancedMetaState(event)).toChar().toString()
			} else {
				// Cyrillic layer not active: default Latin behavior
				event.getUnicodeChar(enhancedMetaState(event)).toChar().toString()
			}
			currentInputConnection?.commitText(str, 1)

			consumeModifierNext()
			return true
		}

		if(event.keyCode == KeyEvent.KEYCODE_ENTER) {
			// Alt + Enter reaches the app as a Shift + Enter key press. A web page where Enter sends
			// sees neither this keyboard's Alt nor its Shift (Shift + Enter above commits "\n", which
			// a browser hands the page as a plain Enter), so it had no way to tell a new line apart.
			if (alt.get() || event.isAltPressed) {
				hangulComposer.commit(currentInputConnection)
				val meta = KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON
				val ic = currentInputConnection
				ic?.sendKeyEvent(makeKeyEvent(event, KeyEvent.KEYCODE_SHIFT_LEFT, meta, KeyEvent.ACTION_DOWN, InputDevice.SOURCE_KEYBOARD))
				ic?.sendKeyEvent(makeKeyEvent(event, KeyEvent.KEYCODE_ENTER, meta, KeyEvent.ACTION_DOWN, InputDevice.SOURCE_KEYBOARD))
				ic?.sendKeyEvent(makeKeyEvent(event, KeyEvent.KEYCODE_ENTER, meta, KeyEvent.ACTION_UP, InputDevice.SOURCE_KEYBOARD))
				ic?.sendKeyEvent(makeKeyEvent(event, KeyEvent.KEYCODE_SHIFT_LEFT, 0, KeyEvent.ACTION_UP, InputDevice.SOURCE_KEYBOARD))
				consumeModifierNext()
				return true
			}
			consumeModifierNext()
		}

		return super.onKeyDown(keyCode, event)
	}

	fun tripleModifierOnKeyDown(keyCode: Int, event: KeyEvent): Boolean {
		if (event.keyCode == MP01_KEYCODE_EMOJI_PICKER || event.keyCode == MP01_KEYCODE_DICTATE) {
			val tripleMod =
				if (event.keyCode == MP01_KEYCODE_EMOJI_PICKER) emojiMeta else dotCtrl;
			if (alt.get()) {
				tripleMod.activateSkipKeyUp()
				return false
			}
			if (!tripleMod.get()) {
				tripleMod.onKeyDown();
			}
			if (multipress.process(event, enhancedMetaState(event)) == MPSUBST_BYPASS) {
				return true;
			}
			if (!tripleMod.isLongPress()) {
				tripleMod.activateLongPress()
				vibrate()
			}
			return true
		} else if (KeyEvent.isModifierKey(event.keyCode)) {
			// pass
		} else if (dotCtrl.get() && dotCtrl.getModKey() == 0 && dotCtrl.modKeyCode != 0) {
			// mark that we've activated the mod key, then send ctrl.
			dotCtrl.activateModKey()
			sendKey(dotCtrl.getModKey(), event, true)
		} else if (emojiMeta.get() && emojiMeta.getModKey() == 0 && emojiMeta.modKeyCode != 0) {
			// mark that we've activated the mod key, then send meta.
			emojiMeta.activateModKey()
			sendKey(emojiMeta.getModKey(), event, true)
		}
		// Prioritizing ctrl/meta, so commenting this out:
		// if(sym.get()) { return onSymKey(event, true) }
		// Handle emojiMeta + key shortcuts.
		if (emojiMeta.get() && onEmojiMetaShotcut(event)) {
			emojiMeta.activateSkipKeyUp()
			return true
		}

		// If either modkey is active, send the key as a keypress.
		if (dotCtrl.getModKey() != 0 || emojiMeta.getModKey() != 0) {
			sendKey(keyCode, event, true)
			sendKey(keyCode, event, false)
			return true
		}
		return false
	}

	/**
	 * The window is shown only when there is something on it (toolbar strip or a picker), hardware
	 * keyboard or not. An empty window would still take Back away from the app.
	 */
	override fun onEvaluateInputViewShown(): Boolean {
		return windowHasContent()
	}

	override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
		if (isInputViewActive && pickerManager?.isShowing() == true) {
			// Eat the key, except while the 자판 preview is open: then typing goes on as usual.
			if (pickerManager!!.handleKeyEvent(event) || !pickerManager!!.passesKeysThrough()) return true
		} else if (keyCode == KeyEvent.KEYCODE_BACK) {
			// Matches onKeyDown: without a window, Back is the app's own.
			return isInputViewActive
		}

		// Update modifier states
		when(event.keyCode) {
			KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_ALT_RIGHT -> {
				alt.onKeyUp()
				updateStatusIconIfNeeded(true)
			}
			KeyEvent.KEYCODE_SHIFT_LEFT -> {
				shift.onKeyUp()
				updateStatusIconIfNeeded(true)
			}
			KeyEvent.KEYCODE_SHIFT_RIGHT -> {
				shift.onKeyUp()
				if (cyrillicLayerToggleEnabled)
					cyrillicLayer.onRightShiftUp()
				// Check if Cyrillic layer was toggled and provide haptic feedback
				if (cyrillicLayer.wasJustToggled()) {
					vibrate()
				}
				if (koreanInputToggleEnabled) {
					koreanInput.onRightShiftUp()
					if (koreanInput.wasJustToggled()) {
						hangulComposer.reset(currentInputConnection)
						onKoreanModeChanged()
						vibrate()
					}
				}
				updateStatusIconIfNeeded(true)
			}
			KeyEvent.KEYCODE_SYM -> {
				sym.onKeyUp()
				onSymPossiblyChanged()
				updateStatusIconIfNeeded(true)
			}
		}

		// Apply any special logic for triple modifiers that may modify key handling.
		if (tripleModifierOnKeyUp(keyCode, event)) {
			return true
		}
		// Use special behavior when the SYM modifier is enabled
		if(sym.get()) {
			return onSymKey(event, false)
		}

		return super.onKeyUp(keyCode, event)
	}

	/**
	 * Handle a triple modifier key up, which may send additional key presses or actions depending on if a key was pressed or how long it was held.
	 */
	private fun tripleModifierOnKeyUp(keyCode: Int, event: KeyEvent): Boolean {
		if (keyCode == MP01_KEYCODE_DICTATE || keyCode == MP01_KEYCODE_EMOJI_PICKER) {
			val modifier = if (event.keyCode == MP01_KEYCODE_EMOJI_PICKER) emojiMeta else dotCtrl;
			val modKey = modifier.getModKey()
			var kbdKey = modifier.getKey()
			var metaState = event.metaState
			modifier.reset();
			updateStatusIconIfNeeded(true)
			if (alt.get() && multipress.overrideAltKeys) {
				// TODO: this may not even be correct.
				kbdKey = modifier.getAltKey()
				metaState = metaState and KeyEvent.META_ALT_ON.inv()
			}

			if (modKey != 0) {
				sendKey(modKey, event, false)
				return true
			} else if (kbdKey != 0) {
				// Simulate tapping the shortpress or longpress key.
				simulateKeyTap(kbdKey, event, metaState)
				consumeModifierNext()
				return true
			}
		}

		// Prioritizing ctrl/meta, so commenting this out:
		// if(sym.get()) { return onSymKey(event, false) }

		if (dotCtrl.getModKey() != 0 || emojiMeta.getModKey() != 0) {
			sendKey(keyCode, event, false)
			return true
		}

		return false
	}

	/**
	 * Update the active device type from a key event so we can reference it later.
	 */
	private fun updateDeviceType(event: KeyEvent) {
		if (event.deviceId == lastDeviceId)
			return
		lastDeviceId = event.deviceId
		val device = InputDevice.getDevice(event.deviceId)
		if (device?.isVirtual == true)
			return
		deviceType = if (device?.name == "aw9523b-key") DeviceType.MP01 else DeviceType.TITAN
	}

	/**
	 * Handle a key down event when the SYM modifier is enabled.
	 */
	fun onSymKey(event: KeyEvent, pressed: Boolean): Boolean {
		val mapping = SymKeyMappings.getMapping(event.keyCode, deviceType) ?: return if (!event.isPrintingKey) {
			if (pressed) super.onKeyDown(event.keyCode, event) else super.onKeyUp(event.keyCode, event)
		} else true

		val action0 = mapping.action
		if (action0 is SendKey && action0.keyCode in WORD_MOVE_KEYS) {
			// Sym + Alt + ←/→: move by word (Ctrl+arrow), Shift extends the selection.
			if (pressed && (alt.get() || event.isAltPressed)) {
				sendWordMove(action0.keyCode, shift.get() || event.isShiftPressed)
				wordMoveKeys.add(event.keyCode)
				consumeModifierNext()
				return true
			}
			if (!pressed && wordMoveKeys.remove(event.keyCode)) return true
		}
		if (pressed && event.repeatCount == 0 && !event.isLongPress) {
			when (val action = mapping.action) {
				is SendKey -> sendKey(action.keyCode, event, true)
				is SendChar -> {
					val char = if (shift.get() && action.shiftedCharacter != null) action.shiftedCharacter else action.character
					sendCharacter(char)
				}
				is ShiftPress -> {
					shift.onKeyDown()
					updateStatusIconIfNeeded(true)
				}
			}
		} else if (!pressed) {
			when (val action = mapping.action) {
				is SendKey -> sendKey(action.keyCode, event, false)
				is SendChar -> { /* No action on key up for characters */ }
				is ShiftPress -> {
					shift.onKeyUp()
					updateStatusIconIfNeeded(true)
				}
			}
		}
		return true
	}

	private val WORD_MOVE_KEYS = setOf(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT)
	private val wordMoveKeys = mutableSetOf<Int>()

	/** Ctrl + ←/→, which text fields treat as "move one word". */
	private fun sendWordMove(arrow: Int, select: Boolean) {
		val ic = currentInputConnection ?: return
		hangulComposer.commit(ic)
		val now = android.os.SystemClock.uptimeMillis()
		var meta = KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
		if (select) meta = meta or KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON
		ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_CTRL_LEFT, 0, meta))
		ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, arrow, 0, meta))
		ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, arrow, 0, meta))
		ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_CTRL_LEFT, 0, 0))
	}

	/** Alt + Backspace: delete the word before the cursor (or the selection). */
	private fun deleteWordBefore() {
		val ic = currentInputConnection ?: return
		hangulComposer.commit(ic)
		if (!ic.getSelectedText(0).isNullOrEmpty()) {
			ic.commitText("", 1)
			return
		}
		val before = ic.getTextBeforeCursor(200, 0) ?: return
		val n = WordEditing.deleteLength(before)
		if (n > 0) ic.deleteSurroundingText(n, 0)
	}

	// Event passed back to us from the Popup for sym key presses.
	/** Whether letters should be typed as Hangul right now (used by the emoji search box). */
	fun isKoreanModeActive(): Boolean = koreanInputToggleEnabled && koreanInput.isActive()

	fun forceSymKeyEvent(event: KeyEvent): Boolean {
		val pressed = event.action == KeyEvent.ACTION_DOWN
		if (event.keyCode == MP01_KEYCODE_DICTATE)
			return onSymKey(makeKeyEvent(event, KeyEvent.KEYCODE_PERIOD), pressed)
		if (onSymKey(event, pressed))
			return true

		return false
	}

	/**
	 * Handle keyboard shortcuts where emojiMeta is held.
	 */
	private fun onEmojiMetaShotcut(event: KeyEvent): Boolean {
		// skip the extra simulateKeyTap logic with sendDownUpKeyEvents.
		emojiMeta.activateSkipKeyUp()
		currentInputConnection?.sendKeyEvent(makeKeyEvent(event, emojiMeta.modKeyCode, 0, KeyEvent.ACTION_UP, InputDevice.SOURCE_KEYBOARD))
		// An app the user picked for this letter (settings → 앱 바로 실행) wins over the default.
		AppShortcuts.letterFor(event.keyCode)?.takeIf { it !in AppShortcuts.RESERVED }?.let { letter ->
			val pkg = PreferenceManager.getDefaultSharedPreferences(createDeviceProtectedStorageContext())
				.getString(AppShortcuts.prefKey(letter), null)
			if (!pkg.isNullOrEmpty()) {
				if (!AppShortcuts.launch(this, pkg)) {
					Toast.makeText(this, "이모지 키 + $letter 에 지정한 앱을 찾을 수 없어요", Toast.LENGTH_SHORT).show()
				}
				return true
			}
		}
		return when (event.keyCode) {
			KeyEvent.KEYCODE_V -> {
				showClipboardHistory()
				true
			}
			KeyEvent.KEYCODE_K -> {
				convertMistypedText()
				true
			}
			KeyEvent.KEYCODE_H -> {
				showPicker(PickerManager.ViewType.HANGUL)
				true
			}
			KeyEvent.KEYCODE_N -> {
				showPicker(PickerManager.ViewType.MEMO)
				true
			}
			KeyEvent.KEYCODE_O -> {
				typeSmsCode()
				true
			}
			KeyEvent.KEYCODE_SPACE -> {
				showEmojiPicker()
				true
			}
			KeyEvent.KEYCODE_M -> {
				// The Minimal Memo app if it is installed; without it, the Menu key as before.
				hangulComposer.commit(currentInputConnection)
				if (!AppShortcuts.launch(this, MemoApp.PACKAGE)) sendDownUpKeyEvents(KeyEvent.KEYCODE_MENU)
				true
			}
			KeyEvent.KEYCODE_Q -> {
				sendDownUpKeyEvents(KeyEvent.KEYCODE_TAB)
				true
			}
			KeyEvent.KEYCODE_DEL -> {
				sendDownUpKeyEvents(KeyEvent.KEYCODE_ESCAPE)
				true
			}
			MP01_KEYCODE_DICTATE -> {
				// TODO: latch control, even if disabled from dotCtrl.
				true
			}
			// Use intents in place of system-level key events.
			KeyEvent.KEYCODE_ENTER -> { // Home
				launchApp(Intent.ACTION_MAIN, Intent.CATEGORY_HOME)
				true
			}
			KeyEvent.KEYCODE_E -> { // Email
				launchApp(Intent.ACTION_MAIN, Intent.CATEGORY_APP_EMAIL)
				true
			}
			KeyEvent.KEYCODE_A -> { // Assistant (uses a different action)
				launchApp(Intent.ACTION_ASSIST)
				true
			}
			KeyEvent.KEYCODE_S -> { // Messaging
				launchApp(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MESSAGING )
				true
			}
			KeyEvent.KEYCODE_C -> { // Contacts
				launchApp(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CONTACTS)
				true
			}
			KeyEvent.KEYCODE_B -> { // Browser
				launchApp(Intent.ACTION_MAIN, Intent.CATEGORY_APP_BROWSER)
				true
			}
			KeyEvent.KEYCODE_I -> { // Settings
				launchApp(Settings.ACTION_SETTINGS)
				true
			}
			KeyEvent.KEYCODE_P -> { // Music
				launchApp(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MUSIC)
				true
			}
			KeyEvent.KEYCODE_L -> { // Calendar
				launchApp(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALENDAR)
				true
			}
			// KeyEvent.KEYCODE_N -> // Notification shade. No standard intent for this.
			// We may be able to use an accessibility service, but it's not a priority for me.
			// Menu and Escape will only work for some apps when sent like this as well.
			else -> false
		}
	}

	/**
	 * Send a key press or release.
	 */
	private fun sendKey(code: Int, original: KeyEvent, pressed: Boolean) {
		val newState = enhancedMetaState(original)
		forceMatchMetaState(original, newState, pressed)
		currentInputConnection?.sendKeyEvent(makeKeyEvent(original, code, newState, if(pressed) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP, InputDevice.SOURCE_KEYBOARD))
		forceMatchMetaState(original, newState, false)
	}

	/**
	 * Send a character, possibly uppercased depending on the Shift modifier.
	 */
	private fun sendCharacter(str: String, strict: Boolean = false) {
		var text = str
		if (!strict && (shift.get() || caps.get())) {
			text = text.uppercase(Locale.getDefault())
		}
		currentInputConnection?.commitText(text, 1)
	}

	private fun simulateKeyTap(code: Int, original: KeyEvent, metaState: Int) {
		// The MP01 dot/emoji keys deliver their character here, outside the normal key path.
		// Finish the Hangul syllable first, or commitText(".") would replace the composing
		// syllable (가 + . -> ".") and sendKey would leave it composing before the dot.
		hangulComposer.commit(currentInputConnection)
		if (code == KeyEvent.KEYCODE_PICTSYMBOLS) {
			if (!emojiMeta.skipKeyUp()) {
				showEmojiPicker()
				emojiMeta.reset()
			}
			return
		} else if (code == KeyEvent.KEYCODE_VOICE_ASSIST) {
			startVoiceInput()
			dotCtrl.reset()
			return
		}
		val event = makeKeyEvent(original, code, metaState, original.action, original.source, original.deviceId)
		if (sym.get()) {
			onSymKey(event, true)
			onSymKey(event, false)
		} else {
			val charInt = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD).get(code, 0)
			if (multipress.overrideAltKeys && charInt != 0) {
				currentInputConnection?.commitText(charInt.toChar().toString(), 1)
				return
			}
			sendKey(code, event, true)
			sendKey(code, event, false)
		}
	}

	/**
	 * Forcefully match the metastate by pressing any missing modifier keys.
	 */
	private fun forceMatchMetaState(original: KeyEvent, enhanced: Int, pressed: Boolean) {
		val origMeta = original.metaState
		for ((metaOn, metaKey) in forceModifierPairs) {
			if (origMeta and metaOn == 0 && enhanced and metaOn != 0) {
				currentInputConnection?.sendKeyEvent(makeKeyEvent(original, metaKey, enhanced, if(pressed) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP, InputDevice.SOURCE_KEYBOARD))
			}
		}
	}

	/**
	 * Make the device vibrate.
	 */
	private fun vibrate() {
		vibrator.vibrate(VibrationEffect.createOneShot(25, VibrationEffect.DEFAULT_AMPLITUDE))
	}

	fun updateModStateIcon() {
		updateStatusIconIfNeeded(true)
	}

	/**
	 * Update the icon in the status bar according to modifier states.
	 */
	private fun updateStatusIconIfNeeded(force: Boolean = false) {
		val shiftState = shift.get()
		val altState = alt.get()
		val symState = sym.get()
		val ctrlState = dotCtrl.get()
		val capsState = caps.get()
		val metaState = emojiMeta.get()
		val cyrillicState = cyrillicLayer.isActive()
		val koreanState = koreanInput.isActive()
		if(force || symState != lastSym || altState != lastAlt || shiftState != lastShift || capsState != lastCaps || ctrlState != lastDotCtrl || metaState != lastEmojiMeta || cyrillicState != lastCyrillicLayer || koreanState != lastKorean || isInputStarted != lastInputStarted) {
			if(sym.get()) {
				if (shift.get()) {
					showStatusIcon(R.drawable.symshift)
				} else {
					showStatusIcon(R.drawable.sym)
				}
			} else if(emojiMeta.get()) {
				showStatusIcon(R.drawable.meta)
			} else if (dotCtrl.get()) {
				showStatusIcon(if (dotCtrl.isLocked()) R.drawable.ctrllock else R.drawable.ctrl)
			} else if(cyrillicLayer.isActive()) {
				if(shift.get() || caps.get())
					showStatusIcon(if (alt.get()) R.drawable.cyrillicshiftalt else R.drawable.cyrillicshift)
				else
					showStatusIcon(if (alt.get()) R.drawable.cyrillicalt else R.drawable.cyrillic)
			} else if(koreanState && !alt.get() && isInputStarted) {
				// Always show the input language while typing: 가, or 까 when Shift gives tensed consonants
				showStatusIcon(if (shift.get()) R.drawable.koreanshift else R.drawable.korean)
			} else if(alt.get()) {
				showStatusIcon(if (alt.isLocked()) R.drawable.altlock else R.drawable.alt)
			} else if(shift.get()) {
				showStatusIcon(if(shift.isLocked()) R.drawable.shiftlock else R.drawable.shift)
			} else if(caps.get()) {
				showStatusIcon(if(caps.isLocked()) R.drawable.capslock else R.drawable.caps)
			} else if(koreanInputToggleEnabled && isInputStarted) {
				// English mode with Korean available: show "A" so the current language is never a guess
				showStatusIcon(R.drawable.english)
			} else {
				hideStatusIcon()
			}
		}
		lastKorean = koreanState
		lastInputStarted = isInputStarted
		lastShift = shiftState
		lastAlt = altState
		lastSym = symState
		lastDotCtrl = ctrlState
		lastCaps = capsState
		lastEmojiMeta = metaState
		lastCyrillicLayer = cyrillicState
	}

	override fun showStatusIcon(iconResId: Int) {
		super.showStatusIcon(iconResId)

		stripStatusIcon?.setImageResource(iconResId)
		stripStatusIcon?.visibility = View.VISIBLE
	}

	override fun hideStatusIcon() {
		super.hideStatusIcon()
		stripStatusIcon?.visibility = View.GONE
	}

	/**
	 * Update the Shift modifier state for auto-capitalization.
	 */
	private fun updateAutoCapitalization() {
		if(!autoCapitalize || koreanInput.isActive()) {
			return
		}
		if(currentInputEditorInfo == null || currentInputConnection == null) {
			return
		}

		if(currentInputConnection.getCursorCapsMode(TextUtils.CAP_MODE_SENTENCES) > 0 && canUseSuggestions(currentInputEditorInfo)) {
			caps.activateForNext()
			updateStatusIconIfNeeded()
		}
	}

	/**
	 * Called after the Korean/English mode was toggled by the user.
	 */
	/**
	 * Password, e-mail and web-address fields take Latin text, so switch to English there and
	 * switch back on leaving. Not saved: the remembered mode stays what the user chose.
	 */
	private fun applyFieldLanguage(info: EditorInfo?) {
		if (!koreanInputToggleEnabled || !autoEnglishFields) {
			autoEnglishRestore = false
			return
		}
		if (isLatinOnlyField(info)) {
			if (koreanInput.isActive()) {
				koreanInput.deactivate()
				autoEnglishRestore = true
			}
		} else if (autoEnglishRestore) {
			koreanInput.activate()
			autoEnglishRestore = false
		}
	}

	private fun isLatinOnlyField(info: EditorInfo?): Boolean {
		val type = info?.inputType ?: return false
		if (type and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) return false
		return when (type and InputType.TYPE_MASK_VARIATION) {
			InputType.TYPE_TEXT_VARIATION_PASSWORD,
			InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
			InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
			InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
			InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
			InputType.TYPE_TEXT_VARIATION_URI -> true
			else -> false
		}
	}

	/**
	 * Emoji key + K: re-type the text before the cursor (or the selection) in the other layout,
	 * "dkssud" → "안녕" or "애ㅡ" → "dom", and switch to that mode. Pressing it again undoes it.
	 */
	private fun convertMistypedText() {
		val ic = currentInputConnection ?: return
		hangulComposer.commit(ic)
		val selected = ic.getSelectedText(0)
		val text: String
		val direction: KeyboardLayoutConverter.Direction
		if (!selected.isNullOrEmpty()) {
			text = selected.toString()
			direction = KeyboardLayoutConverter.directionFor(selected) ?: return
		} else {
			val before = ic.getTextBeforeCursor(500, 0) ?: return
			val tail = KeyboardLayoutConverter.mistypedTail(before) ?: return
			text = tail.first
			direction = tail.second
		}
		val converted = KeyboardLayoutConverter.convert(text, direction)
		ic.beginBatchEdit()
		if (selected.isNullOrEmpty()) ic.deleteSurroundingText(text.length, 0)
		ic.commitText(converted, 1)
		ic.endBatchEdit()

		if (koreanInputToggleEnabled) {
			val wantKorean = direction == KeyboardLayoutConverter.Direction.TO_HANGUL
			if (koreanInput.isActive() != wantKorean) {
				if (wantKorean) koreanInput.activate() else koreanInput.deactivate()
				onKoreanModeChanged()
			}
		}
	}

	/** Emoji key + O: type the verification code from a text message received in the last 10 minutes. */
	private fun typeSmsCode() {
		if (!smsOtpEnabled || !SmsOtp.hasPermission(this)) {
			Toast.makeText(this, "키보드 설정에서 '문자 인증번호 입력'을 켜 주세요", Toast.LENGTH_LONG).show()
			return
		}
		val code = SmsOtp.latestCode(this)
		if (code == null) {
			Toast.makeText(this, "최근 10분 안에 받은 인증번호가 없어요", Toast.LENGTH_SHORT).show()
			return
		}
		hangulComposer.commit(currentInputConnection)
		currentInputConnection?.commitText(code, 1)
	}

	private fun onKoreanModeChanged() {
		autoEnglishRestore = false // the user chose a mode; leave it alone on the next field
		saveKoreanMode()
		Toast.makeText(this, if (koreanInput.isActive()) "한글" else "English", Toast.LENGTH_SHORT).show()
		updateStatusIconIfNeeded(true)
	}

	private fun saveKoreanMode() {
		PreferenceManager.getDefaultSharedPreferences(createDeviceProtectedStorageContext())
			.edit().putBoolean(PREF_KOREAN_MODE_ACTIVE, koreanInput.isActive()).apply()
	}

	/**
	 * Whether this key press is handled by the Hangul composer itself, so the current
	 * composition must stay open (letters, Backspace and modifier keys).
	 */
	private fun keyKeepsHangulComposition(event: KeyEvent): Boolean {
		val code = event.keyCode
		if (KeyEvent.isModifierKey(code) || code == KeyEvent.KEYCODE_SYM
			|| code == MP01_KEYCODE_DICTATE || code == MP01_KEYCODE_EMOJI_PICKER) return true
		if (!koreanInput.isActive()) return false
		if (code == KeyEvent.KEYCODE_DEL) return true
		val isLetter = code in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z
		return isLetter && !sym.get() && !alt.get() && !event.isCtrlPressed
			&& !dotCtrl.get() && !emojiMeta.get()
	}

	/**
	 * Inform modifiers that the "next" key press has been consumed.
	 */
	private fun consumeModifierNext() {
		shift.nextDidConsume()
		alt.nextDidConsume()
		caps.nextDidConsume()
		dotCtrl.nextDidConsume()
		emojiMeta.nextDidConsume()
		updateStatusIconIfNeeded()
	}

	/**
	 * @return The metaState of the given event, enhanced with our own modifiers.
	 */
	private fun enhancedMetaState(original: KeyEvent): Int {
		var metaState = original.metaState
		if(shift.get()) {
			metaState = metaState or KeyEvent.META_SHIFT_ON
		}
		if(caps.get()) {
			metaState = metaState or KeyEvent.META_CAPS_LOCK_ON
		}
		if(alt.get()) {
			metaState = metaState or KeyEvent.META_ALT_ON
		}
		if (dotCtrl.getModKey() != 0) {
			metaState = metaState or KeyEvent.META_CTRL_ON
		}
		if (emojiMeta.getModKey() != 0) {
			metaState = metaState or KeyEvent.META_META_ON
		}
		// Strip the sym state if it is pressed.
		return metaState and KeyEvent.META_SYM_ON.inv()
	}

	/**
	 * Handle what happens when the SYM modifier has possibly changed.
	 */
	private fun onSymPossiblyChanged() {
		if(sym.get() && !lastSym) {
			if(shift.get() && !shift.isHeld()) {
				shift.reset()
			}
		} else if(!sym.get() && lastSym) {
			updateAutoCapitalization()
		}
	}

	/**
	 * Update values from the preferences.
	 */
	private fun updateFromPreferences() {
		val context = createDeviceProtectedStorageContext()
		val preferences = PreferenceManager.getDefaultSharedPreferences(context)

		showToolbar = preferences.getBoolean("pref_show_toolbar", false)
		this.inputViewStrip?.visibility = if (showToolbar) View.VISIBLE else View.GONE
		hideWindowIfEmpty()

		autoCapitalize = preferences.getBoolean("AutoCapitalize", true)

		val lockThreshold = preferences.getInt("ModifierLockThreshold", 250)
		shift.lockThreshold = lockThreshold
		alt.lockThreshold = lockThreshold
		sym.lockThreshold = lockThreshold

		val nextThreshold = preferences.getInt("ModifierNextThreshold", 350)
		shift.nextThreshold = nextThreshold
		alt.nextThreshold = nextThreshold

		multipress.multipressThreshold = preferences.getInt("MultipressThreshold", 750)
		multipress.ignoreFirstLevel = !preferences.getBoolean("UseFirstLevel", true)
		multipress.ignoreDotSpace = !preferences.getBoolean("DotSpace", true)
		multipress.ignoreConsonantsOnFirstLevel = preferences.getBoolean("FirstLevelOnlyVowels", false)
		multipress.ligaturesEnabled = preferences.getBoolean("pref_enable_ligatures", false)
		multipress.overrideAltKeys = preferences.getBoolean("override_alt_keys", true)

		cyrillicLayerToggleEnabled = preferences.getBoolean("pref_enable_cyrillic_layer", false)
		koreanInputToggleEnabled = preferences.getBoolean("pref_enable_korean_input", true)
		autoEnglishFields = preferences.getBoolean(PREF_AUTO_ENGLISH_FIELDS, true)
		smsOtpEnabled = preferences.getBoolean(SmsOtp.PREF_ENABLED, false)
		numericFieldsEnabled = preferences.getBoolean(PREF_NUMERIC_FIELDS, true)

		// Enforce mutual exclusivity at settings level: if both enabled, disable Cyrillic layer
		if (cyrillicLayerToggleEnabled && koreanInputToggleEnabled) {
			preferences.edit().putBoolean("pref_enable_cyrillic_layer", false).apply()
			cyrillicLayerToggleEnabled = false
		}

		// If Cyrillic feature disabled, also deactivate runtime layer
		if (!cyrillicLayerToggleEnabled && cyrillicLayer.isActive()) {
			cyrillicLayer.deactivate()
		}
		// If Korean feature disabled, also deactivate runtime mode and reset composer
		if (!koreanInputToggleEnabled && koreanInput.isActive()) {
			koreanInput.deactivate()
			hangulComposer.reset(currentInputConnection)
		}

		val templateId = preferences.getString("FirstLevelTemplate", "fr")
		if(templates.containsKey(templateId)) {
			multipress.substitutions[0] = templates[templateId]!!
		}

		dotCtrl.shortPressKeyCode = preferenceToKeyCode(preferences.getString("pref_dotctrl_tap", "period"))
		dotCtrl.longPressKeyCode = preferenceToKeyCode(preferences.getString("pref_dotctrl_long_press", "voice"))
		dotCtrl.modKeyCode = preferenceToKeyCode(preferences.getString("pref_dotctrl_hold", "ctrl"))

		emojiMeta.shortPressKeyCode = preferenceToKeyCode(preferences.getString("pref_emojimeta_tap", "emoji"))
		emojiMeta.longPressKeyCode = preferenceToKeyCode(preferences.getString("pref_emojimeta_long_press", "0"))
		emojiMeta.modKeyCode = preferenceToKeyCode(preferences.getString("pref_emojimeta_hold", "meta"))


		// MP01 right-hand friendly Sym layer toggle (opt-in by default)
		val rightHandSym = preferences.getBoolean("pref_mp01_right_hand_sym", false)
		SymKeyMappings.enableRightHandMp01(rightHandSym)
		// Refresh picker symbols if currently shown to reflect new labels/actions
		pickerManager?.refreshSymbols()

		// TODO: Separate modifier and special-key logic and add better handling for sym and right shift.
	}

	private fun preferenceToKeyCode(preferenceValue: String?): Int {
		return when (preferenceValue) {
			"period" -> KeyEvent.KEYCODE_PERIOD
			"voice" -> KeyEvent.KEYCODE_VOICE_ASSIST
			"ctrl" -> KeyEvent.KEYCODE_CTRL_RIGHT
			"emoji" -> KeyEvent.KEYCODE_PICTSYMBOLS
			"0" -> KeyEvent.KEYCODE_0
			"meta" -> KeyEvent.KEYCODE_META_LEFT
			else -> 0 // "none" or any other value
		}
	}

	private fun startVoiceInput() {
		val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
		val token = window.window?.attributes?.token ?: return

		val voiceImeId = findVoiceIme()
		if (voiceImeId != null) {
			imm.setInputMethod(token, voiceImeId)
		} else {
			Log.w(this.packageName,"음성 입력기를 찾을 수 없어요.")
			Toast.makeText(this, "음성 입력기를 찾을 수 없어요.", Toast.LENGTH_SHORT).show()
		}
	}

	private fun findVoiceIme(): String? {
		val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
		for (imi in imm.enabledInputMethodList) {
			for (i in 0 until imi.subtypeCount) {
				val subtype = imi.getSubtypeAt(i)
				if (subtype.mode == "voice") {
					return imi.id
				}
			}
		}
		return null
	}

	/**
	 * Launches an application using an Intent.
	 */
	private fun launchApp(action: String, category: String? = null) {
		val intent = Intent(action)
		intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
		if (category != null) {
			intent.addCategory(category)
		}
		try {
			startActivity(intent)
		} catch (e: Exception) {
			// Handle cases where the app isn't found or another error occurs
			e.printStackTrace()
		}
	}

	fun clearModifiers() {
		shift.reset()
		alt.reset()
		sym.reset()
		dotCtrl.reset()
		emojiMeta.reset()
		caps.reset()
		cyrillicLayer.reset()
		updateStatusIconIfNeeded(true)
	}

	/**
	 * Reset only the Emoji Meta modifier state and refresh the status icon.
	 *
	 * This is used by the picker when it gets dismissed via the emoji button
	 * (or close/back). Without this, if the picker was opened using an
	 * emoji meta shortcut (e.g., emoji + space), the modifier could remain
	 * latched, keeping the keyboard in the shortcut mode.
	 */
	fun resetEmojiMeta() {
		emojiMeta.reset()
		updateStatusIconIfNeeded(true)
	}

	// The picker's text box gets its keys before the modifiers above are updated, so Alt is
	// kept up to date from there: hold, tap for the next key and double tap to lock, as usual.
	/**
	 * 한/영 전환 from the picker's text box, which gets its keys before the handling above: right
	 * Shift held half a second, or right Shift + Space, as everywhere else.
	 * @return true when this key switched the mode (the picker then drops the key).
	 */
	fun pickerLanguageKey(event: KeyEvent): Boolean {
		if (!koreanInputToggleEnabled) return false
		val down = event.action == KeyEvent.ACTION_DOWN
		var toggled = false
		when (event.keyCode) {
			KeyEvent.KEYCODE_SHIFT_RIGHT -> if (down) {
				if (event.repeatCount == 0) koreanInput.onRightShiftDown()
			} else {
				koreanInput.onRightShiftUp()
				toggled = koreanInput.wasJustToggled()
			}
			KeyEvent.KEYCODE_SPACE -> if (down && event.repeatCount == 0 && koreanInput.isRightShiftPressed()) {
				koreanInput.instantToggle()
				koreanInput.wasJustToggled() // consumed here; the Shift's release must not switch back
				toggled = true
			}
		}
		if (toggled) {
			if (koreanInput.isActive() && cyrillicLayer.isActive()) cyrillicLayer.deactivate()
			onKoreanModeChanged()
			vibrate()
		}
		return toggled
	}

	fun pickerAltKey(event: KeyEvent) {
		if (event.action == KeyEvent.ACTION_DOWN) {
			if (event.repeatCount == 0) alt.onKeyDown()
		} else {
			alt.onKeyUp()
		}
		updateStatusIconIfNeeded(true)
	}

	fun pickerAltActive(event: KeyEvent): Boolean = alt.get() || event.isAltPressed

	/** What this key types with Alt in an ordinary text field. */
	fun pickerAltChar(event: KeyEvent): Char? {
		if (multipress.overrideAltKeys) AltKeyMappings.getAltKeyChar(event.keyCode, false)?.let { return it }
		return event.getUnicodeChar(event.metaState or KeyEvent.META_ALT_ON).takeIf { it != 0 }?.toChar()
	}

	fun pickerAltConsumed() {
		alt.nextDidConsume()
		updateStatusIconIfNeeded()
	}

	/** Leaving the picker: a tapped or locked Alt does not carry over into the app. */
	fun pickerAltReset() {
		alt.reset()
		updateStatusIconIfNeeded(true)
	}
}