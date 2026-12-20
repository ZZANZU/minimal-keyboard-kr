package io.github.rickybrent.minimal_symlayer_keyboard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import androidx.core.content.res.ResourcesCompat

/**
 * 아이콘 바꾸기: draws other apps' icons as black lines on white, like the Minimal Phone's own
 * icons. The launcher has no icon packs and stamps a badge on pinned shortcuts, so the drawings
 * go on the home screen as 1x1 widgets ([IconWidget]).
 */
object IconTheme {
	/** Adaptive icon canvas: 108dp, of which the launcher shows the middle 72dp. */
	const val SIZE = 324
	/**
	 * Line thickness, measured off the phone's own icons (Play Store, Settings, Phone): about
	 * 2.3px on a 70px icon, i.e. 3.3% of the visible width. Same for the frame, about 2.5px.
	 */
	private const val STROKE = SIZE * 2 / 3 * 0.031f

	enum class Style(val label: String) { LINES("선 그림"), LETTER("글자") }

	fun appIcon(context: Context, packageName: String): Drawable? = try {
		val pm = context.packageManager
		val activity = pm.getLaunchIntentForPackage(packageName)?.component
		if (activity != null) pm.getActivityIcon(activity) else pm.getApplicationIcon(packageName)
	} catch (e: Exception) {
		null
	}

	/** The app's colour icon, full adaptive canvas on white. */
	fun render(icon: Drawable): Bitmap {
		val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
		val canvas = Canvas(bitmap)
		canvas.drawColor(Color.WHITE)
		if (icon is AdaptiveIconDrawable) {
			for (layer in listOf(icon.background, icon.foreground)) {
				layer?.setBounds(0, 0, SIZE, SIZE)
				layer?.draw(canvas)
			}
		} else {
			// Old-style icon with its own shape: keep it inside the visible middle.
			val inset = SIZE * 26 / 108
			icon.setBounds(inset, inset, SIZE - inset, SIZE - inset)
			icon.draw(canvas)
		}
		return bitmap
	}

	/**
	 * Whether the icon has a coloured (not white, not see-through) background. Those are the ones
	 * the launcher turns into grey slabs; icons on white already look close to the phone's own.
	 */
	fun hasColouredBackground(context: Context, packageName: String): Boolean {
		val icon = appIcon(context, packageName) ?: return false
		val bitmap = render(icon)
		// Just inside the visible middle, at the centre of each side (corners are cut off by the mask).
		val near = SIZE * 22 / 108
		val far = SIZE - near
		val mid = SIZE / 2
		return listOf(mid to near, mid to far, near to mid, far to mid).count { (x, y) ->
			val p = bitmap.getPixel(x, y)
			Color.red(p) < 240 || Color.green(p) < 240 || Color.blue(p) < 240
		} >= 3
	}

	fun draw(context: Context, packageName: String, label: String, style: Style): Bitmap = when (style) {
		Style.LINES -> lines(context, packageName) ?: letter(context, label)
		Style.LETTER -> letter(context, label)
	}

	private fun lines(context: Context, packageName: String): Bitmap? {
		val icon = appIcon(context, packageName) ?: return null
		val out = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
		val pixels = IntArray(SIZE * SIZE)
		val line: BooleanArray
		if (Build.VERSION.SDK_INT >= 33 && icon is AdaptiveIconDrawable && icon.monochrome != null) {
			// Apps that ship a one-colour icon already have the drawing we want; just open up
			// any filled areas so that it is lines only.
			val canvas = Canvas(out)
			val mono = icon.monochrome!!.mutate()
			mono.colorFilter = PorterDuffColorFilter(Color.BLACK, PorterDuff.Mode.SRC_IN)
			mono.setBounds(0, 0, SIZE, SIZE)
			mono.draw(canvas)
			out.getPixels(pixels, 0, SIZE, 0, 0, SIZE, SIZE)
			line = LineArt.hollow(BooleanArray(pixels.size) { (pixels[it] ushr 24) > 127 }, SIZE, STROKE)
		} else {
			render(icon).getPixels(pixels, 0, SIZE, 0, 0, SIZE, SIZE)
			line = LineArt.outline(pixels, SIZE, STROKE)
		}
		for (i in pixels.indices) pixels[i] = if (line[i]) Color.BLACK else Color.WHITE
		out.setPixels(pixels, 0, SIZE, 0, 0, SIZE, SIZE)
		return out
	}

	/** First letter (or first two for Latin names) of the app name, bold. */
	private fun letter(context: Context, label: String): Bitmap {
		val out = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
		val canvas = Canvas(out)
		canvas.drawColor(Color.WHITE)
		val name = label.trim()
		val text = when {
			name.isEmpty() -> "?"
			name[0].code < 0x250 -> name.take(2).replaceFirstChar { it.uppercase() }
			else -> name.take(1)
		}
		val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
			color = Color.BLACK
			typeface = ResourcesCompat.getFont(context, R.font.kr_bold) ?: Typeface.DEFAULT_BOLD
			textAlign = Paint.Align.CENTER
			textSize = SIZE * (if (text.length > 1) 30f else 38f) / 108f
		}
		val fm = paint.fontMetrics
		canvas.drawText(text, SIZE / 2f, SIZE / 2f - (fm.ascent + fm.descent) / 2f, paint)
		return out
	}

	/**
	 * The picture a widget shows: the visible middle of the drawing, cut to the launcher's icon
	 * shape with the same black border the launcher draws around its own icons.
	 */
	fun framed(drawing: Bitmap, sizePx: Int): Bitmap {
		val out = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
		val canvas = Canvas(out)
		val border = sizePx * BORDER
		val box = RectF(border / 2, border / 2, sizePx - border / 2, sizePx - border / 2)
		val radius = sizePx * CORNER
		val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
		val clip = Path().apply { addRoundRect(box, radius, radius, Path.Direction.CW) }
		canvas.save()
		canvas.clipPath(clip)
		canvas.drawColor(Color.WHITE)
		val inset = SIZE * 18 / 108
		canvas.drawBitmap(drawing, Rect(inset, inset, SIZE - inset, SIZE - inset), RectF(0f, 0f, sizePx.toFloat(), sizePx.toFloat()), paint)
		canvas.restore()
		paint.style = Paint.Style.STROKE
		paint.strokeWidth = border
		paint.color = Color.BLACK
		canvas.drawRoundRect(box, radius, radius, paint)
		return out
	}

	private const val BORDER = 0.036f
	private const val CORNER = 0.30f
}
