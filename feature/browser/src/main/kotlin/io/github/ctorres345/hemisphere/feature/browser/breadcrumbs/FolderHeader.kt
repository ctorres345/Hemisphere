package io.github.ctorres345.hemisphere.feature.browser.breadcrumbs

import androidx.annotation.StringRes
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import io.github.ctorres345.hemisphere.core.designsystem.FocusFillRipple
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.feature.browser.R

/**
 * The D-pad's way between the header and the [rows]: up goes to the [parent] folder's button, and down from
 * a folder's button back to the rows. By position alone both would stop at the sort button, which is closer.
 */
internal class HeaderFocus(
    val rows: FocusRequester,
) {
    val parent = FocusRequester()
}

/** What a header says: the open folder and those above it, and how many [items] it holds, null while not known. */
@Immutable // Compose compares a class that holds a List by instance, unless it is marked: then by equals
internal data class HeaderInfo(
    val crumbs: List<Crumb>,
    val storage: Volume.Kind?,
    val items: Int?,
)

/**
 * A Dual pane's title: the open folder's name with how many items it holds, under a small line with the folders
 * above it, one button each. At the root of a storage the line says
 * what storage it is instead. A long-press copies the path, as on [Breadcrumbs]. [focus] is where the
 * D-pad goes from and to here.
 */
@Composable
internal fun FolderHeader(
    info: HeaderInfo,
    onOpen: (FsPath) -> Unit,
    onPathCopied: () -> Unit,
    focus: HeaderFocus,
    modifier: Modifier = Modifier,
) {
    val crumbs = info.crumbs
    val unnamed = stringResource(R.string.breadcrumb_volume)
    val labels = crumbs.map { it.label ?: unnamed }
    val actions = CrumbActions(onOpen, copyPath = rememberCopyPath(labels, onPathCopied))
    Column(modifier.copiesPath(labels, actions.copyPath).padding(vertical = HemisphereSpacing.s)) {
        if (crumbs.size > 1) {
            ParentCrumbs(crumbs, labels, actions, focus = focus)
        } else {
            StorageKind(info.storage)
        }
        Row(Modifier.padding(start = HemisphereSpacing.l), Arrangement.spacedBy(HemisphereSpacing.s)) {
            FolderName(labels.last(), Modifier.weight(1f, fill = false).alignByBaseline())
            ItemCount(info.items, Modifier.alignByBaseline())
        }
    }
}

@Composable
private fun FolderName(
    name: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = name,
        style = HemisphereTheme.typography.title.copy(textDirection = TextDirection.ContentOrLtr),
        color = HemisphereTheme.colors.textPrimary,
        maxLines = 1,
        overflow = TextOverflow.MiddleEllipsis,
        modifier = modifier.semantics { heading() },
    )
}

/** The folders above the open one, a button each. Without [focus], as in Single, the line ends with a separator. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ParentCrumbs(
    crumbs: List<Crumb>,
    labels: List<String>,
    actions: CrumbActions,
    modifier: Modifier = Modifier,
    focus: HeaderFocus? = null,
) {
    Row(
        modifier =
            modifier
                .horizontalScroll(
                    rememberScrollAtEnd(crumbs.last().folder),
                ).padding(start = HemisphereSpacing.l - CrumbInset),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(HemisphereSizes.crumbGap),
    ) {
        CompositionLocalProvider(LocalRippleConfiguration provides FocusFillRipple) {
            val lastParent = crumbs.lastIndex - 1
            crumbs.dropLast(1).forEachIndexed { index, crumb ->
                if (index > 0) CrumbSeparator()
                CrumbButton(
                    crumb = crumb,
                    label = labels[index],
                    actions = actions,
                    modifier =
                        if (focus ==
                            null
                        ) {
                            Modifier
                        } else {
                            Modifier.inHeader(focus, isParent = index == lastParent)
                        },
                )
            }
            if (focus == null) CrumbSeparator()
        }
    }
}

private fun Modifier.inHeader(
    focus: HeaderFocus,
    isParent: Boolean,
): Modifier =
    then(if (isParent) Modifier.focusRequester(focus.parent) else Modifier).focusProperties {
        down =
            focus.rows
    }

/** What kind of storage this is. Unknown, it stays empty, so the names of both panes line up in Dual. */
@Composable
internal fun StorageKind(storage: Volume.Kind?) {
    HeaderMeta(
        text = storage?.let { stringResource(it.labelRes()) }.orEmpty(),
        modifier = Modifier.padding(start = HemisphereSpacing.l),
    )
}

/** "3 items"; nothing while that is not known, or for an empty folder, which says so itself. */
@Composable
internal fun ItemCount(
    items: Int?,
    modifier: Modifier = Modifier,
) {
    if (items != null && items > 0) HeaderMeta(pluralStringResource(R.plurals.browser_items, items, items), modifier)
}

/** The small text of a header, as high as a crumb, so the headers of both panes line up. */
@Composable
private fun HeaderMeta(
    text: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text,
        style = HemisphereTheme.typography.meta,
        color = HemisphereTheme.colors.textSecondary,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier.padding(vertical = HemisphereSizes.crumbPadding),
    )
}

@StringRes
private fun Volume.Kind.labelRes(): Int =
    when (this) {
        Volume.Kind.Internal -> R.string.browser_storage_internal
        Volume.Kind.SdCard, Volume.Kind.Usb -> R.string.browser_storage_removable
        Volume.Kind.GrantedFolder -> R.string.browser_storage_granted
    }
