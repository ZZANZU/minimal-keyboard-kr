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
import android.widget.Toast
import androidx.recyclerview.widget.GridLayoutManager
import io.github.zzanzu.speech.Dictation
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
    // Shift pressed and released with no other key: the next letter in the search box is shifted.
    private var altTypedKey = 0
    /** The Space of a right Shift + Space that switched 한/영: its release is not a space. */
    private var languageSpaceDown = false

    // 말하기 in the memo box: the memo spoken instead of typed, heard on the phone itself.
    private lateinit var memoSpeak: android.widget.ImageView
    private fun showListening(on: Boolean) {
        memoSpeak.setImageResource(if (on) R.drawable.ic_mic_stop else R.drawable.ic_mic)
        memoSpeak.contentDescription = if (on) "듣는 중 · 그만" else "말하기"
    }
    private var dictation: Dictation? = null
    /** The mic/dot key is down and has not been held long enough to mean 말하기 yet. */
    private var dotPending = false
    private val heard = object : Dictation.Listener {
        // What was on the line before speaking; the spoken words follow it.
        var before = ""

        override fun onHeard(text: String, final: Boolean) {
            val joined = if (before.isBlank()) text else before.trimEnd() + " " + text
            searchBar.setText(joined)
            searchBar.setSelection(joined.length)
        }

        override fun onEnded() { showListening(false) }

        override fun onProblem(problem: Dictation.Problem) = when (problem) {
            Dictation.Problem.DID_NOT_HEAR -> Toast.makeText(context, "들리지 않았어요", Toast.LENGTH_SHORT).show()
            Dictation.Problem.FAILED -> Toast.makeText(context, "받아쓰지 못했어요. 다시 해 보세요", Toast.LENGTH_SHORT).show()
            // These need an explanation and perhaps a download: a keyboard cannot show a dialog, the app can.
            else -> openApp(SettingsActivity.EXTRA_DICTATION_PROBLEM, problem.name)
        }
    }

    private fun openApp(extra: String, value: String) {
        context.startActivity(android.content.Intent(context, SettingsActivity::class.java)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra(extra, value))
    }

    /** Start listening, or if already listening, stop and keep what was heard. */
    private fun toggleDictation() {
        val d = dictation ?: Dictation(context).also { dictation = it }
        when {
            d.listening -> d.stop()
            context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED ->
                // Only an app screen can ask for the microphone.
                openApp(SettingsActivity.EXTRA_ASK_MICROPHONE, "1")
            else -> {
                searchComposer.commit(searchIc())
                heard.before = searchBar.text.toString()
                showListening(true)
                d.start(heard)
            }
        }
    }

    /** Typing, another tab or closing the picker: stop listening at once; what is on the line stays. */
    private fun endDictation() {
        if (dictation?.listening != true) return
        dictation?.cancel()
        showListening(false)
    }
    private var shiftAlone = false
    private var shiftTapped = false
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
    private lateinit var tabMemo: View
    private lateinit var tabHangul: View
    private var memoAdapter: QuickMemoAdapter? = null
    private var newLineEnter = false
    private lateinit var emptyClipboardMessage: TextView
    private lateinit var recyclerView: RecyclerView

    enum class ViewType {
        EMOJI, SYMBOL, CLIPBOARD, MEMO, HANGUL
    }

    /** The 자판 preview stays open while you type: keys go on to the app, not to the picker. */
    fun passesKeysThrough(): Boolean = isShowing() && currentView == ViewType.HANGUL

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
        if (currentView == ViewType.HANGUL) {
            // Only the emoji key and Back belong to the preview; everything else types as usual.
            when (keyCode) {
                MP01_KEYCODE_EMOJI_PICKER -> {
                    if (event.action == KeyEvent.ACTION_UP) {
                        if (!initialPressComplete && System.currentTimeMillis() - popupShownTime < 1000) initialPressComplete = true
                        else hide()
                    }
                    return true
                }
                KeyEvent.KEYCODE_BACK -> {
                    if (event.action == KeyEvent.ACTION_UP) hide()
                    return true
                }
            }
            return false
        }
        // In a memo, Alt + Enter or Shift + Enter starts a new line (Enter alone keeps the memo),
        // the same pair that breaks a line in apps where Enter sends.
        if (searchBar.hasFocus() && currentView == ViewType.MEMO && keyCode == KeyEvent.KEYCODE_ENTER) {
            if (event.action == KeyEvent.ACTION_DOWN && (service.pickerAltActive(event) || event.isShiftPressed || shiftTapped)) {
                if (event.repeatCount == 0) {
                    searchIc()?.let { ic ->
                        searchComposer.commit(ic)
                        ic.commitText("\n", 1)
                    }
                    shiftTapped = false
                    service.pickerAltConsumed()
                }
                newLineEnter = true
                return true
            }
            if (event.action == KeyEvent.ACTION_UP && newLineEnter) {
                // The release of that Enter must not save the memo.
                newLineEnter = false
                return true
            }
        }
        // 한/영 전환 works here as in an app's text field (right Shift held, or right Shift + Space).
        if (searchBar.hasFocus()) {
            if (keyCode == KeyEvent.KEYCODE_SPACE && event.action == KeyEvent.ACTION_UP && languageSpaceDown) {
                languageSpaceDown = false
                return true
            }
            if (service.pickerLanguageKey(event)) {
                // What was being composed belongs to the mode just left.
                searchComposer.commit(searchIc())
                shiftAlone = false
                shiftTapped = false
                languageSpaceDown = keyCode == KeyEvent.KEYCODE_SPACE
                return true
            }
        }
        if (searchBar.hasFocus() && handleAltKey(event)) return true

        // The mic/dot key is not a printing key, so the box would ignore it. Pressed, it types the
        // full stop ('>' with Shift, as in an app's text field); held in a memo, it is 말하기, and a
        // press while listening stops the listening.
        if (searchBar.hasFocus() && keyCode == MP01_KEYCODE_DICTATE) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                if (event.repeatCount == 0) {
                    dotPending = true
                } else if (dotPending && currentView == ViewType.MEMO) {
                    dotPending = false
                    toggleDictation()
                }
            } else if (dotPending) {
                dotPending = false
                if (dictation?.listening == true) {
                    dictation?.stop()
                } else {
                    searchIc()?.let { ic ->
                        searchComposer.commit(ic)
                        ic.commitText(if (event.isShiftPressed || shiftTapped) ">" else ".", 1)
                    }
                    shiftTapped = false
                }
            }
            return true
        }
        // Any other key while listening: the keys have the line now.
        if (event.action == KeyEvent.ACTION_DOWN && !KeyEvent.isModifierKey(keyCode)) endDictation()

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
                    ViewType.MEMO -> saveMemo()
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

    private fun getMemoAdapter(): QuickMemoAdapter {
        if (memoAdapter == null) {
            memoAdapter = QuickMemoAdapter(QuickMemos(context), { text ->
                service.currentInputConnection?.commitText(text, 1)
                hide()
            }) { isEmpty -> if (currentView == ViewType.MEMO) showMemoEmpty(isEmpty) }
        }
        return memoAdapter!!
    }

    private fun showMemoEmpty(isEmpty: Boolean) {
        emptyClipboardMessage.visibility = if (isEmpty) View.VISIBLE else View.GONE
        recyclerView.visibility = if (isEmpty) View.GONE else View.VISIBLE
    }

    /** Enter in the memo box: keep what was typed as a new memo. */
    private fun saveMemo() {
        searchComposer.commit(searchIc())
        val text = searchBar.text.toString().trim()
        if (text.isEmpty()) return
        val memos = QuickMemos(context)
        val memo = memos.add(text)
        searchBar.setText("")
        getMemoAdapter().refresh()
        // 메모에 위치 저장: the position, then its name, are filled in as they arrive.
        MemoLocation.locate(context) { location ->
            memos.update(memo) { it.copy(lat = location.latitude, lng = location.longitude) }
            memoAdapter?.refresh()
            MemoLocation.placeName(context, location.latitude, location.longitude) { name ->
                memos.update(memo) { it.copy(place = name) }
                memoAdapter?.refresh()
            }
        }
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
     * Alt in the search box works as it does in an app's text field: the character printed on
     * the key (W → 1, the emoji key → 0), and Alt + Backspace deletes a word. Without this the
     * box would use the phone's own key table, and a tapped Alt would do nothing.
     */
    private fun handleAltKey(event: KeyEvent): Boolean {
        val keyCode = event.keyCode
        val down = event.action == KeyEvent.ACTION_DOWN
        if (keyCode == KeyEvent.KEYCODE_ALT_LEFT || keyCode == KeyEvent.KEYCODE_ALT_RIGHT) {
            service.pickerAltKey(event)
            return true
        }
        if (!down && keyCode == altTypedKey) {
            // The release of a key typed with Alt (the emoji key's would close the picker).
            altTypedKey = 0
            return true
        }
        if (!down || KeyEvent.isModifierKey(keyCode) || !service.pickerAltActive(event)) return false
        val ic = searchIc() ?: return false
        if (keyCode == KeyEvent.KEYCODE_DEL) {
            searchComposer.commit(ic)
            val before = ic.getTextBeforeCursor(200, 0)
            val n = if (before != null) WordEditing.deleteLength(before) else 0
            if (n > 0) ic.deleteSurroundingText(n, 0)
            altTypedKey = keyCode
            service.pickerAltConsumed()
            return true
        }
        // Only keys that type something: Alt + Enter still picks the first result (in a memo it was a new line, above).
        val ch = if (event.isPrintingKey || keyCode == MP01_KEYCODE_EMOJI_PICKER) service.pickerAltChar(event) else null
        if (event.repeatCount == 0) service.pickerAltConsumed()
        if (ch == null) return false
        if (event.repeatCount == 0) {
            searchComposer.commit(ic)
            shiftTapped = false
            ic.commitText(ch.toString(), 1)
        }
        altTypedKey = keyCode
        return true
    }

    /**
     * In Korean mode, letter keys typed into the search box go through the Hangul composer, so
     * "dntdma" searches for 웃음. Returns true when the key was handled here.
     */
    private fun handleHangulSearchKey(event: KeyEvent): Boolean {
        if (!service.isKoreanModeActive()) {
            searchComposer.abandon()
            shiftTapped = false
            return false
        }
        val ic = searchIc() ?: return false
        // Shift on its way to ㅆ or ㄲ must not end the syllable, or it could never be a final (있, 밖).
        if (KeyEvent.isModifierKey(event.keyCode)) {
            if (event.keyCode == KeyEvent.KEYCODE_SHIFT_LEFT || event.keyCode == KeyEvent.KEYCODE_SHIFT_RIGHT) {
                // Shift tapped on its own shifts the next letter, as it does outside the picker.
                if (event.action == KeyEvent.ACTION_DOWN) shiftAlone = true
                else if (shiftAlone) { shiftAlone = false; shiftTapped = !shiftTapped }
            }
            return false
        }
        if (event.action == KeyEvent.ACTION_DOWN) shiftAlone = false
        if (event.action != KeyEvent.ACTION_DOWN) {
            // Up events of keys we composed would otherwise reach the EditText on their own.
            return event.isPrintingKey && !event.isAltPressed && !event.isCtrlPressed &&
                searchComposer.isHangulKey(event.getUnicodeChar(event.metaState).toChar())
        }
        when {
            event.keyCode == KeyEvent.KEYCODE_DEL -> return searchComposer.backspace(ic)
            event.keyCode == KeyEvent.KEYCODE_SPACE -> {
                shiftTapped = false
                searchComposer.handleSpaceOrEnter(ic, " ")
                return true
            }
            event.isPrintingKey && !event.isAltPressed && !event.isCtrlPressed -> {
                val meta = if (shiftTapped) event.metaState or KeyEvent.META_SHIFT_ON else event.metaState
                shiftTapped = false
                val ch = event.getUnicodeChar(meta).toChar()
                if (searchComposer.isHangulKey(ch)) {
                    searchComposer.inputLatinChar(ch, ic)
                    return true
                }
            }
        }
        shiftTapped = false
        // Anything else (Enter, digits, arrows…) ends the syllable first.
        searchComposer.commit(ic)
        return false
    }

    fun hide() {
        if (::memoSpeak.isInitialized) endDictation()
        dotPending = false
        searchComposer.abandon()
        shiftTapped = false
        altTypedKey = 0
        service.pickerAltReset()
        inlineViewContainer?.visibility = View.GONE
        // Ensure we exit any emoji meta shortcut mode used to open the picker
        service.resetEmojiMeta()
        service.hideWindowIfEmpty()
    }

    private fun setupPickerView() {
        contentArea = pickerView.findViewById(R.id.picker_content_area)
        searchBar = pickerView.findViewById(R.id.search_bar)
        titleArea = pickerView.findViewById(R.id.picker_title)
        tabEmoji = pickerView.findViewById(R.id.tab_emoji)
        tabClipboard = pickerView.findViewById(R.id.tab_clipboard)
        tabSym = pickerView.findViewById(R.id.tab_sym)
        tabMemo = pickerView.findViewById(R.id.tab_memo)
        memoSpeak = pickerView.findViewById(R.id.memo_speak)
        memoSpeak.setOnClickListener { toggleDictation() }
        tabHangul = pickerView.findViewById(R.id.tab_hangul)
        emptyClipboardMessage = pickerView.findViewById(R.id.empty_clipboard_message)

        // Create and add the RecyclerView here
        recyclerView = RecyclerView(context)
        contentArea.addView(recyclerView)


        pickerView.findViewById<View>(R.id.picker_close).setOnClickListener { hide() }
        tabEmoji.setOnClickListener { switchToView(ViewType.EMOJI) }
        tabSym.setOnClickListener { switchToView(ViewType.SYMBOL) }
        tabClipboard.setOnClickListener { switchToView(ViewType.CLIPBOARD) }
        tabMemo.setOnClickListener { switchToView(ViewType.MEMO) }
        tabHangul.setOnClickListener { switchToView(ViewType.HANGUL) }

        pickerView.isFocusableInTouchMode = false
    }

    private fun switchToView(viewType: ViewType) {
        currentView = viewType

        recyclerView.visibility = View.GONE
        emptyClipboardMessage.visibility = View.GONE

        // Remove the searchBar watcher before switching
        activeTextWatcher?.let { searchBar.removeTextChangedListener(it) }

        // The current tab is the underlined word; the others stay visible in grey.
        tabEmoji.isSelected = viewType == ViewType.EMOJI
        tabClipboard.isSelected = viewType == ViewType.CLIPBOARD
        tabSym.isSelected = viewType == ViewType.SYMBOL
        tabMemo.isSelected = viewType == ViewType.MEMO
        tabHangul.isSelected = viewType == ViewType.HANGUL
        emptyClipboardMessage.text = "클립보드가 비어 있어요.\n글을 복사하면 여기에 쌓여요."
        titleArea.visibility = View.GONE
        searchBar.visibility = View.VISIBLE
        endDictation()
        memoSpeak.visibility = if (viewType == ViewType.MEMO) View.VISIBLE else View.GONE
        searchComposer.abandon()
        searchBar.setText("")
        // A line to search on; for memos it is written on, in the memo app's serif (see MEMO below).
        searchBar.typeface = android.graphics.Typeface.DEFAULT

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
                titleArea.text = "Sym을 누른 채 누르는 키예요 · 눌러도 입력돼요"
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
            ViewType.MEMO -> {
                val adapter = getMemoAdapter()
                recyclerView.layoutManager = LinearLayoutManager(context)
                recyclerView.adapter = adapter
                emptyClipboardMessage.text = "아직 아무것도 적지 않았어요.\n위 줄에 쓰고 Enter를 누르면 남아요."
                adapter.refresh()
                showMemoEmpty(adapter.isEmpty())
                searchBar.requestFocus()
                // A notebook, not a form: a serif line to write on, the memos below as lines of their own.
                searchBar.typeface = android.graphics.Typeface.SERIF
                searchBar.hint = "지금 떠오른 것 · Enter로 남기기"
            }
            ViewType.HANGUL -> {
                recyclerView.visibility = View.VISIBLE
                searchBar.visibility = View.GONE
                searchBar.clearFocus()
                titleArea.visibility = View.VISIBLE
                titleArea.text = "띄운 채로 입력할 수 있어요 · 위 작은 자모는 Shift"
                recyclerView.layoutManager = GridLayoutManager(context, 10)
                recyclerView.adapter = HangulLayoutAdapter()
                // The emoji key that opened this is released while keys pass through; don't
                // leave the service thinking it is still held (it would treat letters as shortcuts).
                service.resetEmojiMeta()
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