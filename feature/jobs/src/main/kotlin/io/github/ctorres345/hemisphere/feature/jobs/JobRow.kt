package io.github.ctorres345.hemisphere.feature.jobs

import androidx.annotation.DrawableRes
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import io.github.ctorres345.hemisphere.core.designsystem.FocusRingPlacement
import io.github.ctorres345.hemisphere.core.designsystem.GrayButton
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
 * far it is. The bar has the accent only while the job runs. A job that waits for the user says why in words, with an
 * icon, and has the button for it on the same line.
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
    val isRunning = job.state.status == JobStatus.Running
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
            isRunning = isRunning,
            modifier =
                Modifier
                    .fillMaxWidth()
                    .height(HemisphereSizes.queueProgress)
                    .semantics {
                        contentDescription = title
                        progressBarRangeInfo =
                            if (percent == null && isRunning) {
                                ProgressBarRangeInfo.Indeterminate
                            } else {
                                ProgressBarRangeInfo((percent ?: 0) / FULL, 0f..1f)
                            }
                    },
        )
        ProgressLine(job)
        WhatTheJobNeeds(job) { AnswerButton(job, onIntent, goOnButton) }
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
    GrayButton(text = stringResource(text), onClick = { onIntent(intent) }, modifier = modifier)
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

/**
 * A job that ended: its size beside its title, and a color only for what went wrong. It takes focus, so a
 * gamepad can scroll to it.
 */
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
            JobTitle(
                title = remember(job.state, context) { job.state.title(context) },
                modifier = Modifier.weight(1f),
                isActive = false,
            )
            job.state.endText(context)?.let { MetaText(it) }
        }
        WhatTheJobLeft(job)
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
        IconStateLabel(Tone.Danger, state.failedText(context))
        val unread = state.unreadText(context)
        if (unread != null) MetaText(unread)
        // Its text is about writing, which is not what failed.
        if (unread == null || job.failure != FsError.AccessDenied) MetaText(stringResource(job.failure.messageRes()))
        if (state.originalsKept > 0) MetaText(state.keptText(context))
    }
}

/** What the job waits for, with the [button] for it at the end of the line, or under it where there is no room. */
@Composable
private fun WhatTheJobNeeds(
    job: ObservedJob,
    button: @Composable () -> Unit,
) {
    val need = job.needText ?: return
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        IconStateLabel(Tone.Warning, stringResource(need), style = HemisphereTheme.typography.body)
        button()
    }
    if (job.need == JobNeed.Card) MetaText(stringResource(R.string.queue_needs_card_hint))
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
    isActive: Boolean = true,
) {
    val typography = HemisphereTheme.typography
    Text(
        text = title,
        style = typography.body,
        fontWeight = (if (isActive) typography.heading else typography.body).fontWeight,
        color = HemisphereTheme.colors.textPrimary,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

/** Three places, so a number that changes moves nothing beside it. */
@Composable
private fun ProgressLine(job: ObservedJob) {
    val context = LocalContext.current
    val line = remember(job, context) { job.line(context) }
    if (line.start == null) return
    Row(horizontalArrangement = Arrangement.spacedBy(HemisphereSpacing.s)) {
        MetaText(line.start, Modifier.weight(1f))
        line.middle?.let { MetaText(it) }
        // Its place is kept while there is nothing to say, so the speed stays in the middle.
        if (line.middle != null || line.end != null) {
            val sides = if (line.middle != null) Modifier.weight(1f) else Modifier
            MetaText(line.end.orEmpty(), sides, TextAlign.End)
        }
    }
}

@Composable
internal fun MetaText(
    text: String,
    modifier: Modifier = Modifier,
    textAlign: TextAlign = TextAlign.Start,
) {
    Text(
        text = text,
        style = HemisphereTheme.typography.meta,
        color = HemisphereTheme.colors.textSecondary,
        textAlign = textAlign,
        modifier = modifier,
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
