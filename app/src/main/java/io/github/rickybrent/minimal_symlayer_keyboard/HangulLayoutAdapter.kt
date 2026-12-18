package io.github.rickybrent.minimal_symlayer_keyboard

import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.RelativeSizeSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

/**
 * 두벌식 자판 미리보기: which jamo each key types, since the MP01 keycaps only show Latin letters.
 * Each cell: the key letter and Shift jamo (small, top) and its jamo (large).
 */
class HangulLayoutAdapter : RecyclerView.Adapter<HangulLayoutAdapter.Holder>() {
	private val jamo = mapOf(
		'q' to "ㅂ", 'w' to "ㅈ", 'e' to "ㄷ", 'r' to "ㄱ", 't' to "ㅅ", 'y' to "ㅛ", 'u' to "ㅕ", 'i' to "ㅑ", 'o' to "ㅐ", 'p' to "ㅔ",
		'a' to "ㅁ", 's' to "ㄴ", 'd' to "ㅇ", 'f' to "ㄹ", 'g' to "ㅎ", 'h' to "ㅗ", 'j' to "ㅓ", 'k' to "ㅏ", 'l' to "ㅣ",
		'z' to "ㅋ", 'x' to "ㅌ", 'c' to "ㅊ", 'v' to "ㅍ", 'b' to "ㅠ", 'n' to "ㅜ", 'm' to "ㅡ",
	)
	private val shifted = mapOf('q' to "ㅃ", 'w' to "ㅉ", 'e' to "ㄸ", 'r' to "ㄲ", 't' to "ㅆ", 'o' to "ㅒ", 'p' to "ㅖ")

	// Ten columns like the keyboard; ' ' is an empty cell so rows line up.
	private val cells: List<Char> = ("qwertyuiop" + "asdfghjkl " + " zxcvbnm  ").toList()

	class Holder(view: View) : RecyclerView.ViewHolder(view) {
		val text: TextView = view.findViewById(R.id.symbol_key_text_view)
	}

	override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
		val view = LayoutInflater.from(parent.context).inflate(R.layout.picker_item_symbol, parent, false)
		// Shorter than the Sym keys so all three rows fit under the tabs.
		view.layoutParams.height = (48 * parent.resources.displayMetrics.density).toInt()
		val holder = Holder(view)
		holder.text.textSize = 14f
		holder.text.setPadding(0, 0, 0, 0)
		holder.text.setLineSpacing(0f, 0.9f)
		return holder
	}

	override fun onBindViewHolder(holder: Holder, position: Int) {
		val key = cells[position]
		if (key == ' ') {
			holder.itemView.visibility = View.INVISIBLE
			return
		}
		holder.itemView.visibility = View.VISIBLE
		// Small top line: key letter, plus the Shift jamo if there is one ("R ㄲ"); big jamo below.
		holder.text.text = SpannableStringBuilder().apply {
			val top = key.uppercaseChar().toString() + (shifted[key]?.let { " $it" } ?: "")
			append(top, RelativeSizeSpan(0.8f), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
			append("\n")
			append(jamo[key], RelativeSizeSpan(1.3f), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
		}
	}

	override fun getItemCount() = cells.size
}
