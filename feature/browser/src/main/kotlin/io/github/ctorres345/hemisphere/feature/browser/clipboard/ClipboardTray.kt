package io.github.ctorres345.hemisphere.feature.browser.clipboard

import android.text.format.Formatter
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereShapes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.focusRing
import io.github.ctorres345.hemisphere.feature.browser.FilledButton
import io.github.ctorres345.hemisphere.feature.browser.R
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionAction
import io.github.ctorres345.hemisphere.feature.browser.selection.icon

/**
 * Single's clipboard tray (prototype `.tray`): what is on it, Paste here and Clear. [fromName] names the folder the
 * entries are in, null when it is not known, as after its card was removed, or when they are in several. With no
 * [onPaste] there is no Paste button: Android keeps the open folder private.
 */
@Composable
internal fun ClipboardTray(
    clipboard: Clipboard,
    fromName: String?,
    onPaste: (() -> Unit)?,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = HemisphereTheme.colors
    val title = stringResource(R.string.clipboard_title)
    Surface(
        modifier =
            modifier
                .fillMaxWidth()
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
                ).padding(start = HemisphereSpacing.s, end = HemisphereSpacing.s, bottom = HemisphereSpacing.s)
                .semantics {
                    isTraversalGroup = true
                    paneTitle = title
                },
        shape = HemisphereShapes.sheet,
        color = colors.surfaceOverlay,
        contentColor = colors.textPrimary,
        border = BorderStroke(HemisphereSizes.border, colors.borderDefault),
    ) {
        Row(
            modifier =
                Modifier
                    .heightIn(min = HemisphereSizes.clipboardTray)
                    .padding(start = HemisphereSpacing.m, end = HemisphereSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(HemisphereSpacing.s),
        ) {
            Icon(painterResource(clipboard.action.icon()), contentDescription = null, tint = colors.textSecondary)
            TrayText(clipboard, fromName, Modifier.weight(1f))
            if (onPaste != null) {
                FilledButton(stringResource(R.string.clipboard_paste), onPaste, icon = R.drawable.ic_paste)
            }
            IconButton(onClick = onClear, modifier = Modifier.focusRing()) {
                Icon(
                    painter = painterResource(R.drawable.ic_close),
                    contentDescription = stringResource(R.string.clipboard_clear),
                    tint = colors.textSecondary,
                )
            }
        }
    }
}

@Composable
private fun TrayText(
    clipboard: Clipboard,
    fromName: String?,
    modifier: Modifier = Modifier,
) {
    val items =
        when (clipboard.action) {
            ClipboardAction.Copy -> R.plurals.clipboard_items_copy
            ClipboardAction.Move -> R.plurals.clipboard_items_move
        }
    Column(modifier.semantics(mergeDescendants = true) {}) {
        Text(
            text = pluralStringResource(items, clipboard.items.size, clipboard.items.size),
            style = HemisphereTheme.typography.body,
            fontWeight = HemisphereTheme.typography.heading.fontWeight,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (fromName != null) {
            Text(
                text = sourceText(folderName(fromName), clipboard.fileBytes),
                style = HemisphereTheme.typography.meta,
                color = HemisphereTheme.colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun sourceText(
    folder: String,
    bytes: Long?,
): String =
    if (bytes == null) {
        stringResource(R.string.clipboard_from, folder)
    } else {
        val size = Formatter.formatShortFileSize(LocalContext.current, bytes)
        stringResource(R.string.clipboard_from_size, folder, size)
    }

private fun ClipboardAction.icon(): Int =
    when (this) {
        ClipboardAction.Copy -> SelectionAction.Copy
        ClipboardAction.Move -> SelectionAction.Move
    }.icon()
