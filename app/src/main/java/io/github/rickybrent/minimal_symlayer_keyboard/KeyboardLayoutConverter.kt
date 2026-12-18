package io.github.rickybrent.minimal_symlayer_keyboard

import android.view.inputmethod.InputConnection
import java.lang.reflect.Proxy

/**
 * Re-types text that went in with the wrong Korean/English mode: "dkssud" ↔ "안녕".
 * Latin → Hangul runs the keys through the same [HangulComposer] used for typing, so the result
 * is exactly what typing those keys in Korean mode would have produced.
 */
object KeyboardLayoutConverter {
	enum class Direction { TO_HANGUL, TO_LATIN }

	// 2-beolsik keys for each jamo, in Unicode syllable order.
	private val CHO_KEYS = arrayOf("r", "R", "s", "e", "E", "f", "a", "q", "Q", "t", "T", "d", "w", "W", "c", "z", "x", "v", "g")
	private val JUNG_KEYS = arrayOf(
		"k", "o", "i", "O", "j", "p", "u", "P", "h", "hk", "ho", "hl", "y", "n", "nj", "np", "nl", "b", "m", "ml", "l"
	)
	private val JONG_KEYS = arrayOf(
		"", "r", "R", "rt", "s", "sw", "sg", "e", "f", "fr", "fa", "fq", "ft", "fx", "fv", "fg", "a", "q", "qt", "t", "T", "d",
		"w", "c", "z", "x", "v", "g"
	)

	/** Compatibility jamo (ㄱ…ㅣ, U+3131–3163) to keys. */
	private val COMPAT_KEYS: Map<Char, String> = run {
		val consonants = "ㄱㄲㄳㄴㄵㄶㄷㄸㄹㄺㄻㄼㄽㄾㄿㅀㅁㅂㅃㅄㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ"
		val consonantKeys = listOf(
			"r", "R", "rt", "s", "sw", "sg", "e", "E", "f", "fr", "fa", "fq", "ft", "fx", "fv", "fg",
			"a", "q", "Q", "qt", "t", "T", "d", "w", "W", "c", "z", "x", "v", "g"
		)
		val vowels = "ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ"
		consonants.toList().zip(consonantKeys).toMap() + vowels.toList().zip(JUNG_KEYS.toList()).toMap()
	}

	fun isHangul(c: Char): Boolean = c.code in 0xAC00..0xD7A3 || c in COMPAT_KEYS
	fun isLatinLetter(c: Char): Boolean = c in 'a'..'z' || c in 'A'..'Z'

	fun hangulToLatin(text: String): String {
		val sb = StringBuilder()
		for (c in text) {
			val code = c.code
			when {
				code in 0xAC00..0xD7A3 -> {
					val i = code - 0xAC00
					sb.append(CHO_KEYS[i / (21 * 28)]).append(JUNG_KEYS[(i / 28) % 21]).append(JONG_KEYS[i % 28])
				}
				c in COMPAT_KEYS -> sb.append(COMPAT_KEYS[c])
				else -> sb.append(c)
			}
		}
		return sb.toString()
	}

	fun latinToHangul(text: String): String {
		val editor = StringEditor()
		val composer = HangulComposer()
		for (c in text) {
			if (composer.isHangulKey(c)) composer.inputLatinChar(c, editor.ic)
			else composer.handleSpaceOrEnter(editor.ic, c.toString())
		}
		composer.commit(editor.ic)
		return editor.toString()
	}

	/**
	 * The part just before the cursor that looks mistyped: back from the cursor to the nearest
	 * character of the other script (or a line break), without its leading spaces/punctuation.
	 * "오늘은 dkssud" → "dkssud"; "애ㅡ" → "애ㅡ". Returns null when there is nothing to convert.
	 */
	fun mistypedTail(before: CharSequence): Pair<String, Direction>? {
		// The script of the last letter decides the direction.
		val last = before.indices.reversed().firstOrNull { isLatinLetter(before[it]) || isHangul(before[it]) } ?: return null
		val direction = if (isLatinLetter(before[last])) Direction.TO_HANGUL else Direction.TO_LATIN
		val isOther: (Char) -> Boolean =
			if (direction == Direction.TO_HANGUL) { c -> isHangul(c) } else { c -> isLatinLetter(c) }
		var start = before.length
		while (start > 0 && before[start - 1] != '\n' && !isOther(before[start - 1])) start--
		val isOwn: (Char) -> Boolean =
			if (direction == Direction.TO_HANGUL) { c -> isLatinLetter(c) } else { c -> isHangul(c) }
		while (start < before.length && !isOwn(before[start])) start++
		if (start >= before.length) return null
		return before.substring(start) to direction
	}

	fun convert(text: String, direction: Direction): String =
		if (direction == Direction.TO_HANGUL) latinToHangul(text) else hangulToLatin(text)

	/** Direction for a selected stretch of text: Hangul in it → back to keys, otherwise to Hangul. */
	fun directionFor(text: CharSequence): Direction? = when {
		text.any { isHangul(it) } -> Direction.TO_LATIN
		text.any { isLatinLetter(it) } -> Direction.TO_HANGUL
		else -> null
	}

	/** A string-backed InputConnection with just what [HangulComposer] uses. */
	private class StringEditor {
		private val text = StringBuilder()
		private var compStart = -1

		private fun replace(t: String, composing: Boolean) {
			val start = if (compStart >= 0) compStart else text.length
			text.replace(start, text.length, t)
			compStart = if (composing) start else -1
		}

		val ic: InputConnection = Proxy.newProxyInstance(
			InputConnection::class.java.classLoader,
			arrayOf(InputConnection::class.java)
		) { _, m, args ->
			when (m.name) {
				"commitText" -> { replace(args[0].toString(), false); true }
				"setComposingText" -> { replace(args[0].toString(), true); true }
				"finishComposingText" -> { compStart = -1; true }
				"getTextBeforeCursor" -> text.substring(maxOf(0, text.length - (args[0] as Int)))
				"getSelectedText" -> null
				else -> if (m.returnType == java.lang.Boolean.TYPE) true else null
			}
		} as InputConnection

		override fun toString() = text.toString()
	}
}
