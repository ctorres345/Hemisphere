package io.github.ctorres345.hemisphere.core.domain.details

import io.github.ctorres345.hemisphere.core.domain.files.FolderLock
import io.github.ctorres345.hemisphere.core.domain.files.GetFolderLockUseCase
import io.github.ctorres345.hemisphere.core.fs.IoDispatcher
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.LocatedEntry
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import javax.inject.Inject

/**
 * What some files and folders hold together, hidden ones too, as far as it is counted.
 *
 * What Android keeps private is not in it, which [leavesOutPrivate] says. [leavesOutUnread] says the same of a folder
 * that could not be read, or a file whose size is not known.
 */
data class ItemsTotal(
    val files: Int = 0,
    val folders: Int = 0,
    val bytes: Long = 0,
    val leavesOutPrivate: Boolean = false,
    val leavesOutUnread: Boolean = false,
    val complete: Boolean = false,
)

/**
 * Counts files and folders with all they hold, and sends the total so far while it goes on. What a link inside them
 * leads to is not looked into. The flow ends with a complete total; cancelling the collector stops the count.
 */
class MeasureItemsUseCase
    @Inject
    constructor(
        private val volumes: VolumeRepository,
        private val getFolderLock: GetFolderLockUseCase,
        @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    ) {
        /** The total of [items]. One folder by itself is measured by what is in it, and is not counted. */
        operator fun invoke(items: List<LocatedEntry>): Flow<ItemsTotal> =
            flow {
                val single = items.singleOrNull()?.takeIf { it.entry.kind == Entry.Kind.Folder }
                val chosen = items.filter { it.entry.kind == Entry.Kind.Folder }.mapTo(HashSet()) { it.path }
                val waiting = ArrayDeque(chosen)
                var total = ItemsTotal()
                if (single == null) total = total.plus(items.map { it.entry })
                emit(total)
                while (waiting.isNotEmpty()) {
                    val dir = waiting.removeLast()
                    val lock = getFolderLock(dir)
                    if (lock.locked) {
                        total = total.copy(leavesOutPrivate = true)
                    } else {
                        read(dir, isChosen = dir in chosen).collect { batch ->
                            total = if (batch == null) total.copy(leavesOutUnread = true) else total.plus(batch, lock)
                            val open = batch.orEmpty().filter { it.isOpenFolder(lock) }
                            waiting += open.map { dir.child(it.name, it.ref) }
                            emit(total)
                        }
                    }
                }
                emit(total.copy(complete = true))
            }.conflate().flowOn(ioDispatcher)

        /** What is in [dir], bit by bit, and null for what cannot be read. */
        private fun read(
            dir: FsPath,
            isChosen: Boolean,
        ): Flow<List<Entry>?> =
            flow {
                volumes.awaitVolume(dir.volume)
                val provider = (volumes.providerFor(dir.volume) as? FsResult.Ok)?.value
                if (provider == null) {
                    emit(null)
                } else if (isChosen || !provider.isLink(dir)) {
                    emitAll(provider.list(dir).map { (it as? FsResult.Ok)?.value })
                }
            }
    }

private fun Entry.isOpenFolder(lock: FolderLock) = kind == Entry.Kind.Folder && !lock.isChildLocked(name)

/** With [entries], less the folders among them that [lock] keeps private. */
private fun ItemsTotal.plus(
    entries: List<Entry>,
    lock: FolderLock = FolderLock.NONE,
): ItemsTotal {
    val (folders, files) = entries.partition { it.kind == Entry.Kind.Folder }
    val open = folders.count { it.isOpenFolder(lock) }
    return copy(
        files = this.files + files.size,
        folders = this.folders + open,
        bytes = bytes + files.sumOf { it.size ?: 0 },
        leavesOutPrivate = leavesOutPrivate || open < folders.size,
        leavesOutUnread = leavesOutUnread || files.any { it.size == null },
    )
}
