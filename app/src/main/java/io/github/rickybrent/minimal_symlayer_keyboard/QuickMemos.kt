package io.github.rickybrent.minimal_symlayer_keyboard

import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.UserManager
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.recyclerview.widget.RecyclerView
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * One memo. [at] is when it was saved (0 for memos from before times were kept); the place is
 * there only when 메모에 위치 저장 is on and the phone knew where it was.
 */
data class QuickMemo(
	val text: String,
	val at: Long = 0,
	val lat: Double? = null,
	val lng: Double? = null,
	val place: String? = null,
) {
	/** The line under the memo: "12월 30일 21:10 · 사상구 삼락동". Empty when nothing is known. */
	fun details(): String {
		val parts = mutableListOf<String>()
		if (at > 0) {
			val sameYear = Calendar.getInstance().get(Calendar.YEAR) ==
				Calendar.getInstance().apply { timeInMillis = at }.get(Calendar.YEAR)
			parts += SimpleDateFormat(if (sameYear) "M월 d일 HH:mm" else "yyyy년 M월 d일 HH:mm", Locale.KOREAN).format(Date(at))
		}
		if (!place.isNullOrBlank()) parts += place
		else if (lat != null && lng != null) parts += String.format(Locale.US, "%.4f, %.4f", lat, lng)
		return parts.joinToString(" · ")
	}

	/** For the picker's narrow line: "오늘 13:55 · 종로구 세종로" (the city is left out, the day only when it is not today). */
	fun shortDetails(): String {
		val parts = mutableListOf<String>()
		if (at > 0) {
			val now = Calendar.getInstance()
			val then = Calendar.getInstance().apply { timeInMillis = at }
			val pattern = when {
				now.get(Calendar.YEAR) != then.get(Calendar.YEAR) -> "yyyy년 M월 d일 HH:mm"
				now.get(Calendar.DAY_OF_YEAR) != then.get(Calendar.DAY_OF_YEAR) -> "M월 d일 HH:mm"
				else -> "'오늘' HH:mm"
			}
			parts += SimpleDateFormat(pattern, Locale.KOREAN).format(Date(at))
		}
		val name = place?.trim()
		if (!name.isNullOrEmpty()) parts += name.split(" ").let { if (it.size > 2) it.drop(1) else it }.joinToString(" ")
		else if (lat != null && lng != null) parts += String.format(Locale.US, "%.4f, %.4f", lat, lng)
		return parts.joinToString(" · ")
	}
}

/**
 * The Minimal Memo app, when it is installed: the memos then live there, and this keyboard reads
 * and writes them through its provider. Only an app signed with this keyboard's own key counts,
 * so no other app can pose as it and collect what is written.
 */
object MemoApp {
	const val PACKAGE = "io.github.zzanzu.minimalmemo"
	private const val AUTHORITY = "$PACKAGE.memos"
	val URI: Uri = Uri.parse("content://$AUTHORITY")

	fun isInstalled(context: Context): Boolean = try {
		val pm = context.packageManager
		pm.resolveContentProvider(AUTHORITY, 0)?.packageName == PACKAGE &&
			pm.checkSignatures(PACKAGE, context.packageName) == PackageManager.SIGNATURE_MATCH
	} catch (e: Exception) {
		false
	}

	fun launchIntent(context: Context) = context.packageManager.getLaunchIntentForPackage(PACKAGE)
}

/**
 * 빠른 메모 (emoji key + N): short notes typed in the picker, newest first.
 *
 * With the Minimal Memo app installed they are kept in that app (see [MemoApp]); what this
 * keyboard had kept itself is copied over the first time. Without it they stay here, in
 * credential-protected storage, so they are only available once the phone is unlocked.
 */
class QuickMemos(private val context: Context) {
	private val prefs: SharedPreferences?
		get() = ContextCompat.getSystemService(context, UserManager::class.java)
			?.takeIf { it.isUserUnlocked }
			?.let { context.getSharedPreferences("quick_memos", Context.MODE_PRIVATE) }

	/** Ask the memo app; null when it is not installed or did not answer, and the keyboard's own store is used. */
	private fun remote(method: String, arg: String? = null, extras: Bundle? = null): Bundle? {
		if (!MemoApp.isInstalled(context)) return null
		return try {
			handOver()
			context.contentResolver.call(MemoApp.URI, method, arg, extras)
		} catch (e: Exception) {
			null
		}
	}

	/**
	 * Copy the memos kept here into the memo app, once. They are left here too, untouched, as
	 * they were on that day. Runs again after a memo had to be saved here because the app did not answer.
	 */
	private fun handOver() {
		val prefs = prefs ?: return
		if (prefs.getBoolean(KEY_HANDED_OVER, false)) return
		val local = loadLocal()
		if (local.isNotEmpty()) {
			context.contentResolver.call(MemoApp.URI, "import", toJson(local).toString(), null)
				?: throw IllegalStateException("memo app did not take the memos")
		}
		prefs.edit { putBoolean(KEY_HANDED_OVER, true) }
	}

	fun load(): MutableList<QuickMemo> {
		val json = remote("load")?.getString("json") ?: return loadLocal()
		return parse(json)
	}

	private fun loadLocal(): MutableList<QuickMemo> = prefs?.getString(KEY, null)?.let(::parse) ?: mutableListOf()

	private fun parse(json: String): MutableList<QuickMemo> = try {
		val arr = JSONArray(json)
		// Memos saved before times were kept are plain strings.
		MutableList(arr.length()) { i -> arr.optJSONObject(i)?.let(::fromJson) ?: QuickMemo(arr.getString(i)) }
	} catch (e: Exception) {
		mutableListOf()
	}

	private fun fromJson(o: JSONObject) = QuickMemo(
		text = o.getString("t"),
		at = o.optLong("at", 0),
		lat = if (o.has("lat")) o.getDouble("lat") else null,
		lng = if (o.has("lng")) o.getDouble("lng") else null,
		place = if (o.has("place")) o.getString("place") else null,
	)

	private fun toJson(m: QuickMemo) = JSONObject().apply {
		put("t", m.text)
		if (m.at > 0) put("at", m.at)
		if (m.lat != null && m.lng != null) { put("lat", m.lat); put("lng", m.lng) }
		if (m.place != null) put("place", m.place)
	}

	private fun toJson(memos: List<QuickMemo>) = JSONArray().apply { memos.forEach { put(toJson(it)) } }

	private fun saveLocal(memos: List<QuickMemo>) {
		prefs?.edit { putString(KEY, toJson(memos).toString()) }
	}

	fun add(text: String): QuickMemo {
		remote("add", text)?.getString("json")?.let { return fromJson(JSONObject(it)) }
		val memo = QuickMemo(text, System.currentTimeMillis())
		val memos = loadLocal()
		memos.removeAll { it.text == text }
		memos.add(0, memo)
		while (memos.size > MAX) memos.removeAt(memos.lastIndex)
		saveLocal(memos)
		// If the memo app is there but did not answer, it gets this memo with the next hand-over.
		prefs?.edit { putBoolean(KEY_HANDED_OVER, false) }
		return memo
	}

	private fun key(memo: QuickMemo) = Bundle().apply { putString("text", memo.text); putLong("at", memo.at) }

	fun remove(memo: QuickMemo) {
		if (remote("remove", null, key(memo)) != null) return
		saveLocal(loadLocal().also { list -> list.removeAll { it.text == memo.text && it.at == memo.at } })
	}

	/** The place arrives a little after the memo is saved; fill it in if the memo is still there. */
	fun update(memo: QuickMemo, change: (QuickMemo) -> QuickMemo) {
		if (MemoApp.isInstalled(context)) {
			// The memo as the app has it now: an earlier change (the coordinates) must not be lost to a later one (the name).
			val current = load().firstOrNull { it.text == memo.text && it.at == memo.at } ?: return
			if (remote("update", toJson(change(current)).toString(), key(memo)) != null) return
		}
		val memos = loadLocal()
		val i = memos.indexOfFirst { it.text == memo.text && it.at == memo.at }
		if (i < 0) return
		memos[i] = change(memos[i])
		saveLocal(memos)
	}

	companion object {
		private const val KEY = "memos"
		private const val KEY_HANDED_OVER = "handed_over_to_memo_app"
		private const val MAX = 100
	}
}

/** The memo list: tap a memo to type it into the app; "삭제" removes it. */
class QuickMemoAdapter(
	private val memos: QuickMemos,
	private val onSelected: (String) -> Unit,
	private val onChanged: (isEmpty: Boolean) -> Unit,
) : RecyclerView.Adapter<QuickMemoAdapter.Holder>() {
	private var items: List<QuickMemo> = memos.load()

	class Holder(view: View) : RecyclerView.ViewHolder(view) {
		val text: TextView = view.findViewById(R.id.memo_text)
		val details: TextView = view.findViewById(R.id.memo_details)
		val delete: View = view.findViewById(R.id.memo_delete)
	}

	fun refresh() {
		items = memos.load()
		@Suppress("NotifyDataSetChanged") notifyDataSetChanged()
		onChanged(items.isEmpty())
	}

	fun isEmpty() = items.isEmpty()

	override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
		Holder(LayoutInflater.from(parent.context).inflate(R.layout.picker_item_memo, parent, false))

	override fun onBindViewHolder(holder: Holder, position: Int) {
		val memo = items[position]
		holder.text.text = memo.text
		holder.details.text = memo.shortDetails()
		holder.itemView.setOnClickListener { onSelected(memo.text) }
		holder.delete.setOnClickListener {
			memos.remove(memo)
			refresh()
		}
	}

	override fun getItemCount() = items.size
}
