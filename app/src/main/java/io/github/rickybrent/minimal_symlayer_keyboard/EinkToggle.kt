package io.github.rickybrent.minimal_symlayer_keyboard

import android.content.Context
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.widget.Checkable
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.content.ContextCompat

/**
 * On/off indicator for e-ink: the state is written out (켜짐 / 꺼짐) and the "on" state is a
 * filled black pill, so it reads at a glance without colour or a tiny thumb position.
 *
 * Used as the switch widget of SwitchPreference rows (id android:id/switch_widget); the
 * preference calls [setChecked] when it binds.
 */
class EinkToggle @JvmOverloads constructor(
	context: Context,
	attrs: AttributeSet? = null,
) : AppCompatTextView(context, attrs), Checkable {

	private var checked = false

	init {
		gravity = Gravity.CENTER
		setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
		val dp = resources.displayMetrics.density
		minWidth = (76 * dp).toInt()
		minHeight = (40 * dp).toInt()
		setPadding((14 * dp).toInt(), 0, (14 * dp).toInt(), 0)
		render()
		EinkFonts.bold(this) // MP01 font has no bold Hangul
	}

	override fun setChecked(value: Boolean) {
		if (checked == value && text.isNotEmpty()) return
		checked = value
		render()
	}

	override fun isChecked(): Boolean = checked

	override fun toggle() = setChecked(!checked)

	private fun render() {
		text = if (checked) "켜짐" else "꺼짐"
		setBackgroundResource(if (checked) R.drawable.eink_toggle_on else R.drawable.eink_toggle_off)
		setTextColor(ContextCompat.getColor(context, if (checked) R.color.paper else R.color.ink))
	}
}
