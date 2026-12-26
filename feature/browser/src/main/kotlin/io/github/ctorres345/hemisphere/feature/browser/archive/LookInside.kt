package io.github.ctorres345.hemisphere.feature.browser.archive

import io.github.ctorres345.hemisphere.core.model.ArchiveType
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.LocatedEntry
import io.github.ctorres345.hemisphere.core.model.archive
import io.github.ctorres345.hemisphere.core.model.insideArchive
import io.github.ctorres345.hemisphere.core.model.isExtractable
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneResult
import io.github.ctorres345.hemisphere.feature.browser.pane.ScrollAnchor
import io.github.ctorres345.hemisphere.feature.browser.selection.isDiscImage

/**
 * What a tap on this row shows in its pane, left at [leaving]: a folder, or the inside of an archive. Null for a file
 * that opens in another app, as do the image of a disc and an archive that is in an archive itself.
 */
internal fun LocatedEntry.openedByTap(leaving: ScrollAnchor?): PaneResult.Opened? =
    when {
        entry.kind == Entry.Kind.Folder -> PaneResult.Opened(path, leaving)
        entry.isExtractable && !entry.isDiscImage && folder.archive == null -> openedInside(leaving)
        else -> null
    }

/** Shows the inside of this row's archive. */
internal fun LocatedEntry.openedInside(leaving: ScrollAnchor?): PaneResult.Opened =
    PaneResult.Opened(path.insideArchive(), leaving)

/** That the archive that [this] was read from is gone, in place of what it says: then [home] opens. */
internal fun PaneResult.orArchiveGone(home: () -> FsPath): PaneResult =
    if (this is PaneResult.ListingChanged && folder.archive != null && listing.error == FsError.NotFound) {
        PaneResult.ArchiveGone(folder.volume, home())
    } else {
        this
    }
