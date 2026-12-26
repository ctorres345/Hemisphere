package io.github.ctorres345.hemisphere.feature.browser.rename

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.key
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
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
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
import io.github.ctorres345.hemisphere.core.model.stemLength
import io.github.ctorres345.hemisphere.feature.browser.BrowserIntent
import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState
import io.github.ctorres345.hemisphere.feature.browser.FilledButton
import io.github.ctorres345.hemisphere.feature.browser.OutlineButton
import io.github.ctorres345.hemisphere.feature.browser.R
import io.github.ctorres345.hemisphere.feature.browser.leavesWithUpAndDown

/** Shows the dialog for a rename or a new folder, file or zip while one is open. */
@Composable
internal fun NameDialogHost(
    state: BrowserUiState,
    onIntent: (BrowserIntent) -> Unit,
) {
    val dialog = state.naming ?: return
    val listing = state.panes[dialog.pane]?.tab?.listing
    val problem = remember(dialog, listing, state.volumes) { state.nameProblem() }
    val onNameIntent: (NameIntent) -> Unit = remember(onIntent) { { onIntent(BrowserIntent.Naming(it)) } }
    val form =
        NameForm(
            title = dialog.titleRes(),
            confirm = dialog.confirmRes(),
            name = dialog.name,
            selected = stemLength(dialog.name, dialog.entry?.kind ?: dialog.creates),
            problem = problem,
            refusal = dialog.refusal,
            readOnly = dialog.submitting,
        )
    key(dialog.pane, dialog.folder, dialog.entry) { NameFormDialog(form, onNameIntent) }
}

/**
 * What a dialog that asks for one name shows. It opens with the first [selected] characters of [name] selected. A
 * [problem] keeps it from being confirmed; a [refusal] of the last try does not.
 */
internal data class NameForm(
    @StringRes val title: Int,
    @StringRes val confirm: Int,
    val name: String,
    val selected: Int,
    val problem: NameProblem?,
    val refusal: NameProblem? = null,
    val readOnly: Boolean = false,
)

/** Asks for one name. The caller gives it a key, as what is typed is kept here for as long as it shows. */
@Composable
internal fun NameFormDialog(
    form: NameForm,
    onIntent: (NameIntent) -> Unit,
) {
    Dialog(
        onDismissRequest = { onIntent(NameIntent.Dismiss) },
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
            NameFormContent(form, onIntent)
        }
    }
}

@Composable
private fun NameFormContent(
    form: NameForm,
    onIntent: (NameIntent) -> Unit,
) {
    val title = stringResource(form.title)
    Column(
        modifier =
            Modifier
                .semantics { paneTitle = title }
                .verticalScroll(rememberScrollState())
                .padding(HemisphereSpacing.l),
        verticalArrangement = Arrangement.spacedBy(HemisphereSpacing.m),
    ) {
        Text(title, style = HemisphereTheme.typography.title, modifier = Modifier.semantics { heading() })
        val shown = form.problem ?: form.refusal
        val confirm = remember { FocusRequester() }
        val confirmUnlessOff = if (form.problem == null) confirm else FocusRequester.Default
        NameField(form, shown != null, onIntent, Modifier.focusProperties { down = confirmUnlessOff })
        ProblemLine(shown)
        Row(
            modifier = Modifier.align(Alignment.End),
            horizontalArrangement = Arrangement.spacedBy(HemisphereSpacing.s),
        ) {
            OutlineButton(stringResource(R.string.name_cancel), { onIntent(NameIntent.Dismiss) })
            FilledButton(
                text = stringResource(form.confirm),
                onClick = { onIntent(NameIntent.Confirm) },
                modifier = Modifier.focusRequester(confirm),
                enabled = form.problem == null,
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
    form: NameForm,
    isError: Boolean,
    onIntent: (NameIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val initial = TextFieldValue(form.name, TextRange(0, form.selected))
    var value by rememberSaveable(stateSaver = saverOr(initial)) { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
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
        readOnly = form.readOnly,
        isError = isError,
        singleLine = true,
        textStyle = HemisphereTheme.typography.body,
        shape = HemisphereShapes.row,
        keyboardOptions = NAME_KEYBOARD,
        keyboardActions = KeyboardActions(onDone = { onIntent(NameIntent.Confirm) }),
        modifier =
            modifier
                .fillMaxWidth()
                .focusRequester(focus)
                .leavesWithUpAndDown()
                .focusRing(placement = FocusRingPlacement.Outside)
                .semantics { contentDescription = label },
    )
}

/** A name is saved as typed: with autocorrect on, Enter would first swap the word for the keyboard's own guess. */
internal val NAME_KEYBOARD =
    KeyboardOptions(
        capitalization = KeyboardCapitalization.None,
        autoCorrectEnabled = false,
        imeAction = ImeAction.Done,
    )

/** Restores the field after a rotation; [initial] when the saved text is of another dialog, gone with the process. */
private fun saverOr(initial: TextFieldValue): Saver<TextFieldValue, Any> =
    Saver(
        save = { with(TextFieldValue.Saver) { save(it) } },
        restore = { saved -> TextFieldValue.Saver.restore(saved)?.takeIf { it.text == initial.text } ?: initial },
    )

private fun TextFieldValue.withoutLineBreaks() = copy(text = text.replace('\n', ' '))

@StringRes
private fun NameDialog.titleRes(): Int =
    when {
        entry != null -> R.string.action_rename
        packs.isNotEmpty() -> R.string.action_compress
        creates == Entry.Kind.File -> R.string.new_file
        else -> R.string.new_folder
    }

@StringRes
private fun NameDialog.confirmRes(): Int =
    if (entry == null && packs.isEmpty()) R.string.name_create else titleRes()
