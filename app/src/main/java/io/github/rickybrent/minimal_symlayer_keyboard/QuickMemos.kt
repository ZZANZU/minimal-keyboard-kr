package io.github.rickybrent.minimal_symlayer_keyboard

import android.content.Context
import android.content.SharedPreferences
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
}

/**
 * 빠른 메모 (emoji key + N): short notes typed in the picker, kept on the phone, newest first.
 * Stored in credential-protected storage, so they are only available once the phone is unlocked.
 */
class QuickMemos(private val context: Context) {
	private val prefs: SharedPreferences?
		get() = ContextCompat.getSystemService(context, UserManager::class.java)
			?.takeIf { it.isUserUnlocked }
			?.let { context.getSharedPreferences("quick_memos", Context.MODE_PRIVATE) }

	fun load(): MutableList<QuickMemo> {
		val json = prefs?.getString(KEY, null) ?: return mutableListOf()
		return try {
			val arr = JSONArray(json)
			MutableList(arr.length()) { i ->
				// Memos saved before times were kept are plain strings.
				val o = arr.optJSONObject(i) ?: return@MutableList QuickMemo(arr.getString(i))
				QuickMemo(
					text = o.getString("t"),
					at = o.optLong("at", 0),
					lat = if (o.has("lat")) o.getDouble("lat") else null,
					lng = if (o.has("lng")) o.getDouble("lng") else null,
					place = if (o.has("place")) o.getString("place") else null,
				)
			}
		} catch (e: Exception) {
			mutableListOf()
		}
	}

	private fun save(memos: List<QuickMemo>) {
		val arr = JSONArray()
		for (m in memos) {
			arr.put(JSONObject().apply {
				put("t", m.text)
				if (m.at > 0) put("at", m.at)
				if (m.lat != null && m.lng != null) { put("lat", m.lat); put("lng", m.lng) }
				if (m.place != null) put("place", m.place)
			})
		}
		prefs?.edit { putString(KEY, arr.toString()) }
	}

	fun add(text: String): QuickMemo {
		val memo = QuickMemo(text, System.currentTimeMillis())
		val memos = load()
		memos.removeAll { it.text == text }
		memos.add(0, memo)
		while (memos.size > MAX) memos.removeAt(memos.lastIndex)
		save(memos)
		return memo
	}

	fun remove(memo: QuickMemo) = save(load().also { list -> list.removeAll { it.text == memo.text && it.at == memo.at } })

	/** The place arrives a little after the memo is saved; fill it in if the memo is still there. */
	fun update(memo: QuickMemo, change: (QuickMemo) -> QuickMemo) {
		val memos = load()
		val i = memos.indexOfFirst { it.text == memo.text && it.at == memo.at }
		if (i < 0) return
		memos[i] = change(memos[i])
		save(memos)
	}

	companion object {
		private const val KEY = "memos"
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
		val details = memo.details()
		holder.details.text = details
		holder.details.visibility = if (details.isEmpty()) View.GONE else View.VISIBLE
		holder.itemView.setOnClickListener { onSelected(memo.text) }
		holder.delete.setOnClickListener {
			memos.remove(memo)
			refresh()
		}
	}

	override fun getItemCount() = items.size
}
