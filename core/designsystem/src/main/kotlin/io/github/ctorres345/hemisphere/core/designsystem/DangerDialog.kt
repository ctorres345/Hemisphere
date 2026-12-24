package io.github.ctorres345.hemisphere.core.designsystem

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource

/**
 * Asks before something that cannot be undone (docs/design-system.md §10). [text] says what goes and that it
 * is for good; the [action] is drawn in `danger`, with its icon and label. Focus starts on Cancel, as in every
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
        OutlinedDialogButton(action.onClick, HemisphereTheme.colors.danger) {
            Icon(painterResource(action.icon), contentDescription = null, Modifier.size(HemisphereSizes.buttonIcon))
            Spacer(Modifier.width(HemisphereSpacing.s))
            Text(action.label)
        }
    }
}
