package io.github.rickybrent.minimal_symlayer_keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.os.UserManager
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Filter
import android.widget.Filterable
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.preference.PreferenceManager
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.BufferedReader
import java.io.InputStreamReader
import androidx.core.content.edit

// --- Data Structures ---
sealed class GridItem
data class EmojiItem(val emoji: Emoji) : GridItem()
data class CategoryHeaderItem(val category: String) : GridItem()
object RecentsHeaderItem : GridItem()

class EmojiAdapter(
    private val context: Context,
    private val onEmojiSelected: (Emoji) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>(), Filterable {

    private val allEmojis: List<Emoji>
    private var recentEmojis: MutableList<Emoji>
    private var recentEmojisAvailable = false
    private var displayList: List<GridItem> = emptyList()

    private var _prefs: SharedPreferences? = null
    val prefs: SharedPreferences?
        get() {
            if (_prefs == null) {
                _prefs = ContextCompat.getSystemService(context, UserManager::class.java)
                    ?.takeIf { it.isUserUnlocked }
                    ?.let { PreferenceManager.getDefaultSharedPreferences(context) }
            }
            return _prefs
        }

    companion object {
        private const val PREF_RECENT_EMOJI = "recent_emojis"
        private val CATEGORY_NAMES_KO = mapOf(
            "Smileys & Emotion" to "표정·감정",
            "People & Body" to "사람·몸",
            "Animals & Nature" to "동물·자연",
            "Food & Drink" to "음식",
            "Travel & Places" to "여행·장소",
            "Activities" to "활동",
            "Objects" to "사물",
            "Symbols" to "기호",
            "Flags" to "깃발",
            "Component" to "구성 요소",
        )
        const val GRID_SPAN_COUNT = 8
        private const val MAX_RECENTS = GRID_SPAN_COUNT * 2 // Allow for two rows of recents

        private const val TYPE_EMOJI = 0
        private const val TYPE_CATEGORY_HEADER = 1
        private const val TYPE_RECENTS_HEADER = 2
    }

    init {
        allEmojis = loadEmojis(context)
        recentEmojis = loadRecents()
        updateDisplayList(allEmojis, isFiltering = false)
    }

    // --- ViewHolder Classes ---
    class EmojiViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val textView: TextView = view.findViewById(R.id.picker_item_emoji)
    }

    class HeaderViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val textView: TextView = view.findViewById(R.id.picker_category_header)
    }

    // --- RecyclerView.Adapter Overrides ---
    override fun getItemViewType(position: Int): Int {
        return when (displayList.getOrNull(position)) {
            is EmojiItem -> TYPE_EMOJI
            is CategoryHeaderItem -> TYPE_CATEGORY_HEADER
            is RecentsHeaderItem -> TYPE_RECENTS_HEADER
            else -> -1 // Should not happen
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            TYPE_RECENTS_HEADER, TYPE_CATEGORY_HEADER -> {
                val view = inflater.inflate(R.layout.picker_category_header, parent, false)
                HeaderViewHolder(view)
            }
            else -> { // TYPE_EMOJI
                val view = inflater.inflate(R.layout.picker_item_emoji, parent, false)
                EmojiViewHolder(view)
            }
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val item = displayList[position]) {
            is RecentsHeaderItem -> (holder as HeaderViewHolder).textView.text = "최근 사용"
            is CategoryHeaderItem -> (holder as HeaderViewHolder).textView.text =
                CATEGORY_NAMES_KO[item.category] ?: item.category
            is EmojiItem -> {
                val emojiHolder = holder as EmojiViewHolder
                emojiHolder.textView.text = item.emoji.character
                emojiHolder.itemView.setOnClickListener {
                    addEmojiToRecents(item.emoji)
                    onEmojiSelected(item.emoji)
                }
            }
        }
    }

    override fun getItemCount(): Int = displayList.size

    // --- Public Helper Methods ---
    fun getSpanSizeLookup(): GridLayoutManager.SpanSizeLookup {
        return object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(position: Int): Int {
                // Make all headers span all columns
                return when (displayList.getOrNull(position)) {
                    is CategoryHeaderItem, is RecentsHeaderItem -> GRID_SPAN_COUNT
                    else -> 1
                }
            }
        }
    }

    fun selectFirstEmoji() {
        displayList.firstOrNull { it is EmojiItem }?.let {
            val emoji = (it as EmojiItem).emoji
            addEmojiToRecents(emoji)
            onEmojiSelected(emoji)
        }
    }

    fun refresh() {
        recentEmojis = loadRecents()
        updateDisplayList(allEmojis, isFiltering = false)
    }

    // --- Persistence and Data Handling ---
    private fun loadEmojis(context: Context): List<Emoji> {
        // Korean names and keywords (Unicode CLDR): emoji \t name \t keyword | keyword ...
        val korean = HashMap<String, Pair<String, List<String>>>()
        BufferedReader(InputStreamReader(context.resources.openRawResource(R.raw.emoji_ko), Charsets.UTF_8)).forEachLine { line ->
            val parts = line.split("\t")
            if (parts.size >= 2) {
                val tags = parts.getOrNull(2)?.split("|")?.map { HangulSearch.toJamo(it) }?.filter { it.isNotEmpty() }
                korean[parts[0]] = HangulSearch.toJamo(parts[1]) to (tags ?: emptyList())
            }
        }
        val emojis = mutableListOf<Emoji>()
        val inputStream = context.resources.openRawResource(R.raw.all_emojis)
        BufferedReader(InputStreamReader(inputStream, Charsets.UTF_8)).forEachLine { line ->
            val parts = line.split("\t")
            if (parts.size == 5) {
                val ko = korean[parts[0]]
                emojis.add(Emoji(parts[0], parts[1], parts[2], parts[3], parts[4].split("|"),
                    ko?.first ?: "", ko?.second ?: emptyList()))
            }
        }
        return emojis
    }

    private fun loadRecents(): MutableList<Emoji> =
        prefs?.let { p ->
            recentEmojisAvailable = true
            (p.getString(PREF_RECENT_EMOJI, "") ?: "")
                .split(",")
                .filter { it.isNotEmpty() }
                .mapNotNull { char -> allEmojis.find { it.character == char } }
                .toMutableList()
        } ?: mutableListOf()


    private fun saveRecents() {
        if (!recentEmojisAvailable)
            return
        val jsonString = recentEmojis.joinToString(",") { it.character }
        prefs?.edit { putString(PREF_RECENT_EMOJI, jsonString) }
    }

    private fun addEmojiToRecents(emoji: Emoji) {
        recentEmojis.remove(emoji)
        recentEmojis.add(0, emoji)
        while (recentEmojis.size > MAX_RECENTS) {
            recentEmojis.removeAt(recentEmojis.lastIndex)
        }
        saveRecents()
    }

    @SuppressLint("NotifyDataSetChanged")
    private fun updateDisplayList(emojis: List<Emoji>, isFiltering: Boolean) {
        val newDisplayList = mutableListOf<GridItem>()
        if (recentEmojis.isNotEmpty() && !isFiltering) {
            newDisplayList.add(RecentsHeaderItem)
            newDisplayList.addAll(recentEmojis.map { EmojiItem(it) })
        }

        var lastCategory = ""
        emojis.forEach { emoji ->
            if (!isFiltering && emoji.category != lastCategory) {
                newDisplayList.add(CategoryHeaderItem(emoji.category))
                lastCategory = emoji.category
            }
            newDisplayList.add(EmojiItem(emoji))
        }
        this.displayList = newDisplayList
        notifyDataSetChanged()
    }

    /**
     * Korean search on CLDR names/keywords, compared as jamo so a half-typed word still matches.
     * Best matches first: name starts with the query, then a keyword does, then any contains it;
     * skin-tone variants ("…: 하얀 피부") come after all the base emoji.
     */
    private fun searchKorean(q: String): List<Emoji> {
        if (q.isEmpty()) return allEmojis
        return allEmojis.mapNotNull { e ->
            val rank = when {
                e.koNameJamo.startsWith(q) -> 0
                e.koTagsJamo.any { it.startsWith(q) } -> 1
                e.koNameJamo.contains(q) || e.koTagsJamo.any { it.contains(q) } -> 2
                else -> return@mapNotNull null
            }
            e to rank + if (e.koNameJamo.contains(':')) 10 else 0
        }.sortedBy { it.second }.map { it.first }
    }

    private fun matching(query: String): List<Emoji> = when {
        query.isEmpty() -> allEmojis
        HangulSearch.containsHangul(query) -> searchKorean(HangulSearch.toJamo(query))
        else -> allEmojis.filter {
            it.name.lowercase().contains(query) || it.tags.any { tag -> tag.lowercase().contains(query) }
        }
    }

    /**
     * Filter right away on the calling thread. Searching ~5,000 emoji takes a few milliseconds, and
     * doing it in order avoids the async Filter publishing a stale result (e.g. for "살") after
     * the one for the finished word ("사랑") when keys come quickly.
     */
    fun search(text: CharSequence?) {
        val query = text?.toString()?.trim()?.lowercase() ?: ""
        updateDisplayList(matching(query), query.isNotEmpty())
    }

    override fun getFilter(): Filter {
        return object : Filter() {
            override fun performFiltering(constraint: CharSequence?): FilterResults {
                val results = FilterResults()
                results.values = matching(constraint?.toString()?.trim()?.lowercase() ?: "")
                return results
            }

            @Suppress("UNCHECKED_CAST")
            override fun publishResults(constraint: CharSequence?, results: FilterResults?) {
                val filteredEmojis = results?.values as? List<Emoji> ?: emptyList()
                updateDisplayList(filteredEmojis, !constraint.isNullOrEmpty())
            }
        }
    }
}
