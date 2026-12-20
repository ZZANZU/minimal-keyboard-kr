package io.github.rickybrent.minimal_symlayer_keyboard

import android.app.Application
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.provider.AlarmClock
import android.widget.RemoteViews
import androidx.core.content.edit

/**
 * Mini widgets: home-screen widgets made of text and lines only, each a "wide icon": a frame as
 * tall as a launcher icon, lined up with the icons around it, with a caption where an icon has
 * its name.
 */
object MiniWidgets {
	class Kind(val provider: Class<out AppWidgetProvider>, val name: String, val about: String)

	val ALL = listOf(
		Kind(ClockWidget::class.java, "시계·날짜", "시각과 날짜. 누르면 시계 앱이 열려요. 길게 눌러 가로로 늘릴 수 있어요."),
		Kind(MemoWidget::class.java, "메모", "아래에 적은 글을 홈 화면에 보여 줘요. 누르면 이 화면이 열려요."),
		Kind(BatteryWidget::class.java, "배터리", "배터리 잔량을 아이콘 한 칸 크기로. 누르면 배터리 설정이 열려요."),
	)

	private const val KEY_MEMO = "memo"
	const val MEMO_PLACEHOLDER = "여기에 보일 메모를 앱에서 적어요"

	private fun prefs(context: Context) = context.createDeviceProtectedStorageContext()
		.getSharedPreferences("mini_widgets", Context.MODE_PRIVATE)

	fun memo(context: Context): String = prefs(context).getString(KEY_MEMO, "") ?: ""

	fun setMemo(context: Context, text: String) {
		prefs(context).edit { putString(KEY_MEMO, text) }
		refresh(context, MemoWidget::class.java)
	}

	/** Ask the launcher to put the widget on the home screen; false if it can't be asked. */
	fun place(context: Context, kind: Kind): Boolean {
		val manager = AppWidgetManager.getInstance(context)
		if (!manager.isRequestPinAppWidgetSupported) return false
		return manager.requestPinAppWidget(ComponentName(context, kind.provider), null, null)
	}

	/** Redraw every placed widget of one kind. */
	fun refresh(context: Context, provider: Class<out AppWidgetProvider>) {
		val manager = AppWidgetManager.getInstance(context)
		val ids = manager.getAppWidgetIds(ComponentName(context, provider))
		if (ids.isEmpty()) return
		context.sendBroadcast(Intent(context, provider)
			.setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE)
			.putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids))
	}

	/** The date under the clock, in the phone's language: "12월 20일 일요일" or "Sun, Dec 20". */
	fun dateFormat(context: Context): String =
		if (context.resources.configuration.locales[0].language == "ko") "M월 d일 EEEE" else "EEE, MMM d"

	fun open(context: Context, views: RemoteViews, intent: Intent) {
		intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
		views.setOnClickPendingIntent(R.id.mini_widget,
			PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
	}

	/** Level 0..100 and whether it is charging, from the system's last battery report. */
	fun battery(context: Context): Pair<Int, Boolean>? {
		val status = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ?: return null
		val level = status.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
		val scale = status.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
		if (level < 0 || scale <= 0) return null
		val state = status.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
		return (level * 100 / scale) to (state == BatteryManager.BATTERY_STATUS_CHARGING || state == BatteryManager.BATTERY_STATUS_FULL)
	}
}

/** The clocks tick by themselves (TextClock), so this never needs a timed update. */
class ClockWidget : AppWidgetProvider() {
	override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
		val views = RemoteViews(context.packageName, R.layout.mini_widget_clock)
		views.setCharSequence(R.id.mini_widget_caption, "setFormat12Hour", MiniWidgets.dateFormat(context))
		views.setCharSequence(R.id.mini_widget_caption, "setFormat24Hour", MiniWidgets.dateFormat(context))
		MiniWidgets.open(context, views, Intent(AlarmClock.ACTION_SHOW_ALARMS))
		manager.updateAppWidget(ids, views)
	}
}

class MemoWidget : AppWidgetProvider() {
	override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
		val views = RemoteViews(context.packageName, R.layout.mini_widget_text)
		views.setTextViewText(R.id.mini_widget_value, MiniWidgets.memo(context).trim().ifEmpty { MiniWidgets.MEMO_PLACEHOLDER })
		views.setTextViewText(R.id.mini_widget_caption, "메모")
		MiniWidgets.open(context, views, Intent(context, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_OPEN_WIDGETS, true))
		manager.updateAppWidget(ids, views)
	}
}

class BatteryWidget : AppWidgetProvider() {
	override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
		val views = RemoteViews(context.packageName, R.layout.mini_widget_text)
		val battery = MiniWidgets.battery(context)
		views.setTextViewText(R.id.mini_widget_value, battery?.let { "${it.first}%" } ?: "–")
		// One icon wide: "100%" has to fit on one line.
		views.setTextViewTextSize(R.id.mini_widget_value, android.util.TypedValue.COMPLEX_UNIT_DIP, 15f)
		views.setInt(R.id.mini_widget_value, "setMaxLines", 1)
		views.setTextViewText(R.id.mini_widget_caption, if (battery?.second == true) "충전 중" else "배터리")
		MiniWidgets.open(context, views, Intent(Intent.ACTION_POWER_USAGE_SUMMARY))
		manager.updateAppWidget(ids, views)
	}
}

/**
 * Battery reports only reach receivers registered while the app runs. As the active keyboard this
 * process is nearly always alive, so it listens here; the widget's own half-hourly update covers
 * the rest.
 */
class App : Application() {
	override fun onCreate() {
		super.onCreate()
		var shown: Pair<Int, Boolean>? = null
		registerReceiver(object : BroadcastReceiver() {
			override fun onReceive(context: Context, intent: Intent) {
				val now = MiniWidgets.battery(context)
				if (now != shown) {
					shown = now
					MiniWidgets.refresh(context, BatteryWidget::class.java)
				}
			}
		}, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
	}
}
