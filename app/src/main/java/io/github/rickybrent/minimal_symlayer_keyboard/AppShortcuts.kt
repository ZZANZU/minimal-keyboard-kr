package io.github.rickybrent.minimal_symlayer_keyboard

import android.content.Context
import android.content.Intent
import android.view.KeyEvent

/** Emoji key + letter opens an app the user picked (settings → 앱 바로 실행). */
object AppShortcuts {
	/** Letters already used for keyboard functions. */
	val RESERVED = mapOf(
		'V' to "클립보드", 'K' to "영타 ↔ 한글", 'O' to "인증번호", 'H' to "자판 보기", 'N' to "빠른 메모",
		'M' to "메뉴 키", 'Q' to "Tab",
	)

	/** What the letter opens when nothing is assigned. */
	val DEFAULTS = mapOf(
		'E' to "이메일 앱", 'S' to "문자 앱", 'C' to "연락처", 'B' to "브라우저",
		'L' to "일정", 'P' to "음악 앱", 'I' to "설정", 'A' to "어시스턴트",
	)

	val ASSIGNABLE: List<Char> = ('A'..'Z').filter { it !in RESERVED }

	fun prefKey(letter: Char) = "app_shortcut_$letter"

	fun letterFor(keyCode: Int): Char? =
		if (keyCode in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z) 'A' + (keyCode - KeyEvent.KEYCODE_A) else null

	data class App(val packageName: String, val label: String)

	/** Apps that show up in the launcher, sorted by name. */
	fun launchableApps(context: Context): List<App> {
		val pm = context.packageManager
		val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
		return pm.queryIntentActivities(intent, 0)
			.map { App(it.activityInfo.packageName, it.loadLabel(pm).toString()) }
			.filter { it.packageName != context.packageName }
			.distinctBy { it.packageName }
			.sortedWith(compareBy(java.text.Collator.getInstance(java.util.Locale.KOREAN)) { it.label })
	}

	fun label(context: Context, packageName: String): String? = try {
		val pm = context.packageManager
		pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
	} catch (e: Exception) {
		null
	}

	/** Start the app; false if it is gone (uninstalled). */
	fun launch(context: Context, packageName: String): Boolean {
		val intent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
		intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
		return try {
			context.startActivity(intent); true
		} catch (e: Exception) {
			false
		}
	}
}
