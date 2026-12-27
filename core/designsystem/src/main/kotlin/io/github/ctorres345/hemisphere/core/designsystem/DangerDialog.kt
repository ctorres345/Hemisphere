package io.github.ctorres345.hemisphere.core.designsystem

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Asks before something that cannot be undone (docs/design-system.md §10). [text] says what goes and that it
 * is for good; the [action] is a gray button in `danger`, with its icon and label. Focus starts on Cancel, as in every
 * [QuestionDialog], so a second press of the button that opened the dialog deletes nothing.
 */
@Composable
fun DangerDialog(
    title: String,
    text: String,
    action: DangerAction,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    QuestionDialog(title, text, onDismiss, modifier) {
        GrayButton(action.label, action.onClick, danger = true, icon = action.icon)
    }
}
