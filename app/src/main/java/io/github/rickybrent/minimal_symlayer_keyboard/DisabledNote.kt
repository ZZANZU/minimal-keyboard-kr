package io.github.rickybrent.minimal_symlayer_keyboard

import android.content.Context
import android.util.AttributeSet
import android.view.View
import androidx.appcompat.widget.AppCompatTextView

/**
 * A line that appears only while its settings row is disabled (e.g. "악센트 문자 언어" while
 * multi-press accents are off). Dimmed text can't carry that state on the MP01: it ships with
 * "high contrast text" on, which draws every glyph in solid ink whatever its colour or alpha.
 * androidx.preference calls setEnabled() on every view in the row, so this follows on its own.
 */
class DisabledNote @JvmOverloads constructor(
	context: Context,
	attrs: AttributeSet? = null,
) : AppCompatTextView(context, attrs) {
	init {
		visibility = View.GONE
	}

	override fun setEnabled(enabled: Boolean) {
		super.setEnabled(enabled)
		visibility = if (enabled) View.GONE else View.VISIBLE
	}
}
