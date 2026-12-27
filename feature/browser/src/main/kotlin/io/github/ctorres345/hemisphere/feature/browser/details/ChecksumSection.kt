package io.github.ctorres345.hemisphere.feature.browser.details

import android.content.ClipData
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import io.github.ctorres345.hemisphere.core.designsystem.FocusRingPlacement
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereShapes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.PlainButton
import io.github.ctorres345.hemisphere.core.designsystem.focusRing
import io.github.ctorres345.hemisphere.core.designsystem.leavesWithUpAndDown
import io.github.ctorres345.hemisphere.core.domain.details.ChecksumKind
import io.github.ctorres345.hemisphere.core.domain.details.ChecksumMatch
import io.github.ctorres345.hemisphere.core.domain.details.ChecksumProgress
import io.github.ctorres345.hemisphere.core.domain.details.Checksums
import io.github.ctorres345.hemisphere.feature.browser.R
import io.github.ctorres345.hemisphere.feature.browser.messageRes
import io.github.ctorres345.hemisphere.feature.browser.rename.NAME_KEYBOARD
import kotlinx.coroutines.launch
import io.github.ctorres345.hemisphere.core.designsystem.R as DesignSystemR

/** A file's checksums, once the user asks for them, and a field to compare them with one. [first] is on the first. */
@Composable
internal fun ChecksumSection(
    details: Details,
    onIntent: (DetailsIntent) -> Unit,
    first: FocusRequester,
    onStopFocus: (Boolean) -> Unit,
) {
    val progress = details.checksums
    Column(verticalArrangement = Arrangement.spacedBy(HemisphereSpacing.s)) {
        // Large text takes the button to a line of its own.
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            Column {
                Text(
                    text = stringResource(R.string.checksum_title),
                    style = HemisphereTheme.typography.heading,
                    color = HemisphereTheme.colors.textPrimary,
                    modifier = Modifier.semantics { heading() },
                )
                if (progress == null) SecondaryText(stringResource(R.string.checksum_hint))
            }
            // One button in one place, so that it keeps the focus while its text changes.
            if (progress !is ChecksumProgress.Done) {
                ReadOrStop(progress, onIntent, Modifier.onFocusChanged { onStopFocus(it.isFocused) })
            }
        }
        when (progress) {
            null -> {}

            is ChecksumProgress.Reading -> {
                ReadingLine(progress)
            }

            ChecksumProgress.Changed -> {
                Problem(stringResource(R.string.checksum_changed))
            }

            is ChecksumProgress.Failed -> {
                Problem(stringResource(progress.error.messageRes()))
            }

            is ChecksumProgress.Done -> {
                Results(progress.checksums, details, onIntent, first)
            }
        }
    }
}

@Composable
private fun ReadOrStop(
    progress: ChecksumProgress?,
    onIntent: (DetailsIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val reading = progress is ChecksumProgress.Reading
    val label =
        when {
            reading -> R.string.checksum_stop
            progress == null -> R.string.checksum_calculate
            else -> R.string.checksum_again
        }
    PlainButton(
        text = stringResource(label),
        onClick = { onIntent(if (reading) DetailsIntent.StopReading else DetailsIntent.ReadChecksums) },
        modifier = modifier,
    )
}

@Composable
private fun ReadingLine(progress: ChecksumProgress.Reading) {
    val colors = HemisphereTheme.colors
    val total = progress.total ?: 0
    val bar = Modifier.fillMaxWidth().height(HemisphereSizes.queueProgress)
    if (total > 0) {
        val share = (progress.read.toFloat() / total).coerceIn(0f, 1f)
        LinearProgressIndicator({ share }, bar, colors.accent.fill, colors.borderDefault, drawStopIndicator = {})
    } else {
        LinearProgressIndicator(bar, colors.accent.fill, colors.borderDefault)
    }
    SecondaryText(progress.text())
}

@Composable
private fun SecondaryText(text: String) {
    Text(text, style = HemisphereTheme.typography.meta, color = HemisphereTheme.colors.textSecondary)
}

@Composable
private fun Problem(text: String) = Outcome(text, isGood = false)

/** [text] with its icon, in the color of a good or a bad outcome, read out when it shows. */
@Composable
private fun Outcome(
    text: String,
    isGood: Boolean,
) {
    val color = if (isGood) HemisphereTheme.colors.success else HemisphereTheme.colors.danger
    Row(
        modifier = Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(HemisphereSpacing.xs),
    ) {
        Icon(painterResource(if (isGood) R.drawable.ic_check else DesignSystemR.drawable.ic_info), null, tint = color)
        Text(text, style = HemisphereTheme.typography.body, color = color)
    }
}

@Composable
private fun Results(
    checksums: Checksums,
    details: Details,
    onIntent: (DetailsIntent) -> Unit,
    first: FocusRequester,
) {
    var copied by remember { mutableStateOf<ChecksumKind?>(null) }
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    checksums.values.entries.forEachIndexed { index, (kind, value) ->
        ChecksumRow(kind, value, copied == kind, first.takeIf { index == 0 }) {
            scope.launch {
                clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(value, value)))
                copied = kind
            }
        }
    }
    CompareField(details.expected, onIntent)
    when (val match = details.match) {
        null -> {}

        is ChecksumMatch.Same -> {
            Outcome(stringResource(R.string.checksum_match, stringResource(match.kind.label())), true)
        }

        ChecksumMatch.Different -> {
            Problem(stringResource(R.string.checksum_no_match))
        }
    }
}

/** The check mark says that this one was copied, also where Android does not. */
@Composable
private fun ChecksumRow(
    kind: ChecksumKind,
    value: String,
    isCopied: Boolean,
    focus: FocusRequester?,
    onCopy: () -> Unit,
) {
    val colors = HemisphereTheme.colors
    val name = stringResource(kind.label())
    val onButton = if (focus == null) Modifier else Modifier.focusRequester(focus)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
            Text(name, style = HemisphereTheme.typography.caption, color = colors.textSecondary)
            Text(value, style = HemisphereTheme.typography.meta, color = colors.textPrimary)
        }
        IconButton(onClick = onCopy, modifier = onButton.focusRing()) {
            Icon(
                painter = painterResource(if (isCopied) R.drawable.ic_check else R.drawable.ic_copy),
                contentDescription =
                    stringResource(if (isCopied) R.string.checksum_copied else R.string.checksum_copy, name),
                tint = if (isCopied) colors.success else colors.textSecondary,
                modifier = Modifier.size(HemisphereSizes.buttonIcon),
            )
        }
    }
}

/** The text is kept here and reported to the ViewModel: the keyboard needs each change back at once. */
@Composable
private fun CompareField(
    expected: String,
    onIntent: (DetailsIntent) -> Unit,
) {
    var typed by rememberSaveable { mutableStateOf(expected) }
    val keyboard = LocalSoftwareKeyboardController.current
    val label = stringResource(R.string.checksum_compare)
    OutlinedTextField(
        value = typed,
        onValueChange = {
            typed = it.take(MAX_TYPED)
            onIntent(DetailsIntent.Compare(typed))
        },
        label = { Text(label) },
        placeholder = { Text(stringResource(R.string.checksum_compare_hint)) },
        singleLine = true,
        textStyle = HemisphereTheme.typography.body,
        shape = HemisphereShapes.row,
        keyboardOptions = NAME_KEYBOARD,
        keyboardActions = KeyboardActions(onDone = { keyboard?.hide() }),
        modifier =
            Modifier
                .fillMaxWidth()
                .leavesWithUpAndDown()
                .focusRing(placement = FocusRingPlacement.Outside)
                .semantics { contentDescription = label },
    )
}

/** Room for the longest checksum with spaces in it, so that a whole page pasted by mistake is not kept. */
private const val MAX_TYPED = 500
