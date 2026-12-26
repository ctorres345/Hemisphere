package io.github.ctorres345.hemisphere.feature.jobs

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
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
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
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
import io.github.ctorres345.hemisphere.core.designsystem.FocusRingPlacement
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereRowHeight
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereShapes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.designsystem.SheetWindow
import io.github.ctorres345.hemisphere.core.designsystem.focusRing
import io.github.ctorres345.hemisphere.core.model.ConflictChoice
import io.github.ctorres345.hemisphere.core.model.ConflictDetails

/** The conflict sheet in its window. Closing it leaves the question open: the job goes on waiting. */
@Composable
internal fun ConflictSheet(
    question: ConflictQuestion,
    changeFailed: Boolean,
    onIntent: (QueueIntent) -> Unit,
) = SheetWindow(onClose = { onIntent(QueueIntent.AnswerLater) }) {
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
    val scroll = rememberScrollState()
    val stops = remember(scroll) { SheetStops(scroll) }
    var hasFocus by remember { mutableStateOf(false) }
    LaunchedEffect(showsFocus, hasFocus) {
        if (showsFocus && !hasFocus) stops.keepBoth.requestFocusOnceLaidOut()
    }
    val title = stringResource(details.titleText)
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .semantics { paneTitle = title }
                .onFocusChanged { hasFocus = it.hasFocus }
                .focusProperties { onEnter = { if (!requestedFocusDirection.isTab) stops.keepBoth.requestFocus() } }
                .focusGroup()
                .padding(start = HemisphereSpacing.m, end = HemisphereSpacing.m, bottom = HemisphereSpacing.l),
        verticalArrangement = Arrangement.spacedBy(HemisphereSpacing.m),
    ) {
        ScrollingPart(question, changeFailed, onIntent, stops, Modifier.weight(1f, fill = false))
        if (details.canReplace && details.permanent) {
            Box(Modifier.padding(horizontal = FOCUS_RING_CLEARANCE)) {
                IconStateLabel(Tone.Danger, R.string.conflict_replace_permanent)
            }
        }
        Answers(
            question,
            onIntent,
            stops,
            Modifier
                .align(Alignment.End)
                .padding(horizontal = FOCUS_RING_CLEARANCE)
                // On a short screen the last thing above can be scrolled away, and the D-pad would skip it.
                .focusProperties {
                    onEnter = { if (!requestedFocusDirection.isTab) stops.keepBoth.requestFocus() }
                    onExit = { stops.after(requestedFocusDirection, question)?.requestFocus() }
                }.focusGroup(),
        )
    }
}

/** Tab and Shift+Tab go through every stop in turn, so they do not start on Keep both. */
private val FocusDirection.isTab: Boolean
    get() = this == FocusDirection.Next || this == FocusDirection.Previous

/** Where focus can be sent in the sheet. */
@Stable
private class SheetStops(
    val scroll: ScrollState,
) {
    val title = FocusRequester()
    val applyToAll = FocusRequester()
    val hints = FocusRequester()
    val skip = FocusRequester()
    val keepBoth = FocusRequester()

    /** Where focus goes from the answers: up to the one right above, or by Tab round to the first one. */
    fun after(
        direction: FocusDirection,
        question: ConflictQuestion,
    ): FocusRequester? {
        val checkbox = applyToAll.takeIf { question.mayAskAgain }
        return when (direction) {
            FocusDirection.Up -> hints.takeIf { scroll.scrolls && question.conflict.details.hasHints } ?: checkbox
            FocusDirection.Next -> title.takeIf { scroll.scrolls } ?: checkbox ?: skip
            else -> null
        }
    }
}

/** All that may be scrolled away on a short screen. What Replace deletes and the buttons may not. */
@Composable
private fun ScrollingPart(
    question: ConflictQuestion,
    changeFailed: Boolean,
    onIntent: (QueueIntent) -> Unit,
    stops: SheetStops,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.verticalScroll(stops.scroll).padding(horizontal = FOCUS_RING_CLEARANCE),
        verticalArrangement = Arrangement.spacedBy(HemisphereSpacing.m),
    ) {
        WhatIsAsked(question, changeFailed, Modifier.focusRequester(stops.title).stopWhenScrolling(stops.scroll))
        Comparison(question, Modifier.stopWhenScrolling(stops.scroll))
        if (question.mayAskAgain) {
            ApplyToAll(
                checked = question.applyToAll,
                onChange = { onIntent(QueueIntent.SetApplyToAll(it)) },
                modifier = Modifier.focusRequester(stops.applyToAll),
            )
        }
        AnswerHints(question.conflict.details, Modifier.focusRequester(stops.hints).stopWhenScrolling(stops.scroll))
    }
}

/** Lets a gamepad scroll to this text, where the window is too short to show all of the sheet. */
private fun Modifier.stopWhenScrolling(scroll: ScrollState): Modifier =
    focusRing(placement = FocusRingPlacement.Outside).focusable(enabled = scroll.scrolls)

/** Before the first layout the furthest position is not known yet. */
private val ScrollState.scrolls: Boolean
    get() = maxValue in 1..<Int.MAX_VALUE

@Composable
private fun WhatIsAsked(
    question: ConflictQuestion,
    changeFailed: Boolean,
    modifier: Modifier = Modifier,
) {
    val details = question.conflict.details
    Column(modifier, verticalArrangement = Arrangement.spacedBy(HemisphereSpacing.m)) {
        Text(
            text = stringResource(details.titleText),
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
    }
}

/** A button for each answer the conflict offers. */
@Composable
private fun Answers(
    question: ConflictQuestion,
    onIntent: (QueueIntent) -> Unit,
    stops: SheetStops,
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
                modifier =
                    when (choice) {
                        ConflictChoice.Skip -> Modifier.focusRequester(stops.skip)
                        ConflictChoice.KeepBoth -> Modifier.focusRequester(stops.keepBoth)
                        ConflictChoice.Replace -> Modifier
                    },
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
    modifier: Modifier = Modifier,
) {
    val colors = HemisphereTheme.colors
    val box = if (checked) colors.accent.fill else colors.borderStrong
    Row(
        modifier =
            modifier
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

/** That Replace keeps the old file in Trash, and the name Keep both would give. */
@Composable
private fun AnswerHints(
    details: ConflictDetails,
    modifier: Modifier = Modifier,
) {
    if (!details.hasHints) return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(HemisphereSpacing.xs)) {
        if (details.replacesIntoTrash) MetaText(stringResource(R.string.conflict_replace_hint))
        details.keepBothName?.let { MetaText(stringResource(R.string.conflict_keep_both_hint, it.isolated())) }
    }
}

private val ConflictDetails.replacesIntoTrash: Boolean
    get() = canReplace && !permanent

private val ConflictDetails.hasHints: Boolean
    get() = replacesIntoTrash || keepBothName != null
