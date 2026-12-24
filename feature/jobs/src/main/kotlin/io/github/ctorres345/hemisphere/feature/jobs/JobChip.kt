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

/**
 * How many jobs are active and how far they are (prototype `.qchip`), or that one waits for an answer, and how
 * many failed. With no active job left it only says what failed and why, in `danger`. Opens the queue sheet, or
 * that question.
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
    val content = if (onlyFailed) colors.danger else colors.textPrimary
    val label = chip.label()
    Row(
        modifier =
            modifier
                // 32dp in layout; touch still reaches 48dp, since Compose widens a small target's hit area.
                .focusRing(shape = shape, placement = FocusRingPlacement.Outside)
                .clip(shape)
                .then(
                    if (onlyFailed) {
                        // `danger` is only checked for contrast on the surfaces, not on `accent.tint`.
                        Modifier
                            .background(colors.surfaceRaised)
                            .border(HemisphereSizes.border, colors.borderStrong, shape)
                    } else {
                        Modifier.background(colors.accent.tint)
                    },
                ).clickable(role = Role.Button, onClick = onClick)
                .semantics { contentDescription = label }
                .heightIn(min = HemisphereSizes.queueChip)
                .padding(horizontal = HemisphereSpacing.m)
                .then(if (onlyFailed) Modifier.padding(vertical = HemisphereSpacing.xs) else Modifier),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(HemisphereSpacing.s),
    ) {
        Icon(
            painterResource(if (chip.waiting || chip.failed > 0) R.drawable.ic_info else R.drawable.ic_queue),
            contentDescription = null,
            tint = content,
        )
        Text(
            text = chip.text(),
            style = HemisphereTheme.typography.meta,
            color = content,
            // A reason can take two lines on a narrow phone.
            maxLines = if (onlyFailed) 2 else 1,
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
private fun ChipState.text(): String {
    val progress =
        when {
            jobs == 0 -> null
            waiting -> stringResource(R.string.queue_chip_waiting, jobs)
            percent == null -> jobs.toString()
            else -> stringResource(R.string.queue_chip_percent, jobs, percent)
        }
    val failures = if (failed > 0) stringResource(R.string.queue_chip_failed, failed) else null
    val reason = if (jobs == 0) failure?.let { stringResource(it.messageRes()) } else null
    return listOfNotNull(progress, failures, reason).joinToString(stringResource(R.string.queue_separator))
}

/** What TalkBack reads on the chip. */
@Composable
private fun ChipState.label(): String =
    when {
        jobs == 0 -> failedLabel()
        failed == 0 -> activeLabel()
        else -> pluralStringResource(R.plurals.queue_chip_label_and_failed, failed, failed, activeLabel())
    }

@Composable
private fun ChipState.failedLabel(): String {
    val reason = failure?.let { stringResource(it.messageRes()) }
    return if (reason == null) {
        pluralStringResource(R.plurals.queue_chip_label_failed, failed, failed)
    } else {
        pluralStringResource(R.plurals.queue_chip_label_failed_why, failed, failed, reason)
    }
}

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
