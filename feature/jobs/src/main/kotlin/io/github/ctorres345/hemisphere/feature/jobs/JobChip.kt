package io.github.ctorres345.hemisphere.feature.jobs

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import io.github.ctorres345.hemisphere.core.designsystem.FocusRingPlacement
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereShapes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.focusRing
import io.github.ctorres345.hemisphere.core.designsystem.R as DesignSystemR

/**
 * How many jobs are active and how far they are (prototype `.qchip`), or that one waits for an answer, and how
 * many failed. With no active job left it only says what failed and why, in `danger`, or in `warning` how many
 * originals a move could not delete. Opens the queue sheet, or that question.
 */
@Composable
internal fun JobChip(
    chip: ChipState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = HemisphereTheme.colors
    val shape = HemisphereShapes.chip
    val percent = chip.percent.takeUnless { chip.waiting }
    val onlyFailed = chip.jobs == 0
    val wraps = onlyFailed || chip.originalsKept > 0
    val content =
        when {
            !onlyFailed -> colors.textPrimary
            chip.originalsKept > 0 -> colors.warning
            else -> colors.danger
        }
    val label = chip.talkBackLabel()
    Row(
        modifier =
            modifier
                // 32dp in layout; touch still reaches 48dp, since Compose widens a small target's hit area.
                .focusRing(shape = shape, placement = FocusRingPlacement.Outside)
                .clip(shape)
                .background(if (onlyFailed) colors.surfaceControl else colors.accent.tint)
                .clickable(role = Role.Button, onClick = onClick)
                .semantics { contentDescription = label }
                .heightIn(min = HemisphereSizes.queueChip)
                .padding(horizontal = HemisphereSpacing.m)
                .then(if (wraps) Modifier.padding(vertical = HemisphereSpacing.xs) else Modifier),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(HemisphereSpacing.s),
    ) {
        Icon(
            painterResource(
                if (chip.waiting ||
                    chip.failed > 0
                ) {
                    DesignSystemR.drawable.ic_info
                } else {
                    R.drawable.ic_queue
                },
            ),
            contentDescription = null,
            tint = content,
        )
        CompositionLocalProvider(LocalContentColor provides content) {
            chip.progressTexts().forEach { ChipText(it) }
            if (percent != null) {
                ProgressTrack(
                    percent,
                    isRunning = chip.running,
                    modifier = Modifier.width(HemisphereSizes.queueChipBarWidth).height(HemisphereSizes.queueChipBar),
                )
            }
            chip.failureText()?.let {
                ChipText(
                    text = it,
                    modifier = Modifier.weight(1f, fill = false),
                    maxLines = if (wraps) MAX_LINES_WITH_REASON else 1,
                )
            }
        }
    }
}

@Composable
private fun ChipText(
    text: String,
    modifier: Modifier = Modifier,
    maxLines: Int = 1,
) {
    Text(
        text = text,
        style = HemisphereTheme.typography.meta,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

/** What the active jobs do, each fact on its own: how many when there is more than one, then how far they are. */
@Composable
private fun ChipState.progressTexts(): List<String> {
    val tasks = pluralStringResource(R.plurals.queue_chip_tasks, jobs, jobs)
    return when {
        jobs == 0 -> emptyList()
        waiting -> listOf(stringResource(R.string.queue_waiting_answer))
        percent == null -> listOf(tasks)
        else -> listOfNotNull(tasks.takeIf { jobs > 1 }, stringResource(R.string.queue_percent, percent))
    }
}

@Composable
private fun ChipState.failureText(): String? {
    val failures =
        when {
            originalsKept > 0 -> pluralStringResource(R.plurals.queue_originals_kept, originalsKept, originalsKept)
            failed > 0 -> pluralStringResource(R.plurals.queue_chip_failed, failed, failed)
            else -> null
        }
    return if (failures == null || failure == null || jobs > 0) {
        failures
    } else {
        stringResource(R.string.queue_chip_why, failures, stringResource(failure.messageRes()))
    }
}

@Composable
private fun ChipState.talkBackLabel(): String =
    when {
        jobs == 0 -> failedLabel()
        failed == 0 -> activeLabel()
        originalsKept > 0 -> keptLabel(activeLabel())
        else -> pluralStringResource(R.plurals.queue_chip_label_and_failed, failed, failed, activeLabel())
    }

@Composable
private fun ChipState.failedLabel(): String {
    val reason = failure?.let { stringResource(it.messageRes()) }
    return when {
        originalsKept > 0 -> {
            keptLabel(listOfNotNull(reason, stringResource(R.string.queue_chip_open)).joinToString(" "))
        }

        reason == null -> {
            pluralStringResource(R.plurals.queue_chip_label_failed, failed, failed)
        }

        else -> {
            pluralStringResource(R.plurals.queue_chip_label_failed_why, failed, failed, reason)
        }
    }
}

@Composable
private fun ChipState.keptLabel(rest: String): String =
    pluralStringResource(R.plurals.queue_label_kept, originalsKept, originalsKept, rest)

@Composable
private fun ChipState.activeLabel(): String =
    when {
        waiting -> pluralStringResource(R.plurals.queue_chip_label_waiting, jobs, jobs)
        percent == null -> pluralStringResource(R.plurals.queue_chip_label, jobs, jobs)
        else -> pluralStringResource(R.plurals.queue_chip_label_percent, jobs, jobs, percent)
    }

/**
 * A progress bar on `border.default` (prototype `.prog`): `accent.fill` while the job [isRunning], gray while it does
 * not. Empty while [percent] is null.
 */
@Composable
internal fun ProgressTrack(
    percent: Int?,
    isRunning: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = HemisphereTheme.colors
    val fill = if (isRunning) colors.accent.fill else colors.borderStrong
    Box(modifier.clip(CircleShape).background(colors.borderDefault)) {
        Box(Modifier.fillMaxWidth((percent ?: 0) / FULL).fillMaxHeight().background(fill))
    }
}

internal const val FULL = 100f
private const val MAX_LINES_WITH_REASON = 2
