package io.github.ctorres345.hemisphere.feature.editor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester

/**
 * Where the user is on the screen: the cursor, which is kept when Android makes the screen again, and the parts that
 * take the focus.
 */
@Stable
internal class EditorPlace(
    var cursorStart: Int = 0,
    var cursorEnd: Int = 0,
) {
    /** The text that is edited, while it shows. */
    var textView: EditorTextView? = null

    /** The text that is only read. */
    val reading = FocusRequester()
    val back = FocusRequester()

    /** The app bar's first button for the text, where Up and Ⓧ go. */
    val actions = FocusRequester()
    val findField = FocusRequester()
    var isInText by mutableStateOf(false)

    /** Gives the focus to what the screen has now of the text; [state] says which that is. */
    fun focusText(state: EditorUiState) {
        val view = textView
        when {
            state.document == null -> back.requestFocus()
            view != null -> view.requestFocus()
            else -> reading.requestFocus()
        }
    }

    fun focusAboveText(state: EditorUiState) =
        if (state.find ==
            null
        ) {
            actions.requestFocus()
        } else {
            findField.requestFocus()
        }

    companion object {
        val Saver =
            listSaver<EditorPlace, Int>(
                save = { listOf(it.cursorStart, it.cursorEnd) },
                restore = { EditorPlace(it[0], it[1]) },
            )
    }
}

@Composable
internal fun rememberEditorPlace(): EditorPlace = rememberSaveable(saver = EditorPlace.Saver) { EditorPlace() }
