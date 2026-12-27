package io.github.ctorres345.hemisphere.feature.browser.breadcrumbs

import android.content.ClipData
import android.os.Build
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.Dp
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereRowHeight
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereShapes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.InputMode
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.designsystem.focusRing
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.feature.browser.R
import kotlinx.coroutines.launch

/** The space between a crumb's edge and its text. */
internal val CrumbInset = HemisphereSpacing.s

/**
 * The line under Single's app bar, whose title is the open folder: the folders above it, one button each, and at the
 * end how many items it holds. A tap opens a folder. A long path scrolls sideways and starts at its end, so the
 * closest folder shows. At the root of a storage the line says what storage it is instead. A long-press anywhere on
 * it copies the whole path, such as `Internal storage/Download/ROMs`.
 *
 * [onPathCopied] is called only where the system does not confirm a copy itself (before Android 13).
 */
@Composable
internal fun Breadcrumbs(
    info: HeaderInfo,
    onOpen: (FsPath) -> Unit,
    onPathCopied: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val unnamed = stringResource(R.string.breadcrumb_volume)
    val labels = info.crumbs.map { it.label ?: unnamed }
    val actions = CrumbActions(onOpen, copyPath = rememberCopyPath(labels, onPathCopied))
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .height(LocalInputMode.current.crumbBarHeight)
                .copiesPath(labels, actions.copyPath)
                .padding(end = HemisphereSpacing.l),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(HemisphereSpacing.s),
    ) {
        Box(Modifier.weight(1f)) {
            if (info.crumbs.size > 1) {
                ParentCrumbs(info.crumbs, labels, actions)
            } else {
                StorageKind(info.storage)
            }
        }
        ItemCount(info.items)
    }
}

/** What a crumb does: a tap opens its folder, a long-press copies the whole path. */
internal class CrumbActions(
    val onOpen: (FsPath) -> Unit,
    val copyPath: () -> Unit,
)

/** Names the path to TalkBack, and does [copyPath] on a long-press anywhere here. */
@Composable
internal fun Modifier.copiesPath(
    labels: List<String>,
    copyPath: () -> Unit,
): Modifier {
    val currentCopyPath by rememberUpdatedState(copyPath)
    val copyLabel = stringResource(R.string.breadcrumb_copy_path)
    val path = stringResource(R.string.breadcrumb_path, labels.joinToString())
    return semantics {
        isTraversalGroup = true
        contentDescription = path
        onLongClick(copyLabel) {
            copyPath()
            true
        }
    }.pointerInput(Unit) { detectTapGestures(onLongPress = { currentCopyPath() }) }
}

/** The breadcrumb row's height in this mode: lower for a gamepad, which needs no touch target. */
internal val InputMode.crumbBarHeight: Dp
    get() = if (this == InputMode.Gamepad) HemisphereSizes.crumbBarGamepad else HemisphereRowHeight.default

@Composable
internal fun rememberScrollAtEnd(folder: FsPath): ScrollState {
    // Compose's ScrollState cuts a start value past the end down to it in the first layout: no flash of the start.
    val scroll = remember(folder) { ScrollState(initial = Int.MAX_VALUE) }
    LaunchedEffect(scroll) { snapshotFlow { scroll.maxValue }.collect { scroll.scrollTo(it) } }
    return scroll
}

@Composable
internal fun rememberCopyPath(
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

@Composable
internal fun CrumbButton(
    crumb: Crumb,
    label: String,
    actions: CrumbActions,
    modifier: Modifier = Modifier,
) {
    val colors = HemisphereTheme.colors
    val typography = HemisphereTheme.typography
    val press =
        if (crumb.enabled) {
            // Smaller than 48dp to look at, but Compose widens its touch area to that.
            Modifier.combinedClickable(
                role = Role.Button,
                onLongClickLabel = stringResource(R.string.breadcrumb_copy_path),
                onLongClick = actions.copyPath,
                hapticFeedbackEnabled = false,
                onClick = { actions.onOpen(crumb.folder) },
            )
        } else {
            // Compose's disabled combinedClickable still consumes the press, so the row would miss its long-press.
            Modifier.semantics {
                role = Role.Button
                disabled()
            }
        }
    Text(
        text = label,
        style = typography.meta.copy(textDirection = TextDirection.ContentOrLtr),
        color = if (crumb.enabled) colors.textSecondary else colors.textTertiary,
        maxLines = 1,
        softWrap = false,
        modifier =
            modifier
                .focusRing(shape = HemisphereShapes.chip)
                .clip(HemisphereShapes.chip)
                .then(press)
                .padding(horizontal = CrumbInset, vertical = HemisphereSizes.crumbPadding),
    )
}

@Composable
internal fun CrumbSeparator() {
    Text(
        text = stringResource(R.string.breadcrumb_separator),
        style = HemisphereTheme.typography.meta,
        color = HemisphereTheme.colors.textTertiary,
        modifier = Modifier.clearAndSetSemantics {},
    )
}
