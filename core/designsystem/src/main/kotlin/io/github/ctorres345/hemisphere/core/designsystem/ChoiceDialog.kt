package io.github.ctorres345.hemisphere.core.designsystem

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester

/**
 * Asks what to do when there is more than one way to go on. [dismiss] is the button that changes nothing, where
 * a gamepad's focus starts; it comes first, then the [choices] in order. The last one that loses nothing is
 * the main button.
 */
@Composable
fun ChoiceDialog(
    title: String,
    text: String,
    choices: List<DialogChoice>,
    dismiss: DialogChoice,
    modifier: Modifier = Modifier,
) {
    val start = remember { FocusRequester() }
    val main = choices.lastOrNull { !it.danger }
    HemisphereDialog(
        title = title,
        onDismiss = dismiss.onClick,
        startsOn = start,
        modifier = modifier,
        dismissButton = {
            PlainButton(dismiss.label, dismiss.onClick, Modifier.focusRequester(start))
        },
        confirmButton = {
            choices.forEach { choice ->
                if (choice === main) {
                    FilledButton(choice.label, choice.onClick)
                } else {
                    GrayButton(choice.label, choice.onClick, danger = choice.danger)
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
