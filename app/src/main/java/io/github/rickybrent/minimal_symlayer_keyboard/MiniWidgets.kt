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
import android.provider.CalendarContract.Instances
import android.widget.RemoteViews
import androidx.core.content.edit

/**
 * Mini widgets: home-screen widgets made of text only. No frames, cards or pictures; each sits in
 * a box as tall as a launcher icon (or several rows of them) whose sides line up with the icons
 * around it. No captions underneath, except the clock's date.
 */
object MiniWidgets {
	class Kind(val provider: Class<out AppWidgetProvider>, val name: String, val about: String)

	val ALL = listOf(
		Kind(ClockWidget::class.java, "시계·날짜", "시각과 날짜. 누르면 시계 앱이 열려요. 길게 눌러 가로로 늘릴 수 있어요."),
		Kind(MemoWidget::class.java, "메모", "아래에 적은 글을 홈 화면에 보여 줘요. 누르면 이 화면이 열려요."),
		Kind(EventsWidget::class.java, "일정", "오늘 남은 일정, 없으면 내일 일정. 누르면 캘린더가 열려요. 길게 눌러 크기를 바꾸면 그 높이에 들어가는 만큼 보여 줘요(한 줄 높이에 3줄, 두 줄 높이에 7줄)."),
		Kind(UsageWidget::class.java, "사용 시간", "오늘 폰을 쓴 시간과 많이 쓴 앱들. 길게 눌러 크기를 바꾸면 그 높이에 들어가는 만큼 보여 줘요(두 줄 높이에 다섯 개). 누르면 다시 세요. 시스템 설정에서 '사용 기록 접근'을 허용해야 해요."),
		Kind(BatteryWidget::class.java, "배터리", "배터리 잔량을 아이콘 한 칸 크기로. 충전 중이면 숫자 위에 번개 표시가 붙어요. 누르면 배터리 설정이 열려요."),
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

	// ---- calendar ----

	fun canReadCalendar(context: Context) =
		context.checkSelfPermission(android.Manifest.permission.READ_CALENDAR) == android.content.pm.PackageManager.PERMISSION_GRANTED

	/** Events from the visible calendars around today and tomorrow; null without the permission. */
	fun events(context: Context, now: Long): List<EventLines.Event>? {
		if (!canReadCalendar(context)) return null
		// Wide enough for all-day events, which are stored on UTC days.
		val uri = Instances.CONTENT_URI.buildUpon().also {
			android.content.ContentUris.appendId(it, now - 2 * DAY)
			android.content.ContentUris.appendId(it, now + 3 * DAY)
		}.build()
		val out = ArrayList<EventLines.Event>()
		try {
			context.contentResolver.query(uri,
				arrayOf(Instances.TITLE, Instances.BEGIN, Instances.END, Instances.ALL_DAY),
				"${Instances.VISIBLE} = 1 AND ${Instances.SELF_ATTENDEE_STATUS} != ${android.provider.CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED}",
				null, null)?.use { c ->
				while (c.moveToNext()) {
					out.add(EventLines.Event(c.getString(0)?.trim().orEmpty().ifEmpty { "(제목 없음)" }, c.getLong(1), c.getLong(2), c.getInt(3) != 0))
				}
			}
		} catch (e: Exception) {
			return null
		}
		return out
	}

	private const val DAY = 86_400_000L

	/** "14:00  영어 수업", with the time in bold. */
	fun eventText(context: Context, line: EventLines.Line): CharSequence {
		val time = when {
			line.time == null -> "종일"
			else -> android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(line.time))
		}
		val label = if (line.tomorrow) "내일 $time" else time
		return android.text.SpannableString("$label  ${line.title}").apply {
			setSpan(android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, label.length, 0)
		}
	}

	/** The rows to show, top to bottom. */
	fun eventRows(context: Context, result: EventLines.Result): List<CharSequence> {
		val rows = ArrayList<CharSequence>()
		if (result.todayIsEmpty) rows.add("오늘 남은 일정이 없어요")
		result.lines.mapTo(rows) { eventText(context, it) }
		if (result.more > 0) rows.add("+ ${result.more}개 더")
		return rows
	}

	private var watchingCalendar = false

	/** Redraw the 일정 widget when the calendar changes (while this process is alive). */
	fun watchCalendar(context: Context) {
		if (watchingCalendar || !canReadCalendar(context)) return
		val app = context.applicationContext
		try {
			app.contentResolver.registerContentObserver(android.provider.CalendarContract.CONTENT_URI, true,
				object : android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
					override fun onChange(selfChange: Boolean) = refresh(app, EventsWidget::class.java)
				})
			watchingCalendar = true
		} catch (e: Exception) {
			// No calendar provider on this device: the widget's timed updates still run.
		}
	}

	// ---- usage ----

	fun canReadUsage(context: Context): Boolean {
		val ops = context.getSystemService(android.app.AppOpsManager::class.java) ?: return false
		return ops.unsafeCheckOpNoThrow(android.app.AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), context.packageName) ==
			android.app.AppOpsManager.MODE_ALLOWED
	}

	/** Today's screen time: the total and the most used apps, most used first. */
	class Usage(val total: Long, val apps: List<Pair<String, Long>>)

	/** Null without usage access. */
	fun usage(context: Context, now: Long, apps: Int): Usage? {
		if (!canReadUsage(context)) return null
		val manager = context.getSystemService(android.app.usage.UsageStatsManager::class.java) ?: return null
		val from = java.time.LocalDate.now().atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
		val events = ArrayList<UsageTally.Event>()
		val query = manager.queryEvents(from, now)
		val e = android.app.usage.UsageEvents.Event()
		while (query.getNextEvent(e)) {
			val type = when (e.eventType) {
				android.app.usage.UsageEvents.Event.ACTIVITY_RESUMED -> UsageTally.Type.RESUMED
				android.app.usage.UsageEvents.Event.ACTIVITY_PAUSED, android.app.usage.UsageEvents.Event.ACTIVITY_STOPPED -> UsageTally.Type.PAUSED
				android.app.usage.UsageEvents.Event.SCREEN_NON_INTERACTIVE -> UsageTally.Type.SCREEN_OFF
				else -> continue
			}
			events.add(UsageTally.Event(e.packageName.orEmpty(), e.className.orEmpty(), e.timeStamp, type))
		}
		// Count apps the user can open; the home screen and system pieces (dialogs, lock screen)
		// are not "using an app".
		val pm = context.packageManager
		val homes = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
			.map { it.activityInfo.packageName }.toSet()
		val names = HashMap<String, String>()
		val perApp = UsageTally.tally(events, from, now).filterKeys { pkg ->
			pkg !in homes && pm.getLaunchIntentForPackage(pkg) != null &&
				AppShortcuts.label(context, pkg)?.also { names[pkg] = it } != null
		}
		return Usage(perApp.values.sum(), perApp.entries.filter { it.value >= 60_000 }
			.sortedByDescending { it.value }.take(apps).map { (names[it.key] ?: it.key) to it.value })
	}

	/**
	 * The inside of the 사용 시간 widget as one picture, laid out like the system's Screen time
	 * widget (title, total, the top three apps) but as plain text: no bubbles, no card, no frame.
	 */
	fun usagePicture(context: Context, usage: Usage?, widthDp: Float = USAGE_WIDTH_DP, heightDp: Float = USAGE_HEIGHT_DP): android.graphics.Bitmap {
		val dp = context.resources.displayMetrics.density
		val w = maxOf(1, (widthDp * dp).toInt())
		val h = maxOf(1, (heightDp * dp).toInt())
		val bitmap = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
		val canvas = android.graphics.Canvas(bitmap)
		val bold = androidx.core.content.res.ResourcesCompat.getFont(context, R.font.kr_bold)
		val medium = androidx.core.content.res.ResourcesCompat.getFont(context, R.font.kr_medium)
		val text = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.BLACK }
		// No frame: the text starts in line with the icons' left edge.
		val left = 2 * dp

		// Title, with a refresh mark in the corner (tapping the widget recounts).
		text.typeface = bold; text.textSize = 13 * dp
		canvas.drawText("사용 시간", left, 24 * dp, text)
		androidx.core.content.ContextCompat.getDrawable(context, R.drawable.ic_refresh)?.let {
			val size = (18 * dp).toInt()
			val x = w - size - (1 * dp).toInt(); val y = (9 * dp).toInt()
			it.setBounds(x, y, x + size, y + size)
			it.draw(canvas)
		}

		if (usage == null) {
			text.typeface = medium; text.textSize = 14 * dp
			for ((i, row) in listOf("사용 기록 접근을", "허용해야 해요.", "눌러서 설정하기").withIndex()) {
				canvas.drawText(row, left, (58 + i * 24) * dp, text)
			}
			return bitmap
		}

		text.typeface = bold; text.textSize = 24 * dp
		canvas.drawText(UsageTally.format(usage.total), left, 53 * dp, text)

		// The most used apps: time in bold, name beside it, in two columns.
		val times = usage.apps.map { UsageTally.format(it.second) }
		text.typeface = bold; text.textSize = 15 * dp
		val nameX = left + (times.maxOfOrNull { text.measureText(it) } ?: 0f) + 10 * dp
		val step = usageRowStep(heightDp)
		for ((i, app) in usage.apps.withIndex()) {
			val y = (USAGE_FIRST_ROW_DP + i * step) * dp
			text.typeface = bold
			canvas.drawText(times[i], left, y, text)
			text.typeface = medium
			val name = android.text.TextUtils.ellipsize(app.first, android.text.TextPaint(text), w - nameX - 2 * dp, android.text.TextUtils.TruncateAt.END)
			canvas.drawText(name, 0, name.length, nameX, y, text)
		}
		// Only where there is room for app rows at all (a one-row widget shows just the total).
		if (usage.apps.isEmpty() && usageRowsFor(heightDp) > 0) {
			text.typeface = medium; text.textSize = 14 * dp
			canvas.drawText("아직 쓴 앱이 없어요", left, 92 * dp, text)
		}
		return bitmap
	}

	/** Two launcher columns between the icons' outer edges, and two rows, on the MP01's grid. */
	const val USAGE_WIDTH_DP = 163f
	const val USAGE_HEIGHT_DP = 160.7f
	private const val USAGE_FIRST_ROW_DP = 79f
	/** The least room a row needs; the actual spacing is [usageRowStep]. */
	private const val USAGE_ROW_DP = 22.5f

	/** One launcher row on the MP01's grid, and where an icon's name sits within it (its baseline). */
	const val LAUNCHER_ROW_DP = 107.4f
	const val ICON_NAME_BASELINE_DP = 76f

	/**
	 * How many app rows go under the total in a widget this tall. The last one may not sit lower
	 * than the names of the icons in the widget's bottom row; otherwise the widget ends closer to
	 * the icons below it than rows of icons are to each other. So: none in one row, five in two.
	 */
	fun usageRowsFor(heightDp: Float): Int {
		val lowest = lowestUsageRow(heightDp)
		return if (lowest < USAGE_FIRST_ROW_DP) 0 else ((lowest - USAGE_FIRST_ROW_DP) / USAGE_ROW_DP).toInt() + 1
	}

	/** The baseline of the icon names in the widget's bottom row, measured from the top of the picture. */
	private fun lowestUsageRow(heightDp: Float): Float =
		(maxOf(1, Math.round(heightDp / LAUNCHER_ROW_DP)) - 1) * LAUNCHER_ROW_DP + ICON_NAME_BASELINE_DP

	/**
	 * Row spacing: the rows that fit are spread so that the last one sits exactly on that
	 * baseline, as if it were the name of an icon in the same row.
	 */
	fun usageRowStep(heightDp: Float): Float {
		val rows = usageRowsFor(heightDp)
		return if (rows < 2) USAGE_ROW_DP else (lowestUsageRow(heightDp) - USAGE_FIRST_ROW_DP) / (rows - 1)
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
		// Reads as a line of text, so it starts at the left like the other text widgets.
		views.setInt(R.id.mini_widget_value, "setGravity", android.view.Gravity.START or android.view.Gravity.CENTER_VERTICAL)
		MiniWidgets.open(context, views, Intent(context, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_OPEN_WIDGETS, true))
		manager.updateAppWidget(ids, views)
	}
}

/**
 * As many lines as the widget's height holds (three in one row, seven in two), spread so that
 * the last sits on the icon names of the widget's bottom row. Redrawn when an event starts or ends (alarm), when the calendar changes (observer in
 * [App]) and every half hour as a fallback.
 */
class EventsWidget : AppWidgetProvider() {
	override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
		val now = System.currentTimeMillis()
		val events = MiniWidgets.events(context, now)
		val zone = java.time.ZoneId.systemDefault()
		val dp = context.resources.displayMetrics.density
		var nextChange = Long.MAX_VALUE
		for (id in ids) {
			// The height the launcher gives this widget (two rows if unknown).
			val height = manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0)
				.takeIf { it > 0 }?.toFloat() ?: 2 * MiniWidgets.LAUNCHER_ROW_DP
			val lines = linesFor(height)
			val views = RemoteViews(context.packageName, R.layout.mini_widget_list)
			for ((i, lineId) in LINE_IDS.withIndex()) {
				views.setViewPadding(lineId, 0, (lineTopPaddingDp(i, height) * dp).toInt(), 0, 0)
			}
			val shown: List<CharSequence> = if (events == null) {
				if (lines >= 2) listOf("캘린더 권한이 필요해요", "눌러서 허용해 주세요") else listOf("캘린더 권한 필요 (눌러서 허용)")
			} else {
				val result = EventLines.build(events, now, zone, lines)
				nextChange = minOf(nextChange, result.nextChange)
				when {
					lines >= 2 -> MiniWidgets.eventRows(context, result)
					// One line: the next event, or that there is none today.
					result.todayIsEmpty -> listOf("오늘 남은 일정이 없어요")
					else -> listOf(MiniWidgets.eventText(context, EventLines.build(events, now, zone, 2).lines.first()))
				}
			}
			for ((i, lineId) in LINE_IDS.withIndex()) {
				views.setViewVisibility(lineId, if (i < shown.size) android.view.View.VISIBLE else android.view.View.GONE)
				if (i < shown.size) views.setTextViewText(lineId, shown[i])
			}
			MiniWidgets.open(context, views, if (events == null) {
				Intent(context, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_OPEN_WIDGETS, true)
			} else {
				Intent(Intent.ACTION_VIEW, android.provider.CalendarContract.CONTENT_URI.buildUpon().appendPath("time").appendPath(now.toString()).build())
			})
			manager.updateAppWidget(id, views)
		}
		if (nextChange != Long.MAX_VALUE) scheduleRedraw(context, nextChange)
	}

	override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: android.os.Bundle) {
		onUpdate(context, manager, intArrayOf(id))
	}

	override fun onDisabled(context: Context) {
		context.getSystemService(android.app.AlarmManager::class.java)?.cancel(redraw(context))
	}

	private fun redraw(context: Context) = PendingIntent.getBroadcast(context, 0,
		Intent(context, EventsWidget::class.java).setAction(ACTION_REDRAW),
		PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

	/** Not a wake-up alarm: if the phone sleeps through it, it fires when the phone next wakes. */
	private fun scheduleRedraw(context: Context, at: Long) {
		context.getSystemService(android.app.AlarmManager::class.java)?.set(android.app.AlarmManager.RTC, at + 1000, redraw(context))
	}

	override fun onReceive(context: Context, intent: Intent) {
		if (intent.action == ACTION_REDRAW) MiniWidgets.refresh(context, EventsWidget::class.java) else super.onReceive(context, intent)
	}

	companion object {
		private const val ACTION_REDRAW = "io.github.rickybrent.minimal_symlayer_keyboard.EVENTS_REDRAW"
		val LINE_IDS = intArrayOf(
			R.id.mini_widget_line1, R.id.mini_widget_line2, R.id.mini_widget_line3, R.id.mini_widget_line4, R.id.mini_widget_line5,
			R.id.mini_widget_line6, R.id.mini_widget_line7, R.id.mini_widget_line8, R.id.mini_widget_line9, R.id.mini_widget_line10)

		/** Baseline of the first line below the top of the widget's box, and the least room a line needs. */
		private const val FIRST_LINE_DP = 17f
		private const val MIN_STEP_DP = 24f
		/** A 16dp line of text: its height, and its baseline below its top (the layout turns off the
		 *  taller line spacing Korean glyphs would otherwise bring, so every line measures the same). */
		private const val TEXT_HEIGHT_DP = 18.75f
		private const val TEXT_BASELINE_DP = 14.9f

		/** Where the last line may sit at the lowest: on the icon names of the widget's bottom row. */
		private fun lowestLine(heightDp: Float): Float =
			(maxOf(1, Math.round(heightDp / MiniWidgets.LAUNCHER_ROW_DP)) - 1) * MiniWidgets.LAUNCHER_ROW_DP +
				MiniWidgets.ICON_NAME_BASELINE_DP

		/** Lines for a widget this tall (as the launcher reports it): three in one row, seven in two. */
		fun linesFor(heightDp: Float): Int =
			(((lowestLine(heightDp) - FIRST_LINE_DP) / MIN_STEP_DP).toInt() + 1).coerceIn(1, LINE_IDS.size)

		/** Top padding of line [index], spreading the lines so that the last one lands on that lowest line. */
		fun lineTopPaddingDp(index: Int, heightDp: Float): Float {
			val lines = linesFor(heightDp)
			val step = if (lines < 2) MIN_STEP_DP else (lowestLine(heightDp) - FIRST_LINE_DP) / (lines - 1)
			return if (index == 0) FIRST_LINE_DP - TEXT_BASELINE_DP else step - TEXT_HEIGHT_DP
		}
	}
}

/**
 * Today's screen time: the total, then as many of the most used apps as the widget's height holds. Redrawn when tapped,
 * when the screen comes on (receiver in [App]) and every half hour.
 */
class UsageWidget : AppWidgetProvider() {
	override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
		val now = System.currentTimeMillis()
		val dp = context.resources.displayMetrics.density
		val side = context.resources.getDimension(R.dimen.mini_widget_side) / dp
		val top = context.resources.getDimension(R.dimen.icon_widget_top) / dp
		for (id in ids) {
			// The size the launcher gives this widget (portrait: narrowest width, tallest height).
			val options = manager.getAppWidgetOptions(id)
			val width = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 0).takeIf { it > 0 }?.let { it - 2 * side } ?: MiniWidgets.USAGE_WIDTH_DP
			val height = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0).takeIf { it > 0 }?.let { it - top } ?: MiniWidgets.USAGE_HEIGHT_DP
			// As many apps as there is room for.
			val usage = MiniWidgets.usage(context, now, MiniWidgets.usageRowsFor(height))
			val views = RemoteViews(context.packageName, R.layout.mini_widget_image)
			views.setImageViewBitmap(R.id.mini_widget_picture, MiniWidgets.usagePicture(context, usage, width, height))
			if (usage == null) {
				MiniWidgets.open(context, views, Intent(context, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_OPEN_WIDGETS, true))
			} else {
				// Tap to recount, as the refresh mark in the corner says.
				views.setOnClickPendingIntent(R.id.mini_widget, PendingIntent.getBroadcast(context, 0,
					Intent(context, UsageWidget::class.java).setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE)
						.putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, manager.getAppWidgetIds(ComponentName(context, UsageWidget::class.java))),
					PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
			}
			manager.updateAppWidget(id, views)
		}
	}

	override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: android.os.Bundle) {
		onUpdate(context, manager, intArrayOf(id))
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
		// Charging: a small bolt above the number.
		views.setTextViewCompoundDrawables(R.id.mini_widget_value, 0, if (battery?.second == true) R.drawable.ic_charging else 0, 0, 0)
		MiniWidgets.open(context, views, Intent(Intent.ACTION_POWER_USAGE_SUMMARY))
		manager.updateAppWidget(ids, views)
	}
}

/**
 * Battery reports and calendar changes only reach listeners registered while the app runs. As the active keyboard this
 * process is nearly always alive, so it listens here; the widget's own half-hourly update covers
 * the rest.
 */
class App : Application() {
	override fun onCreate() {
		super.onCreate()
		// A force stop makes the launcher forget what the placed widgets showed (icons fall back to
		// a bare "앱 고르기"); draw them all again whenever the app comes back.
		MiniWidgets.refresh(this, IconWidget::class.java)
		for (kind in MiniWidgets.ALL) MiniWidgets.refresh(this, kind.provider)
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
		MiniWidgets.watchCalendar(this)
		// Clock or time zone set by hand: "today" may have moved.
		registerReceiver(object : BroadcastReceiver() {
			override fun onReceive(context: Context, intent: Intent) = MiniWidgets.refresh(context, EventsWidget::class.java)
		}, IntentFilter().apply { addAction(Intent.ACTION_TIME_CHANGED); addAction(Intent.ACTION_TIMEZONE_CHANGED) })
		// Screen time is looked at when the phone is picked up: bring it up to date then.
		registerReceiver(object : BroadcastReceiver() {
			override fun onReceive(context: Context, intent: Intent) = MiniWidgets.refresh(context, UsageWidget::class.java)
		}, IntentFilter(Intent.ACTION_SCREEN_ON))
	}
}
