package io.github.rickybrent.minimal_symlayer_keyboard

import android.content.Context
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.PopupWindow
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

class PickerManager(private val context: Context, private val service: InputMethodService) {

    private var popupWindow: PopupWindow? = null
    private var emojiAdapter: EmojiAdapter? = null
    private var symbolAdapter: SymbolAdapter? = null
    private var clipboardAdapter: ClipboardHistoryAdapter? = null
    private var popupShownTime: Long = 0
    private var initialPressComplete = false
    private var activeTextWatcher: TextWatcher? = null
    private var currentView: ViewType = ViewType.EMOJI

    private var inlineViewContainer: FrameLayout? = null

    // Hangul typed into the search box is composed here, against the search box's own editor.
    private val searchComposer = HangulComposer()
    private var searchConnection: InputConnection? = null
    private fun searchIc(): InputConnection? {
        if (searchConnection == null) searchConnection = searchBar.onCreateInputConnection(EditorInfo())
        return searchConnection
    }
    private val pickerView: View

    private lateinit var contentArea: FrameLayout
    private lateinit var titleArea: TextView
    private lateinit var searchBar: EditText
    private lateinit var tabEmoji: View
    private lateinit var tabClipboard: View
    private lateinit var tabSym: View
    private lateinit var emptyClipboardMessage: TextView
    private lateinit var recyclerView: RecyclerView

    enum class ViewType {
        EMOJI, SYMBOL, CLIPBOARD
    }

    init {
        pickerView = View.inflate(service, R.layout.picker_container, null)
    }

    fun setInlineViewContainer(container: FrameLayout?) {
        inlineViewContainer = container
        // Ensure pickerView is not attached to a different parent
        (pickerView.parent as? ViewGroup)?.removeView(pickerView)
        inlineViewContainer?.addView(pickerView)
    }

    fun handleKeyEvent(event: KeyEvent): Boolean {
        val keyCode = event.keyCode
        if (event.action == KeyEvent.ACTION_UP && keyCode == MP01_KEYCODE_EMOJI_PICKER) {
            // Prevent the key up event from the opening hotkey from immediately closing the popup.
            if (!initialPressComplete && System.currentTimeMillis() - popupShownTime < 1000) {
                initialPressComplete = true
                return true // Consume the event
            }
            if (currentView == ViewType.EMOJI)
                hide()
            else
                switchToView(ViewType.EMOJI)
            return true
        }

        if (event.action == KeyEvent.ACTION_UP && keyCode == KeyEvent.KEYCODE_SYM) {
            if (currentView == ViewType.SYMBOL)
                hide()
            else
                switchToView(ViewType.SYMBOL)
            return true
        }

        if (searchBar.hasFocus() && handleHangulSearchKey(event)) return true

        // Handle 'Enter' key only if the search bar has focus
        if (keyCode == KeyEvent.KEYCODE_ENTER && searchBar.hasFocus()) {
            if (event.action == KeyEvent.ACTION_DOWN) return true // Consume down event
            if (event.action == KeyEvent.ACTION_UP) {
                // This will insert text or an emoji and dismiss the popup.
                when (currentView) {
                    ViewType.EMOJI -> getEmojiAdapter().selectFirstEmoji()
                    ViewType.CLIPBOARD -> getClipboardAdapter().selectFirstItem()
                    else -> {}
                }
                return true
            }
        }

        // Forward other key events to the search bar if it has focus
        if (searchBar.hasFocus() && event.keyCode != KeyEvent.KEYCODE_BACK) {
             if (event.action == KeyEvent.ACTION_DOWN) {
                searchBar.onKeyDown(keyCode, event)
             } else {
                searchBar.onKeyUp(keyCode, event)
             }
             return true
        } else if (currentView == ViewType.SYMBOL) {
            // Forward all input as sym key presses on the sym key view.
            return service.forceSymKeyEvent(event)
        }
        if (event.keyCode == MP01_KEYCODE_EMOJI_PICKER || event.keyCode == KeyEvent.KEYCODE_SYM) {
            return true //
        }
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            hide()
            return true
        }

        return false // Don't consume other events
    }

    private fun getEmojiAdapter(): EmojiAdapter {
        if (emojiAdapter == null) {
            emojiAdapter = EmojiAdapter(context) { emoji ->
                service.currentInputConnection?.commitText(emoji.character, 1)
                hide()
            }
        }
        return emojiAdapter!!
    }

    private fun getSymbolAdapter(): SymbolAdapter {
        if (symbolAdapter == null) {
            symbolAdapter = SymbolAdapter(service) { keyCode ->
                if (keyCode == KeyEvent.KEYCODE_SHIFT_LEFT || keyCode == KeyEvent.KEYCODE_SHIFT_RIGHT) {
                    if (service.shift.get()) {
                        service.shift.reset()
                    } else {
                        service.shift.onKeyDown()
                        service.shift.onKeyUp()
                    }
                    service.updateModStateIcon()
                } else if (keyCode == KeyEvent.KEYCODE_SPACE || keyCode == KeyEvent.KEYCODE_DEL) {
                    service.sendDownUpKeyEvents(keyCode)
                } else {
                    service.onSymKey(KeyEvent(KeyEvent.ACTION_DOWN, keyCode), true)
                    service.onSymKey(KeyEvent(KeyEvent.ACTION_UP, keyCode), false)
                }
            }
        }
        return symbolAdapter!!
    }

    private fun getClipboardAdapter(): ClipboardHistoryAdapter {
        if (clipboardAdapter == null) {
            clipboardAdapter = ClipboardHistoryAdapter(context) { text ->
                service.currentInputConnection?.commitText(text, 1)
                hide()
            }
        }
        return clipboardAdapter!!
    }


    fun show(startingView: ViewType = ViewType.EMOJI) {
        initialPressComplete = false
        popupShownTime = System.currentTimeMillis()
        if (!::contentArea.isInitialized) {
            setupPickerView()
        }
        val height = (context.resources.displayMetrics.heightPixels / 2.25).toInt()
        if (isShowing()) {
            hide()
            return
        }
        switchToView(startingView) // Default to emoji view
        inlineViewContainer?.let {
            val layoutParams = it.layoutParams
            layoutParams.height = height
            it.layoutParams = layoutParams
            it.visibility = View.VISIBLE
        }
        return
    }

    /**
     * In Korean mode, letter keys typed into the search box go through the Hangul composer, so
     * "dntdma" searches for 웃음. Returns true when the key was handled here.
     */
    private fun handleHangulSearchKey(event: KeyEvent): Boolean {
        if (!service.isKoreanModeActive()) {
            searchComposer.abandon()
            return false
        }
        val ic = searchIc() ?: return false
        if (event.action != KeyEvent.ACTION_DOWN) {
            // Up events of keys we composed would otherwise reach the EditText on their own.
            return event.isPrintingKey && !event.isAltPressed && !event.isCtrlPressed &&
                searchComposer.isHangulKey(event.getUnicodeChar(event.metaState).toChar())
        }
        when {
            event.keyCode == KeyEvent.KEYCODE_DEL -> return searchComposer.backspace(ic)
            event.keyCode == KeyEvent.KEYCODE_SPACE -> {
                searchComposer.handleSpaceOrEnter(ic, " ")
                return true
            }
            event.isPrintingKey && !event.isAltPressed && !event.isCtrlPressed -> {
                val ch = event.getUnicodeChar(event.metaState).toChar()
                if (searchComposer.isHangulKey(ch)) {
                    searchComposer.inputLatinChar(ch, ic)
                    return true
                }
            }
        }
        // Anything else (Enter, digits, arrows…) ends the syllable first.
        searchComposer.commit(ic)
        return false
    }

    fun hide() {
        searchComposer.abandon()
        inlineViewContainer?.visibility = View.GONE
        // Ensure we exit any emoji meta shortcut mode used to open the picker
        service.resetEmojiMeta()
    }

    private fun setupPickerView() {
        contentArea = pickerView.findViewById(R.id.picker_content_area)
        searchBar = pickerView.findViewById(R.id.search_bar)
        titleArea = pickerView.findViewById(R.id.picker_title)
        tabEmoji = pickerView.findViewById(R.id.tab_emoji)
        tabClipboard = pickerView.findViewById(R.id.tab_clipboard)
        tabSym = pickerView.findViewById(R.id.tab_sym)
        emptyClipboardMessage = pickerView.findViewById(R.id.empty_clipboard_message)

        // Create and add the RecyclerView here
        recyclerView = RecyclerView(context)
        contentArea.addView(recyclerView)


        pickerView.findViewById<View>(R.id.picker_close).setOnClickListener { hide() }
        tabEmoji.setOnClickListener { switchToView(ViewType.EMOJI) }
        tabSym.setOnClickListener { switchToView(ViewType.SYMBOL) }
        tabClipboard.setOnClickListener { switchToView(ViewType.CLIPBOARD) }

        pickerView.isFocusableInTouchMode = false
    }

    private fun switchToView(viewType: ViewType) {
        currentView = viewType

        recyclerView.visibility = View.GONE
        emptyClipboardMessage.visibility = View.GONE

        // Remove the searchBar watcher before switching
        activeTextWatcher?.let { searchBar.removeTextChangedListener(it) }

        // The current tab is drawn filled; all three stay visible so the choices are always clear.
        tabEmoji.isSelected = viewType == ViewType.EMOJI
        tabClipboard.isSelected = viewType == ViewType.CLIPBOARD
        tabSym.isSelected = viewType == ViewType.SYMBOL
        titleArea.visibility = View.GONE
        searchBar.visibility = View.VISIBLE
        searchComposer.abandon()
        searchBar.setText("")

        when (viewType) {
            ViewType.EMOJI -> {
                recyclerView.visibility = View.VISIBLE
                val adapter = getEmojiAdapter()
                adapter.refresh()
                val layoutManager = GridLayoutManager(context, EmojiAdapter.GRID_SPAN_COUNT)
                layoutManager.spanSizeLookup = adapter.getSpanSizeLookup()
                recyclerView.layoutManager = layoutManager
                recyclerView.adapter = adapter
                searchBar.requestFocus()
                searchBar.hint = "이모지 검색 (웃음, 하트, smile…)"
                activeTextWatcher = object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                        adapter.search(s)
                    }
                    override fun afterTextChanged(s: Editable?) {}
                }
                searchBar.addTextChangedListener(activeTextWatcher)
            }
            ViewType.SYMBOL -> {
                recyclerView.visibility = View.VISIBLE
                searchBar.visibility = View.GONE
                titleArea.visibility = View.VISIBLE
                val adapter = getSymbolAdapter()
                val layoutManager = GridLayoutManager(context, 10)
                layoutManager.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                    override fun getSpanSize(position: Int): Int {
                        return adapter.getSpanSize(position)
                    }
                }
                recyclerView.layoutManager = layoutManager
                recyclerView.adapter = adapter
                popupWindow?.contentView?.requestFocus()
            }
            ViewType.CLIPBOARD -> {
                val adapter = getClipboardAdapter()
                adapter.refresh()
                val history = adapter.getHistory()
                if (history.isEmpty()) {
                    emptyClipboardMessage.visibility = View.VISIBLE
                } else {
                    recyclerView.visibility = View.VISIBLE
                }
                recyclerView.layoutManager = LinearLayoutManager(context)
                recyclerView.adapter = adapter
                searchBar.requestFocus()
                searchBar.hint = "클립보드 검색"
                activeTextWatcher = object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                        adapter.filter.filter(s)
                    }
                    override fun afterTextChanged(s: Editable?) {}
                }
                searchBar.addTextChangedListener(activeTextWatcher)
            }
        }
    }

    fun isShowing(): Boolean {
        return inlineViewContainer?.visibility == View.VISIBLE
    }

    fun refreshSymbols() {
        if (::recyclerView.isInitialized && currentView == ViewType.SYMBOL) {
            // The adapter pulls display labels dynamically via SymKeyMappings,
            // so a simple notify is enough to refresh the grid.
            symbolAdapter?.notifyDataSetChanged()
            recyclerView.adapter?.notifyDataSetChanged()
        } else {
            // If not currently showing symbol view but adapter exists, still refresh in case
            // it becomes visible shortly.
            symbolAdapter?.notifyDataSetChanged()
        }
    }
}