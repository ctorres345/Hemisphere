package io.github.ctorres345.hemisphere.feature.jobs

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.PasswordDialog
import io.github.ctorres345.hemisphere.core.designsystem.PasswordQuestion
import io.github.ctorres345.hemisphere.core.domain.jobs.ObservedJob
import io.github.ctorres345.hemisphere.core.input.GamepadAction
import io.github.ctorres345.hemisphere.core.input.OnGamepadAction
import io.github.ctorres345.hemisphere.core.model.ArchivePassword
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.JobId

/**
 * The job queue around every screen (architecture §2): `app` puts it once at its root. While a job is
 * active the progress chip has its own row above [content], so it covers nothing on any screen. The row goes
 * away with the last active job; after a failure it stays until the user has seen that. The chip opens the
 * queue sheet, or the conflict sheet over it while a job waits for an answer.
 *
 * [askedFor] is the job whose question the user wants to answer from outside the app's screens (the
 * notification); [onAskedForShown] says that it was taken, so it is not shown twice.
 */
@Composable
fun QueueHost(
    viewModel: QueueViewModel,
    askedFor: JobId?,
    onAskedForShown: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val onShown by rememberUpdatedState(onAskedForShown)
    LaunchedEffect(viewModel, askedFor) {
        if (askedFor != null) {
            viewModel.onIntent(QueueIntent.ShowQuestion(askedFor))
            onShown()
        }
    }
    QueueFrame(state, viewModel::onIntent, modifier, content)
}

/** Says [job] with TalkBack each time it changes. It draws nothing, but TalkBack skips a node with no size. */
@Composable
private fun Announcement(job: ObservedJob?) {
    val context = LocalContext.current
    val text = remember(job, context) { job?.announcement(context).orEmpty() }
    Spacer(
        Modifier.size(HemisphereSizes.border).semantics {
            liveRegion = LiveRegionMode.Polite
            contentDescription = text
        },
    )
}

@Composable
private fun Modifier.statusBarTakenByChip(shown: Boolean): Modifier =
    if (shown) consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.Top)) else this

/** Stateless: state in, intents out. */
@Composable
internal fun QueueFrame(
    state: QueueUiState,
    onIntent: (QueueIntent) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val chip = state.chip
    OnGamepadAction { action -> (action == GamepadAction.Start).also { if (it) onIntent(QueueIntent.Open) } }
    Box(modifier) {
        Column(Modifier.fillMaxSize()) {
            if (chip != null) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            .background(HemisphereTheme.colors.surfaceCanvas)
                            .windowInsetsPadding(
                                WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top),
                            ).padding(horizontal = HemisphereSpacing.l, vertical = HemisphereSpacing.xs),
                    horizontalArrangement = Arrangement.End,
                ) {
                    JobChip(chip, onClick = { onIntent(QueueIntent.Open) })
                }
            }
            Box(Modifier.weight(1f).statusBarTakenByChip(shown = chip != null)) { content() }
        }
        Announcement(state.announced)
    }
    // One sheet at a time. Leaving the conflict sheet shows the queue sheet below it again.
    val question = state.question
    if (question != null) {
        ConflictSheet(question, state.changeFailed, onIntent)
    } else if (state.sheetOpen) {
        QueueSheet(state, onIntent)
    }
    state.password?.let { JobPasswordDialog(it, onIntent) }
}

@Composable
private fun JobPasswordDialog(
    asked: JobPassword,
    onIntent: (QueueIntent) -> Unit,
) {
    val problem = asked.refusal?.takeIf { it != FsError.PasswordNeeded }
    key(asked.job.id) {
        PasswordDialog(
            question =
                PasswordQuestion(
                    archive = asked.archive,
                    isChecking = asked.isChecking,
                    isWrong = asked.refusal == FsError.PasswordNeeded,
                    problem = problem?.let { stringResource(it.messageRes()) },
                ),
            onSubmit = { onIntent(QueueIntent.Unlock(ArchivePassword(it))) },
            onDismiss = { onIntent(QueueIntent.LeavePassword) },
        )
    }
}
