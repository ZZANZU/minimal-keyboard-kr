package io.github.zzanzu.minimalmemo

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.RectF
import android.util.LruCache
import android.util.TypedValue
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewConfiguration
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sinh
import kotlin.math.tan

/**
 * The map: a dot for each place memos were written, over OpenStreetMap's map when 지도 배경 받기
 * is on (and over plain paper when it is off or the phone is offline). North is up.
 * Tap a dot for its memos; drag to move; pinch or the buttons to zoom, one level at a time
 * (map tiles are only sharp at their own size, and e-ink is no place for smooth zooming).
 */
@SuppressLint("ViewConstructor")
class MemoMapView(context: Context) : View(context) {
	/** Memos close enough to share a dot at the current zoom. */
	class Place(val memos: List<Memo>, val x: Double, val y: Double, val name: String?, val spread: Boolean)

	var onSelected: ((Place?) -> Unit)? = null
	var tilesOn = true
		set(value) { field = value; invalidate() }

	// A memo's spot in web-mercator "world" units: 0..1 across the whole map, y growing southwards.
	private class Point(val memo: Memo, val x: Double, val y: Double)

	private val dp = resources.displayMetrics.density
	private val ink = ContextCompat.getColor(context, R.color.ink)
	private val paper = ContextCompat.getColor(context, R.color.paper)
	private val bold = try { ResourcesCompat.getFont(context, R.font.kr_bold) } catch (e: Exception) { null }
	private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink; style = Paint.Style.STROKE; strokeWidth = 2 * dp }
	private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
	private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		color = ink
		textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 14f, resources.displayMetrics)
		typeface = bold
	}
	private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply {
		color = ink
		textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 11f, resources.displayMetrics)
	}
	// The map in grey and pushed towards black and white, so it reads on e-ink and the dots stand out.
	private val tilePaint = Paint().apply {
		val grey = ColorMatrix().apply { setSaturation(0f) }
		val c = 1.5f
		val contrast = ColorMatrix(floatArrayOf(c, 0f, 0f, 0f, 128 * (1 - c), 0f, c, 0f, 0f, 128 * (1 - c), 0f, 0f, c, 0f, 128 * (1 - c), 0f, 0f, 0f, 1f, 0f))
		grey.postConcat(contrast)
		colorFilter = ColorMatrixColorFilter(grey)
	}
	private val tiles = Tiles(context) { postInvalidate() }

	private var points = listOf<Point>()
	private var places = listOf<Place>()
	private var selected: Memo? = null

	// The world point at the view's centre and the zoom level (each level doubles the map).
	private var cx = 0.5
	private var cy = 0.5
	private var zoom = 0
	private val worldPx get() = TILE * (1 shl zoom).toDouble()

	fun setMemos(memos: List<Memo>, focus: Memo? = null) {
		val before = points.map { it.memo }
		points = memos.filter { it.hasPlace }.map { Point(it, worldX(it.lng!!), worldY(it.lat!!)) }
		if (points.isEmpty()) {
			places = emptyList(); selected = null
			post { onSelected?.invoke(null) }
			invalidate()
			return
		}
		if (focus != null) selected = focus
		if (selected == null || points.none { it.memo == selected }) selected = points.first().memo
		when {
			width == 0 -> { zoom = 0; pendingFocus = focus != null } // fitted in onSizeChanged
			focus != null -> fit(points.filter { it.memo == focus })
			zoom == 0 || before != points.map { it.memo } -> fitAll()
			else -> regroup()
		}
	}

	override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
		if (points.isNotEmpty() && zoom == 0) {
			val focus = points.filter { it.memo == selected }
			if (focus.size == 1 && pendingFocus) fit(focus) else fitAll()
			pendingFocus = false
		}
	}

	// Asked to show one memo's place before the view had a size.
	private var pendingFocus = false

	fun fitAll() = fit(points)

	/** Say again which place is chosen (the map was put away and is back). */
	fun reportSelected() {
		val now = places.firstOrNull { selected in it.memos }
		post { onSelected?.invoke(now) }
	}

	private fun fit(target: List<Point>) {
		if (target.isEmpty() || width == 0) return
		val minX = target.minOf { it.x }; val maxX = target.maxOf { it.x }
		val minY = target.minOf { it.y }; val maxY = target.maxOf { it.y }
		cx = (minX + maxX) / 2
		cy = (minY + maxY) / 2
		// Room at the sides for the names beside the dots. One place alone gets a neighbourhood's worth of map.
		val roomX = width - 150 * dp
		val roomY = height - 80 * dp
		zoom = (FIT_MAX_ZOOM downTo MIN_ZOOM).firstOrNull { z ->
			val px = TILE * (1 shl z).toDouble()
			(maxX - minX) * px <= roomX && (maxY - minY) * px <= roomY
		} ?: MIN_ZOOM
		regroup()
	}

	fun zoomBy(levels: Int) {
		if (points.isEmpty() || zoom == 0) return
		val to = (zoom + levels).coerceIn(MIN_ZOOM, MAX_ZOOM)
		if (to == zoom) return
		zoom = to
		regroup()
	}

	private val metresPerPixel get() = 40_075_016.686 * cos(atan(sinh(PI * (1 - 2 * cy)))) / worldPx

	/** Dots nearer than a finger's width merge into one that carries a count. */
	private fun regroup() {
		val reach = 30 * dp / worldPx
		val groups = mutableListOf<MutableList<Point>>()
		for (p in points) {
			val home = groups.firstOrNull { g -> hypot(g.sumOf { it.x } / g.size - p.x, g.sumOf { it.y } / g.size - p.y) < reach }
			if (home != null) home += p else groups += mutableListOf(p)
		}
		val wide = width * metresPerPixel > 30_000
		val twentyMetres = 20 / (metresPerPixel * worldPx)
		places = groups.map { g ->
			// The name most of its memos carry: the district when zoomed far out, else the street or 동.
			val name = g.mapNotNull { it.memo.place?.trim()?.takeIf(String::isNotEmpty) }
				.map { place -> place.split(" ").let { if (wide) it.take(2).joinToString(" ") else it.last() } }
				.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
			val spread = zoom < MAX_ZOOM && g.any { hypot(it.x - g[0].x, it.y - g[0].y) > twentyMetres }
			Place(g.map { it.memo }, g.sumOf { it.x } / g.size, g.sumOf { it.y } / g.size, name, spread)
		}
		// Posted: this can run while the view is being laid out, when the list below cannot change yet.
		val now = places.firstOrNull { selected in it.memos }
		post { onSelected?.invoke(now) }
		invalidate()
	}

	private fun sx(x: Double) = (width / 2 + (x - cx) * worldPx).toFloat()
	private fun sy(y: Double) = (height / 2 + (y - cy) * worldPx).toFloat()

	override fun onDraw(canvas: Canvas) {
		if (points.isEmpty() || zoom == 0) return
		canvas.clipRect(0, 0, width, height)
		if (tilesOn) drawTiles(canvas)

		// Names first, so a dot is never covered; a name that would run into another is left out.
		val taken = places.map { p -> val r = dotRadius(p) + 3 * dp; RectF(sx(p.x) - r, sy(p.y) - r, sx(p.x) + r, sy(p.y) + r) }.toMutableList()
		val fm = label.fontMetrics
		val textH = fm.descent - fm.ascent
		// The selected place gets its name before the others compete for room.
		for (p in places.sortedByDescending { selected in it.memos }) {
			val name = p.name ?: continue
			val w = label.measureText(name) + 8 * dp
			val r = dotRadius(p) + 4 * dp
			val x = sx(p.x); val y = sy(p.y)
			// A dot dragged out of view takes its name with it.
			if (x < 0 || x > width || y < 0 || y > height) continue
			val spots = listOf(
				RectF(x + r, y - textH / 2, x + r + w, y + textH / 2),
				RectF(x - r - w, y - textH / 2, x - r, y + textH / 2),
				RectF(x - w / 2, y + r, x + w / 2, y + r + textH),
				RectF(x - w / 2, y - r - textH, x + w / 2, y - r),
			)
			val spot = spots.firstOrNull { s ->
				s.left >= 4 * dp && s.right <= width - 4 * dp && s.top >= 4 * dp && s.bottom <= height - 4 * dp &&
					taken.none { RectF.intersects(it, s) }
			} ?: continue
			taken += spot
			plate(canvas, spot)
			canvas.drawText(name, spot.left + 4 * dp, spot.top - fm.ascent, label)
		}

		for (p in places) {
			val x = sx(p.x); val y = sy(p.y)
			val r = dotRadius(p)
			val on = selected in p.memos
			fill.color = if (on) ink else paper
			canvas.drawCircle(x, y, r, fill)
			canvas.drawCircle(x, y, r, line)
			if (p.memos.size > 1) {
				label.color = if (on) paper else ink
				val n = p.memos.size.toString()
				canvas.drawText(n, x - label.measureText(n) / 2, y - (fm.ascent + fm.descent) / 2, label)
				label.color = ink
			}
		}
		drawScaleBar(canvas)
		if (tilesOn) {
			// Required wherever OpenStreetMap's map is shown.
			val credit = "© OpenStreetMap"
			val w = small.measureText(credit)
			val box = RectF(width - w - 10 * dp, height - small.textSize - 8 * dp, width.toFloat(), height.toFloat())
			plate(canvas, box)
			canvas.drawText(credit, box.left + 5 * dp, height - 5 * dp, small)
		} else {
			val north = "북 ↑"
			canvas.drawText(north, width - label.measureText(north) - 10 * dp, 10 * dp - fm.ascent, label)
		}
	}

	/** Paper behind writing, so the map underneath does not run through it. */
	private fun plate(canvas: Canvas, r: RectF) {
		if (!tilesOn) return
		fill.color = paper
		canvas.drawRect(r, fill)
	}

	private fun drawTiles(canvas: Canvas) {
		val n = 1 shl zoom
		val left = cx * worldPx - width / 2.0
		val top = cy * worldPx - height / 2.0
		val x0 = floor(left / TILE).toInt(); val x1 = floor((left + width) / TILE).toInt()
		val y0 = floor(top / TILE).toInt(); val y1 = floor((top + height) / TILE).toInt()
		for (ty in y0..y1) for (tx in x0..x1) {
			if (tx < 0 || ty < 0 || tx >= n || ty >= n) continue
			val bitmap = tiles.get(zoom, tx, ty) ?: continue
			canvas.drawBitmap(bitmap, (tx * TILE - left).toFloat(), (ty * TILE - top).toFloat(), tilePaint)
		}
	}

	private fun dotRadius(p: Place) = (if (p.memos.size > 1) 12 else 7) * dp

	private fun drawScaleBar(canvas: Canvas) {
		val perPx = metresPerPixel
		val metres = NICE.lastOrNull { it / perPx <= width * 0.3 } ?: NICE.first()
		val len = (metres / perPx).toFloat()
		val text = if (metres >= 1000) "${metres / 1000} km" else "$metres m"
		val x = 12 * dp
		val y = height - 12 * dp
		plate(canvas, RectF(x - 6 * dp, y - label.textSize - 4 * dp, x + len + label.measureText(text) + 14 * dp, y + 8 * dp))
		canvas.drawLine(x, y, x + len, y, line)
		canvas.drawLine(x, y - 5 * dp, x, y, line)
		canvas.drawLine(x + len, y - 5 * dp, x + len, y, line)
		canvas.drawText(text, x + len + 8 * dp, y, label)
	}

	// --- touch: tap a dot, drag to move, pinch to zoom ---

	private val slop = ViewConfiguration.get(context).scaledTouchSlop
	private var downX = 0f
	private var downY = 0f
	private var lastX = 0f
	private var lastY = 0f
	private var moved = false
	private var pinched = 1f

	private val pinch = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
		override fun onScaleBegin(d: ScaleGestureDetector): Boolean { pinched = 1f; return true }

		override fun onScale(d: ScaleGestureDetector): Boolean {
			pinched *= d.scaleFactor
			moved = true
			return true
		}

		// The map changes once, when the fingers lift: by as many levels as they spread or closed.
		override fun onScaleEnd(d: ScaleGestureDetector) = zoomBy((ln(pinched.toDouble()) / ln(2.0)).roundToInt().coerceIn(-3, 3))
	})

	@SuppressLint("ClickableViewAccessibility")
	override fun onTouchEvent(event: MotionEvent): Boolean {
		if (points.isEmpty() || zoom == 0) return false
		pinch.onTouchEvent(event)
		when (event.actionMasked) {
			MotionEvent.ACTION_DOWN -> {
				downX = event.x; downY = event.y; lastX = event.x; lastY = event.y
				moved = false
				parent?.requestDisallowInterceptTouchEvent(true)
			}
			MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP -> {
				moved = true
				// The finger that stays must not make the map jump.
				val keep = if (event.actionMasked == MotionEvent.ACTION_POINTER_UP && event.actionIndex == 0) 1 else 0
				lastX = event.getX(keep); lastY = event.getY(keep)
			}
			MotionEvent.ACTION_MOVE -> if (event.pointerCount == 1 && !pinch.isInProgress) {
				if (!moved && (abs(event.x - downX) > slop || abs(event.y - downY) > slop)) {
					moved = true
					lastX = event.x; lastY = event.y
				}
				if (moved) {
					cx -= (event.x - lastX) / worldPx
					cy -= (event.y - lastY) / worldPx
					lastX = event.x; lastY = event.y
					invalidate()
				}
			}
			MotionEvent.ACTION_UP -> if (!moved) tap(event.x, event.y)
		}
		return true
	}

	private fun tap(x: Float, y: Float) {
		val hit = places.minByOrNull { hypot(sx(it.x) - x, sy(it.y) - y) }
			?.takeIf { hypot(sx(it.x) - x, sy(it.y) - y) < 32 * dp } ?: return
		if (selected in hit.memos && hit.spread) {
			// A second tap on a dot that holds several spots: open it up.
			val before = zoom
			fit(points.filter { it.memo in hit.memos })
			if (zoom <= before) zoomBy(before + 1 - zoom)
			return
		}
		selected = hit.memos.first()
		onSelected?.invoke(hit)
		invalidate()
	}

	companion object {
		private const val TILE = 256
		private const val MIN_ZOOM = 3
		private const val MAX_ZOOM = 18
		private const val FIT_MAX_ZOOM = 16
		private val NICE = listOf(10, 20, 50, 100, 200, 500, 1_000, 2_000, 5_000, 10_000, 20_000, 50_000, 100_000, 200_000, 500_000, 1_000_000)

		private fun worldX(lng: Double) = (lng + 180) / 360
		private fun worldY(lat: Double): Double {
			val r = Math.toRadians(lat.coerceIn(-85.0, 85.0))
			return (1 - ln(tan(r) + 1 / cos(r)) / PI) / 2
		}
	}
}

/**
 * OpenStreetMap's map tiles: fetched once, then kept on the phone for a month, so a place already
 * looked at shows without the network. Asking for a tile tells OpenStreetMap's server which
 * square of the map this phone is looking at; nothing about the memos is sent.
 */
private class Tiles(context: Context, private val onLoaded: () -> Unit) {
	private val dir = File(context.cacheDir, "tiles")
	private val memory = LruCache<String, Bitmap>(48)
	private val loading = HashSet<String>()
	private val failed = HashMap<String, Long>()
	private val workers = Executors.newFixedThreadPool(2)
	private val agent = "MinimalMemo/${BuildConfig.VERSION_NAME} (Android; github.com/ZZANZU/minimal-keyboard-kr)"

	/** The tile if it is at hand; otherwise it is fetched and [onLoaded] is called when it arrives. */
	fun get(z: Int, x: Int, y: Int): Bitmap? {
		val key = "$z/$x/$y"
		memory.get(key)?.let { return it }
		synchronized(loading) {
			// A tile that could not be had (offline) is not asked for again for a while.
			if (key in loading || (failed[key] ?: 0) > System.currentTimeMillis() - RETRY_MS) return null
			loading += key
		}
		workers.execute {
			val bitmap = try { load(key) } catch (e: Exception) { null }
			synchronized(loading) {
				loading -= key
				if (bitmap == null) failed[key] = System.currentTimeMillis() else failed -= key
			}
			if (bitmap != null) {
				memory.put(key, bitmap)
				onLoaded()
			}
		}
		return null
	}

	private fun load(key: String): Bitmap? {
		val file = File(dir, "$key.png")
		if (file.exists() && System.currentTimeMillis() - file.lastModified() < KEEP_MS) {
			BitmapFactory.decodeFile(file.path)?.let { return it }
		}
		val connection = URL("https://tile.openstreetmap.org/$key.png").openConnection() as HttpURLConnection
		try {
			connection.setRequestProperty("User-Agent", agent)
			connection.connectTimeout = 8000
			connection.readTimeout = 8000
			if (connection.responseCode != 200) return if (file.exists()) BitmapFactory.decodeFile(file.path) else null
			val bytes = connection.inputStream.use { it.readBytes() }
			file.parentFile?.mkdirs()
			file.writeBytes(bytes)
			return BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
		} catch (e: Exception) {
			// Offline: an out-of-date tile is better than none.
			return if (file.exists()) BitmapFactory.decodeFile(file.path) else null
		} finally {
			connection.disconnect()
		}
	}

	companion object {
		private const val KEEP_MS = 30L * 24 * 60 * 60 * 1000
		private const val RETRY_MS = 30_000L
	}
}
