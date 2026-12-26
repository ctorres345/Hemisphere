package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.EntryKey
import io.github.ctorres345.hemisphere.core.model.FolderSort
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobState
import io.github.ctorres345.hemisphere.core.model.LocatedEntry
import io.github.ctorres345.hemisphere.core.model.VolumeId
import kotlinx.coroutines.flow.takeWhile

/** What a search takes note of between two folders. */
internal sealed interface SearchEvent {
    /** The folders to search, with all below them, are now [starts]. */
    data class StartsChanged(
        val starts: List<FsPath>,
    ) : SearchEvent

    data class JobsFinished(
        val jobs: List<JobState>,
    ) : SearchEvent
}

/**
 * One search under way: the folders still [waiting], the nearest first, those [read], and what they hold that matches.
 * The ones a job [changed] come before all others, and also when there is no room for more results.
 */
internal class FolderSearch(
    private val volumes: VolumeRepository,
    private val getFolderLock: GetFolderLockUseCase,
    private val query: NameQuery,
    private val showsHidden: Boolean,
) {
    private val waiting = LinkedHashMap<EntryKey, FsPath>()
    private val changed = LinkedHashMap<EntryKey, FsPath>()
    private val read = HashMap<EntryKey, FsPath>()
    private var matches = LinkedHashMap<EntryKey, List<LocatedEntry>>()
    private val gone = mutableSetOf<VolumeId>()
    private var starts = emptyList<FsPath>()
    private var room = SearchFilesUseCase.MAX_RESULTS

    val hasMore: Boolean get() = changed.isNotEmpty() || (waiting.isNotEmpty() && room > 0)

    fun results(complete: Boolean) =
        SearchResults(
            found = matches.values.flatten(),
            complete = complete,
            limited = complete && waiting.isNotEmpty(),
            gone = gone.toSet(),
        )

    fun take(event: SearchEvent) {
        when (event) {
            is SearchEvent.StartsChanged -> {
                startAt(event.starts)
            }

            is SearchEvent.JobsFinished -> {
                val folders = ChangedFolders(event.jobs)
                read.filterTo(changed) { (_, dir) -> dir in folders }
            }
        }
    }

    private fun startAt(next: List<FsPath>) {
        val left = next.mapTo(HashSet()) { it.volume }
        val lost = starts.mapTo(HashSet()) { it.volume } - left
        listOf(waiting, changed, read).forEach { folders -> folders.keys.removeAll { it.volume in lost } }
        val (lostMatches, keptMatches) = matches.entries.partition { (dir, _) -> dir.volume in lost }
        room += lostMatches.sumOf { it.value.size }
        matches = keptMatches.associateTo(LinkedHashMap()) { it.toPair() }
        gone += lost
        gone -= left
        starts = next
        next.forEach(::enter)
    }

    /** Has [dir] looked into, unless it was or will be. */
    private fun enter(dir: FsPath) {
        if (dir.key !in read) waiting.putIfAbsent(dir.key, dir)
    }

    /** Looks into the next folder that waits, and calls [onFound] each time that changes what was found. */
    suspend fun readNext(onFound: suspend () -> Unit) {
        val dir = changed.values.firstOrNull() ?: waiting.values.first()
        changed -= dir.key
        waiting -= dir.key
        val provider = (volumes.providerFor(dir.volume) as? FsResult.Ok)?.value
        val lock = getFolderLock(dir)
        val leadsAway = dir !in starts && provider?.isLink(dir) == true
        if (provider == null || lock.locked || leadsAway) {
            read[dir.key] = dir
        } else {
            readFolder(provider, dir, lock, onFound)
        }
    }

    /**
     * The first time, what matches is shown as it is read. A folder read again keeps its results until the end. One
     * that holds more than there is [room] for goes on waiting, so that it is read again once there is.
     */
    private suspend fun readFolder(
        provider: FileSystemProvider,
        dir: FsPath,
        lock: FolderLock,
        onFound: suspend () -> Unit,
    ) {
        val before = matches[dir.key]
        val roomHere = room + before.orEmpty().size
        val children = mutableListOf<Entry>()
        var found = emptyList<Entry>()
        var missing = false
        provider.list(dir).takeWhile { found.size <= roomHere }.collect { batch ->
            if (batch is FsResult.Err) missing = batch.error == FsError.NotFound
            val shown = (batch as? FsResult.Ok)?.value.orEmpty().filter { it.isShown() && !lock.isChildLocked(it.name) }
            shown.filterTo(children) { it.kind == Entry.Kind.Folder }
            val more = shown.filter { query.matches(it.name) }
            if (more.isNotEmpty()) {
                found = (found + more).sortedWith(ORDER)
                if (before == null) {
                    found(dir, found.take(roomHere))
                    onFound()
                }
            }
        }
        found(dir, found.take(roomHere))
        if (found.size > roomHere) waiting[dir.key] = dir
        // One that is not there any more can come back, as after an Undo.
        if (missing) read -= dir.key else read[dir.key] = dir
        children.sortedWith(ORDER).forEach { enter(dir.child(it.name, it.ref)) }
        if (before != null) onFound()
    }

    private fun Entry.isShown() = isShownName(name, showsHidden)

    /**
     * [entries] are what matches in [folder] itself, in the order a folder is listed. One that is read again keeps its
     * place among the others, also when nothing in it matches any more, so that the rows on screen stay where they are.
     */
    private fun found(
        folder: FsPath,
        entries: List<Entry>,
    ) {
        val before = matches[folder.key]
        room += before.orEmpty().size - entries.size
        if (before != null || entries.isNotEmpty()) matches[folder.key] = entries.map { LocatedEntry(folder, it) }
    }

    private companion object {
        val ORDER = FolderSort.DEFAULT.comparator()
    }
}
