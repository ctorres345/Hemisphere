package io.github.ctorres345.hemisphere.feature.browser.breadcrumbs

import android.content.ClipData
import android.os.Build
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextDirection
import io.github.ctorres345.hemisphere.core.designsystem.FocusFillRipple
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereRowHeight
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereShapes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.focusRing
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.feature.browser.R
import kotlinx.coroutines.launch

/**
 * The path of [folder], one button per folder with its [volume] first (prototype `.crumbs`). A tap opens
 * that folder. A long path scrolls sideways and starts at its end, so the open folder shows. A
 * long-press anywhere on the row copies the path as shown, such as `Internal storage/Download/ROMs`.
 *
 * [onPathCopied] is called only where the system does not confirm a copy itself (before Android 13).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Breadcrumbs(
    folder: FsPath,
    volume: Volume?,
    onOpen: (FsPath) -> Unit,
    onPathCopied: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val unnamed = stringResource(R.string.breadcrumb_volume)
    val crumbs = remember(folder, volume) { crumbsOf(folder, volume) }
    val labels = crumbs.map { it.label ?: unnamed }
    val copyPath = rememberCopyPath(labels, onPathCopied)
    val currentCopyPath by rememberUpdatedState(copyPath)
    val path = stringResource(R.string.breadcrumb_path, labels.joinToString())
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .height(HemisphereRowHeight.default)
                .semantics {
                    isTraversalGroup = true
                    contentDescription = path
                }
                // The gaps, the space after the last crumb and disabled crumbs; the others take their own press.
                .pointerInput(Unit) { detectTapGestures(onLongPress = { currentCopyPath() }) }
                .horizontalScroll(rememberScrollAtEnd(folder))
                .padding(horizontal = HemisphereSpacing.m),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(HemisphereSizes.crumbGap),
    ) {
        CompositionLocalProvider(LocalRippleConfiguration provides FocusFillRipple) {
            crumbs.forEachIndexed { index, crumb ->
                if (index > 0) Separator()
                CrumbButton(
                    label = labels[index],
                    enabled = crumb.enabled,
                    current = index == crumbs.lastIndex,
                    onClick = { onOpen(crumb.folder) },
                    onLongClick = copyPath,
                )
            }
        }
    }
}

/** A scroll state that shows the end of the row on each new [folder], and when the row or its width changes. */
@Composable
private fun rememberScrollAtEnd(folder: FsPath): ScrollState {
    // The first layout brings the start value down to the real end, so the row never flashes its start.
    val scroll = remember(folder) { ScrollState(initial = Int.MAX_VALUE) }
    LaunchedEffect(scroll) { snapshotFlow { scroll.maxValue }.collect { scroll.scrollTo(it) } }
    return scroll
}

/** Puts [labels], joined as a path, on the system clipboard. */
@Composable
private fun rememberCopyPath(
    labels: List<String>,
    onCopied: () -> Unit,
): () -> Unit {
    val clipboard = LocalClipboard.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val currentOnCopied by rememberUpdatedState(onCopied)
    return remember(labels, clipboard, haptics, scope) {
        {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            scope.launch {
                val text = labels.joinToString("/")
                clipboard.setClipEntry(ClipEntry(ClipData.newPlainText(text, text)))
                // Android 13 and up shows what was copied; a second message would only repeat it.
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) currentOnCopied()
            }
        }
    }
}

/** One breadcrumb (prototype `.crumb`). The [current] one is the open folder. */
@Composable
private fun CrumbButton(
    label: String,
    enabled: Boolean,
    current: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val colors = HemisphereTheme.colors
    val typography = HemisphereTheme.typography
    val currentState = stringResource(R.string.breadcrumb_current)
    val press =
        if (enabled) {
            // Smaller than 48dp to look at, but Compose widens its touch area to that.
            Modifier.combinedClickable(
                role = Role.Button,
                onLongClickLabel = stringResource(R.string.breadcrumb_copy_path),
                onLongClick = onLongClick,
                hapticFeedbackEnabled = false,
                onClick = onClick,
            )
        } else {
            // Not a disabled clickable: that would take the long-press the row copies the path on.
            Modifier.semantics {
                role = Role.Button
                disabled()
            }
        }
    Text(
        text = label,
        // A name is user data: it reads in its own direction, also inside an RTL layout (design-system §15).
        style = typography.meta.copy(textDirection = TextDirection.ContentOrLtr),
        fontWeight = if (current) typography.heading.fontWeight else null,
        color =
            when {
                !enabled -> colors.textTertiary
                current -> colors.textPrimary
                else -> colors.textSecondary
            },
        maxLines = 1,
        softWrap = false,
        modifier =
            Modifier
                .focusRing(shape = HemisphereShapes.chip)
                .clip(HemisphereShapes.chip)
                .then(press)
                .semantics { if (current) stateDescription = currentState }
                .padding(horizontal = HemisphereSpacing.s, vertical = HemisphereSizes.crumbPadding),
    )
}

/** The mark between two crumbs. It points to the end of the row, so it mirrors in RTL. */
@Composable
private fun Separator() {
    Text(
        text = stringResource(R.string.breadcrumb_separator),
        style = HemisphereTheme.typography.meta,
        color = HemisphereTheme.colors.textTertiary,
        modifier = Modifier.clearAndSetSemantics {},
    )
}
