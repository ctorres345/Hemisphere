package io.github.ctorres345.hemisphere.feature.editor

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.text.Editable
import android.text.InputType
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.BackgroundColorSpan
import android.view.Gravity
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputConnectionWrapper
import android.widget.EditText

/**
 * The text that is edited. Android's own view, as it lays out only the line that changes. Compose's text field lays
 * out all of the text again on each key, which takes seconds with 1 MB.
 *
 * The text does not leave the app through it: not to saved state, an autofill service or content capture.
 *
 * It reports each change with [onEdit], and keeps nothing itself: the text comes back with [show] in a new one.
 */
@SuppressLint("AppCompatCustomView") // The app does not use AppCompat.
internal class EditorTextView(
    context: Context,
) : EditText(context) {
    var onEdit: (TextChange) -> Unit = {}

    /** Up was pressed on the first line, so the focus goes to what is above. */
    var onLeaveUp: () -> Unit = {}
    var onCursor: ((start: Int, end: Int) -> Unit)? = null
    private var isShowing = false
    private var removed = ""

    /** What the view is known to hold, so that 1 MB is not compared each time something else changes. */
    private var lastShown: String? = null
    private var match: BackgroundColorSpan? = null

    init {
        inputType =
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
        typeface = Typeface.MONOSPACE
        gravity = Gravity.TOP or Gravity.START
        isSaveEnabled = false
        importantForAutofill = IMPORTANT_FOR_AUTOFILL_NO
        if (Build.VERSION.SDK_INT >=
            Build.VERSION_CODES.R
        ) {
            importantForContentCapture = IMPORTANT_FOR_CONTENT_CAPTURE_NO
        }
        setBackgroundColor(Color.TRANSPARENT)
        isVerticalScrollBarEnabled = true
        addTextChangedListener(Watcher())
    }

    /** Shows [text]. When it shows another one, only what differs is replaced and the cursor goes there. */
    fun show(text: String) {
        if (text == lastShown) return
        lastShown = text
        val shown = this.text
        // As strings: read one by one, the characters of a view's text take far longer.
        if (shown.length == text.length && shown.toString() == text) return
        isShowing = true
        if (shown.isEmpty()) {
            setText(text)
        } else {
            val change = TextChange(0, shown.toString(), text).trimmed()
            shown.replace(change.start, change.start + change.removed.length, change.added)
            setSelection(change.start + change.added.length)
        }
        isShowing = false
    }

    /** Marks [range] in [color] in place of the last one; null marks nothing. */
    fun mark(
        range: IntRange?,
        color: Int,
    ) {
        match?.let(text::removeSpan)
        match = null
        if (range == null || range.last >= text.length) return
        match =
            BackgroundColorSpan(
                color,
            ).also { text.setSpan(it, range.first, range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE) }
    }

    /** Puts the cursor before [range] and scrolls so that all of it is in view. */
    fun goTo(range: IntRange) {
        if (range.last >= text.length) return
        setSelection(range.first)
        post {
            bringPointIntoView(minOf(range.last + 1, text.length))
            bringPointIntoView(minOf(range.first, text.length))
        }
    }

    /** The keyboard opened, or the screen turned: the cursor stays in view. */
    override fun onSizeChanged(
        w: Int,
        h: Int,
        oldw: Int,
        oldh: Int,
    ) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (h != oldh) post { bringPointIntoView(selectionEnd) }
    }

    override fun onSelectionChanged(
        selStart: Int,
        selEnd: Int,
    ) {
        super.onSelectionChanged(selStart, selEnd)
        onCursor?.invoke(selStart, selEnd)
    }

    /** The arrows move the cursor. At the ends of the text they stay, but Up on the first line leaves it. */
    override fun onKeyDown(
        keyCode: Int,
        event: KeyEvent,
    ): Boolean {
        val leavesUp = keyCode == KeyEvent.KEYCODE_DPAD_UP && event.hasNoModifiers() && isOnFirstLine()
        if (leavesUp) onLeaveUp()
        return leavesUp || super.onKeyDown(keyCode, event) || keyCode in ARROWS
    }

    private fun isOnFirstLine() = layout?.let { it.getLineForOffset(selectionEnd) == 0 } ?: true

    /** Some keyboards ask for all of the text at once. A long one does not fit through to another app. */
    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? =
        super.onCreateInputConnection(outAttrs)?.let { connection ->
            object : InputConnectionWrapper(connection, false) {
                override fun getExtractedText(
                    request: ExtractedTextRequest?,
                    flags: Int,
                ): ExtractedText? = if (text.length > MAX_EXTRACTED) null else super.getExtractedText(request, flags)
            }
        }

    private inner class Watcher : TextWatcher {
        override fun beforeTextChanged(
            s: CharSequence,
            start: Int,
            count: Int,
            after: Int,
        ) {
            if (!isShowing) removed = s.substring(start, start + count)
        }

        override fun onTextChanged(
            s: CharSequence,
            start: Int,
            before: Int,
            count: Int,
        ) {
            if (isShowing) return
            lastShown = null
            onEdit(TextChange(start, removed, s.substring(start, start + count)))
        }

        override fun afterTextChanged(s: Editable) = Unit
    }

    private companion object {
        const val MAX_EXTRACTED = 10_000
        val ARROWS =
            setOf(
                KeyEvent.KEYCODE_DPAD_UP,
                KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_DPAD_LEFT,
                KeyEvent.KEYCODE_DPAD_RIGHT,
            )
    }
}
