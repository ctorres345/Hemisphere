package io.github.ctorres345.hemisphere.feature.jobs

import androidx.annotation.DrawableRes
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import io.github.ctorres345.hemisphere.core.designsystem.FocusRingPlacement
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.focusRing
import io.github.ctorres345.hemisphere.core.domain.jobs.JobNeed
import io.github.ctorres345.hemisphere.core.domain.jobs.ObservedJob
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.JobStatus

/**
 * A job that is not finished (prototype `.job`): its title with Pause or Resume and Cancel, its bar, and how
 * far it is. A job that waits for the user says why in words, with an icon.
 */
@Composable
internal fun ActiveJobRow(
    job: ObservedJob,
    onIntent: (QueueIntent) -> Unit,
    modifier: Modifier = Modifier,
    startButton: FocusRequester? = null,
) {
    val context = LocalContext.current
    val id = job.state.id
    val title = remember(job.state, context) { job.state.title(context) }
    val percent = job.state.progress.percent
    val ownButton = remember { FocusRequester() }
    val goOnButton = Modifier.focusRequester(startButton ?: ownButton)
    val pausable = job.offersPause
    JobColumn(modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(HemisphereSpacing.s),
        ) {
            JobTitle(title, Modifier.weight(1f))
            if (pausable || job.offersResume) {
                JobButton(
                    icon = if (pausable) R.drawable.ic_pause else R.drawable.ic_play,
                    label = stringResource(if (pausable) R.string.queue_pause else R.string.queue_resume, title),
                    onClick = { onIntent(if (pausable) QueueIntent.Pause(id) else QueueIntent.Resume(id)) },
                    modifier = goOnButton,
                )
            }
            JobButton(
                icon = R.drawable.ic_close,
                label = stringResource(R.string.queue_cancel, title),
                onClick = { onIntent(QueueIntent.Cancel(id)) },
            )
        }
        ProgressTrack(
            percent = percent,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(HemisphereSizes.queueProgress)
                    .semantics {
                        contentDescription = title
                        progressBarRangeInfo =
                            percent?.let { ProgressBarRangeInfo(it / FULL, 0f..1f) }
                                ?: ProgressBarRangeInfo.Indeterminate
                    },
        )
        JobDetails(job)
        WhatTheJobNeeds(job)
        AnswerButton(job, onIntent, goOnButton.align(Alignment.End))
    }
}

/** The button for what the job asks: whether the card is the same, a password, or what to do with a conflict. */
@Composable
private fun AnswerButton(
    job: ObservedJob,
    onIntent: (QueueIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val id = job.state.id
    val (text, intent) =
        when {
            job.offersConfirm -> R.string.queue_confirm_card to QueueIntent.ConfirmCard(id)
            job.needsPassword -> R.string.queue_enter_password to QueueIntent.EnterPassword(id)
            job.offersAnswer -> R.string.queue_answer to QueueIntent.ShowQuestion(id)
            else -> return
        }
    SheetButton(text = stringResource(text), onClick = { onIntent(intent) }, modifier = modifier)
}

private val ObservedJob.offersPause: Boolean
    get() = state.status == JobStatus.Running || state.status == JobStatus.Queued

private val ObservedJob.offersConfirm: Boolean
    get() = need == JobNeed.CardConfirmation

private val ObservedJob.offersResume: Boolean
    get() = state.status == JobStatus.Paused && !offersConfirm && !needsPassword

internal val ObservedJob.needsPassword: Boolean
    get() = need == JobNeed.Password

private val ObservedJob.offersAnswer: Boolean
    get() = question() != null

/** Whether the job's row has a button other than Cancel, for focus to start on. */
internal val ObservedJob.offersMoreThanCancel: Boolean
    get() = offersPause || offersResume || offersConfirm || offersAnswer || needsPassword

/** A job that ended: how it ended, then its size and folders. It takes focus, so a gamepad can scroll to it. */
@Composable
internal fun FinishedJobRow(
    job: ObservedJob,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    JobColumn(
        modifier
            .focusRing(
                placement = FocusRingPlacement.Outside,
            ).focusable()
            .semantics(mergeDescendants = true) {
            },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(HemisphereSpacing.s),
        ) {
            JobTitle(remember(job.state, context) { job.state.title(context) }, Modifier.weight(1f))
            when {
                // On its own line, as it is too long to sit next to the title on a phone.
                job.state.hasOnlyKeptOriginals -> Unit

                job.state.hasFailures -> IconStateLabel(Tone.Danger, job.state.failedText(context))

                job.state.status == JobStatus.Cancelled -> IconStateLabel(Tone.Plain, R.string.queue_cancelled)

                else -> IconStateLabel(Tone.Success, R.string.queue_finished)
            }
        }
        WhatTheJobLeft(job)
        JobDetails(job)
    }
}

/** Why some of the job was not done, and the originals a move left behind. */
@Composable
private fun WhatTheJobLeft(job: ObservedJob) {
    val state = job.state
    val context = LocalContext.current
    if (state.hasOnlyKeptOriginals) {
        IconStateLabel(Tone.Warning, state.keptText(context))
        if (job.failure != null) MetaText(stringResource(job.failure.messageRes()))
    } else if (state.hasFailures) {
        val unread = state.unreadText(context)
        if (unread != null) MetaText(unread)
        // Its text is about writing, which is not what failed.
        if (unread == null || job.failure != FsError.AccessDenied) MetaText(stringResource(job.failure.messageRes()))
        if (state.originalsKept > 0) MetaText(state.keptText(context))
    }
}

@Composable
private fun WhatTheJobNeeds(job: ObservedJob) {
    val hint =
        when (job.need) {
            JobNeed.Card -> R.string.queue_needs_card_hint
            JobNeed.CardConfirmation -> R.string.queue_confirm_card_hint
            JobNeed.Space, JobNeed.Password, null -> null
        }
    IconStateLabel(Tone.Warning, job.needText ?: return)
    if (hint != null) MetaText(stringResource(hint))
}

@Composable
private fun JobColumn(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier.fillMaxWidth().padding(vertical = HemisphereSpacing.s),
        verticalArrangement = Arrangement.spacedBy(HemisphereSpacing.xs),
        content = content,
    )
}

@Composable
private fun JobTitle(
    title: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = title,
        style = HemisphereTheme.typography.body,
        fontWeight = HemisphereTheme.typography.heading.fontWeight,
        color = HemisphereTheme.colors.textPrimary,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

@Composable
private fun JobDetails(job: ObservedJob) {
    val context = LocalContext.current
    val details = remember(job, context) { job.details(context) }
    if (details.isNotEmpty()) MetaText(details)
}

@Composable
internal fun MetaText(text: String) {
    Text(
        text = text,
        style = HemisphereTheme.typography.meta,
        color = HemisphereTheme.colors.textSecondary,
    )
}

@Composable
private fun JobButton(
    @DrawableRes icon: Int,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    IconButton(
        onClick = onClick,
        modifier = modifier.focusRing(),
        colors = IconButtonDefaults.iconButtonColors(contentColor = HemisphereTheme.colors.textSecondary),
    ) {
        Icon(painterResource(icon), contentDescription = label)
    }
}
