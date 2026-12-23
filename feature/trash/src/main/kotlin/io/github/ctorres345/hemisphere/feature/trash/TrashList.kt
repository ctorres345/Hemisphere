package io.github.ctorres345.hemisphere.feature.trash

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import io.github.ctorres345.hemisphere.core.designsystem.FocusFillRipple
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereRowHeight
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereShapes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.SelectionCheck
import io.github.ctorres345.hemisphere.core.designsystem.dividerStart
import io.github.ctorres345.hemisphere.core.designsystem.focusRing
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.EntryKey
import io.github.ctorres345.hemisphere.core.model.TrashItem

/** Each volume's name, then its items. A press selects an item, as there is nothing to open in Trash. */
@Composable
internal fun TrashList(
    groups: List<TrashGroup>,
    selection: Set<EntryKey>,
    onIntent: (TrashIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier = modifier.focusGroup(),
        contentPadding = PaddingValues(bottom = HemisphereSpacing.s),
    ) {
        groups.forEach { group ->
            val volume =
                group.items
                    .first()
                    .place.volume.value
            item(key = "volume:$volume", contentType = "volume") { VolumeLabel(group.label) }
            itemsIndexed(
                group.items,
                key = { _, item -> "item:$volume/${item.place.name}" },
                contentType = { _, _ -> "item" },
            ) { index, item ->
                val look =
                    RowLook(
                        volume = group.label,
                        selecting = selection.isNotEmpty(),
                        selected = item.key in selection,
                        showDivider = index > 0,
                    )
                TrashRow(item, look, onIntent)
            }
        }
    }
}

@Composable
private fun VolumeLabel(text: String) {
    Text(
        text = text,
        style = HemisphereTheme.typography.caption,
        color = HemisphereTheme.colors.textSecondary,
        modifier =
            Modifier
                .padding(start = HemisphereSpacing.l + HemisphereSpacing.xs, end = HemisphereSpacing.l)
                .padding(top = HemisphereSpacing.m, bottom = HemisphereSpacing.xs)
                .semantics { heading() },
    )
}

/** How one row is drawn. While [selecting], every row shows its check; a [selected] row is tinted. */
private data class RowLook(
    val volume: String,
    val selecting: Boolean,
    val selected: Boolean,
    val showDivider: Boolean,
)

/** One item: its name over the folder it was in, and its size over the day it was deleted. */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun TrashRow(
    item: TrashItem,
    look: RowLook,
    onIntent: (TrashIntent) -> Unit,
) {
    val colors = HemisphereTheme.colors
    CompositionLocalProvider(LocalRippleConfiguration provides FocusFillRipple) {
        Box(Modifier.fillMaxWidth().padding(horizontal = HemisphereSpacing.xs)) {
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .focusRing(fill = true)
                        .clip(HemisphereShapes.row)
                        .then(if (look.selected) Modifier.background(colors.accent.tint) else Modifier)
                        .combinedClickable(
                            onClickLabel = stringResource(R.string.trash_select),
                            onClick = { onIntent(TrashIntent.Toggle(item)) },
                            onLongClick = { onIntent(TrashIntent.LongPress(item)) },
                        ).semantics(mergeDescendants = true) { if (look.selecting) selected = look.selected }
                        .heightIn(min = HemisphereRowHeight.comfortable)
                        .padding(start = HemisphereSpacing.l, end = HemisphereSpacing.m)
                        .padding(vertical = HemisphereSpacing.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(HemisphereSpacing.m),
            ) {
                if (look.selecting) SelectionCheck(look.selected)
                NameAndFolder(item, look.volume, Modifier.weight(1f))
                SizeAndDate(item)
            }
            if (look.showDivider) {
                HorizontalDivider(
                    thickness = HemisphereSizes.border,
                    color = colors.borderDefault,
                    modifier = Modifier.padding(start = dividerStart(look.selecting), end = HemisphereSpacing.m),
                )
            }
        }
    }
}

@Composable
private fun NameAndFolder(
    item: TrashItem,
    volume: String,
    modifier: Modifier = Modifier,
) {
    val folder = item.originalFolder(volume)
    val spoken = folder?.let { stringResource(R.string.trash_from, it) }
    Column(modifier) {
        Text(
            text = item.name,
            style = HemisphereTheme.typography.body,
            color = HemisphereTheme.colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.MiddleEllipsis,
        )
        MetaText(folder ?: stringResource(R.string.trash_unknown_origin), spoken)
    }
}

@Composable
private fun SizeAndDate(item: TrashItem) {
    Column(horizontalAlignment = Alignment.End) {
        val folder = item.kind == Entry.Kind.Folder
        val size = if (folder) stringResource(R.string.trash_kind_folder) else item.size?.let { sizeText(it) }
        if (size != null) MetaText(size)
        item.deletedAt?.let {
            val date = dateText(it)
            MetaText(date, spoken = stringResource(R.string.trash_deleted_on, date))
        }
    }
}

/** A quieter line of the row. TalkBack reads [spoken] in its place. */
@Composable
private fun MetaText(
    text: String,
    spoken: String? = null,
) {
    Text(
        text = text,
        style = HemisphereTheme.typography.meta,
        color = HemisphereTheme.colors.textSecondary,
        maxLines = 1,
        overflow = TextOverflow.MiddleEllipsis,
        modifier = if (spoken != null) Modifier.semantics { contentDescription = spoken } else Modifier,
    )
}
