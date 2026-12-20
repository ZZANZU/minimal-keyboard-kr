package io.github.rickybrent.minimal_symlayer_keyboard

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.RemoteViews
import androidx.core.content.edit
import java.io.File

/**
 * A 1x1 home-screen widget that passes for a launcher icon: a line drawing of another app's icon
 * with its name underneath, opening that app when tapped. See [IconTheme].
 */
class IconWidget : AppWidgetProvider() {

	override fun onReceive(context: Context, intent: Intent) {
		if (intent.action == ACTION_PLACED) {
			// The launcher accepted our "add to home screen" request and tells us the new widget's id.
			val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
			val pkg = intent.getStringExtra(EXTRA_PACKAGE)
			val style = intent.getStringExtra(EXTRA_STYLE)?.let { runCatching { IconTheme.Style.valueOf(it) }.getOrNull() }
			if (id != AppWidgetManager.INVALID_APPWIDGET_ID && pkg != null && style != null) {
				assign(context, id, pkg, intent.getStringExtra(EXTRA_LABEL) ?: pkg, style)
			}
			return
		}
		super.onReceive(context, intent)
	}

	override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
		redrawIfOutdated(context, ids)
		for (id in ids) show(context, manager, id)
	}

	override fun onDeleted(context: Context, ids: IntArray) {
		prefs(context).edit { for (id in ids) remove(key(id)) }
		for (id in ids) pictureFile(context, id).delete()
	}

	enum class Result { ASKED, FILLED, RESTYLED, UNSUPPORTED }

	companion object {
		private const val ACTION_PLACED = "io.github.rickybrent.minimal_symlayer_keyboard.ICON_WIDGET_PLACED"
		private const val EXTRA_PACKAGE = "package"
		private const val EXTRA_LABEL = "label"
		private const val EXTRA_STYLE = "style"

		private fun key(id: Int) = "icon_widget_$id"

		/** Bump when the drawing changes (line thickness etc.) so widgets already placed get redrawn. */
		private const val DRAWING_VERSION = 2
		private const val KEY_DRAWING_VERSION = "drawing_version"

		private fun redrawIfOutdated(context: Context, ids: IntArray) {
			val prefs = prefs(context)
			if (prefs.getInt(KEY_DRAWING_VERSION, 1) == DRAWING_VERSION) return
			for (id in ids) {
				val saved = prefs.getString(key(id), null)?.split("\n") ?: continue
				if (saved.size < 2) continue
				val style = saved.getOrNull(2)?.let { runCatching { IconTheme.Style.valueOf(it) }.getOrNull() } ?: IconTheme.Style.LINES
				runCatching { assign(context, id, saved[0], saved[1], style) }
			}
			prefs.edit { putInt(KEY_DRAWING_VERSION, DRAWING_VERSION) }
		}

		private fun storage(context: Context) = context.createDeviceProtectedStorageContext()

		private fun prefs(context: Context) =
			storage(context).getSharedPreferences("icon_widgets", Context.MODE_PRIVATE)

		private fun pictureFile(context: Context, id: Int) = File(storage(context).filesDir, "icon_widget_$id.png")

		private fun provider(context: Context) = ComponentName(context, IconWidget::class.java)

		/**
		 * Put the app's drawing on the home screen: into a widget the user already placed but
		 * hasn't filled, or else by asking the launcher to add a new one.
		 */
		fun place(context: Context, packageName: String, label: String, style: IconTheme.Style): Result {
			val manager = AppWidgetManager.getInstance(context)
			// Already on the home screen: redraw it in the chosen style instead of adding a second one.
			val placed = manager.getAppWidgetIds(provider(context))
				.filter { prefs(context).getString(key(it), null)?.startsWith("$packageName\n") == true }
			if (placed.isNotEmpty()) {
				for (id in placed) assign(context, id, packageName, label, style)
				return Result.RESTYLED
			}
			val empty = manager.getAppWidgetIds(provider(context)).firstOrNull { !prefs(context).contains(key(it)) }
			if (empty != null) {
				assign(context, empty, packageName, label, style)
				return Result.FILLED
			}
			if (!manager.isRequestPinAppWidgetSupported) return Result.UNSUPPORTED
			val onPlaced = Intent(context, IconWidget::class.java)
				.setAction(ACTION_PLACED)
				.setData(Uri.parse("iconwidget://$packageName/${style.name}"))
				.putExtra(EXTRA_PACKAGE, packageName)
				.putExtra(EXTRA_LABEL, label)
				.putExtra(EXTRA_STYLE, style.name)
			// Mutable: the launcher adds the widget id to it.
			val callback = PendingIntent.getBroadcast(context, 0, onPlaced,
				PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
			// Show the drawing itself in the launcher's "add to home screen" sheet.
			val preview = RemoteViews(context.packageName, R.layout.icon_widget).apply {
				setImageViewBitmap(R.id.icon_widget_image, picture(context, packageName, label, style))
				setTextViewText(R.id.icon_widget_label, label)
			}
			val extras = android.os.Bundle().apply { putParcelable(AppWidgetManager.EXTRA_APPWIDGET_PREVIEW, preview) }
			return if (manager.requestPinAppWidget(provider(context), extras, callback)) Result.ASKED else Result.UNSUPPORTED
		}

		/** Drawn at twice the shown size so the launcher's scaling stays smooth. */
		private fun picture(context: Context, packageName: String, label: String, style: IconTheme.Style): Bitmap {
			val size = context.resources.getDimensionPixelSize(R.dimen.icon_widget_icon)
			return IconTheme.framed(IconTheme.draw(context, packageName, label, style), size * 2)
		}

		private fun assign(context: Context, id: Int, packageName: String, label: String, style: IconTheme.Style) {
			val picture = picture(context, packageName, label, style)
			pictureFile(context, id).outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
			prefs(context).edit { putString(key(id), "$packageName\n$label\n${style.name}") }
			show(context, AppWidgetManager.getInstance(context), id)
		}

		private fun show(context: Context, manager: AppWidgetManager, id: Int) {
			val views = RemoteViews(context.packageName, R.layout.icon_widget)
			val saved = prefs(context).getString(key(id), null)?.split("\n")
			val picture = pictureFile(context, id).takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }
			var open: Intent? = null
			if (saved != null && saved.size >= 2 && picture != null) {
				views.setImageViewBitmap(R.id.icon_widget_image, picture)
				// Follow the app's current name (it can change with updates or language).
				views.setTextViewText(R.id.icon_widget_label, AppShortcuts.label(context, saved[0]) ?: saved[1])
				open = context.packageManager.getLaunchIntentForPackage(saved[0])
			} else {
				views.setImageViewBitmap(R.id.icon_widget_image, picture(context, "", "+", IconTheme.Style.LETTER))
				views.setTextViewText(R.id.icon_widget_label, "앱 고르기")
			}
			// Empty widget, or the app was removed: open the picker instead.
			val intent = open ?: Intent(context, SettingsActivity::class.java).putExtra(SettingsActivity.EXTRA_OPEN_ICONS, true)
			intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
			views.setOnClickPendingIntent(R.id.icon_widget,
				PendingIntent.getActivity(context, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
			manager.updateAppWidget(id, views)
		}
	}
}
