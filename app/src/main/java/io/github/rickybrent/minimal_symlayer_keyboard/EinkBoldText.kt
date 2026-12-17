package io.github.rickybrent.minimal_symlayer_keyboard

import android.content.Context
import android.util.AttributeSet
import android.widget.TextView
import androidx.appcompat.widget.AppCompatTextView
import androidx.core.content.res.ResourcesCompat

/**
 * Heading text in real bold Hangul. The MP01 only ships NotoSansCJK Regular, so textStyle="bold"
 * leaves Korean at regular weight; the app bundles a Noto Sans KR Bold subset (res/font) instead.
 */
class EinkBoldText @JvmOverloads constructor(
	context: Context,
	attrs: AttributeSet? = null,
) : AppCompatTextView(context, attrs) {
	init {
		EinkFonts.bold(this)
	}
}

object EinkFonts {
	fun bold(view: TextView) {
		ResourcesCompat.getFont(view.context, R.font.kr_bold)?.let { view.typeface = it }
		// Noto Sans KR carries tall ascent/descent; drop the extra padding so headings sit tight.
		view.includeFontPadding = false
	}
}
