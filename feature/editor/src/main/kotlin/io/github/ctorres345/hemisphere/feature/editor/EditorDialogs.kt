package io.github.ctorres345.hemisphere.feature.editor

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.ctorres345.hemisphere.core.designsystem.ChoiceDialog
import io.github.ctorres345.hemisphere.core.designsystem.DialogChoice

/** The question on screen. Its own Back changes nothing, as Keep editing or Cancel. */
@Composable
internal fun QuestionDialog(
    state: EditorUiState,
    onAnswer: (EditorAnswer) -> Unit,
) {
    val question = state.question ?: return
    val onDismiss = { onAnswer(EditorAnswer.Dismiss) }
    when (question) {
        EditorQuestion.Unsaved -> {
            ChoiceDialog(
                title = stringResource(R.string.editor_unsaved_title),
                text = stringResource(R.string.editor_unsaved_text, state.name),
                choices =
                    listOf(
                        DialogChoice(stringResource(R.string.editor_discard), danger = true) {
                            onAnswer(EditorAnswer.Discard)
                        },
                        if (state.document?.canSave == false) {
                            DialogChoice(stringResource(R.string.editor_save_copy)) { onAnswer(EditorAnswer.SaveCopy) }
                        } else {
                            DialogChoice(stringResource(R.string.editor_save)) { onAnswer(EditorAnswer.Save) }
                        },
                    ),
                dismiss = DialogChoice(stringResource(R.string.editor_keep_editing), onClick = onDismiss),
            )
        }

        EditorQuestion.Changed -> {
            ChoiceDialog(
                title = stringResource(R.string.editor_changed_title),
                text = stringResource(R.string.editor_changed_text, state.name),
                choices =
                    listOf(
                        DialogChoice(stringResource(R.string.editor_replace), danger = true) {
                            onAnswer(EditorAnswer.Replace)
                        },
                        DialogChoice(stringResource(R.string.editor_save_copy)) { onAnswer(EditorAnswer.SaveCopy) },
                    ),
                dismiss = DialogChoice(stringResource(R.string.editor_cancel), onClick = onDismiss),
            )
        }

        is EditorQuestion.CannotEncode -> {
            val encoding = state.document?.let { encodingName(it.format) }.orEmpty()
            ChoiceDialog(
                title = stringResource(R.string.editor_encoding_title),
                text = stringResource(R.string.editor_encoding_text, encoding),
                choices =
                    listOf(
                        DialogChoice(stringResource(R.string.editor_save_utf8)) { onAnswer(EditorAnswer.SaveUtf8) },
                    ),
                dismiss = DialogChoice(stringResource(R.string.editor_cancel), onClick = onDismiss),
            )
        }
    }
}
