package io.github.ctorres345.hemisphere.core.fs

import io.github.ctorres345.hemisphere.core.model.Capabilities
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.ProviderRef
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.VolumeLimits
import io.github.ctorres345.hemisphere.core.model.andThen
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException
import java.io.IOException
import java.time.Instant
import java.util.UUID
import kotlin.coroutines.cancellation.CancellationException

/** The document a [SafProvider]'s volume root stands for, and whether its ids are paths (`uuid:Music/a.mp3`). */
internal data class SafRoot(
    val documentId: String,
    val pathIds: Boolean = false,
)

/**
 * A volume served through the Storage Access Framework (architecture §3): a removable volume through
 * its volume-root grant, or a folder the user granted by hand. [SafRoot.documentId] is the document
 * the volume's root stands for, inside the tree [store] serves.
 *
 * **Name-addressed.** A path is found by its segments. When [SafRoot.pathIds] (Android's storage provider,
 * ids like `uuid:Music/a.mp3`), the id built from the segments names the place exactly and is tried
 * first; a saved [FsPath.ref] is not used there, since a renamed folder changes the ids under it.
 * Elsewhere the ref (a document id) is a hint, trusted when the document it names still has that
 * exact name. Then the folders are walked by name, folding case on a [VolumeLimits.caseInsensitive]
 * volume.
 *
 * **Names are exact.** A provider may save a document under another name than the one asked for: it
 * adds `" (1)"` on a clash that raced our check, an extension for a type, or swaps characters FAT
 * refuses. After every create, rename and move the name is read back; if it differs, the step is
 * undone and the call returns `AlreadyExists`. If the undo fails too, the call returns `Io` and the
 * entry keeps the name it got. Files are created as [DocumentStore.MIME_BYTES] so no extension is added.
 *
 * **Capabilities**: `move` only. No `resume` (SAF streams cannot seek reliably), no `setTimes`, no
 * `serverCopy`, no `watch` (listings refresh when a job ends and when the screen resumes).
 *
 * A `SecurityException` means the grant is gone (revoked in the system settings): the call returns
 * `AccessDenied` and [onAccessDenied] tells the volume list to check its grants again.
 */

@Suppress("TooManyFunctions") // one method per contract call, plus the lookups they share
internal class SafProvider(
    private val volume: VolumeId,
    private val store: DocumentStore,
    root: SafRoot,
    private val limits: VolumeLimits,
    private val ioDispatcher: CoroutineDispatcher,
    private val onAccessDenied: () -> Unit = {},
) : FileSystemProvider {
    private val rootId = root.documentId
    private val pathIds = root.pathIds

    override val capabilities: Capabilities = Capabilities(move = true)

    override fun list(dir: FsPath): Flow<FsResult<List<Entry>>> =
        flow {
            when (val found = childrenOf(dir)) {
                is FsResult.Err -> {
                    emit(found)
                }

                is FsResult.Ok -> {
                    found.value.chunked(BATCH_SIZE).forEach { batch ->
                        emit(FsResult.Ok(batch.map { entryOf(it) }))
                    }
                }
            }
        }

    /** The rows in folder [dir]: `NotFound` when it is missing, `Unsupported` when it is a file. */
    private suspend fun childrenOf(dir: FsPath): FsResult<List<DocumentRow>> =
        io {
            val row = resolve(dir)
            if (row.isFolder) FsResult.Ok(store.children(row.id)) else FsResult.Err(FsError.Unsupported)
        }

    override suspend fun stat(path: FsPath): FsResult<Entry> =
        io {
            val row = resolve(path)
            FsResult.Ok(if (path.segments.isEmpty()) entryOf(row).copy(name = "") else entryOf(row))
        }

    override suspend fun openRead(
        path: FsPath,
        offset: Long,
    ): FsResult<Source> {
        if (offset != 0L) return FsResult.Err(FsError.Unsupported)
        return io {
            val row = resolve(path)
            if (row.isFolder) FsResult.Err(FsError.Unsupported) else FsResult.Ok(store.openRead(row.id))
        }
    }

    override suspend fun openWrite(
        path: FsPath,
        mode: WriteMode,
        sizeHint: Long?,
    ): FsResult<Sink> {
        val name = path.name
        val refused = if (name == null) FsError.InvalidName else limits.check(name, sizeHint ?: 0L)
        return when {
            mode == WriteMode.Append -> FsResult.Err(FsError.Unsupported)
            name == null || refused != null -> FsResult.Err(refused ?: FsError.InvalidName)
            else -> io { writeResolved(path, name, mode) }
        }
    }

    private fun writeResolved(
        path: FsPath,
        name: String,
        mode: WriteMode,
    ): FsResult<Sink> {
        val parent = resolveFolder(path.parent())
        val existing = taken(parent.id, name)
        return when {
            existing == null -> createExact(parent.id, DocumentStore.MIME_BYTES, name).andThen { openNew(it) }
            mode == WriteMode.Create -> FsResult.Err(FsError.AlreadyExists)
            existing.isFolder -> FsResult.Err(FsError.Unsupported)
            else -> FsResult.Ok(store.openWrite(existing.id, truncate = true))
        }
    }

    /** Opens a document just made; if that fails, the empty document goes, so nothing is left. */
    private fun openNew(row: DocumentRow): FsResult<Sink> =
        try {
            FsResult.Ok(store.openWrite(row.id, truncate = true))
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception, // rethrown after the clean-up
        ) {
            deleteQuietly(row.id)
            throw e
        }

    override suspend fun createDirectory(path: FsPath): FsResult<Entry> {
        val name = path.name
        val refused = name?.let { limits.check(it) }
        return when {
            name == null -> {
                FsResult.Err(FsError.AlreadyExists)
            }

            // the root is always there
            refused != null -> {
                FsResult.Err(refused)
            }

            else -> {
                io {
                    val parent = resolveFolder(path.parent())
                    if (taken(parent.id, name) != null) {
                        FsResult.Err(FsError.AlreadyExists)
                    } else {
                        createExact(parent.id, DocumentStore.MIME_FOLDER, name).andThen { FsResult.Ok(entryOf(it)) }
                    }
                }
            }
        }
    }

    override suspend fun rename(
        path: FsPath,
        newName: String,
    ): FsResult<Entry> {
        val refused = if (path.segments.isEmpty()) FsError.InvalidName else limits.check(newName)
        return if (refused != null) {
            FsResult.Err(refused)
        } else {
            io {
                val row = resolve(path)
                val parent = resolveFolder(path.parent())
                renameExact(parent.id, row, newName).andThen { FsResult.Ok(entryOf(it)) }
            }
        }
    }

    override suspend fun move(
        from: FsPath,
        to: FsPath,
    ): FsResult<Entry> {
        val newName = to.name
        return when {
            to.volume != volume || from.volume != volume -> FsResult.Err(FsError.Unsupported)
            from.segments.isEmpty() || newName == null -> FsResult.Err(FsError.InvalidName)
            isInside(to.segments, from.segments) -> FsResult.Err(FsError.InvalidName)
            else -> limits.check(newName)?.let { FsResult.Err(it) } ?: io { moveResolved(from, to, newName) }
        }
    }

    private fun moveResolved(
        from: FsPath,
        to: FsPath,
        newName: String,
    ): FsResult<Entry> {
        val row = resolve(from)
        val fromParent = resolveFolder(from.parent())
        val toParent = resolveFolder(to.parent())
        val result =
            when {
                fromParent.id == toParent.id -> renameExact(fromParent.id, row, newName)
                taken(toParent.id, newName) != null -> FsResult.Err(FsError.AlreadyExists)
                else -> moveAcross(row, fromParent.id, toParent.id, newName)
            }
        return result.andThen { FsResult.Ok(entryOf(it)) }
    }

    /**
     * moveDocument keeps the name, so a move to a new name is a move and a rename. It goes in the
     * order whose middle name is free, so the provider never has to pick another one; each step is
     * undone if the next fails.
     */
    private fun moveAcross(
        row: DocumentRow,
        fromParentId: String,
        toParentId: String,
        newName: String,
    ): FsResult<DocumentRow> =
        when {
            newName == row.name || taken(toParentId, row.name) == null -> {
                moveExact(row, fromParentId, toParentId).andThen { moved ->
                    renameExact(toParentId, moved, newName).undoneOnError { moveBack(moved, toParentId, fromParentId) }
                }
            }

            taken(fromParentId, newName) == null -> {
                renameExact(fromParentId, row, newName).andThen { renamed ->
                    moveExact(renamed, fromParentId, toParentId).undoneOnError { renameBack(renamed, row.name) }
                }
            }

            // Both middle names are taken: give up rather than leave a hidden temp name behind.
            else -> {
                FsResult.Err(FsError.AlreadyExists)
            }
        }

    override suspend fun copy(
        from: FsPath,
        to: FsPath,
    ): FsResult<Entry> = FsResult.Err(FsError.Unsupported)

    override suspend fun setTimes(
        path: FsPath,
        modified: Instant,
    ): FsResult<Unit> = FsResult.Err(FsError.Unsupported)

    override suspend fun freeSpace(volume: VolumeId): FsResult<Long?> =
        if (volume != this.volume) FsResult.Ok(null) else io { FsResult.Ok(store.freeBytes()?.coerceAtLeast(0L)) }

    override suspend fun delete(path: FsPath): FsResult<Unit> {
        if (path.segments.isEmpty()) return FsResult.Err(FsError.Unsupported) // the volume root stays
        return io {
            store.delete(resolve(path).id)
            FsResult.Ok(Unit)
        }
    }

    override fun observe(dir: FsPath): Flow<Unit> = emptyFlow()

    // --- Exact names --------------------------------------------------------------------------------

    /** Creates [name] in [parentId] and checks the name it got; a changed name is deleted again. */
    private fun createExact(
        parentId: String,
        mimeType: String,
        name: String,
    ): FsResult<DocumentRow> {
        val id = store.create(parentId, mimeType, name)
        val made = store.query(id)
        return when {
            made != null && made.name == name -> FsResult.Ok(made)
            made == null -> FsResult.Err(FsError.Io("created document is missing"))
            else -> undo(FsError.AlreadyExists) { store.delete(id) }
        }
    }

    /** Renames [row] (in [parentId]) to [newName], or `AlreadyExists` when another entry has it. */
    private fun renameExact(
        parentId: String,
        row: DocumentRow,
        newName: String,
    ): FsResult<DocumentRow> =
        when {
            taken(parentId, newName, except = row.id) != null -> {
                FsResult.Err(FsError.AlreadyExists)
            }

            newName == row.name -> {
                FsResult.Ok(row)
            }

            limits.caseInsensitive && sameName(newName, row.name) -> {
                renameCaseOnly(parentId, row, newName)
            }

            else -> {
                val renamed = store.query(store.rename(row.id, newName))
                when {
                    renamed != null && renamed.name == newName -> FsResult.Ok(renamed)
                    renamed == null -> FsResult.Err(FsError.Io("renamed document is missing"))
                    else -> undo(FsError.AlreadyExists) { renameBack(renamed, row.name) }
                }
            }
        }

    /** Moves [row] and checks it kept its name; a changed name is moved back. */
    private fun moveExact(
        row: DocumentRow,
        fromParentId: String,
        toParentId: String,
    ): FsResult<DocumentRow> {
        val id = store.move(row.id, fromParentId, toParentId)
        val moved = store.query(id)
        return when {
            moved != null && moved.name == row.name -> FsResult.Ok(moved)
            moved == null -> FsResult.Err(FsError.Io("moved document is missing"))
            else -> undo(FsError.AlreadyExists) { moveBack(moved, toParentId, fromParentId, row.name) }
        }
    }

    /**
     * On a case-folding volume Android's storage provider sees the entry's own name as taken and saves
     * `name (1)` for a case-only rename, so it goes through a temporary name; each step is undone if
     * the next fails.
     */
    private fun renameCaseOnly(
        parentId: String,
        row: DocumentRow,
        newName: String,
    ): FsResult<DocumentRow> {
        val temp = "$CASE_RENAME_PREFIX${UUID.randomUUID()}"
        val step = store.query(store.rename(row.id, temp))
        return when {
            step == null -> FsResult.Err(FsError.Io("renamed document is missing"))
            step.name != temp -> undo(FsError.AlreadyExists) { renameBack(step, row.name) }
            else -> renameExact(parentId, step, newName).undoneOnError { renameBack(step, row.name) }
        }
    }

    private fun renameBack(
        row: DocumentRow,
        name: String,
    ) {
        val back = store.query(store.rename(row.id, name))
        if (back?.name != name) throw IOException("rename back gave another name")
    }

    private fun moveBack(
        row: DocumentRow,
        fromParentId: String,
        toParentId: String,
        name: String = row.name,
    ) {
        val id = store.move(row.id, fromParentId, toParentId)
        val back = store.query(id) ?: throw IOException("moved-back document is missing")
        if (back.name != name) renameBack(back, name)
    }

    /** Runs [step] to put things back and returns [error]; `Io` when the step fails too. */
    private inline fun <T> undo(
        error: FsError,
        step: () -> Unit,
    ): FsResult<T> =
        try {
            step()
            FsResult.Err(error)
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception, // any provider failure means the undo failed
        ) {
            FsResult.Err(FsError.Io("undo failed: ${e.javaClass.simpleName}"))
        }

    /** On an error, runs [step] to undo the step before, keeping the error (or `Io` if the undo fails). */
    private inline fun <T> FsResult<T>.undoneOnError(step: () -> Unit): FsResult<T> =
        if (this is FsResult.Err) undo(error, step) else this

    // --- Lookups ------------------------------------------------------------------------------------

    /** The entry in [parentId] whose name is [name] under the volume's case rule, other than [except]. */
    private fun taken(
        parentId: String,
        name: String,
        except: String? = null,
    ): DocumentRow? =
        if (pathIds) {
            // Android's storage provider finds a path-built id the way the file system does, folding
            // case where the volume folds it, so one lookup answers without listing a big folder.
            quietly { store.query(childId(parentId, name)) }?.takeUnless { except != null && sameName(it.id, except) }
        } else {
            store.children(parentId).firstOrNull { it.id != except && sameName(it.name, name) }
        }

    private fun resolveFolder(path: FsPath): DocumentRow {
        val row = resolve(path)
        if (!row.isFolder) throw NotAFolder()
        return row
    }

    /** The document at [path]; throws `FileNotFoundException` when there is none. */
    private fun resolve(path: FsPath): DocumentRow {
        val root = store.query(rootId) ?: throw FileNotFoundException("volume root")
        val name = path.name ?: return root
        val quick = if (pathIds) byBuiltId(path.segments, name) else byRef(path.ref, name)
        return quick ?: walk(root, path.segments)
    }

    /**
     * The ref, when it names a document with exactly this name; any failure only means "not this way".
     * Only for providers whose ids do not show the path: there a moved document keeps its id.
     */
    private fun byRef(
        ref: ProviderRef?,
        name: String,
    ): DocumentRow? {
        val id = ref?.value ?: return null
        return quietly { store.query(id) }?.takeIf { it.name == name }
    }

    /**
     * On Android's storage provider the id is the root's id plus the path, so it names exactly this
     * place, which a saved ref may not (its folder was renamed, or another file took the name). A
     * ref is not needed there: the built id is the current one.
     */
    private fun byBuiltId(
        segments: List<String>,
        name: String,
    ): DocumentRow? =
        quietly { store.query(segments.fold(rootId) { parent, segment -> childId(parent, segment) }) }?.takeIf {
            it.name ==
                name
        }

    /** The storage provider's id of [name] in folder [parentId] (`uuid:` + `a`, or `uuid:a` + `/b`). */
    private fun childId(
        parentId: String,
        name: String,
    ): String = if (parentId.endsWith(':')) parentId + name else "$parentId/$name"

    private fun walk(
        root: DocumentRow,
        segments: List<String>,
    ): DocumentRow =
        segments.fold(root) { parent, segment ->
            if (!parent.isFolder) throw FileNotFoundException("not a folder")
            val children = store.children(parent.id)
            children.firstOrNull { it.name == segment }
                ?: children.firstOrNull { sameName(it.name, segment) }
                ?: throw FileNotFoundException("no such entry")
        }

    private fun sameName(
        a: String,
        b: String,
    ): Boolean = if (limits.caseInsensitive) fold(a) == fold(b) else a == b

    /** Upper-cases each UTF-16 unit on its own, as `EntryKey` does for case-insensitive volumes. */
    private fun fold(name: String): String =
        buildString(name.length) { name.forEach { append(if (it.isSurrogate()) it else Character.toUpperCase(it)) } }

    private fun entryOf(row: DocumentRow): Entry =
        Entry(
            name = row.name,
            kind = if (row.isFolder) Entry.Kind.Folder else Entry.Kind.File,
            size = if (row.isFolder) null else row.size,
            modified = row.modifiedMs?.takeIf { it > 0 }?.let { Instant.ofEpochMilli(it) },
            ref = ProviderRef(row.id),
        )

    // --- Errors ---------------------------------------------------------------------------------------

    private suspend fun <T> io(block: () -> FsResult<T>): FsResult<T> = withContext(ioDispatcher) { call(block) }

    /** Runs [block], mapping what a document provider throws to an [FsError]. */
    private inline fun <T> call(block: () -> FsResult<T>): FsResult<T> =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress("SwallowedException") e: NotAFolder,
        ) {
            FsResult.Err(FsError.NotFound)
        } catch (
            @Suppress("SwallowedException") e: FileNotFoundException,
        ) {
            FsResult.Err(FsError.NotFound)
        } catch (
            @Suppress("SwallowedException") e: SecurityException,
        ) {
            onAccessDenied()
            FsResult.Err(FsError.AccessDenied)
        } catch (
            // Providers throw IllegalState, IllegalArgument and IOException for their failures.
            @Suppress("TooGenericExceptionCaught") e: Exception,
        ) {
            FsResult.Err(fsErrorOf(e))
        }

    /** Deletes [id] if it can; a failure here only leaves an empty document behind. */
    private fun deleteQuietly(id: String) {
        try {
            store.delete(id)
        } catch (
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception, // best effort clean-up
        ) {
            Unit
        }
    }

    /** [block]'s answer, or `null` on any failure but cancellation: for lookups that have a fallback. */
    private inline fun <T> quietly(block: () -> T?): T? =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception,
        ) {
            null
        }

    /** A path whose parent is a file: the parent folder is not there. */
    private class NotAFolder : Exception()

    /** True when [path] lies strictly below [ancestor], under the volume's case rule. */
    private fun isInside(
        path: List<String>,
        ancestor: List<String>,
    ): Boolean = path.size > ancestor.size && ancestor.indices.all { sameName(path[it], ancestor[it]) }

    private companion object {
        const val BATCH_SIZE = 500
        const val CASE_RENAME_PREFIX = ".hemisphere-rename-"
    }
}
