package io.github.ctorres345.hemisphere.feature.jobs

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import io.github.ctorres345.hemisphere.core.designsystem.CheckRow
import io.github.ctorres345.hemisphere.core.designsystem.FocusRingPlacement
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.designsystem.SheetWindow
import io.github.ctorres345.hemisphere.core.designsystem.focusRing
import io.github.ctorres345.hemisphere.core.model.ConflictChoice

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
 * What a job asks when a name is taken: both entries side by side, whether the answer is for all, and a button for
 * each answer the conflict offers, which says what it does. With a gamepad or a keyboard, focus starts on Keep both,
 * which never loses data. All of it scrolls together, so the D-pad reaches each part on a short screen.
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
    val first = remember { FocusRequester() }
    val keepBoth = remember { FocusRequester() }
    var hasFocus by remember { mutableStateOf(false) }
    LaunchedEffect(showsFocus, hasFocus) {
        if (showsFocus && !hasFocus) keepBoth.requestFocusOnceLaidOut()
    }
    val title = details.title()
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .semantics { paneTitle = title }
                .onFocusChanged { hasFocus = it.hasFocus }
                .focusProperties { onEnter = { if (!requestedFocusDirection.isTab) keepBoth.requestFocus() } }
                .focusGroup()
                .padding(start = HemisphereSpacing.m, end = HemisphereSpacing.m, bottom = HemisphereSpacing.l)
                .verticalScroll(scroll)
                .padding(FOCUS_RING_CLEARANCE),
        verticalArrangement = Arrangement.spacedBy(HemisphereSpacing.m),
    ) {
        val firstWhenScrolling = if (scroll.scrolls) Modifier.focusRequester(first) else Modifier
        WhatIsAsked(title, details.target.name, changeFailed, firstWhenScrolling.stopWhenScrolling(scroll))
        ConflictTable(question, Modifier.stopWhenScrolling(scroll))
        if (question.mayAskAgain) {
            CheckRow(
                text = stringResource(R.string.conflict_apply_to_all),
                checked = question.applyToAll,
                onChange = { onIntent(QueueIntent.SetApplyToAll(it)) },
                modifier = if (scroll.scrolls) Modifier else Modifier.focusRequester(first),
            )
        }
        val hasStopsBefore = scroll.scrolls || question.mayAskAgain
        Answers(question, onIntent, keepBoth, afterLast = if (hasStopsBefore) first else keepBoth)
    }
}

/** A button for each answer the conflict offers. Tab goes from the last one to [afterLast], the sheet's first stop. */
@Composable
private fun Answers(
    question: ConflictQuestion,
    onIntent: (QueueIntent) -> Unit,
    keepBoth: FocusRequester,
    afterLast: FocusRequester,
) {
    Column(
        modifier =
            Modifier
                .focusProperties {
                    onExit = { if (requestedFocusDirection == FocusDirection.Next) afterLast.requestFocus() }
                }.focusGroup(),
        verticalArrangement = Arrangement.spacedBy(HemisphereSpacing.s),
    ) {
        ANSWERS.filter { it in question.conflict.details.choices }.forEach { choice ->
            ConflictChoiceButton(
                choice = choice,
                question = question,
                onClick = { onIntent(question.answer(choice)) },
                modifier = if (choice == ConflictChoice.KeepBoth) Modifier.focusRequester(keepBoth) else Modifier,
            )
        }
    }
}

/** The order on the sheet: the one that loses nothing comes first. */
private val ANSWERS = listOf(ConflictChoice.KeepBoth, ConflictChoice.Replace, ConflictChoice.Skip)

/** Tab and Shift+Tab go through every stop in turn, so they do not start on Keep both. */
private val FocusDirection.isTab: Boolean
    get() = this == FocusDirection.Next || this == FocusDirection.Previous

/** Lets a gamepad scroll to this text, where the window is too short to show all of the sheet. */
private fun Modifier.stopWhenScrolling(scroll: ScrollState): Modifier =
    focusRing(placement = FocusRingPlacement.Outside).focusable(enabled = scroll.scrolls)

/** Before the first layout the furthest position is not known yet. */
private val ScrollState.scrolls: Boolean
    get() = maxValue in 1..<Int.MAX_VALUE

@Composable
private fun WhatIsAsked(
    title: String,
    name: String?,
    changeFailed: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(HemisphereSpacing.xs)) {
        Text(
            text = title,
            style = HemisphereTheme.typography.title,
            color = HemisphereTheme.colors.textPrimary,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = name.orEmpty().isolated(),
            style = HemisphereTheme.typography.body,
            color = HemisphereTheme.colors.textSecondary,
        )
        if (changeFailed) ChangeFailed()
    }
}
