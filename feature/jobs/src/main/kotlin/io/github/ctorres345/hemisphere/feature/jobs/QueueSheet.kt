package io.github.ctorres345.hemisphere.feature.jobs

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.ZeroCornerSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereShapes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.designsystem.reportsInput
import io.github.ctorres345.hemisphere.core.domain.jobs.ObservedJob

/** The queue sheet in its window. */
@Composable
internal fun QueueSheet(
    state: QueueUiState,
    onIntent: (QueueIntent) -> Unit,
) = JobSheet(onClose = { onIntent(QueueIntent.Close) }) { QueueSheetContent(state, onIntent, it) }

/**
 * The window of the queue sheet and the conflict sheet: a bottom sheet on a phone, a centered dialog on a
 * handheld (prototype `.sheet`). Both are windows of their own, so they trap focus, close on Back, and hand
 * focus back to the chip. [content] puts the modifier it gets on its root.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun JobSheet(
    onClose: () -> Unit,
    content: @Composable (Modifier) -> Unit,
) {
    val window = LocalWindowInfo.current.containerSize
    val (width, height) = with(LocalDensity.current) { window.width.toDp() to window.height.toDp() }
    val colors = HemisphereTheme.colors
    if (width >= HemisphereSizes.dualMinWidth) {
        Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(
                shape = HemisphereShapes.sheet,
                color = colors.surfaceOverlay,
                contentColor = colors.textPrimary,
                modifier =
                    Modifier
                        .width(HemisphereSizes.sheetWidth)
                        .heightIn(max = height * MAX_SHARE_OF_WINDOW)
                        .reportsInput(),
            ) {
                content(Modifier.padding(top = HemisphereSpacing.l))
            }
        }
    } else {
        ModalBottomSheet(
            onDismissRequest = onClose,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            shape = HemisphereShapes.sheet.copy(bottomStart = ZeroCornerSize, bottomEnd = ZeroCornerSize),
            containerColor = colors.surfaceOverlay,
            contentColor = colors.textPrimary,
            dragHandle = { Grab() },
        ) {
            content(Modifier.heightIn(max = height * MAX_SHARE_OF_WINDOW).reportsInput())
        }
    }
}

/** The handle on top of a phone's sheet (prototype `.grab`). */
@Composable
internal fun Grab() {
    Box(
        Modifier
            .padding(vertical = HemisphereSpacing.s)
            .width(HemisphereSizes.sheetGrabWidth)
            .height(HemisphereSizes.sheetGrab)
            .background(HemisphereTheme.colors.borderStrong, CircleShape),
    )
}

/**
 * What the sheet holds: the active jobs, then the finished ones with Clear, then Close. With a gamepad or a
 * keyboard, focus starts on the first job's Pause, Resume or Answer, or on those of the job whose question the
 * user just left. When the focused button goes away (its job ended,
 * say), focus moves to Close: never to a Cancel that the user did not choose.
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
    LaunchedEffect(showsFocus, hasFocus, mayTakeFocus) {
        if (showsFocus && mayTakeFocus && !hasFocus) {
            close.requestFocusOnceLaidOut()
        }
    }
    val startRow = state.active.indexOfFirst { it.state.id == state.startOn }.coerceAtLeast(0)
    val title = stringResource(R.string.queue_title)
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .semantics { paneTitle = title }
                .onFocusChanged { hasFocus = it.hasFocus }
                .focusProperties { onEnter = { if (!starting) close.requestFocus() } }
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
            // The rows come after the "In progress" label.
            state = rememberLazyListState(initialFirstVisibleItemIndex = if (startRow == 0) 0 else startRow + 1),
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

private val FOCUS_RING_CLEARANCE = HemisphereSpacing.xs

private const val MAX_SHARE_OF_WINDOW = 0.85f
