package io.github.rickybrent.minimal_symlayer_keyboard

/**
 * Search helpers for Korean text. Comparing at the jamo level lets a half-typed query match:
 * while typing 사랑 the search box briefly reads "살" (the ㄹ has not moved to the next syllable
 * yet), and "ㅅㅏㄹ" is still a prefix of "ㅅㅏㄹㅏㅇ".
 */
object HangulSearch {
	private const val SYLLABLE_BASE = 0xAC00
	private const val SYLLABLE_LAST = 0xD7A3

	private val CHO = arrayOf("ㄱ", "ㄲ", "ㄴ", "ㄷ", "ㄸ", "ㄹ", "ㅁ", "ㅂ", "ㅃ", "ㅅ", "ㅆ", "ㅇ", "ㅈ", "ㅉ", "ㅊ", "ㅋ", "ㅌ", "ㅍ", "ㅎ")
	private val JUNG = arrayOf(
		"ㅏ", "ㅐ", "ㅑ", "ㅒ", "ㅓ", "ㅔ", "ㅕ", "ㅖ", "ㅗ", "ㅗㅏ", "ㅗㅐ", "ㅗㅣ", "ㅛ", "ㅜ",
		"ㅜㅓ", "ㅜㅔ", "ㅜㅣ", "ㅠ", "ㅡ", "ㅡㅣ", "ㅣ"
	)
	private val JONG = arrayOf(
		"", "ㄱ", "ㄲ", "ㄱㅅ", "ㄴ", "ㄴㅈ", "ㄴㅎ", "ㄷ", "ㄹ", "ㄹㄱ", "ㄹㅁ", "ㄹㅂ", "ㄹㅅ", "ㄹㅌ",
		"ㄹㅍ", "ㄹㅎ", "ㅁ", "ㅂ", "ㅂㅅ", "ㅅ", "ㅆ", "ㅇ", "ㅈ", "ㅊ", "ㅋ", "ㅌ", "ㅍ", "ㅎ"
	)

	/** Compound compatibility jamo, split the same way as inside syllables. */
	private val COMPAT_SPLIT = mapOf(
		'ㄳ' to "ㄱㅅ", 'ㄵ' to "ㄴㅈ", 'ㄶ' to "ㄴㅎ", 'ㄺ' to "ㄹㄱ", 'ㄻ' to "ㄹㅁ", 'ㄼ' to "ㄹㅂ",
		'ㄽ' to "ㄹㅅ", 'ㄾ' to "ㄹㅌ", 'ㄿ' to "ㄹㅍ", 'ㅀ' to "ㄹㅎ", 'ㅄ' to "ㅂㅅ",
		'ㅘ' to "ㅗㅏ", 'ㅙ' to "ㅗㅐ", 'ㅚ' to "ㅗㅣ", 'ㅝ' to "ㅜㅓ", 'ㅞ' to "ㅜㅔ", 'ㅟ' to "ㅜㅣ", 'ㅢ' to "ㅡㅣ"
	)

	fun containsHangul(s: CharSequence): Boolean = s.any { isHangul(it) }

	private fun isHangul(c: Char): Boolean = c.code in SYLLABLE_BASE..SYLLABLE_LAST || c in 'ㄱ'..'ㅣ'

	/** Lowercased text with every Hangul syllable spelled out as basic jamo; spaces removed. */
	fun toJamo(s: String): String {
		val sb = StringBuilder(s.length * 3)
		for (c in s) {
			val code = c.code
			when {
				code in SYLLABLE_BASE..SYLLABLE_LAST -> {
					val i = code - SYLLABLE_BASE
					sb.append(CHO[i / (21 * 28)]).append(JUNG[(i / 28) % 21]).append(JONG[i % 28])
				}
				c in COMPAT_SPLIT -> sb.append(COMPAT_SPLIT[c])
				c.isWhitespace() -> {}
				else -> sb.append(c.lowercaseChar())
			}
		}
		return sb.toString()
	}
}
