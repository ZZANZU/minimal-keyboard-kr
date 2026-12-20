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
		USAGE("사용법", "키보드 사용법", R.drawable.ic_tab_usage, { UsageFragment() }),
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
	}

	override fun onNewIntent(intent: Intent) {
		super.onNewIntent(intent)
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