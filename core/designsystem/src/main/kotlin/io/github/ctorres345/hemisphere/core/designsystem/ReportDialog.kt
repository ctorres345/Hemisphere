package io.github.ctorres345.hemisphere.core.designsystem

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.window.DialogProperties

/**
 * A long text to read before the user decides on it: Close or the [action]. The intro and the text scroll together,
 * so they fit a short screen. Focus starts on the text, where the D-pad scrolls and a press does nothing. A tap
 * beside the dialog does not close it, since the report can be gone then.
 */
@Composable
fun ReportDialog(
    report: Report,
    action: ConfirmAction,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = HemisphereTheme.colors
    val reading = remember { FocusRequester() }
    HemisphereDialog(
        title = report.title,
        onDismiss = onDismiss,
        startsOn = reading,
        modifier = modifier,
        properties = DialogProperties(dismissOnClickOutside = false),
        dismissButton = {
            OutlinedDialogButton(onDismiss, colors.textPrimary) { Text(stringResource(R.string.designsystem_close)) }
        },
        confirmButton = {
            OutlinedDialogButton(action.onClick, colors.textPrimary) { Text(action.label) }
        },
    ) {
        val scroll = rememberScrollState()
        Column(
            modifier =
                Modifier
                    .focusRequester(reading)
                    .focusRing(placement = FocusRingPlacement.Outside)
                    .scrollsWithDpad(scroll) { scroll.viewportSize }
                    .focusable()
                    .verticalScroll(scroll),
            verticalArrangement = Arrangement.spacedBy(HemisphereSpacing.m),
        ) {
            Text(report.intro, style = HemisphereTheme.typography.body)
            Text(report.text, style = HemisphereTheme.typography.meta, color = colors.textPrimary)
        }
    }
}
