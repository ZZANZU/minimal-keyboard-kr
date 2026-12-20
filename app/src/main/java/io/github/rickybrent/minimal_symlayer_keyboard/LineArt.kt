package io.github.rickybrent.minimal_symlayer_keyboard

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Turns a colour app icon into a black-line drawing on white, like the Minimal Phone's own icons.
 * Pure pixel maths (no Android classes) so it can be tested on the JVM.
 */
object LineArt {
	/**
	 * @param argb the icon, [size] x [size] pixels
	 * @param stroke line thickness in pixels
	 * @return true where a line should be drawn
	 */
	fun outline(argb: IntArray, size: Int, stroke: Float): BooleanArray {
		// Pale, low-contrast icons give no edges at the normal threshold; look harder for those.
		var edge = edges(argb, size, 1f)
		if (edge.count { it } < size * 2) edge = edges(argb, size, 0.35f)
		// Outlines of thin shapes (small text) run together into blobs; open those up again.
		return hollow(dilate(edge, size, stroke / 2f), size, stroke)
	}

	/**
	 * Lines only, no filled areas: wherever the black is wider than a line, keep just its rim,
	 * [stroke] pixels thick. Anything already as thin as a line is left alone.
	 */
	fun hollow(mask: BooleanArray, size: Int, stroke: Float): BooleanArray {
		// The inside: black pixels further than one line width from any white.
		val white = BooleanArray(mask.size) { !mask[it] }
		val nearWhite = dilate(white, size, stroke)
		val inside = BooleanArray(mask.size) { mask[it] && !nearWhite[it] }
		// Leave pinprick insides filled, or thick lines would come out speckled.
		val minArea = (stroke * stroke).toInt()
		val out = mask.copyOf()
		val seen = BooleanArray(mask.size)
		val stack = IntArray(mask.size)
		for (start in mask.indices) {
			if (!inside[start] || seen[start]) continue
			var top = 0
			val members = ArrayList<Int>()
			stack[top++] = start; seen[start] = true
			while (top > 0) {
				val i = stack[--top]
				members.add(i)
				val x = i % size
				if (x > 0 && inside[i - 1] && !seen[i - 1]) { seen[i - 1] = true; stack[top++] = i - 1 }
				if (x < size - 1 && inside[i + 1] && !seen[i + 1]) { seen[i + 1] = true; stack[top++] = i + 1 }
				if (i >= size && inside[i - size] && !seen[i - size]) { seen[i - size] = true; stack[top++] = i - size }
				if (i < mask.size - size && inside[i + size] && !seen[i + size]) { seen[i + size] = true; stack[top++] = i + size }
			}
			if (members.size >= minArea) for (i in members) out[i] = false
		}
		return out
	}

	private fun edges(argb: IntArray, size: Int, sensitivity: Float): BooleanArray {
		val high = HIGH * sensitivity
		val low = LOW * sensitivity
		val n = size * size
		// Composite on white, one plane per channel.
		val ch = Array(3) { FloatArray(n) }
		for (i in 0 until n) {
			val p = argb[i]
			val a = (p ushr 24) / 255f
			ch[0][i] = ((p shr 16) and 0xFF) * a + 255f * (1 - a)
			ch[1][i] = ((p shr 8) and 0xFF) * a + 255f * (1 - a)
			ch[2][i] = (p and 0xFF) * a + 255f * (1 - a)
		}
		val blur = maxOf(1, size / 160)
		for (c in ch) repeat(2) { boxBlur(c, size, blur) }

		// Sobel gradient; per pixel keep the channel with the strongest edge.
		val mag = FloatArray(n)
		val gx = FloatArray(n)
		val gy = FloatArray(n)
		for (y in 1 until size - 1) for (x in 1 until size - 1) {
			val i = y * size + x
			var best = 0f
			for (c in ch) {
				val dx = (c[i - size + 1] + 2 * c[i + 1] + c[i + size + 1]) - (c[i - size - 1] + 2 * c[i - 1] + c[i + size - 1])
				val dy = (c[i + size - 1] + 2 * c[i + size] + c[i + size + 1]) - (c[i - size - 1] + 2 * c[i - size] + c[i - size + 1])
				val m = dx * dx + dy * dy
				if (m > best) { best = m; gx[i] = dx; gy[i] = dy }
			}
			mag[i] = sqrt(best)
		}

		// Thin each edge to one pixel (non-maximum suppression along the gradient).
		val thin = FloatArray(n)
		val margin = maxOf(2, size / 50)
		for (y in margin until size - margin) for (x in margin until size - margin) {
			val i = y * size + x
			val m = mag[i]
			if (m < low) continue
			val ax = abs(gx[i]); val ay = abs(gy[i])
			val (a, b) = when {
				ax > 2.414f * ay -> mag[i - 1] to mag[i + 1]
				ay > 2.414f * ax -> mag[i - size] to mag[i + size]
				(gx[i] > 0) == (gy[i] > 0) -> mag[i - size - 1] to mag[i + size + 1]
				else -> mag[i - size + 1] to mag[i + size - 1]
			}
			if (m >= a && m > b) thin[i] = m
		}

		// Hysteresis: keep weak edges only when connected to a strong one; drop short specks.
		val edge = BooleanArray(n)
		val seen = BooleanArray(n)
		val stack = IntArray(n)
		val minLength = size / 8
		for (start in 0 until n) {
			if (seen[start] || thin[start] < high) continue
			var top = 0
			var count = 0
			stack[top++] = start; seen[start] = true
			val members = ArrayList<Int>()
			while (top > 0) {
				val i = stack[--top]
				members.add(i); count++
				val x = i % size; val y = i / size
				for (dy in -1..1) for (dx in -1..1) {
					val nx = x + dx; val ny = y + dy
					if (nx < 0 || ny < 0 || nx >= size || ny >= size) continue
					val j = ny * size + nx
					if (!seen[j] && thin[j] >= low) { seen[j] = true; stack[top++] = j }
				}
			}
			if (count >= minLength) for (i in members) edge[i] = true
		}

		return edge
	}

	private const val HIGH = 160f
	private const val LOW = 70f

	private fun boxBlur(a: FloatArray, size: Int, r: Int) {
		val tmp = FloatArray(size)
		val w = 2 * r + 1
		for (pass in 0..1) {
			val step = if (pass == 0) 1 else size
			for (line in 0 until size) {
				val base = if (pass == 0) line * size else line
				var sum = 0f
				for (k in -r..r) sum += a[base + k.coerceIn(0, size - 1) * step]
				for (k in 0 until size) {
					tmp[k] = sum / w
					sum += a[base + (k + r + 1).coerceAtMost(size - 1) * step] - a[base + (k - r).coerceAtLeast(0) * step]
				}
				for (k in 0 until size) a[base + k * step] = tmp[k]
			}
		}
	}

	private fun dilate(src: BooleanArray, size: Int, radius: Float): BooleanArray {
		val out = BooleanArray(src.size)
		val r = radius.toInt()
		val offsets = ArrayList<Int>()
		for (dy in -r..r) for (dx in -r..r) if (dx * dx + dy * dy <= radius * radius) offsets.add(dy * size + dx)
		for (y in r until size - r) for (x in r until size - r) {
			val i = y * size + x
			if (src[i]) for (o in offsets) out[i + o] = true
		}
		return out
	}
}
