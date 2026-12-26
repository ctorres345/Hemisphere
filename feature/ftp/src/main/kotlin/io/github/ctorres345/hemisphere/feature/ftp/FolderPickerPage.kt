package io.github.ctorres345.hemisphere.feature.ftp

import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import io.github.ctorres345.hemisphere.core.designsystem.FilledButton
import io.github.ctorres345.hemisphere.core.designsystem.FocusFillRipple
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereRowHeight
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereShapes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.designsystem.OutlineButton
import io.github.ctorres345.hemisphere.core.designsystem.focusRing
import io.github.ctorres345.hemisphere.core.designsystem.leavesUpTo
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.root
import io.github.ctorres345.hemisphere.core.designsystem.R as DesignSystemR

/**
 * Chooses the folder to share: the storages, then the folders in one, each a press deeper. The buttons are above the
 * list, so a gamepad is there with one press from its top.
 */
@Composable
internal fun FolderPickerPage(
    picker: FolderPicker,
    onIntent: (PickerIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val folder = picker.folder
    val list = rememberLazyListState()
    val focus = remember { PickerFocus() }
    val keys = remember(picker.folders) { rowKeys(picker.folders) }
    FocusFirstRow(picker, list, focus)
    Column(modifier) {
        if (folder != null) {
            OpenFolder(folder, picker, onIntent, focus.choose)
        }
        // Without it, Up from a wide row would go to Cancel, which is nearer to its middle.
        val leaves = if (folder != null && picker.canChoose) Modifier.leavesUpTo(focus.choose) else Modifier
        LazyColumn(leaves.fillMaxSize(), list) {
            if (folder == null) {
                val places = picker.places.filter { it.volume.access.browsable && !it.volume.away }
                items(places, key = { it.volume.id.value }) { place ->
                    val first = place == places.first()
                    PickerRow(
                        place.volume.kind.icon(),
                        place.volume.label,
                        Modifier.focusRequesterIf(first, focus.row),
                    ) {
                        onIntent(PickerIntent.Open(place.volume.root()))
                    }
                }
            } else {
                val target = picker.target
                itemsIndexed(picker.folders, key = { index, _ -> keys[index] }) { index, entry ->
                    PickerRow(
                        DesignSystemR.drawable.ic_place_folder,
                        entry.name,
                        Modifier.focusRequesterIf(index == target, focus.row),
                    ) {
                        onIntent(PickerIntent.Open(folder.child(entry.name, entry.ref)))
                    }
                }
            }
        }
    }
}

/** What the picker gives the focus: a [row] of the list, else [choose]. */
private class PickerFocus {
    val row = FocusRequester()
    val choose = FocusRequester()
}

private fun Modifier.focusRequesterIf(
    isTarget: Boolean,
    row: FocusRequester,
): Modifier = if (isTarget) focusRequester(row) else this

/** Keeps the focus on its folder when others come or go. Some providers return two folders with the same name. */
private fun rowKeys(folders: List<Entry>): List<String> {
    val seen = mutableMapOf<String, Int>()
    return folders.map { folder ->
        val count = (seen[folder.name] ?: 0) + 1
        seen[folder.name] = count
        "$count/${folder.name}"
    }
}

/** The row of the folder the user came back from, else the first. */
private val FolderPicker.target: Int
    get() = folders.indexOfFirst { it.name == cameFrom }.coerceAtLeast(0)

/** On a gamepad or keyboard, once the folder is read. One without folders gives the focus to the button. */
@Composable
private fun FocusFirstRow(
    picker: FolderPicker,
    list: LazyListState,
    focus: PickerFocus,
) {
    val showsFocus = LocalInputMode.current.showsFocus
    val isRead = if (picker.folder == null) picker.places.isNotEmpty() else picker.listing?.complete == true
    LaunchedEffect(picker.folder, isRead) {
        if (!isRead) return@LaunchedEffect
        list.scrollToItem(picker.target)
        withFrameNanos {}
        if (!showsFocus) return@LaunchedEffect
        if (picker.folder == null ||
            picker.folders.isNotEmpty()
        ) {
            focus.row.requestFocus()
        } else {
            focus.choose.requestFocus()
        }
    }
}

/** Where the picker is, the buttons, and why there is nothing below them. */
@Composable
private fun OpenFolder(
    folder: FsPath,
    picker: FolderPicker,
    onIntent: (PickerIntent) -> Unit,
    choose: FocusRequester,
) {
    val volume =
        picker.places
            .firstOrNull { it.volume.id == folder.volume }
            ?.volume
            ?.label
    val error = picker.listing?.error
    Column(
        Modifier.fillMaxWidth().padding(HemisphereSpacing.l),
        verticalArrangement = Arrangement.spacedBy(HemisphereSpacing.m),
    ) {
        Text(
            text = folderText(volume, folder.segments),
            style = HemisphereTheme.typography.body,
            color = HemisphereTheme.colors.textPrimary,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(HemisphereSpacing.s)) {
            FilledButton(
                text = stringResource(R.string.ftp_pick_this),
                onClick = { onIntent(PickerIntent.Choose) },
                modifier = Modifier.focusRequester(choose),
                enabled = picker.canChoose,
            )
            OutlineButton(stringResource(DesignSystemR.string.designsystem_cancel), { onIntent(PickerIntent.Close) })
        }
        val note =
            when {
                error != null -> R.string.ftp_pick_error
                picker.listing?.complete == true && picker.folders.isEmpty() -> R.string.ftp_pick_empty
                else -> null
            }
        if (note != null) {
            Text(
                text = stringResource(note),
                style = HemisphereTheme.typography.meta,
                color = HemisphereTheme.colors.textSecondary,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PickerRow(
    @DrawableRes icon: Int,
    name: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    CompositionLocalProvider(LocalRippleConfiguration provides FocusFillRipple) {
        Row(
            modifier =
                modifier
                    .fillMaxWidth()
                    .padding(horizontal = HemisphereSpacing.xs)
                    .focusRing(fill = true)
                    .clip(HemisphereShapes.row)
                    .clickable(role = Role.Button, onClick = onClick)
                    .heightIn(min = HemisphereRowHeight.default)
                    .padding(horizontal = HemisphereSpacing.m),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(HemisphereSpacing.m),
        ) {
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                tint = HemisphereTheme.colors.textSecondary,
                modifier = Modifier.size(HemisphereSizes.placeIcon),
            )
            Text(
                text = name,
                style = HemisphereTheme.typography.body,
                color = HemisphereTheme.colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.MiddleEllipsis,
            )
        }
    }
}

@DrawableRes
private fun Volume.Kind.icon(): Int =
    when (this) {
        Volume.Kind.Internal -> DesignSystemR.drawable.ic_place_internal
        Volume.Kind.SdCard -> DesignSystemR.drawable.ic_place_sd
        Volume.Kind.Usb -> DesignSystemR.drawable.ic_place_usb
        Volume.Kind.GrantedFolder -> DesignSystemR.drawable.ic_place_folder
    }
