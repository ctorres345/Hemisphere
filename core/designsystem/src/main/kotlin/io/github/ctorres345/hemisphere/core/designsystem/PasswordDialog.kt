package io.github.ctorres345.hemisphere.core.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation

/**
 * Asks for the password of an archive (docs/design-system.md §13). What is typed is kept here only, and not over a
 * rotation: a saved state could end up on the disk.
 */
@Composable
fun PasswordDialog(
    question: PasswordQuestion,
    onSubmit: (String) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var password by remember { mutableStateOf("") }
    var isShown by remember { mutableStateOf(false) }
    val submit = { if (password.isNotEmpty() && !question.isChecking) onSubmit(password) }
    FormDialog(stringResource(R.string.designsystem_password_title), onDismiss, modifier) {
        Text(
            text = stringResource(R.string.designsystem_password_text, question.archive),
            style = HemisphereTheme.typography.body,
            color = HemisphereTheme.colors.textSecondary,
        )
        PasswordField(password, isShown, question, onChange = { password = it }, onDone = submit)
        CheckRow(
            text = stringResource(R.string.designsystem_password_show),
            checked = isShown,
            onChange = { isShown = it },
        )
        if (question.isChecking) Checking() else FormProblem(question.problemText())
        Row(
            modifier = Modifier.align(Alignment.End),
            horizontalArrangement = Arrangement.spacedBy(HemisphereSpacing.s),
        ) {
            CompactButtons {
                OutlinedDialogButton(onDismiss, HemisphereTheme.colors.textPrimary) {
                    Text(stringResource(R.string.designsystem_cancel))
                }
                // Not off while the password is checked: that would take the focus away.
                UnlockButton(onClick = submit, enabled = password.isNotEmpty())
            }
        }
    }
}

@Composable
private fun PasswordQuestion.problemText(): String? =
    if (isWrong) stringResource(R.string.designsystem_password_wrong) else problem

@Composable
private fun Checking() {
    FormStatus {
        Text(
            text = stringResource(R.string.designsystem_password_checking),
            style = HemisphereTheme.typography.meta,
            color = HemisphereTheme.colors.textSecondary,
        )
    }
}

@Composable
private fun PasswordField(
    password: String,
    isShown: Boolean,
    question: PasswordQuestion,
    onChange: (String) -> Unit,
    onDone: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos {}
        focus.requestFocus()
    }
    val label = stringResource(R.string.designsystem_password_field)
    OutlinedTextField(
        value = password,
        onValueChange = onChange,
        readOnly = question.isChecking,
        isError = !question.isChecking && (question.isWrong || question.problem != null),
        singleLine = true,
        textStyle = HemisphereTheme.typography.body,
        shape = HemisphereShapes.row,
        visualTransformation = if (isShown) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = PASSWORD_KEYBOARD,
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        modifier =
            Modifier
                .fillMaxWidth()
                .focusRequester(focus)
                .leavesWithUpAndDown()
                .focusRing(placement = FocusRingPlacement.Outside)
                .semantics { contentDescription = label },
    )
}

/** As for a password anywhere: the keyboard neither suggests words nor learns this one. */
private val PASSWORD_KEYBOARD =
    KeyboardOptions(
        capitalization = KeyboardCapitalization.None,
        autoCorrectEnabled = false,
        keyboardType = KeyboardType.Password,
        imeAction = ImeAction.Done,
    )

@Composable
private fun UnlockButton(
    onClick: () -> Unit,
    enabled: Boolean,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = HemisphereShapes.row,
        contentPadding = PaddingValues(horizontal = HemisphereSpacing.l),
        modifier =
            Modifier
                .focusRing(placement = FocusRingPlacement.Outside)
                .heightIn(min = HemisphereSizes.button),
    ) { Text(stringResource(R.string.designsystem_password_unlock)) }
}
