package io.github.zzanzu.minimalmemo

import io.github.zzanzu.speech.Dictation
import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatEditText
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Minimal Memo: write a thought, read them back, see where they were written.
 *
 * It is meant to read like a notebook, not a settings screen: the memos in a serif face with room
 * around them, gathered under the day they were written; times and places small and grey; no
 * boxes or buttons until a memo is touched. Three words at the bottom change the page.
 */
class MainActivity : AppCompatActivity() {
	private enum class Tab(val label: String) { MEMOS("메모"), MAP("지도"), SETTINGS("설정") }

	private var tab = Tab.MEMOS
	private lateinit var content: FrameLayout
	private val tabViews = HashMap<Tab, TextView>()

	// The parts of the open screen that follow the memos; rebuilt when a memo changes, also from the keyboard.
	private var memoList: LinearLayout? = null
	private var map: MemoMapView? = null
	private var mapHeader: TextView? = null
	// The memo whose 복사 / 수정 / 지도 / 삭제 are showing.
	private var opened: Memo? = null

	private val onMemosChanged: () -> Unit = {
		memoList?.let { fillMemoList(it) }
		map?.let { showOnMap(null) }
	}

	// 옵시디언 일간 노트에 넣기: the user points at the vault's folder once; the phone then lets this app write there.
	private val pickVault = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
		if (tree == null) return@registerForActivityResult
		if (!Obsidian.isVault(this, tree)) {
			AlertDialog.Builder(this, R.style.AlertDialogTheme)
				.setMessage("고른 폴더는 옵시디언 보관함이 아닌 것 같아요.\n\n보관함의 맨 위 폴더(안에 .obsidian 폴더가 있는 곳)를 골라 주세요. 보통 Documents/Obsidian 아래에 있어요.")
				.setPositiveButton("확인", null)
				.show()
			return@registerForActivityResult
		}
		contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
		Settings.prefs(this).edit {
			putString(Obsidian.PREF_VAULT, tree.toString())
			putBoolean(Obsidian.PREF_ON, true)
			remove(Obsidian.PREF_RESULT)
		}
		if (tab == Tab.SETTINGS) select(Tab.SETTINGS)
	}

	private val dictation by lazy { Dictation(this) }

	private val backToMemos = object : OnBackPressedCallback(false) {
		override fun handleOnBackPressed() = select(Tab.MEMOS)
	}

	private val ink by lazy { ContextCompat.getColor(this, R.color.ink) }
	private val soft by lazy { ContextCompat.getColor(this, R.color.soft) }
	private val hair by lazy { ContextCompat.getColor(this, R.color.hair) }
	private fun px(v: Int) = (v * resources.displayMetrics.density).toInt()

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
		content = FrameLayout(this)
		root.addView(content, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
		root.addView(rule(), LinearLayout.LayoutParams(MATCH_PARENT, px(1)))
		val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
		for (t in Tab.values()) {
			val word = body(t.label, 16f).apply {
				gravity = Gravity.CENTER
				setPadding(0, px(16), 0, px(18))
				setOnClickListener { select(t) }
			}
			bar.addView(word, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
			tabViews[t] = word
		}
		root.addView(bar)
		setContentView(root)

		onBackPressedDispatcher.addCallback(this, backToMemos)
		MemoStore.addListener(onMemosChanged)
		select(savedInstanceState?.getString(STATE_TAB)?.let { Tab.valueOf(it) } ?: Tab.MEMOS)
		if (BuildConfig.DEBUG) intent.getStringExtra("dictation_test_file")?.let { path ->
			// Debug builds only: run the recognizer on a recording and write what it hears to the log.
			dictation.start(object : Dictation.Listener {
				override fun onHeard(text: String, final: Boolean) {}
				override fun onEnded() { android.util.Log.i(Dictation.TAG, "test ended") }
				override fun onProblem(problem: Dictation.Problem) { android.util.Log.i(Dictation.TAG, "test problem $problem") }
			}, java.io.File(path))
		}
	}

	override fun onStop() {
		super.onStop()
		// The microphone is never left open behind another screen.
		dictation.cancel()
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
		for ((t, word) in tabViews) {
			// The page you are on is the word in ink, underlined; the others wait in grey.
			word.setTextColor(if (t == target) ink else soft)
			word.paintFlags = if (t == target) word.paintFlags or Paint.UNDERLINE_TEXT_FLAG else word.paintFlags and Paint.UNDERLINE_TEXT_FLAG.inv()
		}
		backToMemos.isEnabled = target != Tab.MEMOS
		memoList = null; map = null; mapHeader = null; mapList = null
		content.removeAllViews()
		content.addView(when (target) {
			Tab.MEMOS -> memosScreen()
			Tab.MAP -> mapScreen(focus)
			Tab.SETTINGS -> settingsScreen()
		})
	}

	// --- 메모: a line to write on, and below it the days ---

	private fun memosScreen(): View {
		val column = LinearLayout(this).apply {
			orientation = LinearLayout.VERTICAL
			setPadding(px(28), px(28), px(28), px(48))
		}
		val box = writingLine("", "지금 떠오른 것")
		column.addView(box)
		column.addView(rule(), LinearLayout.LayoutParams(MATCH_PARENT, px(1)).apply { topMargin = px(10) })
		val keep = link("남기기") {
			val written = box.text?.toString()?.trim().orEmpty()
			if (written.isNotEmpty()) {
				box.setText("")
				save(written)
			}
		}
		// Nothing to keep yet: the word stays out of the way.
		keep.visibility = View.INVISIBLE
		box.addTextChangedListener(object : TextWatcher {
			override fun afterTextChanged(s: Editable?) { keep.visibility = if (s.isNullOrBlank()) View.INVISIBLE else View.VISIBLE }
			override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
			override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
		})
		// Under the line: 남기기 to keep the memo, and a microphone to say it instead of typing it.
		val under = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = android.view.Gravity.CENTER_VERTICAL }
		// The same line drawings as the keyboard's memo picker: a microphone, and a square while listening.
		val speak = android.widget.ImageView(this).apply {
			setPadding(px(28), px(11), 0, px(11))
			contentDescription = "말하기"
		}
		fun showListening(on: Boolean) {
			speak.setImageResource(if (on) R.drawable.ic_mic_stop else R.drawable.ic_mic)
			speak.contentDescription = if (on) "듣는 중 · 그만" else "말하기"
		}
		showListening(false)
		val heard = object : Dictation.Listener {
			// What was in the line before speaking; the spoken words follow it.
			var before = ""

			override fun onHeard(text: String, final: Boolean) {
				val joined = if (before.isBlank()) text else before.trimEnd() + " " + text
				box.setText(joined)
				box.setSelection(joined.length)
			}

			override fun onEnded() = showListening(false)

			override fun onProblem(problem: Dictation.Problem) = dictationProblem(problem)
		}
		speak.setOnClickListener {
			when {
				dictation.listening -> dictation.stop()
				ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED ->
					ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.RECORD_AUDIO), REQUEST_MICROPHONE)
				else -> {
					heard.before = box.text?.toString().orEmpty()
					showListening(true)
					dictation.start(heard)
				}
			}
		}
		// Both at the right end, under the thumb of the hand holding the phone: 남기기, then the microphone at the edge.
		under.addView(View(this), LinearLayout.LayoutParams(0, 0, 1f))
		under.addView(keep)
		under.addView(speak, LinearLayout.LayoutParams(px(52), px(46)))
		column.addView(under)
		val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
		column.addView(list)
		memoList = list
		fillMemoList(list)
		return ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(column) }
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
			list.addView(body("아직 아무것도 적지 않았어요.", 18f), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(24) })
			list.addView(meta("위 줄에 쓰고 '남기기'를 누르면 여기에 날짜별로 쌓여요. Minimal Kit KR 키보드를 쓰면 어느 앱에서든 이모지 키 + N으로 쓴 메모도 여기로 와요."),
				LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(12) })
			return
		}
		var day: String? = null
		for (memo in memos) {
			val heading = dayHeading(memo.at)
			if (heading != day) {
				day = heading
				list.addView(meta(heading).apply { letterSpacing = 0.06f },
					LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(if (list.childCount == 0) 12 else 40) })
			} else {
				// A faint line between one memo and the next of the same day.
				list.addView(rule(), LinearLayout.LayoutParams(MATCH_PARENT, px(1)).apply { topMargin = px(18) })
			}
			val entry = LinearLayout(this).apply {
				orientation = LinearLayout.VERTICAL
				setPadding(0, px(18), 0, 0)
			}
			entry.addView(body(memo.text, 18f))
			val under = underline(memo)
			if (under.isNotEmpty()) entry.addView(meta(under), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(6) })
			if (memo == opened) {
				val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
				fun add(label: String, onClick: () -> Unit) = actions.addView(link(label, onClick).apply { setPadding(0, px(12), px(22), px(4)) })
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
				entry.addView(actions)
			}
			// Touch a memo for what can be done with it; touch it again to put that away.
			entry.setOnClickListener {
				opened = if (opened == memo) null else memo
				fillMemoList(list)
			}
			list.addView(entry)
		}
	}

	/** "오늘 · 1월 1일 금요일", "12월 31일 목요일", and the year once it is not this one. */
	private fun dayHeading(at: Long): String {
		if (at <= 0) return "날짜 없이 적어 둔 것"
		val then = Calendar.getInstance().apply { timeInMillis = at }
		val now = Calendar.getInstance()
		val sameYear = then.get(Calendar.YEAR) == now.get(Calendar.YEAR)
		val date = SimpleDateFormat(if (sameYear) "M월 d일 EEEE" else "yyyy년 M월 d일 EEEE", Locale.KOREAN).format(Date(at))
		val days = ((startOfDay(now) - startOfDay(then)) / 86_400_000L).toInt()
		return when (days) { 0 -> "오늘 · $date"; 1 -> "어제 · $date"; else -> date }
	}

	private fun startOfDay(c: Calendar) = (c.clone() as Calendar).apply {
		set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
	}.timeInMillis

	/** Under a memo: "13:55 · 종로구 세종로". The day is already the heading above, the city rarely news. */
	private fun underline(memo: Memo): String {
		val parts = mutableListOf<String>()
		if (memo.at > 0) parts += SimpleDateFormat("HH:mm", Locale.KOREAN).format(Date(memo.at))
		val place = memo.place?.trim()
		if (!place.isNullOrEmpty()) parts += place.split(" ").let { if (it.size > 2) it.drop(1) else it }.joinToString(" ")
		else if (memo.lat != null && memo.lng != null) parts += String.format(Locale.US, "%.4f, %.4f", memo.lat, memo.lng)
		return parts.joinToString(" · ")
	}

	private fun dictationProblem(problem: Dictation.Problem) {
		val message = when (problem) {
			Dictation.Problem.DID_NOT_HEAR -> { Toast.makeText(this, "들리지 않았어요", Toast.LENGTH_SHORT).show(); return }
			Dictation.Problem.FAILED -> { Toast.makeText(this, "받아쓰지 못했어요. 다시 해 보세요", Toast.LENGTH_SHORT).show(); return }
			Dictation.Problem.NOT_ON_THIS_PHONE -> "이 폰에는 폰 안에서 말을 받아쓰는 기능이 없어요.\n\n목소리가 폰 밖으로 나가지 않도록, 인터넷으로 받아쓰는 방식은 쓰지 않아요."
			Dictation.Problem.NO_KOREAN -> "이 폰의 받아쓰기는 한국어를 폰 안에서 알아듣지 못해요.\n\n목소리가 폰 밖으로 나가지 않도록, 인터넷으로 받아쓰는 방식은 쓰지 않아요."
			Dictation.Problem.KOREAN_NOT_DOWNLOADED -> "폰 안에서 한국어를 받아쓰려면 한국어 음성 인식 자료를 한 번 내려받아야 해요.\n\n내려받은 뒤에는 인터넷 없이, 목소리를 폰 밖으로 보내지 않고 받아써요."
		}
		val dialog = AlertDialog.Builder(this, R.style.AlertDialogTheme).setMessage(message).setNegativeButton("닫기", null)
		if (problem == Dictation.Problem.KOREAN_NOT_DOWNLOADED) dialog.setPositiveButton("내려받기") { _, _ ->
			Toast.makeText(this, "한국어 음성 인식 자료를 받고 있어요", Toast.LENGTH_LONG).show()
			var told = -1
			dictation.downloadKorean { percent ->
				when {
					percent == 100 -> Toast.makeText(this, "다 받았어요. 마이크 그림을 눌러 보세요", Toast.LENGTH_LONG).show()
					percent < 0 -> Toast.makeText(this, "받지 못했어요. 인터넷 연결을 확인하고 다시 해 보세요", Toast.LENGTH_LONG).show()
					// Now and then, so a long download does not look stuck.
					percent >= told + 25 -> { told = percent; Toast.makeText(this, "받는 중 $percent%", Toast.LENGTH_SHORT).show() }
				}
			}
		}
		dialog.show()
	}

	private fun edit(memo: Memo) {
		val box = writingLine(memo.text, "").apply { minLines = 2 }
		val frame = FrameLayout(this).apply {
			setPadding(px(24), px(16), px(24), 0)
			addView(box)
		}
		val dialog = AlertDialog.Builder(this, R.style.AlertDialogTheme)
			.setView(frame)
			.setPositiveButton("저장") { _, _ ->
				// The time and place stay as they were: they say when and where it was first written.
				val changed = box.text?.toString()?.trim().orEmpty()
				if (changed.isNotEmpty() && changed != memo.text) {
					opened = null
					MemoStore.update(this, memo.text, memo.at) { it.copy(text = changed) }
				}
			}
			.setNegativeButton("취소", null)
			.create()
		dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
		dialog.show()
		box.requestFocus()
	}

	// --- 지도: where the memos were written ---

	private var mapList: LinearLayout? = null
	private var mapFolded = false

	private fun mapScreen(focus: Memo?): View {
		val root = LinearLayout(this).apply {
			orientation = LinearLayout.VERTICAL
			setPadding(px(20), px(24), px(20), 0)
		}
		val header = meta("").apply { setPadding(px(8), 0, px(8), 0) }
		root.addView(header)
		mapHeader = header

		val list = LinearLayout(this).apply {
			orientation = LinearLayout.VERTICAL
			setPadding(px(8), 0, px(8), px(32))
		}
		val view = MemoMapView(this).apply {
			tilesOn = Settings.tilesOn(this@MainActivity)
			// Put away, the map has no dot to report: the list shows every place then (see showPlaces).
			onSelected = { if (!mapFolded) showPlace(list, it) }
		}
		map = view
		mapList = list
		val frame = FrameLayout(this).apply {
			setBackgroundResource(R.drawable.soft_box)
			setPadding(px(1), px(1), px(1), px(1))
			clipToOutline = true
			addView(view)
		}
		root.addView(frame, LinearLayout.LayoutParams(MATCH_PARENT, px(260)).apply { topMargin = px(12) })

		val words = LinearLayout(this).apply {
			orientation = LinearLayout.HORIZONTAL
			setPadding(px(8), 0, px(8), 0)
		}
		val zooms = mutableListOf<View>()
		fun add(label: String, description: String, onClick: () -> Unit) = words.addView(link(label, onClick).apply {
			contentDescription = description
			setPadding(0, px(12), px(22), px(8))
			zooms += this
		})
		add("크게", "지도 크게") { view.zoomBy(1) }
		add("작게", "지도 작게") { view.zoomBy(-1) }
		add("전체", "모든 장소 보기") { view.fitAll() }
		// The map can be put away to leave the page to the memos; it stays put away until brought back.
		words.addView(View(this), LinearLayout.LayoutParams(0, 0, 1f))
		val fold = link("") {}.apply { setPadding(px(12), px(12), 0, px(8)) }
		fun setFolded(folded: Boolean) {
			mapFolded = folded
			frame.visibility = if (folded) View.GONE else View.VISIBLE
			zooms.forEach { it.visibility = if (folded) View.GONE else View.VISIBLE }
			fold.text = if (folded) "지도 펼치기" else "지도 접기"
		}
		fold.setOnClickListener {
			val folded = frame.visibility == View.VISIBLE
			Settings.prefs(this).edit { putBoolean(Settings.PREF_MAP_FOLDED, folded) }
			setFolded(folded)
			// Without the map, every place; with it, the place whose dot is chosen.
			if (folded) showPlaces(list, MemoStore.load(this)) else view.reportSelected()
		}
		words.addView(fold)
		// Asked to show one memo's place: the map comes out for that.
		setFolded(focus == null && Settings.prefs(this).getBoolean(Settings.PREF_MAP_FOLDED, false))
		root.addView(words)
		root.addView(ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(list) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
		showOnMap(focus)
		return root
	}

	private fun showOnMap(focus: Memo?) {
		val memos = MemoStore.load(this)
		val placed = memos.count { it.hasPlace }
		val without = memos.size - placed
		mapHeader?.text = when {
			placed == 0 -> "장소가 남은 메모가 아직 없어요. '설정'에서 '메모에 위치 저장'을 켜면, 그 뒤에 쓰는 메모부터 쓴 곳이 여기에 점으로 찍혀요."
			without > 0 -> "메모를 쓴 곳 · 장소가 남은 ${placed}개 (${without}개는 장소 없음)"
			else -> "메모를 쓴 곳 · ${placed}개"
		}
		map?.setMemos(memos, focus)
		if (mapFolded) mapList?.let { showPlaces(it, memos) }
	}

	/** The map put away: the memos of every place, a place after another, newest place first. */
	private fun showPlaces(list: LinearLayout, memos: List<Memo>) {
		list.removeAllViews()
		val byPlace = memos.filter { it.hasPlace }.groupBy { it.place?.trim()?.takeIf(String::isNotEmpty) }
		for ((name, there) in byPlace.entries.sortedByDescending { e -> e.value.maxOf { it.at } }) {
			addPlace(list, "${name ?: "이름 없는 곳"}에서 ${there.size}개", there, first = list.childCount == 0)
		}
	}

	private fun showPlace(list: LinearLayout, place: MemoMapView.Place?) {
		list.removeAllViews()
		if (place == null) return
		val heading = "${place.name ?: "이름 없는 곳"}에서 ${place.memos.size}개" + if (place.spread) " · 점을 한 번 더 누르면 펼쳐져요" else ""
		addPlace(list, heading, place.memos, first = true)
	}

	private fun addPlace(list: LinearLayout, heading: String, memos: List<Memo>, first: Boolean) {
		list.addView(meta(heading).apply { letterSpacing = 0.06f }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(if (first) 8 else 36) })
		for ((i, memo) in memos.withIndex()) {
			if (i > 0) list.addView(rule(), LinearLayout.LayoutParams(MATCH_PARENT, px(1)).apply { topMargin = px(18) })
			list.addView(body(memo.text, 18f), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(18) })
			val details = memo.details()
			if (details.isNotEmpty()) list.addView(meta(details), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(6) })
		}
	}

	// --- 설정 ---

	private fun settingsScreen(): View {
		val column = LinearLayout(this).apply {
			orientation = LinearLayout.VERTICAL
			setPadding(px(28), px(20), px(28), px(48))
		}
		fun toggle(name: String, about: String, on: Boolean, onClick: () -> Unit) {
			val row = LinearLayout(this).apply {
				orientation = LinearLayout.HORIZONTAL
				setPadding(0, px(22), 0, px(22))
				contentDescription = "$name ${if (on) "켜짐" else "꺼짐"}"
				setOnClickListener { onClick() }
			}
			val words = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
			words.addView(body(name, 18f))
			words.addView(meta(about), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(8) })
			row.addView(words, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginEnd = px(20) })
			row.addView(body(if (on) "켜짐" else "꺼짐", 16f).apply {
				setTextColor(if (on) ink else soft)
				if (on) paintFlags = paintFlags or Paint.UNDERLINE_TEXT_FLAG
			})
			column.addView(row)
			column.addView(rule(), LinearLayout.LayoutParams(MATCH_PARENT, px(1)))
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
			"지도에서 OpenStreetMap의 지도를 받아 점 뒤에 깔아요. 보고 있는 지역이 그 서버에 전달돼요. 메모 내용은 보내지 않아요. 끄면 점만 보여요.",
			Settings.tilesOn(this),
		) {
			Settings.prefs(this).edit { putBoolean(Settings.PREF_TILES, !Settings.tilesOn(this@MainActivity)) }
			select(Tab.SETTINGS)
		}
		val obsidianOn = Obsidian.isOn(this)
		toggle(
			"옵시디언 일간 노트에 넣기",
			"메모를 쓰면 그날의 옵시디언 일간 노트 '오늘의 생각' 아래에 한 줄로 들어가요. 줄 끝에는 ${Obsidian.TAG} 태그가 붙어요. 켤 때 이 폰의 옵시디언 보관함 폴더를 한 번 골라요. 다른 기기로 가는 것은 옵시디언의 동기화가 해요." +
				(Obsidian.describe(this)?.takeIf { obsidianOn }?.let { "\n\n$it" } ?: ""),
			obsidianOn,
		) {
			if (obsidianOn) {
				Settings.prefs(this).edit { putBoolean(Obsidian.PREF_ON, false) }
				select(Tab.SETTINGS)
			} else {
				Toast.makeText(this, "옵시디언 보관함 폴더를 고르고 '이 폴더 사용'을 눌러 주세요", Toast.LENGTH_LONG).show()
				pickVault.launch(Uri.parse("content://com.android.externalstorage.documents/document/primary%3ADocuments%2FObsidian"))
			}
		}
		if (obsidianOn) {
			column.addView(link("지난 메모도 일간 노트에 넣기") {
				val memos = MemoStore.load(this).filter { it.at > 0 }
				AlertDialog.Builder(this, R.style.AlertDialogTheme)
					.setMessage("시간이 남아 있는 메모 ${memos.size}개를 각각 쓴 날의 일간 노트에 넣을까요?\n\n이미 들어 있는 메모는 다시 넣지 않아요. 그날의 노트가 없으면 새로 만들어요.")
					.setPositiveButton("넣기") { _, _ -> Obsidian.putAll(this, memos) }
					.setNegativeButton("취소", null)
					.show()
			}.apply { setPadding(0, px(14), 0, px(14)) })
			column.addView(rule(), LinearLayout.LayoutParams(MATCH_PARENT, px(1)))
		}
		column.addView(meta(
			"메모는 이 폰 안에만 저장돼요.\n\n" +
				"Minimal Kit KR 키보드를 함께 쓰면, 어느 앱에서든 이모지 키 + N으로 쓴 메모가 여기에 모여요.\n\n" +
				"지도 © OpenStreetMap 기여자 · Minimal Memo ${BuildConfig.VERSION_NAME}",
		), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = px(28) })
		return ScrollView(this).apply { isVerticalScrollBarEnabled = false; addView(column) }
	}

	private fun setLocation(on: Boolean) {
		Settings.prefs(this).edit { putBoolean(MemoLocation.PREF_ENABLED, on) }
		if (tab == Tab.SETTINGS) select(Tab.SETTINGS)
	}

	override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
		super.onRequestPermissionsResult(requestCode, permissions, grantResults)
		if (requestCode == REQUEST_MICROPHONE) {
			val granted = grantResults.any { it == PackageManager.PERMISSION_GRANTED }
			Toast.makeText(this, if (granted) "이제 마이크 그림을 누르고 말해 보세요" else "마이크 권한이 없어서 받아쓸 수 없어요", Toast.LENGTH_LONG).show()
			return
		}
		if (requestCode != REQUEST_LOCATION) return
		if (grantResults.any { it == PackageManager.PERMISSION_GRANTED }) setLocation(true)
		else Toast.makeText(this, "위치 권한이 없어서 켜지 못했어요", Toast.LENGTH_LONG).show()
	}

	// --- the few kinds of writing on a page ---

	/** What was written: serif (the phone's 명조), with air between the lines. */
	private fun body(s: String, sp: Float) = TextView(this).apply {
		text = s
		typeface = Typeface.SERIF
		setTextColor(ink)
		setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
		setLineSpacing(0f, 1.45f)
	}

	/** What comes second: days, times, places, explanations. Small and grey. */
	private fun meta(s: String) = TextView(this).apply {
		text = s
		setTextColor(soft)
		setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
		setLineSpacing(0f, 1.4f)
	}

	/** Something to do, as a word; no box around it. */
	private fun link(label: String, onClick: () -> Unit) = TextView(this).apply {
		text = label
		setTextColor(ink)
		setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
		setPadding(px(12), px(12), 0, px(12))
		setOnClickListener { onClick() }
	}

	private fun writingLine(initial: String, hint: String) = AppCompatEditText(this).apply {
		setText(initial)
		setSelection(initial.length)
		this.hint = hint
		typeface = Typeface.SERIF
		setTextColor(ink)
		setHintTextColor(soft)
		setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
		setLineSpacing(0f, 1.45f)
		background = null
		setPadding(0, 0, 0, 0)
		maxLines = 8
		gravity = Gravity.TOP or Gravity.START
	}

	private fun rule() = View(this).apply { setBackgroundColor(hair) }

	companion object {
		private const val STATE_TAB = "tab"
		private const val REQUEST_LOCATION = 1
		private const val REQUEST_MICROPHONE = 2
	}
}
