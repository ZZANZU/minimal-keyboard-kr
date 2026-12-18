package io.github.rickybrent.minimal_symlayer_keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HangulSearchTest {
	private fun matches(query: String, word: String) =
		HangulSearch.toJamo(word).startsWith(HangulSearch.toJamo(query))

	@Test
	fun spellsSyllablesAsJamo() {
		assertEquals("ㅅㅏㄹㅏㅇ", HangulSearch.toJamo("사랑"))
		assertEquals("ㄱㅗㅏㅇㄷㅏㄹㄱ", HangulSearch.toJamo("광 닭"))
		assertEquals("heartㅎㅏㅌㅡ", HangulSearch.toJamo("Heart 하트"))
	}

	@Test
	fun halfTypedWordsStillMatch() {
		// Typing 사랑 passes through 사, 살, 사라, 사랑.
		listOf("ㅅ", "사", "살", "사라", "사랑").forEach { assertTrue(it, matches(it, "사랑")) }
		// 웃음: 우, 웃, 웃으, 웃음
		listOf("우", "웃", "웃으", "웃음").forEach { assertTrue(it, matches(it, "웃음")) }
		// A compound final consonant that is about to split: 닭 → 달ㄱ
		assertTrue(matches("닭", "닭고기"))
		assertTrue(matches("고", "괴물")) // ㅗ is the first half of ㅚ
		assertFalse(matches("살", "사과"))
	}

	@Test
	fun detectsHangul() {
		assertTrue(HangulSearch.containsHangul("ㅎ"))
		assertTrue(HangulSearch.containsHangul("a하"))
		assertFalse(HangulSearch.containsHangul("smile"))
	}
}
