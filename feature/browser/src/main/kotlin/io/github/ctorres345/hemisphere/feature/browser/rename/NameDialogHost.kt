package io.github.ctorres345.hemisphere.feature.browser.rename

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.ctorres345.hemisphere.core.designsystem.FocusRingPlacement
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereShapes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.focusRing
import io.github.ctorres345.hemisphere.core.designsystem.reportsInput
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.feature.browser.BrowserIntent
import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState
import io.github.ctorres345.hemisphere.feature.browser.R

/** Shows the rename or new folder dialog while one is open. */
@Composable
internal fun NameDialogHost(
    state: BrowserUiState,
    onIntent: (BrowserIntent) -> Unit,
) {
    val dialog = state.naming ?: return
    val listing = state.panes[dialog.pane]?.tab?.listing
    val problem = remember(dialog, listing, state.volumes) { state.nameProblem() }
    val onNameIntent: (NameIntent) -> Unit = remember(onIntent) { { onIntent(BrowserIntent.Naming(it)) } }
    Dialog(
        onDismissRequest = { onNameIntent(NameIntent.Dismiss) },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = HemisphereShapes.sheet,
            color = HemisphereTheme.colors.surfaceOverlay,
            contentColor = HemisphereTheme.colors.textPrimary,
            modifier =
                Modifier
                    .padding(horizontal = HemisphereSpacing.l)
                    .widthIn(max = HemisphereSizes.sheetWidth)
                    .fillMaxWidth()
                    .reportsInput(),
        ) {
            key(dialog.pane, dialog.folder, dialog.entry) { NameDialogContent(dialog, problem, onNameIntent) }
        }
    }
}

@Composable
private fun NameDialogContent(
    dialog: NameDialog,
    problem: NameProblem?,
    onIntent: (NameIntent) -> Unit,
) {
    val renames = dialog.entry != null
    val title = stringResource(if (renames) R.string.action_rename else R.string.new_folder)
    Column(
        modifier =
            Modifier
                .semantics { paneTitle = title }
                .verticalScroll(rememberScrollState())
                .padding(HemisphereSpacing.l),
        verticalArrangement = Arrangement.spacedBy(HemisphereSpacing.m),
    ) {
        Text(title, style = HemisphereTheme.typography.title, modifier = Modifier.semantics { heading() })
        val shown = problem ?: dialog.refusal
        val confirm = remember { FocusRequester() }
        val confirmUnlessOff = if (problem == null) confirm else FocusRequester.Default
        NameField(dialog, shown != null, onIntent, Modifier.focusProperties { down = confirmUnlessOff })
        ProblemLine(shown)
        Row(
            modifier = Modifier.align(Alignment.End),
            horizontalArrangement = Arrangement.spacedBy(HemisphereSpacing.s),
        ) {
            CancelButton(onClick = { onIntent(NameIntent.Dismiss) })
            ConfirmButton(
                text = stringResource(if (renames) R.string.action_rename else R.string.name_create),
                enabled = problem == null,
                onClick = { onIntent(NameIntent.Confirm) },
                modifier = Modifier.focusRequester(confirm),
            )
        }
    }
}

@Composable
private fun ProblemLine(problem: NameProblem?) {
    Row(
        modifier =
            Modifier
                .heightIn(min = HemisphereSpacing.l)
                .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(HemisphereSpacing.xs),
    ) {
        if (problem != null) {
            val danger = HemisphereTheme.colors.danger
            Icon(painterResource(R.drawable.ic_info), contentDescription = null, tint = danger)
            Text(problem.text(), style = HemisphereTheme.typography.meta, color = danger)
        }
    }
}

/** The text is kept here and reported to the ViewModel: the keyboard needs each change back at once. */
@Composable
private fun NameField(
    dialog: NameDialog,
    isError: Boolean,
    onIntent: (NameIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val initial = TextFieldValue(dialog.name, TextRange(0, dialog.lengthWithoutExtension()))
    var value by rememberSaveable(stateSaver = saverOr(initial)) { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    LaunchedEffect(Unit) {
        withFrameNanos {}
        focus.requestFocus()
    }
    val label = stringResource(R.string.name_field)
    OutlinedTextField(
        value = value,
        onValueChange = {
            val typed = it.withoutLineBreaks()
            val changed = typed.text != value.text
            value = typed
            if (changed) onIntent(NameIntent.Edit(typed.text))
        },
        readOnly = dialog.submitting,
        isError = isError,
        singleLine = true,
        textStyle = HemisphereTheme.typography.body,
        shape = HemisphereShapes.row,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onIntent(NameIntent.Confirm) }),
        modifier =
            modifier
                .fillMaxWidth()
                .focusRequester(focus)
                // A text field keeps Up and Down for its cursor, which would trap a gamepad in it.
                .onPreviewKeyEvent { event ->
                    val direction =
                        when (event.key) {
                            Key.DirectionDown -> FocusDirection.Down
                            Key.DirectionUp -> FocusDirection.Up
                            else -> null
                        }
                    if (direction != null && event.type == KeyEventType.KeyDown) focusManager.moveFocus(direction)
                    direction != null
                }.focusRing(placement = FocusRingPlacement.Outside)
                .semantics { contentDescription = label },
    )
}

/** Restores the field after a rotation; [initial] when the saved text is of another dialog, gone with the process. */
private fun saverOr(initial: TextFieldValue): Saver<TextFieldValue, Any> =
    Saver(
        save = { with(TextFieldValue.Saver) { save(it) } },
        restore = { saved -> TextFieldValue.Saver.restore(saved)?.takeIf { it.text == initial.text } ?: initial },
    )

private fun TextFieldValue.withoutLineBreaks() = copy(text = text.replace('\n', ' '))

private fun NameDialog.lengthWithoutExtension(): Int {
    val dot = if (entry?.kind == Entry.Kind.File) name.lastIndexOf('.') else -1
    return if (dot > 0) dot else name.length
}

@Composable
private fun CancelButton(onClick: () -> Unit) {
    CompactButtons {
        OutlinedButton(
            onClick = onClick,
            shape = HemisphereShapes.row,
            border = BorderStroke(HemisphereSizes.border, HemisphereTheme.colors.borderStrong),
            contentPadding = BUTTON_PADDING,
            modifier = buttonModifier,
        ) { Text(stringResource(R.string.name_cancel), color = HemisphereTheme.colors.textPrimary) }
    }
}

@Composable
private fun ConfirmButton(
    text: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    CompactButtons {
        Button(
            onClick = onClick,
            enabled = enabled,
            shape = HemisphereShapes.row,
            contentPadding = BUTTON_PADDING,
            modifier = modifier.then(buttonModifier),
        ) { Text(text) }
    }
}

/** Material would reserve 48dp around the 40dp button and the ring would float; touch reaches 48dp anyway. */
@Composable
private fun CompactButtons(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified, content)
}

private val buttonModifier =
    Modifier.focusRing(placement = FocusRingPlacement.Outside).heightIn(min = HemisphereSizes.button)

private val BUTTON_PADDING = PaddingValues(horizontal = HemisphereSpacing.l)
