package io.github.rickybrent.minimal_symlayer_keyboard

import org.junit.Assert.assertEquals
import org.junit.Test

class WordEditingTest {
	private fun afterDelete(before: String) = before.dropLast(WordEditing.deleteLength(before))

	@Test
	fun deletesOneKoreanEojeol() {
		assertEquals("나는 ", afterDelete("나는 사과를"))
		assertEquals("나는 ", afterDelete("나는 사과를 ")) // trailing space goes with the word
		assertEquals("", afterDelete("안녕하세요"))
	}

	@Test
	fun punctuationIsItsOwnWord() {
		assertEquals("좋아요", afterDelete("좋아요?!"))
		assertEquals("hello, ", afterDelete("hello, world"))
		assertEquals("hello", afterDelete("hello, "))
	}

	@Test
	fun stopsAtLineBreaks() {
		assertEquals("첫 줄", afterDelete("첫 줄\n"))
		assertEquals("첫 줄\n", afterDelete("첫 줄\n둘째"))
		assertEquals("첫 줄\n", afterDelete("첫 줄\n   "))
		assertEquals("", afterDelete(""))
	}
}
