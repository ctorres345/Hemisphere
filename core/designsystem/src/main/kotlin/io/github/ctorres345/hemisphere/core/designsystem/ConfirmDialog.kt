package io.github.ctorres345.hemisphere.core.designsystem

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.DialogProperties

/**
 * Asks before something that has a side effect the user may not expect, and that can be put right after. For
 * something that cannot be undone, use [DangerDialog]. The way in for a gamepad is the same: focus starts on Cancel.
 */
@Composable
fun ConfirmDialog(
    title: String,
    text: String,
    action: ConfirmAction,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    QuestionDialog(title, text, onDismiss, modifier) {
        OutlinedDialogButton(action.onClick, HemisphereTheme.colors.textPrimary) { Text(action.label) }
    }
}

/** The button of a [ConfirmDialog] or a [ReportDialog] that goes on. */
class ConfirmAction(
    val label: String,
    val onClick: () -> Unit,
)

/**
 * A title, a text, Cancel and the [confirmButton]. With a gamepad or a keyboard, focus starts on Cancel, so a
 * second press of the button that opened the dialog does nothing. A press that started before the dialog opened,
 * as of a button still held down, does nothing in it either.
 */
@Composable
internal fun QuestionDialog(
    title: String,
    text: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    confirmButton: @Composable () -> Unit,
) {
    val cancel = remember { FocusRequester() }
    HemisphereDialog(
        title = title,
        onDismiss = onDismiss,
        startsOn = cancel,
        modifier = modifier,
        dismissButton = {
            OutlinedDialogButton(onDismiss, HemisphereTheme.colors.textPrimary, Modifier.focusRequester(cancel)) {
                Text(stringResource(R.string.designsystem_cancel))
            }
        },
        confirmButton = confirmButton,
    ) { Text(text, style = HemisphereTheme.typography.body) }
}

/**
 * The look of every dialog, and its way in: with a gamepad or a keyboard, focus starts on [startsOn], and a press
 * that started before the dialog opened does nothing in it.
 */
@Suppress("LongParameterList") // The parts of Material's AlertDialog, which it wraps.
@Composable
internal fun HemisphereDialog(
    title: String,
    onDismiss: () -> Unit,
    startsOn: FocusRequester,
    dismissButton: @Composable () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    properties: DialogProperties = DialogProperties(),
    content: @Composable () -> Unit,
) {
    val colors = HemisphereTheme.colors
    val showsFocus = LocalInputMode.current.showsFocus
    LaunchedEffect(showsFocus) {
        withFrameNanos {}
        if (showsFocus) startsOn.requestFocus()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = modifier.reportsInput().ignoresHeldPress(),
        title = { Text(title, style = HemisphereTheme.typography.title) },
        text = content,
        dismissButton = dismissButton,
        confirmButton = confirmButton,
        shape = HemisphereShapes.sheet,
        containerColor = colors.surfaceOverlay,
        titleContentColor = colors.textPrimary,
        textContentColor = colors.textSecondary,
        properties = properties,
    )
}

@Composable
internal fun OutlinedDialogButton(
    onClick: () -> Unit,
    color: Color,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    OutlinedButton(
        onClick = onClick,
        shape = HemisphereShapes.row,
        border = BorderStroke(HemisphereSizes.border, HemisphereTheme.colors.borderStrong),
        colors = ButtonDefaults.outlinedButtonColors(contentColor = color),
        contentPadding = PaddingValues(horizontal = HemisphereSpacing.l),
        modifier = modifier.focusRing().heightIn(min = HemisphereSizes.button),
    ) { content() }
}
