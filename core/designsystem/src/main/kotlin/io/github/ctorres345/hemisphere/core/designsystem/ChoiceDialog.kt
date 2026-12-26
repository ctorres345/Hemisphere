package io.github.ctorres345.hemisphere.core.designsystem

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester

/**
 * Asks what to do when there is more than one way to go on. [dismiss] is the button that changes nothing, where
 * a gamepad's focus starts; it comes first, then the [choices] in order.
 */
@Composable
fun ChoiceDialog(
    title: String,
    text: String,
    choices: List<DialogChoice>,
    dismiss: DialogChoice,
    modifier: Modifier = Modifier,
) {
    val colors = HemisphereTheme.colors
    val start = remember { FocusRequester() }
    HemisphereDialog(
        title = title,
        onDismiss = dismiss.onClick,
        startsOn = start,
        modifier = modifier,
        dismissButton = {
            OutlinedDialogButton(dismiss.onClick, colors.textPrimary, Modifier.focusRequester(start)) {
                Text(dismiss.label)
            }
        },
        confirmButton = {
            choices.forEach { choice ->
                OutlinedDialogButton(choice.onClick, if (choice.danger) colors.danger else colors.textPrimary) {
                    Text(choice.label)
                }
            }
        },
    ) { Text(text, style = HemisphereTheme.typography.body) }
}

/** One button of a [ChoiceDialog]. With [danger] it loses something for good. */
class DialogChoice(
    val label: String,
    val danger: Boolean = false,
    val onClick: () -> Unit,
)
