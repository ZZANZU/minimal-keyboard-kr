package io.github.rickybrent.minimal_symlayer_keyboard

import io.github.rickybrent.minimal_symlayer_keyboard.KeyboardLayoutConverter.Direction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class KeyboardLayoutConverterTest {
	@Test
	fun latinToHangul() {
		assertEquals("안녕하세요", KeyboardLayoutConverter.latinToHangul("dkssudgktpdy"))
		assertEquals("안녕 하세요?", KeyboardLayoutConverter.latinToHangul("dkssud gktpdy?"))
		assertEquals("없어요", KeyboardLayoutConverter.latinToHangul("djqtdjdy"))
		assertEquals("있다", KeyboardLayoutConverter.latinToHangul("dlTek"))
	}

	@Test
	fun hangulToLatin() {
		assertEquals("dkssudgktpdy", KeyboardLayoutConverter.hangulToLatin("안녕하세요"))
		assertEquals("dom", KeyboardLayoutConverter.hangulToLatin("애ㅡ"))
		assertEquals("rhkdtk", KeyboardLayoutConverter.hangulToLatin("광사"))
		assertEquals("ekfr qt", KeyboardLayoutConverter.hangulToLatin("닭 ㅄ"))
	}

	@Test
	fun roundTrip() {
		for (w in listOf("안녕하세요", "닭고기", "왜 안 돼?", "괜찮아", "읽었어", "있었는데")) {
			assertEquals(w, KeyboardLayoutConverter.latinToHangul(KeyboardLayoutConverter.hangulToLatin(w)))
		}
	}

	@Test
	fun mistypedTailStopsAtTheOtherScript() {
		assertEquals("dkssud" to Direction.TO_HANGUL, KeyboardLayoutConverter.mistypedTail("오늘은 dkssud"))
		assertEquals("dkssud gktpdy " to Direction.TO_HANGUL, KeyboardLayoutConverter.mistypedTail("오늘은, dkssud gktpdy "))
		assertEquals("애ㅡ" to Direction.TO_LATIN, KeyboardLayoutConverter.mistypedTail("open 애ㅡ"))
		assertEquals("gksrmf" to Direction.TO_HANGUL, KeyboardLayoutConverter.mistypedTail("첫 줄\ngksrmf"))
		assertNull(KeyboardLayoutConverter.mistypedTail("123 ?!"))
		assertNull(KeyboardLayoutConverter.mistypedTail(""))
	}
}
