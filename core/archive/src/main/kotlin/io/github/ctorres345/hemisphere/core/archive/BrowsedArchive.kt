package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.fs.ReadOnlyProvider
import io.github.ctorres345.hemisphere.core.fs.Source
import io.github.ctorres345.hemisphere.core.model.Capabilities
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.andThen
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.FilterInputStream
import java.lang.ref.SoftReference

/**
 * What the archive at [file], on [storage], holds, as a volume to look at. The archive is open only while it is read:
 * Android ends an app that has a file open on a card that is pulled. Its list is kept until the file changes, and
 * when the file is gone so is everything in it.
 */
internal class BrowsedArchive(
    val storage: FileSystemProvider,
    private val file: FsPath,
    private val opener: ArchiveOpener,
    private val refuses: (String) -> Boolean,
) : ReadOnlyProvider() {
    /** The list of a large archive takes much memory, so it goes when that is needed, and is then read again. */
    private class Seen(
        val file: Entry,
        contents: FsResult<ArchiveContents>,
    ) {
        private val held = SoftReference(contents)
        val contents: FsResult<ArchiveContents>? get() = held.get()
    }

    // Two panes can look at one archive; a packed tar is read as a whole, once.
    private val lock = Mutex()
    private var seen: Seen? = null

    override val capabilities = Capabilities(watch = storage.capabilities.watch)

    override fun list(dir: FsPath): Flow<FsResult<List<Entry>>> =
        flow {
            emit(
                contents().andThen { contents ->
                    val entries = contents.list(dir.segments)
                    when {
                        entries != null -> FsResult.Ok(entries)
                        contents.entry(dir.segments) == null -> FsResult.Err(FsError.NotFound)
                        else -> FsResult.Err(FsError.Unsupported)
                    }
                },
            )
        }

    override suspend fun stat(path: FsPath): FsResult<Entry> =
        contents().andThen { contents ->
            contents.entry(path.segments)?.let { FsResult.Ok(it) } ?: FsResult.Err(FsError.NotFound)
        }

    /** Opens the archive for this one file. Read it in the coroutine that called this. */
    override suspend fun openRead(
        path: FsPath,
        offset: Long,
    ): FsResult<Source> =
        if (offset > 0) {
            FsResult.Err(FsError.Unsupported)
        } else {
            stat(path).andThen { entry ->
                if (entry.kind == Entry.Kind.File) opened(path.segments) else FsResult.Err(FsError.Unsupported)
            }
        }

    private suspend fun opened(path: List<String>): FsResult<Source> =
        opener.open(storage, file, refuses).andThen { archive ->
            val bytes = archive.read(path) { false }
            if (bytes == null) {
                archive.close()
                FsResult.Err(FsError.NotFound)
            } else {
                FsResult.Ok(ClosingSource(bytes, archive))
            }
        }

    /** A change of the archive is one of the folder it is in. */
    override fun observe(dir: FsPath): Flow<Unit> = storage.observe(file.parent())

    private suspend fun contents(): FsResult<ArchiveContents> =
        lock.withLock {
            storage.stat(file).andThen { now ->
                seen?.takeIf { it.file == now }?.contents ?: read().also { contents ->
                    // Anything else can work the next time.
                    val stays = contents is FsResult.Ok || (contents as FsResult.Err).error in ABOUT_THE_FILE
                    seen = if (stays) Seen(now, contents) else null
                }
            }
        }

    private suspend fun read(): FsResult<ArchiveContents> =
        opener.open(storage, file, refuses).andThen { archive ->
            FsResult.Ok(archive.contents).also { runCatching { archive.close() } }
        }

    private companion object {
        val ABOUT_THE_FILE = setOf(FsError.Damaged, FsError.Unsafe, FsError.Unsupported, FsError.PasswordNotSupported)
    }
}

/** [bytes] of a file in [archive], which is closed with them. */
private class ClosingSource(
    bytes: Source,
    private val archive: Archive,
) : FilterInputStream(bytes) {
    override fun close() = archive.use { super.close() }
}
