package io.github.ctorres345.hemisphere.feature.jobs

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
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
import androidx.compose.ui.unit.Dp
import io.github.ctorres345.hemisphere.core.designsystem.FocusRingPlacement
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereShapes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.focusRing
import io.github.ctorres345.hemisphere.core.domain.jobs.JobNeed
import io.github.ctorres345.hemisphere.core.domain.jobs.ObservedJob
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
        if (job.offersConfirm) {
            SheetButton(
                text = stringResource(R.string.queue_confirm_card),
                onClick = { onIntent(QueueIntent.ConfirmCard(id)) },
                modifier = goOnButton.align(Alignment.End),
            )
        }
        if (job.offersAnswer) {
            SheetButton(
                text = stringResource(R.string.queue_answer),
                onClick = { onIntent(QueueIntent.ShowQuestion(id)) },
                modifier = goOnButton.align(Alignment.End),
            )
        }
    }
}

private val ObservedJob.offersPause: Boolean
    get() = state.status == JobStatus.Running || state.status == JobStatus.Queued

private val ObservedJob.offersConfirm: Boolean
    get() = need == JobNeed.CardConfirmation

private val ObservedJob.offersResume: Boolean
    get() = state.status == JobStatus.Paused && !offersConfirm

private val ObservedJob.offersAnswer: Boolean
    get() = question() != null

/** Whether the job's row has a button other than Cancel, for focus to start on. */
internal val ObservedJob.offersMoreThanCancel: Boolean
    get() = offersPause || offersResume || offersConfirm || offersAnswer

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
            when (job.state.status) {
                JobStatus.Failed -> IconStateLabel(Tone.Danger, R.string.queue_failed)
                JobStatus.Cancelled -> IconStateLabel(Tone.Plain, R.string.queue_cancelled)
                else -> IconStateLabel(Tone.Success, R.string.queue_finished)
            }
        }
        if (job.state.status == JobStatus.Failed) MetaText(stringResource(job.failure.messageRes()))
        JobDetails(job)
    }
}

@Composable
private fun WhatTheJobNeeds(job: ObservedJob) {
    val hint =
        when (job.need) {
            JobNeed.Card -> R.string.queue_needs_card_hint
            JobNeed.CardConfirmation -> R.string.queue_confirm_card_hint
            JobNeed.Space, null -> null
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

internal enum class Tone(
    @param:DrawableRes val icon: Int,
) {
    Success(R.drawable.ic_ok),
    Warning(R.drawable.ic_info),
    Danger(R.drawable.ic_info),
    Plain(R.drawable.ic_info),
}

@Composable
internal fun IconStateLabel(
    tone: Tone,
    @StringRes text: Int,
    modifier: Modifier = Modifier,
) {
    val colors = HemisphereTheme.colors
    val color =
        when (tone) {
            Tone.Success -> colors.success
            Tone.Warning -> colors.warning
            Tone.Danger -> colors.danger
            Tone.Plain -> colors.textSecondary
        }
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(HemisphereSpacing.xs),
    ) {
        Icon(painterResource(tone.icon), contentDescription = null, tint = color)
        Text(stringResource(text), style = HemisphereTheme.typography.meta, color = color)
    }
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

internal enum class ButtonLook { Plain, Primary, Danger }

/** An outlined text button (prototype `.btn`), or a filled one for the choice to prefer (`.btn.primary`). */
@Composable
internal fun SheetButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    look: ButtonLook = ButtonLook.Plain,
) {
    val colors = HemisphereTheme.colors
    val content =
        when (look) {
            ButtonLook.Plain -> colors.textPrimary
            ButtonLook.Primary -> colors.accent.onFill
            ButtonLook.Danger -> colors.danger
        }
    val border = if (look == ButtonLook.Primary) colors.accent.fill else colors.borderStrong
    // Material would reserve 48dp around the 40dp button and the ring would float; touch reaches 48dp anyway.
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
        OutlinedButton(
            onClick = onClick,
            shape = HemisphereShapes.row,
            border = BorderStroke(HemisphereSizes.border, border),
            colors =
                if (look == ButtonLook.Primary) {
                    ButtonDefaults.outlinedButtonColors(containerColor = colors.accent.fill, contentColor = content)
                } else {
                    ButtonDefaults.outlinedButtonColors(contentColor = content)
                },
            contentPadding = PaddingValues(horizontal = HemisphereSpacing.l),
            modifier =
                modifier
                    .focusRing(placement = FocusRingPlacement.Outside)
                    .heightIn(min = HemisphereSizes.button),
        ) { Text(text) }
    }
}
