package com.limelight.heokami.input

import android.annotation.SuppressLint
import android.annotation.TargetApi
import android.content.Context
import android.os.Build
import android.text.Editable
import android.text.InputType
import android.text.Selection
import android.text.SpannableStringBuilder
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager

/** Where text typed on the phone's keyboard goes: the host. */
interface HostTextSink {
    /** Types text at the host's cursor ("\n" is Enter). */
    fun typeText(text: String)
    /** Presses Backspace [count] times. */
    fun backspace(count: Int)
    fun enter()
}

/**
 * The text field the phone's keyboard types into while streaming: invisible, it holds the keyboard's
 * connection ([HostTextInputConnection]). Key events the keyboard sends go on to the activity like
 * any other key.
 *
 * It takes the focus only while the keyboard is up: focused, a text field gets a physical keyboard's
 * keys through the input method first, which may turn them into text (pinyin) instead of keys.
 */
@SuppressLint("ViewConstructor")
class HostTextInputView(context: Context, private val sink: HostTextSink) : View(context) {
    private val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
    private var imeSeen = false
    /** Before Android 11 the keyboard's visibility is not known: our own idea of it. */
    private var shownByUs = false

    init {
        id = generateViewId()
        // D-pad and Tab must not move the focus away (the keyboard would lose its field).
        nextFocusUpId = id
        nextFocusDownId = id
        nextFocusLeftId = id
        nextFocusRightId = id
        nextFocusForwardId = id
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        release()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            setOnApplyWindowInsetsListener { _, insets ->
                val visible = insets.isVisible(WindowInsets.Type.ime())
                // Closed by the user (Back, a swipe): give the focus back.
                if (imeSeen && !visible && hasFocus()) release()
                imeSeen = visible
                insets
            }
        }
    }

    /** Shows the keyboard typing into this field, or hides it when it is up. */
    fun toggle() {
        if (hasFocus() && keyboardShown()) {
            imm.hideSoftInputFromWindow(windowToken, 0)
            release()
            return
        }
        isFocusable = true
        isFocusableInTouchMode = true
        requestFocus()
        shownByUs = true
        if (!imm.showSoftInput(this, 0)) {
            // Not bound to the new focus yet.
            post { if (hasFocus()) imm.showSoftInput(this, 0) }
        }
    }

    private fun keyboardShown(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            rootWindowInsets?.isVisible(WindowInsets.Type.ime()) ?: shownByUs
        } else {
            shownByUs
        }

    private fun release() {
        shownByUs = false
        imeSeen = false
        isFocusableInTouchMode = false
        isFocusable = false
        if (hasFocus()) clearFocus()
    }

    override fun onCheckIsTextEditor(): Boolean = true

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
        outAttrs.inputType = InputType.TYPE_CLASS_TEXT
        // No full-screen text box over the stream in landscape; Enter is a key, not an action.
        outAttrs.imeOptions = EditorInfo.IME_ACTION_NONE or
            EditorInfo.IME_FLAG_NO_EXTRACT_UI or
            EditorInfo.IME_FLAG_NO_FULLSCREEN or
            EditorInfo.IME_FLAG_NO_ENTER_ACTION
        outAttrs.initialSelStart = 0
        outAttrs.initialSelEnd = 0
        return HostTextInputConnection(this, sink)
    }
}

/**
 * Keeps what the keyboard typed in a text of its own and sends the host only the difference: text
 * that became final is typed, text the keyboard took back or rewrote is erased with Backspace first.
 *
 * Without a text field Android's fallback sends each commit and forgets it: a keyboard that commits a
 * partial result and then replaces it (voice input that streams its words, autocorrect) cannot take
 * anything back, and the host gets the text again and again. Composing text (pinyin, words being
 * recognized) is not sent until it is final.
 *
 * Assumes the host's cursor stays where we type. A key event that reaches the host some other way
 * (Enter, arrows, a key the keyboard sends as a key) starts a fresh text.
 */
class HostTextInputConnection(
    private val view: View,
    private val sink: HostTextSink,
) : BaseInputConnection(view, true) {

    private val text: Editable = SpannableStringBuilder().also { Selection.setSelection(it, 0) }
    /** What the host has of [text]: its final part, as of the last sync. */
    private var sent = ""
    private var batchDepth = 0
    private val imm = view.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager

    override fun getEditable(): Editable = text

    override fun beginBatchEdit(): Boolean {
        batchDepth++
        return true
    }

    override fun endBatchEdit(): Boolean {
        if (batchDepth > 0) batchDepth--
        if (batchDepth == 0) sync()
        return batchDepth > 0
    }

    override fun commitText(text: CharSequence?, newCursorPosition: Int) =
        super.commitText(text, newCursorPosition).also { syncIfIdle() }

    override fun setComposingText(text: CharSequence?, newCursorPosition: Int) =
        super.setComposingText(text, newCursorPosition).also { syncIfIdle() }

    override fun setComposingRegion(start: Int, end: Int) =
        super.setComposingRegion(start, end).also { syncIfIdle() }

    override fun finishComposingText() =
        super.finishComposingText().also { syncIfIdle() }

    override fun deleteSurroundingText(beforeLength: Int, afterLength: Int) =
        super.deleteSurroundingText(beforeLength, afterLength).also { syncIfIdle() }

    @TargetApi(Build.VERSION_CODES.N)
    override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int) =
        super.deleteSurroundingTextInCodePoints(beforeLength, afterLength).also { syncIfIdle() }

    override fun setSelection(start: Int, end: Int) =
        super.setSelection(start, end).also { syncIfIdle() }

    override fun performEditorAction(actionCode: Int): Boolean {
        sync()
        sink.enter()
        reset()
        return true
    }

    override fun sendKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            sync()
            if (event.keyCode == KeyEvent.KEYCODE_DEL && dropLastSentChar()) {
                // The key erases the host's last character: ours goes with it.
            } else {
                reset()
            }
        }
        return super.sendKeyEvent(event)
    }

    @TargetApi(Build.VERSION_CODES.N)
    override fun closeConnection() {
        sync()
        super.closeConnection()
    }

    private fun syncIfIdle() {
        if (batchDepth == 0) sync()
    }

    /** Brings the host's text in line with our final text. */
    private fun sync() {
        val now = finalText()
        val change = HostTextDiff.between(sent, now)
        if (change.erase > 0) sink.backspace(change.erase)
        if (change.type.isNotEmpty()) sink.typeText(change.type)
        sent = now
        trim()
        reportSelection()
    }

    /** [text] without its composing part. */
    private fun finalText(): String {
        val start = getComposingSpanStart(text)
        val end = getComposingSpanEnd(text)
        if (start < 0 || end < 0 || start == end) return text.toString()
        val from = minOf(start, end)
        val to = maxOf(start, end)
        return text.substring(0, from) + text.substring(to)
    }

    /** Backspace on the host while nothing is composing and the cursor is at the end. */
    private fun dropLastSentChar(): Boolean {
        if (sent.isEmpty() || getComposingSpanStart(text) >= 0) return false
        val end = text.length
        if (Selection.getSelectionStart(text) != end || Selection.getSelectionEnd(text) != end) return false
        val cut = sent.offsetByCodePoints(sent.length, -1)
        val textCut = text.length - (sent.length - cut)
        if (textCut < 0 || text.substring(textCut) != sent.substring(cut)) return false
        text.delete(textCut, end)
        sent = sent.substring(0, cut)
        reportSelection()
        return true
    }

    /** A fresh, empty text: the host's cursor may have moved. */
    private fun reset() {
        removeComposingSpans(text)
        text.clear()
        Selection.setSelection(text, 0)
        sent = ""
        reportSelection()
    }

    /** Keeps the text short: the keyboard only needs the last words. */
    private fun trim() {
        if (text.length <= MAX_CHARS) return
        val composingStart = getComposingSpanStart(text).let { if (it < 0) text.length else minOf(it, getComposingSpanEnd(text)) }
        var cut = minOf(text.length - KEEP_CHARS, composingStart, sent.length)
        if (cut > 0 && Character.isHighSurrogate(text[cut - 1])) cut--
        if (cut <= 0 || text.substring(0, cut) != sent.substring(0, cut)) return
        text.delete(0, cut)
        sent = sent.substring(cut)
    }

    private fun reportSelection() {
        val start = getComposingSpanStart(text)
        val end = getComposingSpanEnd(text)
        imm?.updateSelection(view, Selection.getSelectionStart(text), Selection.getSelectionEnd(text),
            minOf(start, end), maxOf(start, end))
    }

    companion object {
        private const val MAX_CHARS = 1000
        private const val KEEP_CHARS = 200
    }
}

/** What turns the host's text [from] into [to]: Backspaces at its end, then text typed. */
internal data class HostTextDiff(val erase: Int, val type: String) {
    companion object {
        fun between(from: String, to: String): HostTextDiff {
            val common = commonPrefix(from, to)
            return HostTextDiff(from.codePointCount(common, from.length), to.substring(common))
        }

        /** Length of the common start of [a] and [b], not splitting a surrogate pair. */
        fun commonPrefix(a: String, b: String): Int {
            val max = minOf(a.length, b.length)
            var i = 0
            while (i < max && a[i] == b[i]) i++
            if (i > 0 && Character.isHighSurrogate(a[i - 1])) i--
            return i
        }
    }
}
