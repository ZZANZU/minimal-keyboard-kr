package io.github.zzanzu.minimalmemo

import android.content.ContentProvider
import android.content.ContentValues
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.os.Process
import org.json.JSONObject

/**
 * The door the keyboard uses: its 빠른 메모 (emoji key + N) saves into this app and lists from it.
 * Everything goes through [call]; there are no tables to query.
 *
 * Only apps signed with the same key as this one are answered. A permission in the manifest
 * would do the same, but is only granted if this app was installed before the keyboard.
 */
class MemoProvider : ContentProvider() {
	override fun onCreate() = true

	override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
		val context = context ?: return null
		val caller = Binder.getCallingUid()
		if (caller != Process.myUid() && context.packageManager.checkSignatures(caller, Process.myUid()) != PackageManager.SIGNATURE_MATCH) {
			throw SecurityException("Minimal Memo answers only apps signed with its own key")
		}
		val out = Bundle()
		when (method) {
			"load" -> out.putString("json", Memo.listToJson(MemoStore.load(context)))
			"add" -> out.putString("json", MemoStore.add(context, arg ?: return null).toJson().toString())
			"import" -> out.putInt("count", MemoStore.import(context, Memo.listFromJson(arg)))
			"remove" -> MemoStore.remove(context, extras?.getString("text") ?: return null, extras.getLong("at"))
			"update" -> {
				val changed = Memo.fromJson(JSONObject(arg ?: return null))
				out.putBoolean("found", MemoStore.update(context, extras?.getString("text") ?: return null, extras.getLong("at")) { changed })
			}
			else -> return null
		}
		return out
	}

	override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
	override fun getType(uri: Uri): String? = null
	override fun insert(uri: Uri, values: ContentValues?): Uri? = null
	override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
	override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}
