package io.github.ctorres345.hemisphere.feature.browser.pane

import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.VolumeId

/** History is capped per tab so saved state stays small (architecture §7). */
const val BACK_STACK_LIMIT = 50

/** [folder] on top; past [BACK_STACK_LIMIT] the oldest folders drop off the bottom. */
internal fun List<FsPath>.pushed(folder: FsPath): List<FsPath> = (this + folder).takeLast(BACK_STACK_LIMIT)

/** The stack without its top, or unchanged at its root folder. */
internal fun List<FsPath>.popped(): List<FsPath> = if (size > 1) dropLast(1) else this

/** Where the folders whose volume [stays] are. Of two visits to one folder that end up side by side the last stays. */
internal fun List<FsPath>.levelsOn(stays: (VolumeId) -> Boolean): List<Int> {
    if (all { stays(it.volume) }) return indices.toList()
    val left = indices.filter { stays(this[it].volume) }
    return left.filterIndexed { i, level -> i == left.lastIndex || this[level] != this[left[i + 1]] }
}
