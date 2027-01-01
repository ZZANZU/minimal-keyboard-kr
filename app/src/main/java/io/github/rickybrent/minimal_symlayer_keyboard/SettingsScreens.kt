package io.github.rickybrent.minimal_symlayer_keyboard

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.XmlRes
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.fragment.app.Fragment
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.TwoStatePreference

/** Wire the "donate" row to the donation link, or hide it (and its category) while no link is set. */
fun PreferenceFragmentCompat.setupDonateRow(categoryKey: String? = null) {
	val row = findPreference<Preference>("donate") ?: return
	val url = getString(R.string.donate_url).trim()
	if (url.isEmpty()) {
		(categoryKey?.let { findPreference<Preference>(it) } ?: row).isVisible = false
		return
	}
	row.setOnPreferenceClickListener {
		try {
			startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)))
		} catch (e: android.content.ActivityNotFoundException) {
			android.widget.Toast.makeText(requireContext(), "링크를 열 앱이 없어요: $url", android.widget.Toast.LENGTH_LONG).show()
		}
		true
	}
}

/** Shared base: every settings screen reads and writes the device-protected preferences. */
abstract class EinkPrefsFragment : PreferenceFragmentCompat() {
	@get:XmlRes
	abstract val xmlRes: Int

	protected val store: DeviceProtectedPreferenceDataStore by lazy {
		DeviceProtectedPreferenceDataStore(requireContext())
	}

	override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
		preferenceManager.preferenceDataStore = store
		setPreferencesFromResource(xmlRes, rootKey)
		setup()
	}

	open fun setup() {}

	protected fun devicePrefs(): SharedPreferences =
		requireContext().createDeviceProtectedStorageContext()
			.getSharedPreferences("${requireContext().packageName}_preferences", Context.MODE_PRIVATE)
}

class HomeFragment : EinkPrefsFragment() {
	override val xmlRes = R.xml.preferences_home

	private val modeListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
		if (key == PREF_KOREAN_MODE_ACTIVE) view?.post { refreshStatus() }
	}

	// 문자 인증번호 입력 needs READ_SMS; only keep the switch on if it was granted.
	private val smsPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
		if (granted) {
			store.putBoolean(SmsOtp.PREF_ENABLED, true)
		} else {
			Toast.makeText(requireContext(), "문자 읽기 권한이 없어서 켜지 못했어요", Toast.LENGTH_LONG).show()
		}
		findPreference<TwoStatePreference>(SmsOtp.PREF_ENABLED)?.isChecked = granted
	}

	// 메모에 위치 저장 needs a location permission; approximate is enough to name the place.
	private val locationPermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
		val granted = result.values.any { it }
		if (granted) {
			store.putBoolean(MemoLocation.PREF_ENABLED, true)
		} else {
			Toast.makeText(requireContext(), "위치 권한이 없어서 켜지 못했어요", Toast.LENGTH_LONG).show()
		}
		findPreference<TwoStatePreference>(MemoLocation.PREF_ENABLED)?.isChecked = granted
	}

	override fun setup() {
		findPreference<TwoStatePreference>(MemoLocation.PREF_ENABLED)?.setOnPreferenceChangeListener { _, newValue ->
			if (newValue as Boolean && !MemoLocation.hasPermission(requireContext())) {
				locationPermission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
				false // turned on by the permission callback
			} else true
		}
		findPreference<TwoStatePreference>(SmsOtp.PREF_ENABLED)?.setOnPreferenceChangeListener { _, newValue ->
			if (newValue as Boolean && !SmsOtp.hasPermission(requireContext())) {
				smsPermission.launch(Manifest.permission.READ_SMS)
				false // turned on by the permission callback
			} else true
		}
		findPreference<TwoStatePreference>("pref_enable_korean_input")?.setOnPreferenceChangeListener { _, newValue ->
			// Korean and Cyrillic share the right-Shift toggle; enabling one turns the other off.
			if (newValue as Boolean) store.putBoolean("pref_enable_cyrillic_layer", false)
			view?.post { refreshStatus() }
			true
		}
		setupDonateRow("cat_donate")
	}

	override fun onResume() {
		super.onResume()
		devicePrefs().registerOnSharedPreferenceChangeListener(modeListener)
		// Values may have changed on another screen (e.g. enabling Cyrillic turns Korean off).
		findPreference<TwoStatePreference>("pref_enable_korean_input")?.isChecked =
			store.getBoolean("pref_enable_korean_input", true)
		// The permission can be revoked in system settings; show the switch as it really works.
		if (store.getBoolean(SmsOtp.PREF_ENABLED, false) && !SmsOtp.hasPermission(requireContext())) {
			store.putBoolean(SmsOtp.PREF_ENABLED, false)
		}
		findPreference<TwoStatePreference>(SmsOtp.PREF_ENABLED)?.isChecked = store.getBoolean(SmsOtp.PREF_ENABLED, false)
		if (store.getBoolean(MemoLocation.PREF_ENABLED, false) && !MemoLocation.hasPermission(requireContext())) {
			store.putBoolean(MemoLocation.PREF_ENABLED, false)
		}
		findPreference<TwoStatePreference>(MemoLocation.PREF_ENABLED)?.isChecked = store.getBoolean(MemoLocation.PREF_ENABLED, false)
		updateSummaries()
		refreshStatus()
	}

	override fun onPause() {
		super.onPause()
		devicePrefs().unregisterOnSharedPreferenceChangeListener(modeListener)
	}

	fun refreshStatus() {
		findPreference<StatusCardPreference>("status")?.refresh()
	}

	/** Show the current values on the menu rows, so the home screen tells you how things are set. */
	private fun updateSummaries() {
		fun onOff(key: String, def: Boolean) = if (store.getBoolean(key, def)) "켜짐" else "꺼짐"
		findPreference<Preference>("nav_english")?.summary =
			"자동 대문자 ${onOff("AutoCapitalize", true)} · 스페이스 두 번 마침표 ${onOff("DotSpace", true)}"

		fun label(prefKey: String, entries: Int, values: Int): String {
			val v = resources.getStringArray(values)
			val e = resources.getStringArray(entries)
			val i = v.indexOf(store.getString(prefKey, v.first())).coerceAtLeast(0)
			return e[i]
		}
		val dot = label("pref_dotctrl_tap", R.array.dotctrl_tap_entries, R.array.dotctrl_tap_values)
		val emoji = label("pref_emojimeta_tap", R.array.emojimeta_tap_entries, R.array.emojimeta_tap_values)
		findPreference<Preference>("nav_special")?.summary = "점 키: $dot · 이모지 키: $emoji"
	}
}

/** 도구 tab: what the app does for the phone beyond typing, icons and widgets. */
class ToolsFragment : EinkPrefsFragment() {
	override val xmlRes = R.xml.preferences_tools

	override fun setup() {
		findPreference<TwoStatePreference>(NavSwap.PREF_ENABLED)?.setOnPreferenceChangeListener { _, newValue ->
			val on = NavSwap.isEnabled(requireContext())
			when {
				newValue as Boolean == on -> true
				// Turning it off needs no trip to system settings while the service is running.
				!newValue && NavSwap.turnOff() -> true
				newValue -> { askForNavSwap(); false } // onResume shows what the user did there
				else -> { openAccessibilitySettings(); false }
			}
		}
	}

	/** The switch can only be turned on by the user in system settings; say where before going there. */
	private fun askForNavSwap() {
		AlertDialog.Builder(requireContext(), R.style.AlertDialogTheme)
			.setTitle("뒤로 / 최근 앱 버튼 바꾸기")
			.setMessage(
				"다음 화면(접근성)에서 '${getString(R.string.nav_swap_label)}'를 켜 주세요.\n\n" +
					"이 기능은 화면 아래 두 버튼이 눌리는 것만 받아서 서로 바꿔요. 화면 내용은 읽지 않아요.\n\n" +
					"'제한된 설정'이라 켤 수 없다고 나오면: 설정 → 앱 → ${getString(R.string.app_name)} → 오른쪽 위 ⋮ → 제한된 설정 허용"
			)
			.setPositiveButton("설정 열기") { _, _ -> openAccessibilitySettings() }
			.setNegativeButton("취소", null)
			.show()
	}

	private fun openAccessibilitySettings() {
		try {
			startActivity(android.content.Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS))
		} catch (e: android.content.ActivityNotFoundException) {
			Toast.makeText(requireContext(), "설정 → 접근성에서 켜거나 꺼 주세요", Toast.LENGTH_LONG).show()
		}
	}

	override fun onResume() {
		super.onResume()
		// The service is switched in system settings; show what is really the case.
		val navSwap = NavSwap.isEnabled(requireContext())
		store.putBoolean(NavSwap.PREF_ENABLED, navSwap)
		findPreference<TwoStatePreference>(NavSwap.PREF_ENABLED)?.isChecked = navSwap
	}
}

class SpecialKeysFragment : EinkPrefsFragment() {
	override val xmlRes = R.xml.preferences_special
}

/** 앱 바로 실행: pick an app for each emoji key + letter. */
class AppShortcutsFragment : EinkPrefsFragment() {
	override val xmlRes = R.xml.preferences_app_shortcuts

	override fun setup() {
		val category = findPreference<androidx.preference.PreferenceCategory>("cat_apps") ?: return
		for (letter in AppShortcuts.ASSIGNABLE) {
			category.addPreference(Preference(requireContext()).apply {
				key = AppShortcuts.prefKey(letter)
				isPersistent = false
				title = "이모지 키 + $letter"
				setOnPreferenceClickListener { pickApp(letter, this); true }
			})
		}
		findPreference<Preference>("reserved")?.summary =
			AppShortcuts.RESERVED.entries.joinToString(" · ") { "${it.key} ${it.value}" }
		updateSummaries()
	}

	private fun updateSummaries() {
		for (letter in AppShortcuts.ASSIGNABLE) {
			val pref = findPreference<Preference>(AppShortcuts.prefKey(letter)) ?: continue
			val pkg = store.getString(AppShortcuts.prefKey(letter), null)
			pref.summary = when {
				!pkg.isNullOrEmpty() -> AppShortcuts.label(requireContext(), pkg) ?: "지운 앱 ($pkg)"
				letter in AppShortcuts.DEFAULTS -> "기본: ${AppShortcuts.DEFAULTS[letter]}"
				else -> "지정 안 함"
			}
		}
	}

	private fun pickApp(letter: Char, pref: Preference) {
		val apps = AppShortcuts.launchableApps(requireContext())
		val none = AppShortcuts.DEFAULTS[letter]?.let { "기본값 (${it})" } ?: "지정 안 함"
		val names = (listOf(none) + apps.map { it.label }).toTypedArray()
		AlertDialog.Builder(requireContext(), R.style.AlertDialogTheme)
			.setTitle("이모지 키 + $letter")
			.setItems(names) { _, which ->
				store.putString(AppShortcuts.prefKey(letter), if (which == 0) null else apps[which - 1].packageName)
				updateSummaries()
			}
			.setNegativeButton("취소", null)
			.show()
	}
}

class EnglishFragment : EinkPrefsFragment() {
	override val xmlRes = R.xml.preferences_english
}

class AdvancedFragment : EinkPrefsFragment() {
	override val xmlRes = R.xml.preferences_advanced

	override fun setup() {
		if (BuildConfig.DEBUG) findPreference<Preference>("pref_show_toolbar")?.isVisible = true

		findPreference<TwoStatePreference>("pref_enable_cyrillic_layer")?.setOnPreferenceChangeListener { _, newValue ->
			if (newValue as Boolean && store.getBoolean("pref_enable_korean_input", true)) {
				store.putBoolean("pref_enable_korean_input", false)
				Toast.makeText(requireContext(), "러시아어를 켜서 한국어 입력이 꺼졌어요", Toast.LENGTH_SHORT).show()
			}
			true
		}

		findPreference<Preference>("Reset")?.setOnPreferenceClickListener {
			AlertDialog.Builder(requireContext(), R.style.AlertDialogTheme)
				.setTitle("설정 초기화")
				.setMessage("모든 설정을 기본값으로 되돌릴까요?")
				.setPositiveButton("초기화") { _, _ ->
					devicePrefs().edit { clear() }
					requireActivity().recreate()
				}
				.setNegativeButton("취소", null)
				.show()
			true
		}
	}
}

/**
 * In-app cheat sheet: what each key does, as rows of "key cap → what happens".
 * Built in code from data so it stays short and matches the current Sym layout setting.
 */
class UsageFragment : Fragment() {

	private data class Section(val title: String, val rows: List<Pair<String, String>>, val note: String? = null)

	private fun sections(rightHand: Boolean): List<Section> = listOf(
		Section("한/영 전환", listOf(
			"오른쪽 Shift 길게" to "한글 ↔ 영어 전환",
			"오른쪽 Shift + Space" to "바로 전환",
			"가 / A" to "화면 오른쪽 위에 지금 모드가 보여요",
			"이모지 키 + K" to "모드를 잘못 알고 친 글을 바꿔요 (dkssud → 안녕, 애ㅡ → dom). 한 번 더 누르면 되돌려요",
		), "비밀번호·이메일·주소 칸에서는 자동으로 영어가 되고, 나오면 원래 모드로 돌아와요."),
		Section("한글 입력", listOf(
			"Shift + 자음" to "쌍자음 ㄲ ㄸ ㅃ ㅆ ㅉ, 그리고 ㅒ ㅖ",
			"Alt + 키" to "숫자·기호 (키 왼쪽 위의 글자). 전화번호·금액 칸에서는 Alt 없이 나와요",
			"Backspace" to "조합 중에는 자모를 하나씩 지워요",
			"Alt + Backspace" to "단어 하나를 통째로 지워요 (사과를 → 지움)",
		), "한글 모드에서는 글자 키 길게 누르기로 기호가 나오지 않아요. Alt를 쓰세요."),
		Section("Sym 키를 누른 채", if (rightHand) listOf(
			"U H J K" to "방향키 ↑ ← ↓ →",
			"O / L" to "줄 처음 / 줄 끝",
			"Y / I" to "페이지 위 / 아래",
			"X C V" to "잘라내기 · 복사 · 붙여넣기",
			"Z" to "Tab",
			"N / B" to "/  \\",
			"M / ." to "<  >",
			"Q W / E R" to "[ ]  ( )",
			"A S / D F" to "{ }  ^ |",
			"T / G / P" to "~  `  € (Shift: £)",
		) else listOf(
			"W A S D" to "방향키 ↑ ← ↓ →",
			"R / F" to "줄 처음 / 줄 끝",
			"Q / E" to "페이지 위 / 아래",
			"X C V" to "잘라내기 · 복사 · 붙여넣기",
			"Z" to "Tab",
			"N / B" to "/  \\",
			"M / ." to "<  >",
			"Y U / I O" to "[ ]  ( )",
			"H J / K L" to "{ }  ^ |",
			"T / G / P" to "~  `  € (Shift: £)",
		), "Sym을 두 번 빠르게 누르면 고정돼요. Alt를 함께 누르면 ← →가 단어 단위로 움직여요."),
		Section("이모지/0 키", listOf(
			"짧게" to "이모지 선택창",
			"길게 눌렀다 떼기" to "숫자 0",
			"누른 채 + V" to "클립보드 기록",
			"누른 채 + K" to "영타 ↔ 한글 바꾸기",
			"누른 채 + H" to "두벌식 자판 보기 (띄운 채로 입력할 수 있어요)",
			"누른 채 + N" to "빠른 메모 (쓰고 Enter로 저장, 누르면 입력)",
			"누른 채 + M" to "Minimal Memo 앱 열기 (앱이 없으면 메뉴 키)",
			"누른 채 + O" to "문자로 받은 인증번호 입력 (설정에서 켜야 해요)",
			"누른 채 + E S C B" to "이메일 · 문자 · 연락처 · 브라우저 앱",
			"누른 채 + L P I" to "일정 · 음악 · 설정 앱",
			"누른 채 + 다른 글자" to "'앱 바로 실행'에서 고른 앱 (위 기본 앱도 바꿀 수 있어요)",
			"누른 채 + Enter" to "홈 화면",
		), "이모지 선택창 위쪽 탭에서 클립보드·메모·자판·Sym 보기로 바꿀 수 있어요."),
		Section("마이크/점 키", listOf(
			"짧게" to "마침표 .",
			"길게 눌렀다 떼기" to "음성 입력",
			"누른 채 + 키" to "Ctrl 단축키 (A 전체 선택, Z 실행 취소)",
		)),
		Section("Shift · Alt · Sym 공통", listOf(
			"한 번" to "다음 글자 하나에만 적용",
			"두 번 빠르게" to "고정 (다시 누르면 풀림)",
			"누른 채 입력" to "손을 뗄 때까지 적용",
		), "특수 키 동작은 기본 설정 기준이에요. '특수 키' 화면에서 바꿀 수 있어요."),
	)

	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
		val ctx = requireContext()
		val dp = resources.displayMetrics.density
		fun px(v: Int) = (v * dp).toInt()
		val ink = ContextCompat.getColor(ctx, R.color.ink)

		fun text(s: String, sp: Float, bold: Boolean = false) = (if (bold) EinkBoldText(ctx) else TextView(ctx)).apply {
			text = s
			setTextColor(ink)
			setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
			setLineSpacing(0f, 1.15f)
		}

		val rightHand = DeviceProtectedPreferenceDataStore(ctx).getBoolean("pref_mp01_right_hand_sym", false)
		val column = LinearLayout(ctx).apply {
			orientation = LinearLayout.VERTICAL
			setPadding(px(20), px(8), px(16), px(32))
		}
		for (section in sections(rightHand)) {
			column.addView(text(section.title, 17f, bold = true).apply { setPadding(0, px(22), 0, px(8)) })
			column.addView(View(ctx).apply { setBackgroundColor(ink) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(2)))
			for ((key, what) in section.rows) {
				val row = LinearLayout(ctx).apply {
					orientation = LinearLayout.HORIZONTAL
					gravity = Gravity.CENTER_VERTICAL
					setPadding(0, px(10), 0, 0)
				}
				val cap = text(key, 15f, bold = true).apply {
					setBackgroundResource(R.drawable.eink_key)
					gravity = Gravity.CENTER
					minHeight = px(40)
					setPadding(px(8), px(4), px(8), px(4))
				}
				row.addView(cap, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2f))
				row.addView(text(what, 17f).apply { setPadding(px(14), 0, 0, 0) },
					LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 3f))
				column.addView(row)
			}
			section.note?.let { column.addView(text(it, 15f).apply { setPadding(0, px(10), 0, 0) }) }
		}
		return ScrollView(ctx).apply {
			setBackgroundColor(ContextCompat.getColor(ctx, R.color.paper))
			isVerticalScrollBarEnabled = true
			overScrollMode = View.OVER_SCROLL_NEVER
			addView(column)
		}
	}
}

/** 아이콘 바꾸기: pick an app, get a line-drawing shortcut for the home screen. */
class IconThemeFragment : Fragment() {
	private val worker = java.util.concurrent.Executors.newSingleThreadExecutor()
	private var list: LinearLayout? = null
	/** Counts reloads, so a slow one that has been overtaken does not draw over the newer list. */
	private var generation = 0
	/** Whether an app's icon has a coloured background; forgotten when that app changes. */
	private val coloured = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

	// Apps installed, updated or removed while this tab is open.
	private val packagesChanged = object : android.content.BroadcastReceiver() {
		override fun onReceive(context: Context, intent: Intent) {
			intent.data?.schemeSpecificPart?.let { coloured.remove(it) }
			shown = null
			reload()
		}
	}

	private fun px(v: Int) = (v * resources.displayMetrics.density).toInt()

	private fun text(s: String, sp: Float, bold: Boolean = false): TextView {
		val ctx = requireContext()
		return (if (bold) EinkBoldText(ctx) else TextView(ctx)).apply {
			text = s
			setTextColor(ContextCompat.getColor(ctx, R.color.ink))
			setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
			setLineSpacing(0f, 1.15f)
		}
	}

	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
		val ctx = requireContext()
		val ink = ContextCompat.getColor(ctx, R.color.ink)
		val column = LinearLayout(ctx).apply {
			orientation = LinearLayout.VERTICAL
			setPadding(px(20), px(16), px(16), px(32))
		}
		column.addView(text("앱을 고르면 미니멀 폰 기본 아이콘처럼 흰 바탕에 검은 선으로 그린 아이콘을 홈 화면에 놓아요. 원래 아이콘은 홈 화면에서 길게 눌러 지우면 돼요. 이미 놓은 앱을 다시 고르면 모양(선 그림/글자)만 바뀌어요. (앱 목록의 아이콘은 그대로예요)", 16f))
		column.addView(View(ctx).apply { setBackgroundColor(ink) },
			LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(2)).apply { topMargin = px(16) })
		list = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
		column.addView(list)
		return ScrollView(ctx).apply {
			setBackgroundColor(ContextCompat.getColor(ctx, R.color.paper))
			overScrollMode = View.OVER_SCROLL_NEVER
			addView(column)
		}
	}

	override fun onStart() {
		super.onStart()
		val filter = android.content.IntentFilter().apply {
			addAction(Intent.ACTION_PACKAGE_ADDED)
			addAction(Intent.ACTION_PACKAGE_REMOVED)
			addAction(Intent.ACTION_PACKAGE_CHANGED)
			addDataScheme("package")
		}
		requireContext().registerReceiver(packagesChanged, filter)
		// Also catches whatever was installed while this screen was not showing.
		reload()
	}

	override fun onStop() {
		super.onStop()
		requireContext().unregisterReceiver(packagesChanged)
	}

	override fun onDestroyView() {
		super.onDestroyView()
		list = null
	}

	/** Read the installed apps again and redraw the list if it differs from what is shown. */
	private fun reload() {
		val ctx = context?.applicationContext ?: return
		val mine = ++generation
		worker.execute {
			val apps = AppShortcuts.launchableApps(ctx)
			for (app in apps) coloured.getOrPut(app.packageName) { IconTheme.hasColouredBackground(ctx, app.packageName) }
			list?.post { if (mine == generation && isAdded) show(apps) }
		}
	}

	private var shown: List<AppShortcuts.App>? = null

	private fun show(apps: List<AppShortcuts.App>) {
		val list = list ?: return
		if (apps == shown && list.childCount > 0) return
		shown = apps
		list.removeAllViews()
		val ctx = requireContext()
		val (store, others) = apps.partition { it.fromStore }
		fun section(title: String, note: String, apps: List<AppShortcuts.App>) {
			if (apps.isEmpty()) return
			list.addView(text("$title (${apps.size})", 17f, bold = true).apply { setPadding(0, px(22), 0, px(4)) })
			list.addView(text(note, 15f).apply { setPadding(0, 0, 0, px(8)) })
			// Apps with a coloured icon background first: those are the ones worth replacing.
			for (app in apps.sortedByDescending { coloured[it.packageName] == true }) list.addView(row(ctx, app))
		}
		section("Play 스토어에서 받은 앱", "새로 받은 앱도 여기에 바로 나타나요. '배경색 있음'은 홈 화면에서 회색 덩어리로 보이는 아이콘이에요", store)
		section("그 밖의 앱", "폰에 처음부터 있던 앱과 다른 곳에서 설치한 앱이에요", others)
	}

	private fun row(ctx: Context, app: AppShortcuts.App): View {
		val preview = android.widget.ImageView(ctx)
		val names = LinearLayout(ctx).apply {
			orientation = LinearLayout.VERTICAL
			setPadding(px(16), 0, 0, 0)
			addView(text(app.label, 17f, bold = true))
			if (coloured[app.packageName] == true) addView(text("배경색 있음", 14f))
		}
		val size = px(56)
		worker.execute {
			val bitmap = IconTheme.framed(IconTheme.draw(ctx, app.packageName, app.label, IconTheme.Style.LINES), size * 2)
			preview.post { preview.setImageBitmap(bitmap) }
		}
		return LinearLayout(ctx).apply {
			orientation = LinearLayout.HORIZONTAL
			gravity = Gravity.CENTER_VERTICAL
			setBackgroundResource(R.drawable.eink_row)
			setPadding(0, px(10), 0, px(10))
			addView(preview, LinearLayout.LayoutParams(size, size))
			addView(names)
			setOnClickListener { choose(app) }
		}
	}

	override fun onDestroy() {
		super.onDestroy()
		worker.shutdownNow()
	}

	private fun choose(app: AppShortcuts.App) {
		val ctx = requireContext()
		val styles = IconTheme.Style.values()
		AlertDialog.Builder(ctx, R.style.AlertDialogTheme)
			.setTitle(app.label)
			.setItems(styles.map { it.label }.toTypedArray()) { _, which ->
				val message = when (IconWidget.place(ctx, app.packageName, app.label, styles[which])) {
					IconWidget.Result.ASKED -> null
					IconWidget.Result.RESTYLED -> "홈 화면에 있는 아이콘을 이 모양으로 바꿨어요"
					IconWidget.Result.FILLED -> "홈 화면에 놓아 둔 빈 아이콘에 넣었어요"
					IconWidget.Result.UNSUPPORTED -> "이 홈 화면은 여기서 바로 추가할 수 없어요. 홈 화면의 위젯 목록에서 '아이콘 바꾸기'를 놓은 뒤 다시 골라 주세요"
				}
				message?.let { Toast.makeText(ctx, it, Toast.LENGTH_LONG).show() }
			}
			.setNegativeButton("취소", null)
			.show()
	}
}

/** 위젯: the mini widgets, each with a live preview and a button that puts it on the home screen. */
class WidgetsFragment : Fragment() {
	private var eventsPreview: View? = null

	// The 일정 widget needs the calendar; ask when it is added, then go on to add it.
	private val calendarPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
		val ctx = requireContext()
		if (granted) {
			MiniWidgets.watchCalendar(ctx)
			MiniWidgets.refresh(ctx, EventsWidget::class.java)
			eventsPreview?.let { fillEvents(it) }
			addToHome(MiniWidgets.ALL.first { it.provider == EventsWidget::class.java })
		} else {
			Toast.makeText(ctx, "캘린더 권한이 없어서 일정을 보여 줄 수 없어요", Toast.LENGTH_LONG).show()
		}
	}

	private fun addToHome(kind: MiniWidgets.Kind) {
		val ctx = requireContext()
		if (!MiniWidgets.place(ctx, kind)) {
			Toast.makeText(ctx, "이 홈 화면은 여기서 바로 추가할 수 없어요. 홈 화면의 위젯 목록에서 '${kind.name}'을(를) 놓아 주세요", Toast.LENGTH_LONG).show()
		}
	}

	/** Real events if the calendar can be read, otherwise an example. */
	private fun fillEvents(preview: View) {
		val ctx = requireContext()
		val now = System.currentTimeMillis()
		val rows = MiniWidgets.events(ctx, now)
			?.let { MiniWidgets.eventRows(ctx, EventLines.build(it, now, java.time.ZoneId.systemDefault(), EventsWidget.linesFor(2 * MiniWidgets.LAUNCHER_ROW_DP))) }
			?: listOf("(예시) 10:00  영어 수업", "(예시) 19:00  저녁 약속")
		// Laid out as a two-row widget.
		val height = 2 * MiniWidgets.LAUNCHER_ROW_DP
		val dp = resources.displayMetrics.density
		for ((i, id) in EventsWidget.LINE_IDS.withIndex()) {
			val line = preview.findViewById<TextView>(id)
			line.visibility = if (i < rows.size) View.VISIBLE else View.GONE
			line.setPadding(0, (EventsWidget.lineTopPaddingDp(i, height) * dp).toInt(), 0, 0)
			if (i < rows.size) line.text = rows[i]
		}
	}

	private var usagePreview: View? = null

	/** Real numbers if usage access is on, otherwise an example. */
	private fun fillUsage(preview: View) {
		val ctx = requireContext()
		val usage = MiniWidgets.usage(ctx, System.currentTimeMillis(), 3)
			?: MiniWidgets.Usage(81 * 60_000L, listOf("전화 (예시)" to 22 * 60_000L, "카카오톡" to 18 * 60_000L, "Chrome" to 13 * 60_000L))
		preview.findViewById<android.widget.ImageView>(R.id.mini_widget_picture).setImageBitmap(MiniWidgets.usagePicture(ctx, usage))
	}

	override fun onResume() {
		super.onResume()
		// Back from system settings, where usage access may just have been turned on.
		usagePreview?.let { fillUsage(it) }
		MiniWidgets.refresh(requireContext(), UsageWidget::class.java)
	}
	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
		val ctx = requireContext()
		val dp = resources.displayMetrics.density
		fun px(v: Int) = (v * dp).toInt()
		val ink = ContextCompat.getColor(ctx, R.color.ink)
		fun text(s: String, sp: Float, bold: Boolean = false) = (if (bold) EinkBoldText(ctx) else TextView(ctx)).apply {
			text = s
			setTextColor(ink)
			setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
			setLineSpacing(0f, 1.15f)
		}

		val column = LinearLayout(ctx).apply {
			orientation = LinearLayout.VERTICAL
			setPadding(px(20), px(16), px(16), px(32))
		}
		column.addView(text("글자만 쓰는 위젯이에요. 테두리도 배경도 없고, 홈 화면 아이콘 줄에 맞춰 놓여요.", 16f))

		for (kind in MiniWidgets.ALL) {
			column.addView(View(ctx).apply { setBackgroundColor(ink) },
				LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(2)).apply { topMargin = px(20) })
			column.addView(text(kind.name, 19f, bold = true).apply { setPadding(0, px(16), 0, px(4)) })
			column.addView(text(kind.about, 15f))

			// The widget's own layout, at the width it has on the home screen.
			val clock = kind.provider == ClockWidget::class.java
			val events = kind.provider == EventsWidget::class.java
			val usage = kind.provider == UsageWidget::class.java
			val preview = inflater.inflate(when {
				clock -> R.layout.mini_widget_clock
				events -> R.layout.mini_widget_list
				usage -> R.layout.mini_widget_image
				else -> R.layout.mini_widget_text
			}, column, false)
			val cells = when (kind.provider) { BatteryWidget::class.java -> 1; ClockWidget::class.java, UsageWidget::class.java -> 2; else -> 3 }
			// The usage picture is drawn for exactly two columns.
			val width = if (usage) px(MiniWidgets.USAGE_WIDTH_DP.toInt() + 44) else px(110 * cells)
			column.addView(preview, LinearLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = px(8) })
			if (events) {
				eventsPreview = preview
				fillEvents(preview)
			}
			if (usage) {
				usagePreview = preview
				fillUsage(preview)
			}
			val value: TextView by lazy { preview.findViewById<TextView>(R.id.mini_widget_value) }

			when (kind.provider) {
				ClockWidget::class.java -> preview.findViewById<android.widget.TextClock>(R.id.mini_widget_caption).let {
					it.format12Hour = MiniWidgets.dateFormat(ctx)
					it.format24Hour = MiniWidgets.dateFormat(ctx)
				}
				BatteryWidget::class.java -> {
					val battery = MiniWidgets.battery(ctx)
					value.text = battery?.let { "${it.first}%" } ?: "–"
					value.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f)
					value.maxLines = 1
					value.setCompoundDrawablesWithIntrinsicBounds(0, if (battery?.second == true) R.drawable.ic_charging else 0, 0, 0)
				}
				MemoWidget::class.java -> {
					value.text = MiniWidgets.memo(ctx).trim().ifEmpty { MiniWidgets.MEMO_PLACEHOLDER }
					value.gravity = Gravity.START or Gravity.CENTER_VERTICAL
					val edit = androidx.appcompat.widget.AppCompatEditText(ctx).apply {
						setText(MiniWidgets.memo(ctx))
						hint = "홈 화면에 보일 메모 (두 줄까지 보여요)"
						setTextColor(ink)
						setHintTextColor(ink)
						setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
						setBackgroundResource(R.drawable.eink_box)
						setPadding(px(12), px(10), px(12), px(10))
						maxLines = 3
						addTextChangedListener(object : android.text.TextWatcher {
							override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
							override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
							override fun afterTextChanged(s: android.text.Editable?) {
								val memo = s?.toString().orEmpty()
								MiniWidgets.setMemo(ctx, memo)
								value.text = memo.trim().ifEmpty { MiniWidgets.MEMO_PLACEHOLDER }
							}
						})
					}
					column.addView(edit, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = px(12) })
				}
			}

			val add = androidx.appcompat.widget.AppCompatButton(ContextThemeWrapper(ctx, R.style.Eink_Button), null, 0).apply {
				text = "홈 화면에 추가"
				setOnClickListener {
					if (events && !MiniWidgets.canReadCalendar(ctx)) {
						calendarPermission.launch(Manifest.permission.READ_CALENDAR)
					} else if (usage && !MiniWidgets.canReadUsage(ctx)) {
						// A special access the user switches on in system settings; come back and press again.
						Toast.makeText(ctx, "목록에서 ${ctx.getString(R.string.app_name)}을 찾아 허용한 뒤, 돌아와서 다시 눌러 주세요", Toast.LENGTH_LONG).show()
						try {
							startActivity(android.content.Intent(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS))
						} catch (e: android.content.ActivityNotFoundException) {
							Toast.makeText(ctx, "설정 화면을 열 수 없어요. 시스템 설정 → 앱 → 특수 앱 접근 → 사용 기록 접근에서 허용해 주세요", Toast.LENGTH_LONG).show()
						}
					} else {
						addToHome(kind)
					}
				}
			}
			column.addView(add, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = px(14) })
		}
		return ScrollView(ctx).apply {
			setBackgroundColor(ContextCompat.getColor(ctx, R.color.paper))
			overScrollMode = View.OVER_SCROLL_NEVER
			addView(column)
		}
	}
}
