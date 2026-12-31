package io.github.zzanzu.minimalmemo

import android.content.Context
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * One memo. [at] is when it was written (0 for memos from before times were kept); the place is
 * there only when 메모에 위치 저장 was on and the phone knew where it was.
 * The JSON form is the one the keyboard has always stored, so memos move between the two as they are.
 */
data class Memo(
	val text: String,
	val at: Long = 0,
	val lat: Double? = null,
	val lng: Double? = null,
	val place: String? = null,
) {
	val hasPlace get() = lat != null && lng != null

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

	fun toJson() = JSONObject().apply {
		put("t", text)
		if (at > 0) put("at", at)
		if (lat != null && lng != null) { put("lat", lat); put("lng", lng) }
		if (place != null) put("place", place)
	}

	companion object {
		fun fromJson(o: JSONObject) = Memo(
			text = o.getString("t"),
			at = o.optLong("at", 0),
			lat = if (o.has("lat")) o.getDouble("lat") else null,
			lng = if (o.has("lng")) o.getDouble("lng") else null,
			place = if (o.has("place")) o.getString("place") else null,
		)

		fun listFromJson(json: String?): MutableList<Memo> {
			if (json == null) return mutableListOf()
			return try {
				val arr = JSONArray(json)
				// The keyboard's oldest memos are plain strings.
				MutableList(arr.length()) { i -> arr.optJSONObject(i)?.let(::fromJson) ?: Memo(arr.getString(i)) }
			} catch (e: Exception) {
				mutableListOf()
			}
		}

		fun listToJson(memos: List<Memo>): String = JSONArray().apply { memos.forEach { put(it.toJson()) } }.toString()
	}
}

/**
 * All memos, newest first, kept on the phone. Every memo is kept: nothing is dropped for being old.
 * Used from the screens and, for the keyboard, from [MemoProvider]'s threads, so every call is locked.
 */
object MemoStore {
	private const val KEY = "memos"
	private val listeners = mutableSetOf<() -> Unit>()

	private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("memos", Context.MODE_PRIVATE)

	@Synchronized
	fun load(context: Context): MutableList<Memo> = Memo.listFromJson(prefs(context).getString(KEY, null))

	private fun save(context: Context, memos: List<Memo>) {
		// Written before returning: a memo the keyboard was told is saved must survive this process.
		prefs(context).edit(commit = true) { putString(KEY, Memo.listToJson(memos)) }
		val main = android.os.Handler(android.os.Looper.getMainLooper())
		main.post { listeners.toList().forEach { it() } }
	}

	@Synchronized
	fun add(context: Context, text: String): Memo {
		val memo = Memo(text, System.currentTimeMillis())
		save(context, load(context).apply { add(0, memo) })
		Obsidian.put(context, null, memo)
		return memo
	}

	/** Memos brought over from the keyboard, with their times and places. Ones already here are skipped. */
	@Synchronized
	fun import(context: Context, incoming: List<Memo>): Int {
		val memos = load(context)
		val fresh = incoming.filter { new -> memos.none { it.text == new.text && it.at == new.at } }
		if (fresh.isEmpty()) return 0
		memos += fresh
		memos.sortByDescending { it.at }
		save(context, memos)
		return fresh.size
	}

	@Synchronized
	fun remove(context: Context, text: String, at: Long) {
		val memos = load(context)
		if (memos.removeAll { it.text == text && it.at == at }) save(context, memos)
	}

	/** Change the memo that has this text and time, if it is still there. */
	@Synchronized
	fun update(context: Context, text: String, at: Long, change: (Memo) -> Memo): Boolean {
		val memos = load(context)
		val i = memos.indexOfFirst { it.text == text && it.at == at }
		if (i < 0) return false
		val old = memos[i]
		memos[i] = change(old)
		save(context, memos)
		Obsidian.put(context, old, memos[i])
		return true
	}

	/** Called on the main thread after any change, including ones made from the keyboard. */
	fun addListener(listener: () -> Unit) { synchronized(listeners) { listeners += listener } }
	fun removeListener(listener: () -> Unit) { synchronized(listeners) { listeners -= listener } }
}
