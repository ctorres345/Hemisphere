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
    /** The provider moves documents (`moveDocument`); only Android's storage provider is known to. */
    val move: Boolean = pathIds,
)

/**
 * A volume served through the Storage Access Framework (architecture §3): a removable volume through
 * its volume-root grant, or a folder the user granted by hand. [SafRoot.documentId] is the document
 * the volume's root stands for, inside the tree [store] serves.
 *
 * **Name-addressed.** A path is found by its segments. When [SafRoot.pathIds] (Android's storage provider,
 * ids like `uuid:Music/a.mp3`), the id built from the segments names the place exactly and is tried
 * first. A saved [FsPath.ref] is never trusted: on Android's provider a renamed folder changes the
 * ids under it, and elsewhere a document moved to another folder keeps its id, so a ref with the
 * right name may still be a document in another folder. Otherwise the folders are walked by name,
 * folding case on a [VolumeLimits.caseInsensitive] volume.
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
) : FileSystemProvider,
    SharesFiles {
    private val rootId = root.documentId
    private val pathIds = root.pathIds

    /** A built id missed a document the name walk found: this provider mints other ids, so stop trusting them. */
    @Volatile private var builtIdsMiss = false

    override val capabilities: Capabilities = Capabilities(move = root.move, randomAccess = true)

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

    override suspend fun shareSource(path: FsPath): FsResult<ShareSource> =
        io {
            val row = resolve(path)
            if (row.isFolder) {
                FsResult.Err(FsError.Unsupported)
            } else {
                FsResult.Ok(ShareSource.Document(store.uri(row.id)))
            }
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

    override suspend fun openRandomAccess(path: FsPath): FsResult<SeekableSource> =
        io {
            val row = resolve(path)
            val source = if (row.isFolder) null else store.openRandomAccess(row.id)
            if (source == null) FsResult.Err(FsError.Unsupported) else FsResult.Ok(source)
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
            name == null -> { // the volume root, which always exists
                FsResult.Err(FsError.AlreadyExists)
            }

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
            !capabilities.move || to.volume != volume || from.volume != volume -> FsResult.Err(FsError.Unsupported)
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
                sameFolder(fromParent.id, toParent.id) -> renameExact(fromParent.id, row, newName)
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
                    undoable({ renameExact(toParentId, moved, newName) }) { moveBack(moved, toParentId, fromParentId) }
                }
            }

            taken(fromParentId, newName) == null -> {
                renameExact(fromParentId, row, newName).andThen { renamed ->
                    undoable({ moveExact(renamed, fromParentId, toParentId) }) { renameBack(renamed, row.name) }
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
        if (volume != this.volume) FsResult.Ok(null) else io { FsResult.Ok(store.freeBytes()?.takeIf { it >= 0 }) }

    override suspend fun delete(path: FsPath): FsResult<Unit> {
        if (path.segments.isEmpty()) return FsResult.Err(FsError.Unsupported) // the volume root stays
        return io {
            store.delete(resolve(path).id)
            FsResult.Ok(Unit)
        }
    }

    override suspend fun isLink(path: FsPath): Boolean = false

    override fun observe(dir: FsPath): Flow<Unit> = emptyFlow()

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
            made == null -> FsResult.Err(FsError.Io("created document is missing")).also { deleteQuietly(id) }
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
            newName != row.name && sameName(newName, row.name) -> renameCaseOnly(parentId, row, newName)
            takenForRename(parentId, row, newName) -> FsResult.Err(FsError.AlreadyExists)
            newName == row.name -> FsResult.Ok(row)
            else -> renameUnchecked(row, newName)
        }

    /**
     * The rename job makes its own two steps, so an entry that leaves such a temporary name is looked for in
     * the listing, for the reason in [renameCaseOnly].
     */
    private fun takenForRename(
        parentId: String,
        row: DocumentRow,
        newName: String,
    ): Boolean {
        val find = if (row.name.startsWith(CASE_RENAME_PREFIX)) ::byName else ::taken
        return find(parentId, newName, row.id) != null
    }

    /** Renames [row] and checks the name it got; another one is put back. Finding a taken name is up to the caller. */
    private fun renameUnchecked(
        row: DocumentRow,
        newName: String,
    ): FsResult<DocumentRow> {
        val renamed = store.query(renamedId(row, newName))
        return when {
            renamed != null && renamed.name == newName -> FsResult.Ok(renamed)
            renamed == null -> FsResult.Err(FsError.Io("renamed document is missing"))
            else -> undo(FsError.AlreadyExists) { renameBack(renamed, row.name) }
        }
    }

    /**
     * Renames [row] and gives its new id. On an SD card Android 9 renames the file, then looks for it under its old
     * name and throws, so the new name decides (HEM-152). The caller has checked that no other entry had it.
     */
    private fun renamedId(
        row: DocumentRow,
        newName: String,
    ): String =
        try {
            store.rename(row.id, newName)
        } catch (e: FileNotFoundException) {
            val id = row.id.removeSuffix(row.name) + newName
            val renamed = if (pathIds && row.id.endsWith(row.name)) quietly { store.query(id) } else null
            if (renamed?.name == newName && renamed.size == row.size) id else throw e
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
     *
     * Another entry with the name is looked for in the folder's listing, before the first step. Asking for
     * [newName] itself finds [row], and Android can go on giving that answer after [row] has moved to the
     * temporary name (HEM-110: about 1 rename in 11 on Android 13).
     */
    private fun renameCaseOnly(
        parentId: String,
        row: DocumentRow,
        newName: String,
    ): FsResult<DocumentRow> {
        val rowAndOthers = store.children(parentId).count { sameName(it.name, newName) }
        if (rowAndOthers > 1) return FsResult.Err(FsError.AlreadyExists)
        val temp = "$CASE_RENAME_PREFIX${UUID.randomUUID()}"
        val step = store.query(renamedId(row, temp))
        return when {
            step == null -> FsResult.Err(FsError.Io("renamed document is missing"))
            step.name != temp -> undo(FsError.AlreadyExists) { renameBack(step, row.name) }
            else -> undoable({ renameUnchecked(step, newName) }) { renameBack(step, row.name) }
        }
    }

    private fun renameBack(
        row: DocumentRow,
        name: String,
    ) {
        val back = store.query(renamedId(row, name))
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

    /**
     * Runs [forward], the second step of a two-step change, and runs [back] to undo the first when it
     * fails, whether it returns an error or the provider throws. A thrown failure is passed on once
     * undone, so it maps as any other; if the undo fails too, the call is `Io`.
     */
    private inline fun <T> undoable(
        forward: () -> FsResult<T>,
        back: () -> Unit,
    ): FsResult<T> =
        try {
            when (val result = forward()) {
                is FsResult.Err -> undo(result.error, back)
                else -> result
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SecurityException) {
            // A revoked grant stays AccessDenied, so the volume list hears of it even if the undo failed.
            quietly { back() }
            throw e
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception, // passed on below once undone
        ) {
            if (quietly { back() } != null) throw e
            FsResult.Err(FsError.Io("undo failed after: ${e.message}"))
        }

    /** The entry in [parentId] whose name is [name] under the volume's case rule, other than [except]. */
    private fun taken(
        parentId: String,
        name: String,
        except: String? = null,
    ): DocumentRow? =
        if (pathIds && !builtIdsMiss) {
            // Android's storage provider finds a path-built id the way the file system does, folding
            // case where the volume folds it, so one lookup answers without listing a big folder.
            val row = quietly { store.query(childId(parentId, name)) }
            if (row == null || sameName(row.name, name)) {
                row?.takeUnless { except != null && sameName(it.id, except) }
            } else {
                builtIdsMiss = true
                byName(parentId, name, except)
            }
        } else {
            byName(parentId, name, except)
        }

    private fun byName(
        parentId: String,
        name: String,
        except: String?,
    ): DocumentRow? = store.children(parentId).firstOrNull { it.id != except && sameName(it.name, name) }

    private fun resolveFolder(path: FsPath): DocumentRow {
        val row = resolve(path)
        if (!row.isFolder) throw FileNotFoundException("not a folder")
        return row
    }

    /** The document at [path]; throws `FileNotFoundException` when there is none. */
    private fun resolve(path: FsPath): DocumentRow {
        val name = path.name
        val quick = name?.takeIf { pathIds && !builtIdsMiss }?.let { byBuiltId(path.segments, it) }
        return quick ?: walk(store.query(rootId) ?: throw FileNotFoundException("volume root"), path.segments).also {
            // Only a found document under another id proves the scheme differs; a failed query does not.
            if (name != null && pathIds && it.id != path.segments.fold(rootId, ::childId)) builtIdsMiss = true
        }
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
        quietly {
            store.query(segments.fold(rootId) { parent, segment -> childId(parent, segment) })
        }?.takeIf { sameName(it.name, name) }

    /**
     * Path-built ids keep the caller's case, so on a case-folding volume `uuid:Music` and `uuid:music`
     * can name one folder.
     */
    private fun sameFolder(
        a: String,
        b: String,
    ): Boolean = a == b || (pathIds && sameName(a, b))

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

    private suspend fun <T> io(block: () -> FsResult<T>): FsResult<T> = withContext(ioDispatcher) { call(block) }

    /** Runs [block], mapping what a document provider throws to an [FsError]. */
    private inline fun <T> call(block: () -> FsResult<T>): FsResult<T> =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (
            @Suppress("SwallowedException") e: FileNotFoundException, // the error value is NotFound
        ) {
            FsResult.Err(FsError.NotFound)
        } catch (
            @Suppress("SwallowedException") e: SecurityException, // the grant is gone: AccessDenied
        ) {
            onAccessDenied()
            FsResult.Err(FsError.AccessDenied)
        } catch (
            @Suppress("TooGenericExceptionCaught") e: Exception, // providers throw IllegalState, IllegalArgument, IO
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
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception, // failure means not found here
        ) {
            null
        }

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
