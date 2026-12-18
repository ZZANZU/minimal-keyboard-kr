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

/**
 * 빠른 메모 (emoji key + N): short notes typed in the picker, kept on the phone, newest first.
 * Stored in credential-protected storage, so they are only available once the phone is unlocked.
 */
class QuickMemos(private val context: Context) {
	private val prefs: SharedPreferences?
		get() = ContextCompat.getSystemService(context, UserManager::class.java)
			?.takeIf { it.isUserUnlocked }
			?.let { context.getSharedPreferences("quick_memos", Context.MODE_PRIVATE) }

	fun load(): MutableList<String> {
		val json = prefs?.getString(KEY, null) ?: return mutableListOf()
		return try {
			val arr = JSONArray(json)
			MutableList(arr.length()) { arr.getString(it) }
		} catch (e: Exception) {
			mutableListOf()
		}
	}

	private fun save(memos: List<String>) {
		prefs?.edit { putString(KEY, JSONArray(memos).toString()) }
	}

	fun add(text: String) {
		val memos = load()
		memos.remove(text)
		memos.add(0, text)
		while (memos.size > MAX) memos.removeAt(memos.lastIndex)
		save(memos)
	}

	fun remove(text: String) = save(load().also { it.remove(text) })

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
	private var items: List<String> = memos.load()

	class Holder(view: View) : RecyclerView.ViewHolder(view) {
		val text: TextView = view.findViewById(R.id.clipboard_text)
		val pin: View = view.findViewById(R.id.pin_icon)
		val delete: View = view.findViewById(R.id.clear_icon)
	}

	fun refresh() {
		items = memos.load()
		@Suppress("NotifyDataSetChanged") notifyDataSetChanged()
		onChanged(items.isEmpty())
	}

	fun isEmpty() = items.isEmpty()

	override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
		Holder(LayoutInflater.from(parent.context).inflate(R.layout.picker_item_clipping, parent, false))

	override fun onBindViewHolder(holder: Holder, position: Int) {
		val memo = items[position]
		holder.text.text = memo
		holder.pin.visibility = View.GONE
		holder.itemView.setOnClickListener { onSelected(memo) }
		holder.delete.setOnClickListener {
			memos.remove(memo)
			refresh()
		}
	}

	override fun getItemCount() = items.size
}
