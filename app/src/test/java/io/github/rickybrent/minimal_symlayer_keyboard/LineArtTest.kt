package io.github.rickybrent.minimal_symlayer_keyboard

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LineArtTest {
	private val size = 216
	private val stroke = 4.4f

	private fun icon(paint: (x: Int, y: Int) -> Int) = IntArray(size * size) { paint(it % size, it / size) }

	private val yellow = 0xFFFFE812.toInt()
	private val brown = 0xFF3C1E1E.toInt()

	@Test
	fun flatColourGivesNoLines() {
		val lines = LineArt.outline(icon { _, _ -> yellow }, size, stroke)
		assertFalse(lines.any { it })
	}

	@Test
	fun shapeIsDrawnAsItsOutline() {
		// A brown square (60..156) on a full-bleed yellow background.
		val lines = LineArt.outline(icon { x, y -> if (x in 60..156 && y in 60..156) brown else yellow }, size, stroke)
		fun at(x: Int, y: Int) = lines[y * size + x]
		assertTrue("left side", at(60, 108))
		assertTrue("right side", at(156, 108))
		assertTrue("top side", at(108, 60))
		assertTrue("bottom side", at(108, 156))
		assertFalse("inside stays white", at(108, 108))
		assertFalse("background stays white", at(30, 108))
		assertFalse("canvas edge is not an outline", at(1, 108))
	}

	@Test
	fun softGradientGivesNoLines() {
		val lines = LineArt.outline(icon { x, _ -> 0xFF000000.toInt() or (x shl 16) or (x shl 8) or x }, size, stroke)
		assertFalse(lines.any { it })
	}

	@Test
	fun transparentPixelsCountAsWhite() {
		// A black disc on transparent, as in an old-style icon.
		val lines = LineArt.outline(icon { x, y ->
			val dx = x - 108; val dy = y - 108
			if (dx * dx + dy * dy < 50 * 50) 0xFF000000.toInt() else 0
		}, size, stroke)
		assertTrue(lines[108 * size + 58])
		assertFalse(lines[108 * size + 108])
		assertFalse(lines[108 * size + 20])
	}
}
