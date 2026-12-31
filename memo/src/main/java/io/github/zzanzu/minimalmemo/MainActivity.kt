package io.github.zzanzu.minimalmemo

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatButton
import androidx.appcompat.widget.AppCompatEditText
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.content.res.ResourcesCompat

/**
 * Minimal Memo: write a thought, read them back, see where they were written.
 * Three tabs at the bottom (메모 / 지도 / 설정), built in code: ink on paper, no motion.
 */
class MainActivity : AppCompatActivity() {
	private enum class Tab(val label: String, val title: String) {
		MEMOS("메모", "메모"), MAP("지도", "메모 지도"), SETTINGS("설정", "설정")
	}

	private var tab = Tab.MEMOS
	private lateinit var title: TextView
	private lateinit var content: FrameLayout
	private val tabViews = HashMap<Tab, View>()

	// The parts of the open screen that follow the memos; rebuilt when a memo changes, also from the keyboard.
	private var memoList: LinearLayout? = null
	private var map: MemoMapView? = null
	private var mapHeader: TextView? = null

	private val onMemosChanged: () -> Unit = {
		memoList?.let { fillMemoList(it) }
		map?.let { showOnMap(null) }
	}

	private val backToMemos = object : OnBackPressedCallback(false) {
		override fun handleOnBackPressed() = select(Tab.MEMOS)
	}

	private val ink by lazy { ContextCompat.getColor(this, R.color.ink) }
	private val bold by lazy { ResourcesCompat.getFont(this, R.font.kr_bold) }
	private fun px(v: Int) = (v * resources.displayMetrics.density).toInt()

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
		title = text("", 24f, bold = true).apply {
			gravity = Gravity.CENTER_VERTICAL
			setPadding(px(20), 0, px(20), 0)
		}
		root.addView(title, LinearLayout.LayoutParams(MATCH_PARENT, px(64)))
		root.addView(rule(), LinearLayout.LayoutParams(MATCH_PARENT, px(3)))
		content = FrameLayout(this)
		root.addView(content, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
		root.addView(rule(), LinearLayout.LayoutParams(MATCH_PARENT, px(3)))
		val bar = LinearLayout(this).apply {
			orientation = LinearLayout.HORIZONTAL
			setPadding(px(6), px(8), px(6), px(8))
		}
		for (t in Tab.values()) {
			val b = AppCompatButton(ContextThemeWrapper(this, R.style.Eink_Tab), null, 0).apply {
				text = t.label
				setOnClickListener { select(t) }
			}
			bar.addView(b, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = px(3); marginEnd = px(3) })
			tabViews[t] = b
		}
		root.addView(bar)
		setContentView(root)

		onBackPressedDispatcher.addCallback(this, backToMemos)
		MemoStore.addListener(onMemosChanged)
		select(savedInstanceState?.getString(STATE_TAB)?.let { Tab.valueOf(it) } ?: Tab.MEMOS)
	}

	override fun onDestroy() {
		MemoStore.removeListener(onMemosChanged)
		super.onDestroy()
	}

	override fun onSaveInstanceState(outState: Bundle) {
		super.onSaveInstanceState(outState)
		outState.putString(STATE_TAB, tab.name)
	}

	private fun select(target: Tab, focus: Memo? = null) {
		tab = target
		title.text = target.title
		for ((t, view) in tabViews) view.isSelected = t == target
		backToMemos.isEnabled = target != Tab.MEMOS
		memoList = null; map = null; mapHeader = null
		content.removeAllViews()
		content.addView(when (target) {
			Tab.MEMOS -> memosScreen()
			Tab.MAP -> mapScreen(focus)
			Tab.SETTINGS -> settingsScreen()
		})
	}

	// --- 메모: write at the top, everything written below ---

	private fun memosScreen(): View {
		val column = LinearLayout(this).apply {
			orientation = LinearLayout.VERTICAL
			setPadding(px(20), px(16), px(16), px(32))
		}
		val box = editBox("", "떠오른 것을 적어 보세요")
		column.addView(box)
		column.addView(button("저장") {
			val written = box.text?.toString()?.trim().orEmpty()
			if (written.isNotEmpty()) {
				box.setText("")
				save(written)
			}
		}, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = px(8) })
		val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
		column.addView(list, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(16) })
		memoList = list
		fillMemoList(list)
		return ScrollView(this).apply { addView(column) }
	}

	/** Keep the memo, then add where it was written when the phone finds out (메모에 위치 저장). */
	private fun save(written: String) {
		val memo = MemoStore.add(this, written)
		val app = applicationContext
		MemoLocation.locate(app) { location ->
			MemoStore.update(app, memo.text, memo.at) { it.copy(lat = location.latitude, lng = location.longitude) }
			MemoLocation.placeName(app, location.latitude, location.longitude) { name ->
				MemoStore.update(app, memo.text, memo.at) { it.copy(place = name) }
			}
		}
	}

	private fun fillMemoList(list: LinearLayout) {
		val memos = MemoStore.load(this)
		list.removeAllViews()
		if (memos.isEmpty()) {
			list.addView(text("아직 메모가 없어요.\n\n위 칸에 쓰고 '저장'을 누르면 여기에 쌓여요. Minimal Kit KR 키보드를 쓰면 어느 앱에서든 이모지 키 + N으로 쓴 메모도 여기로 와요.", 16f))
			return
		}
		list.addView(text("메모 ${memos.size}개", 15f))
		for (memo in memos) {
			val card = LinearLayout(this).apply {
				orientation = LinearLayout.VERTICAL
				setPadding(0, px(14), 0, px(12))
			}
			card.addView(text(memo.text, 17f).apply { setTextIsSelectable(true) })
			val details = memo.details()
			if (details.isNotEmpty()) card.addView(text(details, 14f), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(6) })
			val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
			fun add(label: String, onClick: () -> Unit) = buttons.addView(button(label, onClick).apply {
				setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
				minHeight = px(44); minimumHeight = px(44)
				minWidth = px(64); minimumWidth = px(64)
			}, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = px(8) })
			add("복사") {
				ContextCompat.getSystemService(this, ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("메모", memo.text))
				Toast.makeText(this, "복사했어요", Toast.LENGTH_SHORT).show()
			}
			add("수정") { edit(memo) }
			if (memo.hasPlace) add("지도") { select(Tab.MAP, memo) }
			add("삭제") {
				AlertDialog.Builder(this, R.style.AlertDialogTheme)
					.setMessage("이 메모를 지울까요?\n\n${memo.text.take(80)}")
					.setPositiveButton("삭제") { _, _ -> MemoStore.remove(this, memo.text, memo.at) }
					.setNegativeButton("취소", null)
					.show()
			}
			card.addView(buttons, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(10) })
			list.addView(card, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(8) })
		}
	}

	private fun edit(memo: Memo) {
		val box = editBox(memo.text, "")
		val frame = FrameLayout(this).apply {
			setPadding(px(20), px(12), px(20), 0)
			addView(box)
		}
		val dialog = AlertDialog.Builder(this, R.style.AlertDialogTheme)
			.setTitle("메모 수정")
			.setView(frame)
			.setPositiveButton("저장") { _, _ ->
				// The time and place stay as they were: they say when and where it was first written.
				val changed = box.text?.toString()?.trim().orEmpty()
				if (changed.isNotEmpty() && changed != memo.text) MemoStore.update(this, memo.text, memo.at) { it.copy(text = changed) }
			}
			.setNegativeButton("취소", null)
			.create()
		dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
		dialog.show()
		box.requestFocus()
	}

	// --- 지도: where the memos were written ---

	private fun mapScreen(focus: Memo?): View {
		val root = LinearLayout(this).apply {
			orientation = LinearLayout.VERTICAL
			setPadding(px(16), px(12), px(16), 0)
		}
		val header = text("", 15f)
		root.addView(header)
		mapHeader = header

		val list = LinearLayout(this).apply {
			orientation = LinearLayout.VERTICAL
			setPadding(px(4), px(4), 0, px(24))
		}
		val view = MemoMapView(this).apply {
			tilesOn = Settings.tilesOn(this@MainActivity)
			onSelected = { showPlace(list, it) }
		}
		map = view
		val frame = FrameLayout(this).apply {
			setBackgroundResource(R.drawable.eink_box)
			setPadding(px(2), px(2), px(2), px(2))
			addView(view)
		}
		root.addView(frame, LinearLayout.LayoutParams(MATCH_PARENT, px(250)).apply { topMargin = px(8) })

		val buttons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
		fun add(label: String, description: String, onClick: () -> Unit) = buttons.addView(button(label, onClick).apply {
			contentDescription = description
			setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
			minHeight = px(44); minimumHeight = px(44)
			minWidth = px(56); minimumWidth = px(56)
		}, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { marginEnd = px(8) })
		add("크게", "지도 크게") { view.zoomBy(1) }
		add("작게", "지도 작게") { view.zoomBy(-1) }
		add("전체", "모든 장소 보기") { view.fitAll() }
		root.addView(buttons, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(8) })
		root.addView(ScrollView(this).apply { addView(list) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f).apply { topMargin = px(4) })
		showOnMap(focus)
		return root
	}

	private fun showOnMap(focus: Memo?) {
		val memos = MemoStore.load(this)
		val placed = memos.count { it.hasPlace }
		val without = memos.size - placed
		mapHeader?.text = when {
			placed == 0 -> "장소가 저장된 메모가 아직 없어요.\n\n'설정'에서 '메모에 위치 저장'을 켜면, 그 뒤에 쓰는 메모부터 쓴 곳이 여기에 점으로 찍혀요."
			without > 0 -> "장소가 있는 메모 ${placed}개 · 장소 없는 ${without}개는 빠져 있어요"
			else -> "장소가 있는 메모 ${placed}개 · 점을 누르면 그곳의 메모가 나와요"
		}
		map?.setMemos(memos, focus)
	}

	private fun showPlace(list: LinearLayout, place: MemoMapView.Place?) {
		list.removeAllViews()
		if (place == null) return
		list.addView(text("${place.name ?: "이름 없는 곳"} · 메모 ${place.memos.size}개", 15f, bold = true),
			LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(8) })
		if (place.spread) list.addView(text("점을 한 번 더 누르면 펼쳐져요", 14f), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(2) })
		for (memo in place.memos) {
			list.addView(text(memo.text, 17f).apply { setTextIsSelectable(true) }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(14) })
			val details = memo.details()
			if (details.isNotEmpty()) list.addView(text(details, 14f), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(4) })
		}
	}

	// --- 설정 ---

	private fun settingsScreen(): View {
		val column = LinearLayout(this).apply {
			orientation = LinearLayout.VERTICAL
			setPadding(px(20), px(8), px(16), px(32))
		}
		fun toggle(name: String, about: String, on: Boolean, onClick: () -> Unit) {
			val row = LinearLayout(this).apply {
				orientation = LinearLayout.HORIZONTAL
				gravity = Gravity.CENTER_VERTICAL
				setPadding(0, px(16), 0, px(16))
			}
			val words = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
			words.addView(text(name, 18f, bold = true))
			words.addView(text(about, 15f), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(4) })
			row.addView(words, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginEnd = px(12) })
			row.addView(AppCompatButton(ContextThemeWrapper(this, R.style.Eink_Tab), null, 0).apply {
				text = if (on) "켜짐" else "꺼짐"
				isSelected = on
				contentDescription = "$name ${if (on) "켜짐" else "꺼짐"}"
				minWidth = px(76); minimumWidth = px(76)
				setOnClickListener { onClick() }
			})
			column.addView(row)
			column.addView(rule(), LinearLayout.LayoutParams(MATCH_PARENT, px(2)))
		}
		toggle(
			"메모에 위치 저장",
			"메모를 쓴 곳의 좌표와 장소 이름을 함께 남겨요. 좌표는 폰 안에만 있어요. 장소 이름을 찾을 때는 좌표가 폰의 위치 서비스(보통 Google)에 전달돼요.",
			MemoLocation.isEnabled(this),
		) {
			when {
				MemoLocation.isEnabled(this) -> setLocation(false)
				MemoLocation.hasPermission(this) -> setLocation(true)
				else -> ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), REQUEST_LOCATION)
			}
		}
		toggle(
			"지도 배경 받기",
			"지도 탭에서 OpenStreetMap의 지도를 받아 점 뒤에 깔아요. 보고 있는 지역이 그 서버에 전달돼요. 메모 내용은 보내지 않아요. 끄면 점만 보여요.",
			Settings.tilesOn(this),
		) {
			Settings.prefs(this).edit { putBoolean(Settings.PREF_TILES, !Settings.tilesOn(this@MainActivity)) }
			select(Tab.SETTINGS)
		}
		column.addView(text(
			"메모는 이 폰 안에만 저장돼요.\n\n" +
				"Minimal Kit KR 키보드를 함께 쓰면, 어느 앱에서든 이모지 키 + N으로 쓴 메모가 여기에 모여요.\n\n" +
				"지도: © OpenStreetMap 기여자\n버전 ${BuildConfig.VERSION_NAME}",
			15f,
		), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(20) })
		return ScrollView(this).apply { addView(column) }
	}

	private fun setLocation(on: Boolean) {
		Settings.prefs(this).edit { putBoolean(MemoLocation.PREF_ENABLED, on) }
		if (tab == Tab.SETTINGS) select(Tab.SETTINGS)
	}

	override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
		super.onRequestPermissionsResult(requestCode, permissions, grantResults)
		if (requestCode != REQUEST_LOCATION) return
		if (grantResults.any { it == PackageManager.PERMISSION_GRANTED }) setLocation(true)
		else Toast.makeText(this, "위치 권한이 없어서 켜지 못했어요", Toast.LENGTH_LONG).show()
	}

	// --- small pieces ---

	private fun text(s: String, sp: Float, bold: Boolean = false) = TextView(this).apply {
		text = s
		setTextColor(ink)
		setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
		if (bold) { typeface = this@MainActivity.bold; includeFontPadding = false } else setLineSpacing(0f, 1.15f)
	}

	private fun button(label: String, onClick: () -> Unit) =
		AppCompatButton(ContextThemeWrapper(this, R.style.Eink_Button), null, 0).apply {
			text = label
			setOnClickListener { onClick() }
		}

	private fun editBox(initial: String, hint: String) = AppCompatEditText(this).apply {
		setText(initial)
		setSelection(initial.length)
		this.hint = hint
		setTextColor(ink)
		setHintTextColor(ink)
		setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
		setBackgroundResource(R.drawable.eink_box)
		setPadding(px(12), px(10), px(12), px(10))
		minLines = 2
		maxLines = 8
		gravity = Gravity.TOP or Gravity.START
	}

	private fun rule() = View(this).apply { setBackgroundColor(ink) }

	companion object {
		private const val STATE_TAB = "tab"
		private const val REQUEST_LOCATION = 1
	}
}
