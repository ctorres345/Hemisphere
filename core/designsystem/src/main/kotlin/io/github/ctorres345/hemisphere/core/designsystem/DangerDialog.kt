package io.github.ctorres345.hemisphere.core.designsystem

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource

/**
 * Asks before something that cannot be undone (docs/design-system.md §10). [text] says what goes and that it
 * is for good; the [action] is drawn in `danger`, with its icon and label. With a gamepad or
 * a keyboard, focus starts on Cancel, so a second press of the button that opened the dialog deletes nothing. A
 * press that started before the dialog opened, as of a button still held down, does nothing in it either.
 */
@Composable
fun DangerDialog(
    title: String,
    text: String,
    action: DangerAction,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = HemisphereTheme.colors
    val showsFocus = LocalInputMode.current.showsFocus
    val cancel = remember { FocusRequester() }
    LaunchedEffect(showsFocus) {
        withFrameNanos {}
        if (showsFocus) cancel.requestFocus()
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = modifier.reportsInput().ignoresHeldPress(),
        title = { Text(title, style = HemisphereTheme.typography.title) },
        text = { Text(text, style = HemisphereTheme.typography.body) },
        dismissButton = {
            OutlinedDialogButton(onDismiss, colors.textPrimary, Modifier.focusRequester(cancel)) {
                Text(stringResource(R.string.designsystem_cancel))
            }
        },
        confirmButton = {
            OutlinedDialogButton(action.onClick, colors.danger) {
                Icon(painterResource(action.icon), contentDescription = null, Modifier.size(HemisphereSizes.buttonIcon))
                Spacer(Modifier.width(HemisphereSpacing.s))
                Text(action.label)
            }
        },
        shape = HemisphereShapes.sheet,
        containerColor = colors.surfaceOverlay,
        titleContentColor = colors.textPrimary,
        textContentColor = colors.textSecondary,
    )
}

@Composable
private fun OutlinedDialogButton(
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
