package io.github.ctorres345.hemisphere.feature.browser.edit

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.feature.browser.open.ANY_TYPE
import io.github.ctorres345.hemisphere.feature.browser.open.mimeTypeOf
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionAction
import io.github.ctorres345.hemisphere.feature.browser.selection.isReadOnly
import io.github.ctorres345.hemisphere.feature.browser.selection.rowOf
import java.util.Locale

/**
 * Whether the text editor is offered for this: a file of text, or one of a type Android does not know, as many
 * configuration files are. The editor itself says so when the file turns out to hold no text.
 */
internal val Entry.mayBeText: Boolean
    get() {
        if (kind != Entry.Kind.File) return false
        val type = mimeTypeOf(name)
        return type == ANY_TYPE || type.startsWith("text/") ||
            name.substringAfterLast('.', "").lowercase(Locale.ROOT) in TEXT_EXTENSIONS
    }

/** Text that Android gives another type, such as `application/json`. */
private val TEXT_EXTENSIONS =
    setOf(
        "bat",
        "cfg",
        "conf",
        "cue",
        "gdi",
        "ini",
        "js",
        "json",
        "log",
        "m3u",
        "m3u8",
        "md",
        "opf",
        "pls",
        "properties",
        "sh",
        "sql",
        "srt",
        "svg",
        "toml",
        "ts",
        "xml",
        "yaml",
        "yml",
    )

/** The file that [intent] opens in the text editor, one of the rows shown; null for another intent. */
internal fun TabState.textToEdit(intent: PaneIntent): FsPath? {
    val act = (intent as? PaneIntent.Act)?.takeIf { it.action == SelectionAction.EditText }
    val row = act?.entry?.let { rowOf(it, act.from) }
    return row?.takeIf { it.entry.mayBeText && !it.isReadOnly }?.path
}

/** Opens the editor for [editing], once. It is a screen of the app's, so [onEditText] opens it. */
@Composable
internal fun OpenEditor(
    editing: FsPath?,
    onEditText: (FsPath) -> Unit,
    onOpened: () -> Unit,
) {
    val currentOnEditText by rememberUpdatedState(onEditText)
    val currentOnOpened by rememberUpdatedState(onOpened)
    LaunchedEffect(editing) {
        if (editing != null) {
            currentOnEditText(editing)
            currentOnOpened()
        }
    }
}
