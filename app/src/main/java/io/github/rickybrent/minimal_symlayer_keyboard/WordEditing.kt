package io.github.rickybrent.minimal_symlayer_keyboard

/** Word-level editing (Alt + Backspace). A Korean eojeol such as "사과를" counts as one word. */
object WordEditing {
	private fun isWordChar(c: Char) = c.isLetterOrDigit()
	private fun isBlank(c: Char) = c == ' ' || c == '\t' || c == '\u00A0'

	/**
	 * How many characters before the cursor Alt + Backspace removes: spaces before the cursor,
	 * then one run of word characters (or, if the cursor follows punctuation, that run).
	 * A line break right before the cursor is removed on its own.
	 */
	fun deleteLength(before: CharSequence): Int {
		var i = before.length
		if (i == 0) return 0
		if (before[i - 1] == '\n') return 1
		while (i > 0 && isBlank(before[i - 1])) i--
		if (i == 0 || before[i - 1] == '\n') return before.length - i
		val word = isWordChar(before[i - 1])
		while (i > 0 && !isBlank(before[i - 1]) && before[i - 1] != '\n' && isWordChar(before[i - 1]) == word) i--
		return before.length - i
	}
}
