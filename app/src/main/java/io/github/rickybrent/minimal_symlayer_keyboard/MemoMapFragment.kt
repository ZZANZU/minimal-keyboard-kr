package io.github.rickybrent.minimal_symlayer_keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Bundle
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.fragment.app.Fragment
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * 메모 지도: where the quick memos were written, drawn from their saved coordinates alone.
 * There are no map tiles (the app has no internet access): places are dots laid out by distance
 * and direction, north up, named by the place saved with the memo. Tap a dot to read its memos.
 */
class MemoMapFragment : Fragment() {
	private lateinit var map: MemoMapView
	private lateinit var header: TextView
	private lateinit var list: LinearLayout

	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
		val ctx = requireContext()
		val dp = resources.displayMetrics.density
		fun px(v: Int) = (v * dp).toInt()
		val root = LinearLayout(ctx).apply {
			orientation = LinearLayout.VERTICAL
			setPadding(px(16), px(12), px(16), 0)
		}
		header = text(ctx, "", 15f)
		root.addView(header)

		map = MemoMapView(ctx).apply { onSelected = { showPlace(it) } }
		val frame = FrameLayout(ctx).apply {
			setBackgroundResource(R.drawable.eink_box)
			setPadding(px(2), px(2), px(2), px(2))
			addView(map)
		}
		root.addView(frame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(230)).apply { topMargin = px(8) })

		val buttons = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
		fun button(label: String, description: String, onClick: () -> Unit) =
			androidx.appcompat.widget.AppCompatButton(ContextThemeWrapper(ctx, R.style.Eink_Button), null, 0).apply {
				text = label
				contentDescription = description
				setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
				minHeight = px(44); minimumHeight = px(44)
				minWidth = px(56); minimumWidth = px(56)
				setOnClickListener { onClick() }
			}.also {
				buttons.addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = px(8) })
			}
		button("크게", "지도 크게") { map.zoomBy(2f) }
		button("작게", "지도 작게") { map.zoomBy(0.5f) }
		button("전체", "모든 장소 보기") { map.fitAll() }
		root.addView(buttons, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = px(8) })

		list = LinearLayout(ctx).apply {
			orientation = LinearLayout.VERTICAL
			setPadding(px(4), px(4), 0, px(24))
		}
		root.addView(ScrollView(ctx).apply { addView(list) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = px(4) })
		return root
	}

	override fun onResume() {
		super.onResume()
		val memos = QuickMemos(requireContext()).load()
		val placed = memos.filter { it.lat != null && it.lng != null }
		val without = memos.size - placed.size
		header.text = when {
			placed.isEmpty() -> "장소가 저장된 메모가 아직 없어요.\n\n'키보드' 탭에서 '메모에 위치 저장'을 켜면, 그 뒤에 쓰는 메모부터 쓴 곳이 여기에 점으로 찍혀요."
			without > 0 -> "장소가 있는 메모 ${placed.size}개 · 장소 없는 ${without}개는 빠져 있어요"
			else -> "장소가 있는 메모 ${placed.size}개 · 점을 누르면 그곳의 메모가 나와요"
		}
		map.setMemos(placed)
	}

	private fun showPlace(place: MemoMapView.Place?) {
		val ctx = requireContext()
		val dp = resources.displayMetrics.density
		fun px(v: Int) = (v * dp).toInt()
		list.removeAllViews()
		if (place == null) return
		val title = buildString {
			append(place.name ?: "이름 없는 곳")
			append(" · 메모 ${place.memos.size}개")
		}
		list.addView(EinkBoldText(ctx).apply {
			text = title
			setTextColor(ContextCompat.getColor(ctx, R.color.ink))
			setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
		}, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = px(8) })
		if (place.spread) list.addView(text(ctx, "점을 한 번 더 누르면 펼쳐져요", 14f),
			LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = px(2) })
		for (memo in place.memos) {
			list.addView(text(ctx, memo.text, 17f).apply { setTextIsSelectable(true) },
				LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = px(14) })
			val details = memo.details()
			if (details.isNotEmpty()) list.addView(text(ctx, details, 14f),
				LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = px(4) })
		}
	}

	private fun text(ctx: Context, s: String, sp: Float) = TextView(ctx).apply {
		text = s
		setTextColor(ContextCompat.getColor(ctx, R.color.ink))
		setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
		setLineSpacing(0f, 1.15f)
	}
}

/** The drawing itself: dots for places, a scale bar, north up. Drag to move, pinch or the buttons to zoom. */
@SuppressLint("ViewConstructor")
class MemoMapView(context: Context) : View(context) {
	/** Memos close enough to share a dot at the current zoom. */
	class Place(val memos: List<QuickMemo>, val x: Double, val y: Double, val name: String?, val spread: Boolean)

	var onSelected: ((Place?) -> Unit)? = null

	private class Point(val memo: QuickMemo, val x: Double, val y: Double)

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

	private var points = listOf<Point>()
	private var places = listOf<Place>()
	private var selected: QuickMemo? = null

	// The point of the ground (metres east and north of the memos' middle) at the view's centre,
	// and how many pixels a metre takes.
	private var cx = 0.0
	private var cy = 0.0
	private var scale = 0.0

	fun setMemos(memos: List<QuickMemo>) {
		if (memos.isEmpty()) {
			points = emptyList(); places = emptyList(); selected = null
			onSelected?.invoke(null)
			invalidate()
			return
		}
		// Flat-earth metres around the middle of the memos: plenty for a drawing without a base map.
		val lat0 = memos.map { it.lat!! }.average()
		val lng0 = memos.map { it.lng!! }.average()
		val perLng = 111_320.0 * cos(Math.toRadians(lat0))
		points = memos.map { Point(it, (it.lng!! - lng0) * perLng, (it.lat!! - lat0) * 110_540.0) }
		if (selected == null || points.none { it.memo == selected }) selected = memos.first()
		scale = 0.0
		if (width > 0) fitAll()
	}

	override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
		if (points.isNotEmpty() && scale == 0.0) fitAll()
	}

	fun fitAll() = fit(points)

	private fun fit(target: List<Point>) {
		if (target.isEmpty() || width == 0) return
		val minX = target.minOf { it.x }; val maxX = target.maxOf { it.x }
		val minY = target.minOf { it.y }; val maxY = target.maxOf { it.y }
		cx = (minX + maxX) / 2
		cy = (minY + maxY) / 2
		// Room at the sides for the names beside the dots.
		val roomX = width - 150 * dp
		val roomY = height - 80 * dp
		val wanted = min(roomX / max(maxX - minX, 1.0), roomY / max(maxY - minY, 1.0))
		scale = clampScale(wanted)
		regroup()
	}

	fun zoomBy(factor: Float) {
		if (points.isEmpty() || scale == 0.0) return
		scale = clampScale(scale * factor)
		regroup()
	}

	// From a 150 m wide view (GPS is no finer than that indoors) out to 3,000 km.
	private fun clampScale(s: Double) = s.coerceIn(width / 3_000_000.0, width / 150.0)

	/** Dots nearer than a finger's width merge into one that carries a count. */
	private fun regroup() {
		val reach = 30 * dp / scale
		val groups = mutableListOf<MutableList<Point>>()
		for (p in points) {
			val home = groups.firstOrNull { g -> hypot(g.sumOf { it.x } / g.size - p.x, g.sumOf { it.y } / g.size - p.y) < reach }
			if (home != null) home += p else groups += mutableListOf(p)
		}
		val wide = width / scale > 30_000
		places = groups.map { g ->
			val x = g.sumOf { it.x } / g.size
			val y = g.sumOf { it.y } / g.size
			// The name most of its memos carry: the district when zoomed far out, else the street or 동.
			val name = g.mapNotNull { it.memo.place?.trim()?.takeIf(String::isNotEmpty) }
				.map { place -> place.split(" ").let { if (wide) it.take(2).joinToString(" ") else it.last() } }
				.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
			val spread = g.any { hypot(it.x - g[0].x, it.y - g[0].y) > 20 } && scale < clampScale(Double.MAX_VALUE)
			Place(g.map { it.memo }, x, y, name, spread)
		}
		// Posted: this can run while the view is being laid out, when the list below cannot change yet.
		val now = places.firstOrNull { selected in it.memos }
		post { onSelected?.invoke(now) }
		invalidate()
	}

	private fun sx(x: Double) = (width / 2 + (x - cx) * scale).toFloat()
	private fun sy(y: Double) = (height / 2 - (y - cy) * scale).toFloat()

	override fun onDraw(canvas: Canvas) {
		// No background of its own: the frame behind is paper, and its rounded corners must show.
		if (points.isEmpty() || scale == 0.0) return
		canvas.clipRect(0, 0, width, height)

		// Names first, so a dot is never covered; a name that would run into another is left out.
		val taken = places.map { p -> val r = dotRadius(p) + 3 * dp; RectF(sx(p.x) - r, sy(p.y) - r, sx(p.x) + r, sy(p.y) + r) }.toMutableList()
		val fm = label.fontMetrics
		val textH = fm.descent - fm.ascent
		// The selected place gets its name before the others compete for room.
		for (p in places.sortedByDescending { selected in it.memos }) {
			val name = p.name ?: continue
			val w = label.measureText(name)
			val r = dotRadius(p) + 6 * dp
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
			canvas.drawText(name, spot.left, spot.top - fm.ascent, label)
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
		val north = "북 ↑"
		canvas.drawText(north, width - label.measureText(north) - 10 * dp, 10 * dp - fm.ascent, label)
	}

	private fun dotRadius(p: Place) = (if (p.memos.size > 1) 12 else 7) * dp

	private fun drawScaleBar(canvas: Canvas) {
		val metres = NICE.lastOrNull { it * scale <= width * 0.3 } ?: NICE.first()
		val len = (metres * scale).toFloat()
		val x = 12 * dp
		val y = height - 12 * dp
		canvas.drawLine(x, y, x + len, y, line)
		canvas.drawLine(x, y - 5 * dp, x, y, line)
		canvas.drawLine(x + len, y - 5 * dp, x + len, y, line)
		val text = if (metres >= 1000) "${metres / 1000} km" else "$metres m"
		canvas.drawText(text, x + len + 8 * dp, y, label)
	}

	// --- touch: tap a dot, drag to move, pinch to zoom ---

	private val slop = ViewConfiguration.get(context).scaledTouchSlop
	private var downX = 0f
	private var downY = 0f
	private var lastX = 0f
	private var lastY = 0f
	private var moved = false

	private val pinch = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
		override fun onScale(d: ScaleGestureDetector): Boolean {
			scale = clampScale(scale * d.scaleFactor)
			moved = true
			invalidate()
			return true
		}

		override fun onScaleEnd(d: ScaleGestureDetector) = regroup()
	})

	@SuppressLint("ClickableViewAccessibility")
	override fun onTouchEvent(event: MotionEvent): Boolean {
		if (points.isEmpty() || scale == 0.0) return false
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
					cx -= (event.x - lastX) / scale
					cy += (event.y - lastY) / scale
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
			fit(points.filter { it.memo in hit.memos })
			return
		}
		selected = hit.memos.first()
		onSelected?.invoke(hit)
		invalidate()
	}

	companion object {
		private val NICE = listOf(10, 20, 50, 100, 200, 500, 1_000, 2_000, 5_000, 10_000, 20_000, 50_000, 100_000, 200_000, 500_000, 1_000_000)
	}
}
