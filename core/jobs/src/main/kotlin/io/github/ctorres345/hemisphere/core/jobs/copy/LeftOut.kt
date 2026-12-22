package io.github.ctorres345.hemisphere.core.jobs.copy

import io.github.ctorres345.hemisphere.core.model.FsError

/**
 * Ends the items a walk leaves out, failed or skipped by a conflict answer, and takes what they would
 * still need off the totals and the [space] check.
 */
internal class LeftOut(
    private val state: WalkState,
    private val space: CopySpace,
) {
    /** Fails a file of [bytes], which the totals no longer wait for. */
    suspend fun failFile(
        item: WalkItem,
        error: FsError,
        bytes: Long,
    ) {
        state.pauseIfGone(error)
        if (error != FsError.NoSpace) giveUp(item, bytes)
        state.fail(item.position, item.source, error)
    }

    /** Fails a folder whose destination could not be made, with everything inside it. */
    suspend fun failFolder(
        item: WalkItem,
        error: FsError,
    ) {
        state.pauseIfGone(error)
        if (error != FsError.NoSpace) giveUpFolder(item)
        state.fail(item.position, item.source, error)
    }

    /** Records a file of [bytes] a conflict answer left out. */
    suspend fun skipFile(
        item: WalkItem,
        bytes: Long,
    ) {
        giveUp(item, bytes)
        state.skip(item)
    }

    /** Records a folder a conflict answer left out, with everything inside it. */
    suspend fun skipFolder(item: WalkItem) {
        giveUpFolder(item)
        state.skip(item)
    }

    private fun giveUp(
        item: WalkItem,
        bytes: Long,
    ) {
        space.settled(item.position, bytes)
        state.progress = state.progress.copy(bytesTotal = state.progress.bytesTotal?.minus(bytes))
    }

    private suspend fun giveUpFolder(item: WalkItem) {
        state.progress = space.folderLeftOut(state.progress, item.provider, item.source, item.position)
    }
}
