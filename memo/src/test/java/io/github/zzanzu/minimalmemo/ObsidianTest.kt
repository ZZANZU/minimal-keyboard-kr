package io.github.zzanzu.minimalmemo

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar
import java.util.Date

class ObsidianTest {
	private fun at(h: Int, m: Int) = Calendar.getInstance().apply { set(2027, 0, 1, h, m, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis

	private val template = """
		|---
		|Category: 일간
		|---
		|
		|### To Do (할일)
		|- [ ] 가계부 쓰기
		|
		|### 오늘의 생각 (자유롭게 기재)
		|- 
	""".trimMargin()

	@Test fun noteName() {
		assertEquals("2027-01-01 (Fri)", MomentFormat.format("YYYY-MM-DD (ddd)", Date(at(9, 0))))
		assertEquals("2027/01/Friday 1", MomentFormat.format("YYYY/MM/dddd D", Date(at(9, 0))))
		assertEquals("day 2027-01-01", MomentFormat.format("[day] YYYY-MM-DD", Date(at(9, 0))))
	}

	@Test fun firstMemoTakesTheEmptyBullet() {
		val note = Obsidian.withMemo(template, null, Memo("첫 생각", at(9, 5)))
		assertEquals(template.removeSuffix("- ") + "- 09:05 첫 생각 #미니멀폰", note)
	}

	@Test fun nextMemoGoesBelowAndPlaceIsFilledInLater() {
		val first = Memo("첫 생각", at(9, 5))
		val second = Memo("둘째\n이어서", at(13, 55))
		var note = Obsidian.withMemo(template, null, first)
		note = Obsidian.withMemo(note, null, second)
		assert(note.endsWith("- 09:05 첫 생각 #미니멀폰\n- 13:55 둘째\n  이어서 #미니멀폰")) { note }
		// The place arrives a moment later; the same memo again changes nothing more.
		val placed = second.copy(place = "서울특별시 종로구 세종로")
		note = Obsidian.withMemo(note, second, placed)
		assert(note.endsWith("- 09:05 첫 생각 #미니멀폰\n- 13:55 둘째\n  이어서 · 종로구 세종로 #미니멀폰")) { note }
		assertEquals(note, Obsidian.withMemo(note, null, placed))
	}

	@Test fun editedMemoReplacesItsLine() {
		val memo = Memo("오타", at(10, 0), place = "서울특별시 종로구 사직동")
		val note = Obsidian.withMemo(template, null, memo)
		val fixed = Obsidian.withMemo(note, memo, memo.copy(text = "고침"))
		assert(fixed.endsWith("- 10:00 고침 · 종로구 사직동 #미니멀폰") && !fixed.contains("오타")) { fixed }
	}

	@Test fun lineWrittenBeforeTagsGetsOneWhenItsPlaceArrives() {
		val memo = Memo("예전 줄", at(11, 0))
		val note = "### 오늘의 생각\n- 11:00 예전 줄"
		assertEquals("### 오늘의 생각\n- 11:00 예전 줄 · 종로구 사직동 #미니멀폰", Obsidian.withMemo(note, memo, memo.copy(place = "서울특별시 종로구 사직동")))
	}

	@Test fun everythingElseInTheNoteStaysAsItWas() {
		val mine = "---\nCategory: 일간\n---\n\n### 감사 노트\n- 따뜻한 커피\n\n### 오늘의 생각 (자유롭게 기재)\n- 맥에서 쓴 생각\n    - 들여쓴 줄\n\n긴 문단도 있다.\n\n### 회고\n끝.\n"
		val after = Obsidian.withMemo(mine, null, Memo("폰에서", at(9, 5)))
		// Take the one new line out again and the note is exactly what it was.
		assertEquals(mine, after.replace("- 09:05 폰에서 #미니멀폰\n", ""))
		assert(after.contains("긴 문단도 있다.\n- 09:05 폰에서 #미니멀폰\n\n### 회고")) { after }
		val windows = mine.replace("\n", "\r\n")
		assertEquals(windows, Obsidian.withMemo(windows, null, Memo("폰에서", at(9, 5))).replace("- 09:05 폰에서 #미니멀폰\r\n", ""))
	}

	@Test fun memoStaysInsideItsSection() {
		val note = "### 오늘의 생각\n- 이미 쓴 것\n\n### 다음\n- x"
		assertEquals("### 오늘의 생각\n- 이미 쓴 것\n- 09:05 새 것 #미니멀폰\n\n### 다음\n- x", Obsidian.withMemo(note, null, Memo("새 것", at(9, 5))))
	}

	@Test fun noteWithoutTheHeadingGetsOne() {
		assertEquals("본문\n\n### 오늘의 생각\n- 09:05 새 것 #미니멀폰\n", Obsidian.withMemo("본문\n", null, Memo("새 것", at(9, 5))))
		assertEquals("### 오늘의 생각\n- 09:05 새 것 #미니멀폰\n", Obsidian.withMemo("", null, Memo("새 것", at(9, 5))))
	}
}
