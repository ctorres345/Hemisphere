package io.github.ctorres345.hemisphere.feature.jobs

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereRowHeight
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereShapes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.designsystem.focusRing
import io.github.ctorres345.hemisphere.core.model.ConflictChoice
import io.github.ctorres345.hemisphere.core.model.ConflictDetails

/** The conflict sheet in its window. Closing it leaves the question open: the job goes on waiting. */
@Composable
internal fun ConflictSheet(
    question: ConflictQuestion,
    changeFailed: Boolean,
    onIntent: (QueueIntent) -> Unit,
) = JobSheet(onClose = { onIntent(QueueIntent.AnswerLater) }) {
    ConflictSheetContent(question, changeFailed, onIntent, it)
}

/**
 * What a job asks when a name is taken (prototype artboard "Conflict sheet"): both entries side by side, whether
 * the answer is for all, what the answers do, and a button for each answer the conflict offers. With a gamepad or
 * a keyboard, focus starts on Keep both, which never loses data.
 */
@Composable
internal fun ConflictSheetContent(
    question: ConflictQuestion,
    changeFailed: Boolean,
    onIntent: (QueueIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val details = question.conflict.details
    val showsFocus = LocalInputMode.current.showsFocus
    val keepBoth = remember { FocusRequester() }
    var hasFocus by remember { mutableStateOf(false) }
    LaunchedEffect(showsFocus, hasFocus) {
        if (showsFocus && !hasFocus) keepBoth.requestFocusOnceLaidOut()
    }
    val title = stringResource(details.titleText)
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .semantics { paneTitle = title }
                .onFocusChanged { hasFocus = it.hasFocus }
                .focusProperties { onEnter = { keepBoth.requestFocus() } }
                .focusGroup()
                .padding(start = HemisphereSpacing.l, end = HemisphereSpacing.l, bottom = HemisphereSpacing.l),
        verticalArrangement = Arrangement.spacedBy(HemisphereSpacing.m),
    ) {
        Column(
            modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(HemisphereSpacing.m),
        ) {
            Text(
                text = title,
                style = HemisphereTheme.typography.title,
                color = HemisphereTheme.colors.textPrimary,
                modifier = Modifier.semantics { heading() },
            )
            if (changeFailed) ChangeFailed()
            Column {
                MetaText(
                    details.target.name
                        .orEmpty()
                        .isolated(),
                )
                MetaText(question.job.kind.action(details.folder))
            }
            Comparison(question)
            if (question.mayAskAgain) {
                ApplyToAll(question.applyToAll, onChange = { onIntent(QueueIntent.SetApplyToAll(it)) })
            }
            WhatAnswersDo(details)
        }
        Answers(question, onIntent, keepBoth, Modifier.align(Alignment.End))
    }
}

/** A button for each answer the conflict offers. */
@Composable
private fun Answers(
    question: ConflictQuestion,
    onIntent: (QueueIntent) -> Unit,
    keepBoth: FocusRequester,
    modifier: Modifier = Modifier,
) {
    val details = question.conflict.details
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(HemisphereSpacing.s, Alignment.End),
        verticalArrangement = Arrangement.spacedBy(HemisphereSpacing.s),
    ) {
        details.choices.forEach { choice ->
            SheetButton(
                text = stringResource(choice.buttonText),
                onClick = { onIntent(question.answer(choice)) },
                modifier = if (choice == ConflictChoice.KeepBoth) Modifier.focusRequester(keepBoth) else Modifier,
                look = choice.look(details.permanent),
            )
        }
    }
}

/** The whole row toggles (prototype `.ckrow`). */
@Composable
private fun ApplyToAll(
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    val colors = HemisphereTheme.colors
    val box = if (checked) colors.accent.fill else colors.borderStrong
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .focusRing()
                .clip(HemisphereShapes.row)
                .toggleable(value = checked, role = Role.Checkbox, onValueChange = onChange)
                .heightIn(min = HemisphereRowHeight.default)
                .padding(horizontal = HemisphereSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(HemisphereSpacing.m),
    ) {
        Box(
            modifier =
                Modifier
                    .size(HemisphereSizes.checkbox)
                    .clip(HemisphereShapes.chip)
                    .then(if (checked) Modifier.background(box) else Modifier)
                    .border(HemisphereSizes.selectionCheckBorder, box, HemisphereShapes.chip),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) {
                Icon(
                    painter = painterResource(R.drawable.ic_check),
                    contentDescription = null,
                    tint = colors.accent.onFill,
                    modifier = Modifier.size(HemisphereSizes.checkGlyph),
                )
            }
        }
        Text(
            text = stringResource(R.string.conflict_apply_to_all),
            style = HemisphereTheme.typography.body,
            color = colors.textPrimary,
        )
    }
}

/** What Replace does with the old file, and the name Keep both would give. */
@Composable
private fun WhatAnswersDo(details: ConflictDetails) {
    val newName = details.keepBothName
    if (!details.canReplace && newName == null) return
    Column(verticalArrangement = Arrangement.spacedBy(HemisphereSpacing.xs)) {
        if (details.canReplace) {
            if (details.permanent) {
                IconStateLabel(Tone.Danger, R.string.conflict_replace_permanent)
            } else {
                MetaText(stringResource(R.string.conflict_replace_hint))
            }
        }
        if (newName != null) MetaText(stringResource(R.string.conflict_keep_both_hint, newName.isolated()))
    }
}
