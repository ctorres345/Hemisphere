package io.github.ctorres345.hemisphere.feature.editor

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.ctorres345.hemisphere.core.domain.text.ReadOnlyReason
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.LineEnding
import io.github.ctorres345.hemisphere.core.model.TextEncoding
import io.github.ctorres345.hemisphere.core.model.TextFormat

@Composable
internal fun statusText(
    state: EditorUiState,
    document: EditorDocument,
): String =
    listOfNotNull(
        encodingName(document.format),
        stringResource(document.format.lineEnding.label),
        when {
            document.readOnly != null -> stringResource(document.readOnly.label)
            !document.canSave -> stringResource(ReadOnlyReason.Storage.label)
            state.saving -> stringResource(R.string.editor_saving)
            document.isDirty -> stringResource(R.string.editor_not_saved)
            else -> null
        },
    ).joinToString(" · ")

@Composable
internal fun encodingName(format: TextFormat): String {
    val name =
        stringResource(
            when (format.encoding) {
                TextEncoding.Utf8 -> R.string.editor_encoding_utf8
                TextEncoding.Utf16Le -> R.string.editor_encoding_utf16_le
                TextEncoding.Utf16Be -> R.string.editor_encoding_utf16_be
                TextEncoding.Latin1 -> R.string.editor_encoding_latin1
            },
        )
    return if (format.hasMark) stringResource(R.string.editor_encoding_with_mark, name) else name
}

private val LineEnding.label: Int
    @StringRes get() =
        when (this) {
            LineEnding.Lf -> R.string.editor_lines_lf
            LineEnding.CrLf -> R.string.editor_lines_crlf
            LineEnding.Cr -> R.string.editor_lines_cr
            LineEnding.Mixed -> R.string.editor_lines_mixed
        }

private val ReadOnlyReason.label: Int
    @StringRes get() =
        when (this) {
            ReadOnlyReason.TooLarge -> R.string.editor_read_only_large
            ReadOnlyReason.LongLines -> R.string.editor_read_only_long_lines
            ReadOnlyReason.Storage -> R.string.editor_read_only_storage
        }

@Composable
internal fun OpenProblem.text(): String =
    stringResource(
        when (this) {
            OpenProblem.NotText -> R.string.editor_open_not_text
            OpenProblem.Failed(FsError.FileTooLarge) -> R.string.editor_open_too_large
            OpenProblem.Failed(FsError.NotFound) -> R.string.editor_open_not_found
            OpenProblem.Failed(FsError.VolumeUnavailable) -> R.string.editor_open_storage_gone
            OpenProblem.Failed(FsError.AccessDenied) -> R.string.editor_open_denied
            is OpenProblem.Failed -> R.string.editor_open_failed
        },
    )

@Composable
internal fun EditorMessage.Kind.text(): String =
    when (this) {
        EditorMessage.Kind.Saved -> stringResource(R.string.editor_message_saved)
        is EditorMessage.Kind.SavedCopy -> stringResource(R.string.editor_message_saved_copy, name)
        EditorMessage.Kind.Restored -> stringResource(R.string.editor_message_restored)
        EditorMessage.Kind.InUse -> stringResource(R.string.editor_message_in_use)
        EditorMessage.Kind.BrokenText -> stringResource(R.string.editor_message_broken_text)
        EditorMessage.Kind.DraftNotKept -> stringResource(R.string.editor_message_draft_not_kept)
        is EditorMessage.Kind.NotSaved -> stringResource(error.saveText)
    }

private val FsError.saveText: Int
    @StringRes get() =
        when (this) {
            FsError.NoSpace -> R.string.editor_save_no_space
            FsError.VolumeUnavailable -> R.string.editor_save_storage_gone
            FsError.ReadOnly, FsError.AccessDenied -> R.string.editor_save_read_only
            FsError.InternalStorageFull -> R.string.editor_save_internal_full
            else -> R.string.editor_save_failed
        }
