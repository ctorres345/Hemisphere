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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
                .then(if (onlyFailed) Modifier.failedSurface() else Modifier.background(colors.accent.tint))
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
        Text(
            text = chip.text(),
            style = HemisphereTheme.typography.meta,
            color = content,
            maxLines = if (wraps) MAX_LINES_WITH_REASON else 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (percent != null) {
            ProgressTrack(
                percent,
                Modifier.width(HemisphereSizes.queueChipBarWidth).height(HemisphereSizes.queueChipBar),
            )
        }
    }
}

@Composable
private fun Modifier.failedSurface(): Modifier {
    val colors = HemisphereTheme.colors
    return background(colors.surfaceRaised).border(HemisphereSizes.border, colors.borderStrong, HemisphereShapes.chip)
}

@Composable
private fun ChipState.text(): String {
    val progress =
        when {
            jobs == 0 -> null
            waiting -> stringResource(R.string.queue_chip_waiting, jobs)
            percent == null -> jobs.toString()
            else -> stringResource(R.string.queue_chip_percent, jobs, percent)
        }
    val failures =
        when {
            originalsKept > 0 -> pluralStringResource(R.plurals.queue_originals_kept, originalsKept, originalsKept)
            failed > 0 -> pluralStringResource(R.plurals.queue_chip_failed, failed, failed)
            else -> null
        }
    val reason = if (jobs == 0) failure?.let { stringResource(it.messageRes()) } else null
    return listOfNotNull(progress, failures, reason).joinToString(stringResource(R.string.queue_separator))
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

/** A progress bar in `accent.fill` on `border.default` (prototype `.prog`). Empty while [percent] is null. */
@Composable
internal fun ProgressTrack(
    percent: Int?,
    modifier: Modifier = Modifier,
) {
    val colors = HemisphereTheme.colors
    Box(modifier.clip(CircleShape).background(colors.borderDefault)) {
        Box(Modifier.fillMaxWidth((percent ?: 0) / FULL).fillMaxHeight().background(colors.accent.fill))
    }
}

internal const val FULL = 100f
private const val MAX_LINES_WITH_REASON = 2
