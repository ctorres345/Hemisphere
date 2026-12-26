package io.github.ctorres345.hemisphere.feature.browser.places

import android.text.format.Formatter
import androidx.annotation.DrawableRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import io.github.ctorres345.hemisphere.core.designsystem.FocusFillRipple
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereShapes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.focusRing
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.root
import io.github.ctorres345.hemisphere.feature.browser.R
import io.github.ctorres345.hemisphere.feature.browser.bookmarks.BookmarkIntent
import io.github.ctorres345.hemisphere.feature.browser.selection.opensMenu
import io.github.ctorres345.hemisphere.core.designsystem.R as DesignSystemR

/** What the user chose in Places. */
internal sealed interface PlaceChoice {
    /** False when the user comes back to Places after it, as from the system's grant screen or a dialog. */
    val leavesPlaces: Boolean get() = this !is Grant && this !is Change

    /** The root of a volume, or a folder on it. */
    data class Open(
        val folder: FsPath,
    ) : PlaceChoice

    /** A change to a bookmark, from its menu. */
    data class Change(
        val intent: BookmarkIntent,
    ) : PlaceChoice

    /** "Grant access" on [volume]. */
    data class Grant(
        val volume: Volume,
    ) : PlaceChoice

    data object Trash : PlaceChoice

    /** "Share over Wi-Fi". */
    data object Ftp : PlaceChoice

    data object SingleLayout : PlaceChoice

    data object Settings : PlaceChoice
}

/**
 * How the drawer and the rail draw their rows. A rail that is not [expanded] shows icons only; a tap
 * there then does [onExpand] instead of the row's own action, so the user reads the names first.
 */
internal data class PlaceRowStyle(
    val height: Dp,
    val icon: Dp,
    val expanded: Boolean = true,
    val onExpand: () -> Unit = {},
)

/**
 * The rows of each volume [shown]: one that opens it, and "Grant access" for a volume that needs a
 * grant to be read, or to be changed (Android 8 to 10, where it shows under the volume's own row).
 */
@Composable
internal fun VolumeRows(
    shown: PlacesShown,
    style: PlaceRowStyle,
    onChoice: (PlaceChoice) -> Unit,
) {
    shown.volumes.forEach { place ->
        key(place.volume.id) {
            val volume = place.volume
            if (volume.access.browsable) {
                PlaceRow(
                    PlaceItem(
                        icon = volume.kind.icon(),
                        label = volume.label,
                        meta = place.freeBytes?.let { freeText(it) },
                        shownInActivePane = volume.id == shown.openVolume,
                    ),
                    style,
                    onClick = { onChoice(PlaceChoice.Open(volume.root())) },
                )
            }
            if (volume.access != Volume.Access.Ready) {
                PlaceRow(
                    PlaceItem(R.drawable.ic_lock, stringResource(R.string.places_grant, volume.label)),
                    style,
                    onClick = { onChoice(PlaceChoice.Grant(volume)) },
                )
            }
        }
    }
}

@Composable
private fun freeText(bytes: Long): String =
    stringResource(R.string.places_free, Formatter.formatShortFileSize(LocalContext.current, bytes))

@Composable
internal fun TrashRow(
    style: PlaceRowStyle,
    onChoice: (PlaceChoice) -> Unit,
) {
    PlaceRow(PlaceItem(R.drawable.ic_delete, stringResource(R.string.places_trash)), style, onClick = {
        onChoice(PlaceChoice.Trash)
    })
}

@Composable
internal fun FtpRow(
    style: PlaceRowStyle,
    onChoice: (PlaceChoice) -> Unit,
) {
    PlaceRow(PlaceItem(R.drawable.ic_wifi, stringResource(R.string.places_ftp)), style, onClick = {
        onChoice(PlaceChoice.Ftp)
    })
}

/** Switches to Single. Its icon says it all, so a tap acts at once on a narrow rail too. */
@Composable
internal fun SingleLayoutRow(
    style: PlaceRowStyle,
    onChoice: (PlaceChoice) -> Unit,
) {
    PlaceRow(
        PlaceItem(
            icon = R.drawable.ic_layout_single,
            label = stringResource(R.string.browser_switch_to_single),
            actsWhenNarrow = true,
        ),
        style,
        onClick = { onChoice(PlaceChoice.SingleLayout) },
    )
}

@Composable
internal fun SettingsRow(
    style: PlaceRowStyle,
    onChoice: (PlaceChoice) -> Unit,
) {
    PlaceRow(PlaceItem(R.drawable.ic_settings, stringResource(R.string.places_settings)), style, onClick = {
        onChoice(PlaceChoice.Settings)
    })
}

/**
 * [actsWhenNarrow] is for a row whose tap does its action even on a rail that shows no names. A [dimmed] one cannot
 * open now; [meta] says why.
 */
internal data class PlaceItem(
    @DrawableRes val icon: Int,
    val label: String,
    val meta: String? = null,
    val shownInActivePane: Boolean = false,
    val actsWhenNarrow: Boolean = false,
    val dimmed: Boolean = false,
)

/** [onMenu] opens the menu of a row that has one, for a long-press, a mouse's second button or the Menu key. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
internal fun PlaceRow(
    item: PlaceItem,
    style: PlaceRowStyle,
    onMenu: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val colors = HemisphereTheme.colors
    // A narrow row has no name to say what the menu is for.
    val menu = onMenu.takeIf { style.expanded }
    val textColor = if (item.dimmed) colors.textTertiary else colors.textPrimary
    val expandsFirst = !style.expanded && !item.actsWhenNarrow
    CompositionLocalProvider(LocalRippleConfiguration provides FocusFillRipple) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .focusRing(fill = true)
                    .clip(HemisphereShapes.row)
                    .then(if (item.shownInActivePane) Modifier.background(colors.accent.tint) else Modifier)
                    .then(if (menu == null) Modifier else Modifier.opensMenu(menu))
                    .combinedClickable(
                        onClickLabel = if (expandsFirst) stringResource(R.string.places_expand) else null,
                        role = Role.Button,
                        onLongClick = menu,
                        onLongClickLabel = menu?.let { stringResource(R.string.action_more) },
                        onClick = if (expandsFirst) style.onExpand else onClick,
                    ).semantics(mergeDescendants = true) { if (item.shownInActivePane) selected = true }
                    .heightIn(min = style.height)
                    .padding(horizontal = HemisphereSpacing.m),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(HemisphereSpacing.m),
        ) {
            Icon(
                painter = painterResource(item.icon),
                contentDescription = if (style.expanded) null else item.narrowLabel(),
                tint = item.iconColor(style),
                modifier = Modifier.size(style.icon),
            )
            if (style.expanded) {
                Text(
                    text = item.label,
                    style = HemisphereTheme.typography.body,
                    color = textColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (item.meta != null) {
                    Text(
                        text = item.meta,
                        style = HemisphereTheme.typography.meta,
                        color = colors.textSecondary,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

/** What a rail that shows no names says for this row: why it is dimmed too. */
@Composable
private fun PlaceItem.narrowLabel(): String =
    if (dimmed && meta != null) stringResource(R.string.places_dimmed, label, meta) else label

@Composable
private fun PlaceItem.iconColor(style: PlaceRowStyle) =
    when {
        dimmed -> HemisphereTheme.colors.textTertiary
        shownInActivePane && !style.expanded -> HemisphereTheme.colors.textPrimary
        else -> HemisphereTheme.colors.textSecondary
    }

@DrawableRes
internal fun Volume.Kind.icon(): Int =
    when (this) {
        Volume.Kind.Internal -> DesignSystemR.drawable.ic_place_internal
        Volume.Kind.SdCard -> DesignSystemR.drawable.ic_place_sd
        Volume.Kind.Usb -> DesignSystemR.drawable.ic_place_usb
        Volume.Kind.GrantedFolder -> DesignSystemR.drawable.ic_place_folder
    }
