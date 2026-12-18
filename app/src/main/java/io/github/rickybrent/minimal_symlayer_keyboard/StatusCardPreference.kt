package io.github.rickybrent.minimal_symlayer_keyboard

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.util.AttributeSet
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.TextView
import androidx.preference.Preference
import androidx.preference.PreferenceViewHolder

/**
 * The card at the top of the home screen. It answers the first questions a user has:
 * is this keyboard on, which language am I typing in, how do I switch, and lets them try it.
 */
class StatusCardPreference(context: Context, attrs: AttributeSet?) : Preference(context, attrs) {

	init {
		layoutResource = R.layout.pref_status_card
	}

	private enum class State { DISABLED, NOT_DEFAULT, READY }

	private fun state(): State {
		val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
		val enabled = imm.enabledInputMethodList.any { it.packageName == context.packageName }
		if (!enabled) return State.DISABLED
		val current = Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD) ?: ""
		return if (current.startsWith(context.packageName + "/")) State.READY else State.NOT_DEFAULT
	}

	override fun onBindViewHolder(holder: PreferenceViewHolder) {
		super.onBindViewHolder(holder)
		val v = holder.itemView
		val title = v.findViewById<TextView>(R.id.status_title)
		val body = v.findViewById<TextView>(R.id.status_body)
		val action = v.findViewById<Button>(R.id.status_action)
		val modeRow = v.findViewById<View>(R.id.status_mode_row)
		val tryField = v.findViewById<View>(R.id.status_try)

		val state = state()
		when (state) {
			State.DISABLED -> {
				title.text = "키보드가 꺼져 있어요"
				body.text = "설정에서 켜야 쓸 수 있어요."
				action.text = "켜러 가기"
				action.setOnClickListener {
					context.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
				}
			}
			State.NOT_DEFAULT -> {
				title.text = "다른 키보드가 선택돼 있어요"
				body.text = "이 키보드로 바꿔야 한글이 쳐져요."
				action.text = "키보드 바꾸기"
				action.setOnClickListener {
					(context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
				}
			}
			State.READY -> {
				title.text = "Minimal Keyboard KR 사용 중"
			}
		}
		body.visibility = if (state == State.READY) View.GONE else View.VISIBLE
		action.visibility = if (state == State.READY) View.GONE else View.VISIBLE
		tryField.visibility = if (state == State.READY) View.VISIBLE else View.GONE

		val prefs = DeviceProtectedPreferenceDataStore(context)
		val koreanEnabled = prefs.getBoolean("pref_enable_korean_input", true)
		modeRow.visibility = if (state != State.DISABLED && koreanEnabled) View.VISIBLE else View.GONE
		val korean = prefs.getBoolean(PREF_KOREAN_MODE_ACTIVE, false)
		v.findViewById<TextView>(R.id.status_mode_badge).text = if (korean) "가" else "A"
		v.findViewById<TextView>(R.id.status_mode_text).text =
			if (korean) "한글로 입력 중" else "영어로 입력 중"
		v.findViewById<TextView>(R.id.status_mode_hint).text =
			if (korean) "오른쪽 Shift를 길게 누르면\n영어로 바뀌어요" else "오른쪽 Shift를 길게 누르면\n한글로 바뀌어요"
	}

	/** Re-read the keyboard state (after returning from system settings or the picker). */
	fun refresh() = notifyChanged()
}
