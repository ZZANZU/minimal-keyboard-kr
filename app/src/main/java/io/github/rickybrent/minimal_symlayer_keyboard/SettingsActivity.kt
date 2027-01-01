package io.github.rickybrent.minimal_symlayer_keyboard

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.graphics.drawable.DrawableCompat
import androidx.core.net.toUri
import androidx.preference.Preference
import androidx.preference.PreferenceDataStore
import androidx.preference.PreferenceFragmentCompat

/**
 * The app's screens: bottom tabs for the main areas (keyboard settings, icons, how to use the
 * keyboard), and under the keyboard tab one screen per topic.
 * The header stays fixed and the title follows the screen; Back goes up one level, then to the
 * first tab, then out.
 */
class SettingsActivity : AppCompatActivity(), PreferenceFragmentCompat.OnPreferenceStartFragmentCallback {

	private lateinit var toolbar: Toolbar

	/** The main areas. More can be added here as the app grows beyond the keyboard. */
	private enum class Tab(val label: String, val title: String?, val icon: Int, val create: () -> androidx.fragment.app.Fragment) {
		KEYBOARD("키보드", null, R.drawable.ic_tab_keyboard, { HomeFragment() }),
		ICONS("아이콘", "아이콘 바꾸기", R.drawable.ic_tab_icons, { IconThemeFragment() }),
		WIDGETS("위젯", "미니멀 위젯", R.drawable.ic_tab_widgets, { WidgetsFragment() }),
		TOOLS("도구", "도구", R.drawable.ic_tab_tools, { ToolsFragment() }),
	}

	private var tab = Tab.KEYBOARD
	private val tabViews = HashMap<Tab, android.view.View>()

	// Back on another tab's first screen returns to the keyboard tab before leaving the app.
	private val backToFirstTab = object : androidx.activity.OnBackPressedCallback(false) {
		override fun handleOnBackPressed() = selectTab(Tab.KEYBOARD)
	}

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		setContentView(R.layout.settings_activity)
		toolbar = findViewById(R.id.toolbar)
		setSupportActionBar(toolbar)
		supportActionBar?.setDisplayShowTitleEnabled(false)
		toolbar.setNavigationOnClickListener { onBackPressedDispatcher.onBackPressed() }

		buildTabs()
		onBackPressedDispatcher.addCallback(this, backToFirstTab)
		if (savedInstanceState == null) {
			selectTab(requestedTab(intent) ?: Tab.KEYBOARD)
		} else {
			tab = Tab.values()[savedInstanceState.getInt(STATE_TAB, 0)]
		}
		supportFragmentManager.addOnBackStackChangedListener { updateHeader() }
		updateHeader()
		if (savedInstanceState == null) dictationRequest(intent)
	}

	// 말하기 in the keyboard's memo picker: a keyboard can neither ask for a permission nor show a
	// dialog, so it opens this screen to do it.
	private val microphonePermission = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { granted ->
		android.widget.Toast.makeText(this, if (granted) "이제 메모 칸에서 마이크 그림을 누르고 말해 보세요" else "마이크 권한이 없어서 받아쓸 수 없어요", android.widget.Toast.LENGTH_LONG).show()
		if (granted) finish() // back to where the memo was being written
	}

	private fun dictationRequest(intent: Intent) {
		if (intent.hasExtra(EXTRA_ASK_MICROPHONE)) {
			intent.removeExtra(EXTRA_ASK_MICROPHONE)
			microphonePermission.launch(android.Manifest.permission.RECORD_AUDIO)
		}
		val problem = intent.getStringExtra(EXTRA_DICTATION_PROBLEM) ?: return
		intent.removeExtra(EXTRA_DICTATION_PROBLEM)
		val download = problem == io.github.zzanzu.speech.Dictation.Problem.KOREAN_NOT_DOWNLOADED.name
		val message = when (problem) {
			io.github.zzanzu.speech.Dictation.Problem.NO_KOREAN.name -> "이 폰의 받아쓰기는 한국어를 폰 안에서 알아듣지 못해요.\n\n목소리가 폰 밖으로 나가지 않도록, 인터넷으로 받아쓰는 방식은 쓰지 않아요."
			io.github.zzanzu.speech.Dictation.Problem.KOREAN_NOT_DOWNLOADED.name -> "폰 안에서 한국어를 받아쓰려면 한국어 음성 인식 자료를 한 번 내려받아야 해요.\n\n내려받은 뒤에는 인터넷 없이, 목소리를 폰 밖으로 보내지 않고 받아써요."
			else -> "이 폰에는 폰 안에서 말을 받아쓰는 기능이 없어요.\n\n목소리가 폰 밖으로 나가지 않도록, 인터넷으로 받아쓰는 방식은 쓰지 않아요."
		}
		val dialog = AlertDialog.Builder(this, R.style.AlertDialogTheme).setTitle("말하기").setMessage(message).setNegativeButton("닫기", null)
		if (download) dialog.setPositiveButton("내려받기") { _, _ ->
			val app = applicationContext
			android.widget.Toast.makeText(app, "한국어 음성 인식 자료를 받고 있어요", android.widget.Toast.LENGTH_LONG).show()
			var told = -1
			io.github.zzanzu.speech.Dictation(app).downloadKorean { percent ->
				when {
					percent == 100 -> android.widget.Toast.makeText(app, "다 받았어요. 메모 칸에서 마이크 그림을 눌러 보세요", android.widget.Toast.LENGTH_LONG).show()
					percent < 0 -> android.widget.Toast.makeText(app, "받지 못했어요. 인터넷 연결을 확인하고 다시 해 보세요", android.widget.Toast.LENGTH_LONG).show()
					// Now and then, so a long download does not look stuck.
					percent >= told + 25 -> { told = percent; android.widget.Toast.makeText(app, "받는 중 $percent%", android.widget.Toast.LENGTH_SHORT).show() }
				}
			}
		}
		dialog.show()
	}

	override fun onNewIntent(intent: Intent) {
		super.onNewIntent(intent)
		dictationRequest(intent)
		requestedTab(intent)?.let { if (it != tab) selectTab(it) }
	}

	/** A home-screen widget was tapped (an empty icon, the memo): the tab it wants opened. */
	private fun requestedTab(intent: Intent): Tab? = when {
		intent.getBooleanExtra(EXTRA_OPEN_ICONS, false) -> Tab.ICONS
		intent.getBooleanExtra(EXTRA_OPEN_WIDGETS, false) -> Tab.WIDGETS
		else -> null
	}

	override fun onSaveInstanceState(outState: Bundle) {
		super.onSaveInstanceState(outState)
		outState.putInt(STATE_TAB, tab.ordinal)
	}

	private fun buildTabs() {
		val bar = findViewById<android.widget.LinearLayout>(R.id.bottom_nav)
		val dp = resources.displayMetrics.density
		val tint = ContextCompat.getColorStateList(this, R.color.eink_tab_text)
		for (t in Tab.values()) {
			val item = android.widget.LinearLayout(this).apply {
				orientation = android.widget.LinearLayout.HORIZONTAL
				gravity = android.view.Gravity.CENTER
				setBackgroundResource(R.drawable.eink_tab)
				minimumHeight = (48 * dp).toInt()
				contentDescription = t.label
				setOnClickListener { selectTab(t) }
			}
			item.addView(android.widget.ImageView(this).apply {
				setImageResource(t.icon)
				imageTintList = tint
				isDuplicateParentStateEnabled = true
			}, android.widget.LinearLayout.LayoutParams((24 * dp).toInt(), (24 * dp).toInt()))
			item.addView(EinkBoldText(this).apply {
				text = t.label
				setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 16f)
				setTextColor(tint)
				isDuplicateParentStateEnabled = true
				setPadding((6 * dp).toInt(), 0, 0, 0)
			})
			bar.addView(item, android.widget.LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
				marginStart = (3 * dp).toInt(); marginEnd = (3 * dp).toInt()
			})
			tabViews[t] = item
		}
	}

	/** Show a tab's first screen, dropping whatever was open on top. */
	private fun selectTab(target: Tab) {
		tab = target
		supportFragmentManager.popBackStackImmediate(null, androidx.fragment.app.FragmentManager.POP_BACK_STACK_INCLUSIVE)
		val fragment = target.create()
		target.title?.let { fragment.arguments = Bundle().apply { putString(ARG_TITLE, it) } }
		supportFragmentManager.beginTransaction()
			.replace(R.id.settings, fragment)
			.commitNow()
		updateHeader()
	}

	/** Title of the current screen, and a back arrow on every screen but home. */
	private fun updateHeader() {
		for ((t, view) in tabViews) view.isSelected = t == tab
		backToFirstTab.isEnabled = supportFragmentManager.backStackEntryCount == 0 && tab != Tab.KEYBOARD
		val fragment = supportFragmentManager.findFragmentById(R.id.settings)
		findViewById<android.widget.TextView>(R.id.toolbar_title).text =
			fragment?.arguments?.getString(ARG_TITLE) ?: getString(R.string.app_name)
		if (supportFragmentManager.backStackEntryCount > 0) {
			val back = ContextCompat.getDrawable(this, R.drawable.ic_menu_back)?.mutate()
			back?.let { DrawableCompat.setTint(it, ContextCompat.getColor(this, R.color.ink)) }
			toolbar.navigationIcon = back
			toolbar.navigationContentDescription = "뒤로"
		} else {
			toolbar.navigationIcon = null
		}
	}

	override fun onWindowFocusChanged(hasFocus: Boolean) {
		super.onWindowFocusChanged(hasFocus)
		// Coming back from the system keyboard picker doesn't resume the activity, only refocuses it.
		if (hasFocus) (supportFragmentManager.findFragmentById(R.id.settings) as? HomeFragment)?.refreshStatus()
	}

	override fun onSupportNavigateUp(): Boolean {
		if (supportFragmentManager.popBackStackImmediate()) return true
		return super.onSupportNavigateUp()
	}

	override fun onPreferenceStartFragment(caller: PreferenceFragmentCompat, pref: Preference): Boolean {
		val args = pref.extras
		args.putString(ARG_TITLE, pref.title?.toString())
		val fragment = supportFragmentManager.fragmentFactory.instantiate(classLoader, pref.fragment!!)
		fragment.arguments = args
		supportFragmentManager.beginTransaction()
			.replace(R.id.settings, fragment)
			.addToBackStack(null)
			.commit()
		return true
	}

	companion object {
		const val ARG_TITLE = "title"
		const val EXTRA_OPEN_ICONS = "open_icons"
		const val EXTRA_OPEN_WIDGETS = "open_widgets"
		const val EXTRA_ASK_MICROPHONE = "ask_microphone"
		const val EXTRA_DICTATION_PROBLEM = "dictation_problem"
		private const val STATE_TAB = "tab"
	}

	class AboutFragment : PreferenceFragmentCompat() {
		data class LicenseInfo(
			val componentName: String,
			val licenseName: String,
			val upstream: Uri,
			val resourceId: Int
		)

		override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
			setPreferencesFromResource(R.xml.preferences_about, rootKey)

			try {
				val version = requireActivity().packageManager.getPackageInfo(
					requireActivity().packageName,
					0
				).versionName
				findPreference<Preference>("about_version")?.summary = "버전 $version"
			} catch (e: Exception) {
				findPreference<Preference>("about_version")?.summary = "버전 정보 없음"
			}

			findPreference<Preference>("about_main_license")?.setOnPreferenceClickListener {
				showLicenseTextDialog("앱 라이선스", R.raw.license_gpl)
				true
			}

			findPreference<Preference>("about_third_party")?.setOnPreferenceClickListener {
				showThirdPartyLicenseList()
				true
			}

			findPreference<Preference>("about_github")?.setOnPreferenceClickListener {
				startActivity(Intent(Intent.ACTION_VIEW, "https://github.com/ZZANZU/minimal-keyboard-kr".toUri()))
				true
			}
			setupDonateRow()
			findPreference<Preference>("about_upstream")?.setOnPreferenceClickListener {
				startActivity(Intent(Intent.ACTION_VIEW, "https://github.com/rickybrent/minimal-symlayer-keyboard".toUri()))
				true
			}
		}

		private fun showThirdPartyLicenseList() {
			val licenses = listOf(
				LicenseInfo(
					"all_emojis.txt",
					"Unicode License",
					"https://github.com/Mange/emoji-data".toUri(),
					R.raw.license_unicode
				),
				LicenseInfo(
					"emoji_ko.txt (이모지 한국어 이름·키워드, Unicode CLDR)",
					"Unicode License",
					"https://github.com/unicode-org/cldr-json".toUri(),
					R.raw.license_unicode
				),
				LicenseInfo(
					"Noto Sans KR (Bold, Medium 일부 글자)",
					"SIL Open Font License 1.1",
					"https://fonts.google.com/noto/specimen/Noto+Sans+KR".toUri(),
					R.raw.license_ofl
				),
				LicenseInfo(
					"Material Symbols Icons",
					"Apache License v2.0",
					"https://fonts.google.com/icons".toUri(),
					R.raw.license_apache2
				)
				// Add other licenses here, for example:
				// LicenseInfo("Custom Font Name", "SIL Open Font License", R.raw.license_sil_ofl)
			)

			val licenseDisplayNames =
				licenses.map { "${it.componentName} - ${it.licenseName}" }.toTypedArray()

			AlertDialog.Builder(requireContext(), R.style.AlertDialogTheme)
				.setTitle("오픈소스 라이선스")
				.setItems(licenseDisplayNames) { _, which ->
					val selectedLicense = licenses[which]
					showLicenseTextDialog(selectedLicense.componentName, selectedLicense.resourceId)
				}
				.setPositiveButton(android.R.string.ok, null)
				.show()
		}

		private fun showLicenseTextDialog(title: String, resourceId: Int) {
			val licenseText = try {
				resources.openRawResource(resourceId).bufferedReader().use { it.readText() }
			} catch (e: Exception) {
				"라이선스를 불러오지 못했어요."
			}

			AlertDialog.Builder(requireContext(), R.style.AlertDialogTheme)
				.setTitle(title)
				.setMessage(licenseText)
				.setPositiveButton(android.R.string.ok, null)
				.show()
		}
	}
}

class DeviceProtectedPreferenceDataStore(context: Context) : PreferenceDataStore() {
	private val sharedPreferences by lazy {
		val storageContext = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
			context.createDeviceProtectedStorageContext()
		} else {
			context
		}
		storageContext.getSharedPreferences(
			"${context.packageName}_preferences",
			Context.MODE_PRIVATE
		)
	}

	override fun putString(key: String?, value: String?) {
		sharedPreferences.edit { putString(key, value) }
	}

	override fun getString(key: String?, defValue: String?): String? {
		return sharedPreferences.getString(key, defValue)
	}

	override fun putBoolean(key: String?, value: Boolean) {
		sharedPreferences.edit { putBoolean(key, value) }
	}

	override fun getBoolean(key: String?, defValue: Boolean): Boolean {
		return sharedPreferences.getBoolean(key, defValue)
	}

	override fun putInt(key: String?, value: Int) {
		sharedPreferences.edit { putInt(key, value) }
	}

	override fun getInt(key: String?, defValue: Int): Int {
		return sharedPreferences.getInt(key, defValue)
	}
}