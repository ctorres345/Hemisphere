package io.github.ctorres345.hemisphere.feature.browser

import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.LocatedEntry

/** These entries as rows of [folder]. */
internal fun List<Entry>.locatedIn(folder: FsPath): List<LocatedEntry> = map { LocatedEntry(folder, it) }
