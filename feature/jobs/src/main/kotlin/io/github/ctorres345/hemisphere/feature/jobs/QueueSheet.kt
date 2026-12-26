package io.github.ctorres345.hemisphere.feature.jobs

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.designsystem.SheetWindow
import io.github.ctorres345.hemisphere.core.domain.jobs.ObservedJob

/** The queue sheet in its window. */
@Composable
internal fun QueueSheet(
    state: QueueUiState,
    onIntent: (QueueIntent) -> Unit,
) = SheetWindow(onClose = { onIntent(QueueIntent.Close) }) { QueueSheetContent(state, onIntent, it) }

/**
 * What the sheet holds: the active jobs, then the finished ones with Clear, then Close. With a gamepad or a
 * keyboard, focus starts on the first job's Pause, Resume or Answer, or on those of the job whose question the
 * user just left. When the focused button goes away (its job ended,
 * say), focus moves to that job's Answer if it now asks something, else to Close: never to a Cancel that the
 * user did not choose.
 */
@Composable
internal fun QueueSheetContent(
    state: QueueUiState,
    onIntent: (QueueIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val showsFocus = LocalInputMode.current.showsFocus
    val first = remember { FocusRequester() }
    val close = remember { FocusRequester() }
    var started by remember { mutableStateOf(false) }
    var starting by remember { mutableStateOf(false) }
    var hasFocus by remember { mutableStateOf(false) }
    val mayTakeFocus = started || state.active.isEmpty()
    val startRow = state.active.indexOfFirst { it.state.id == state.startOn }.coerceAtLeast(0)
    // The rows come after the "In progress" label.
    val list = rememberLazyListState(initialFirstVisibleItemIndex = if (startRow == 0) 0 else startRow + 1)
    val asking = state.active.getOrNull(startRow)?.takeIf { it.question() != null }
    val fallback = { if (asking != null && list.shows(asking)) first else close }
    LaunchedEffect(showsFocus, hasFocus, mayTakeFocus) {
        if (showsFocus && mayTakeFocus && !hasFocus) fallback().requestFocusOnceLaidOut()
    }
    val title = stringResource(R.string.queue_title)
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .semantics { paneTitle = title }
                .onFocusChanged { hasFocus = it.hasFocus }
                .focusProperties { onEnter = { if (!starting) fallback().requestFocus() } }
                .focusGroup()
                .padding(start = HemisphereSpacing.m, end = HemisphereSpacing.m, bottom = HemisphereSpacing.l),
        verticalArrangement = Arrangement.spacedBy(HemisphereSpacing.m),
    ) {
        Text(
            text = title,
            style = HemisphereTheme.typography.title,
            color = HemisphereTheme.colors.textPrimary,
            modifier = Modifier.padding(horizontal = FOCUS_RING_CLEARANCE).semantics { heading() },
        )
        if (state.changeFailed) ChangeFailed()
        LazyColumn(
            Modifier.weight(1f, fill = false),
            state = list,
            contentPadding = PaddingValues(horizontal = FOCUS_RING_CLEARANCE),
        ) {
            activeJobs(state.active, onIntent, startRow, first) {
                LaunchedEffect(showsFocus) {
                    if (showsFocus && !started) {
                        starting = true
                        (if (state.active[startRow].offersMoreThanCancel) first else close).requestFocusOnceLaidOut()
                        starting = false
                        started = true
                    }
                }
            }
            finishedJobs(state.finished, onIntent)
        }
        SheetButton(
            text = stringResource(R.string.queue_close),
            onClick = { onIntent(QueueIntent.Close) },
            modifier = Modifier.align(Alignment.End).padding(horizontal = FOCUS_RING_CLEARANCE).focusRequester(close),
        )
    }
}

private fun LazyListState.shows(job: ObservedJob): Boolean =
    layoutInfo.visibleItemsInfo.any { it.key == job.state.id.value }

@Composable
internal fun ChangeFailed() {
    IconStateLabel(
        Tone.Danger,
        R.string.queue_change_failed,
        Modifier.padding(horizontal = FOCUS_RING_CLEARANCE).semantics { liveRegion = LiveRegionMode.Polite },
    )
}

internal suspend fun FocusRequester.requestFocusOnceLaidOut() {
    withFrameNanos {}
    requestFocus()
}

private fun LazyListScope.activeJobs(
    jobs: List<ObservedJob>,
    onIntent: (QueueIntent) -> Unit,
    startRow: Int,
    startButton: FocusRequester,
    onStartRow: @Composable () -> Unit,
) {
    item(key = "active") {
        if (jobs.isEmpty()) {
            MetaText(stringResource(R.string.queue_empty))
        } else {
            SectionLabel(stringResource(R.string.queue_in_progress))
        }
    }
    itemsIndexed(jobs, key = { _, job -> job.state.id.value }) { index, job ->
        if (index > 0) RowDivider()
        if (index == startRow) onStartRow()
        ActiveJobRow(job, onIntent, startButton = startButton.takeIf { index == startRow })
    }
}

private fun LazyListScope.finishedJobs(
    jobs: List<ObservedJob>,
    onIntent: (QueueIntent) -> Unit,
) {
    if (jobs.isEmpty()) return
    item(key = "done") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionLabel(stringResource(R.string.queue_done), Modifier.weight(1f))
            SheetButton(
                text = stringResource(R.string.queue_clear),
                onClick = { onIntent(QueueIntent.ClearFinished) },
            )
        }
    }
    itemsIndexed(jobs, key = { _, job -> job.state.id.value }) { index, job ->
        if (index > 0) RowDivider()
        FinishedJobRow(job)
    }
}

@Composable
private fun SectionLabel(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        style = HemisphereTheme.typography.caption,
        color = HemisphereTheme.colors.textSecondary,
        modifier = modifier.padding(vertical = HemisphereSpacing.xs).semantics { heading() },
    )
}

@Composable
private fun RowDivider() {
    HorizontalDivider(thickness = HemisphereSizes.border, color = HemisphereTheme.colors.borderDefault)
}

internal val FOCUS_RING_CLEARANCE = HemisphereSpacing.xs
