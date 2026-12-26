package io.github.ctorres345.hemisphere.core.jobs.compress

import io.github.ctorres345.hemisphere.core.archive.NewEntry
import io.github.ctorres345.hemisphere.core.archive.newZip
import io.github.ctorres345.hemisphere.core.fs.Source
import io.github.ctorres345.hemisphere.core.jobs.copy.ReadOnlyProvider
import io.github.ctorres345.hemisphere.core.jobs.copy.StartOverException
import io.github.ctorres345.hemisphere.core.model.Capabilities
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.io.InputStream
import kotlin.coroutines.CoroutineContext

/**
 * One file called [name]: the zip of what [walkOf] goes through, made while it is read, so that a copy's walk can
 * write it as it writes any file. Its size is not known before it is made, so after a pause it starts over.
 * [maxSize] is the most it may take, and [report] is told how far it is.
 */
internal class NewZipProvider(
    private val name: String,
    private val maxSize: Long?,
    private val walkOf: () -> SourceWalk,
    private val report: PackingReport,
) : ReadOnlyProvider() {
    override val capabilities = Capabilities()

    override fun list(dir: FsPath): Flow<FsResult<List<Entry>>> = flowOf(FsResult.Err(FsError.Unsupported))

    override suspend fun stat(path: FsPath): FsResult<Entry> = FsResult.Ok(Entry(name, Entry.Kind.File))

    override suspend fun openRead(
        path: FsPath,
        offset: Long,
    ): FsResult<Source> {
        if (offset != 0L) return FsResult.Err(FsError.Unsupported)
        report.started()
        return FsResult.Ok(newZip(Entries(walkOf(), report, currentCoroutineContext()), maxSize))
    }
}

/** How far a zip is; called where it is read, one call at a time. */
internal interface PackingReport {
    /** Nothing is packed, for the first time or again. */
    fun started()

    /** [source] is next. */
    fun at(source: FsPath)

    /** [bytes] more of a file were read. */
    suspend fun read(bytes: Int)

    /** The entry it was [at] is packed. */
    fun packed()

    /** [source] cannot be read. */
    fun failedAt(source: FsPath?)
}

/**
 * The entries of [walk] for a zip. A stream has no way to suspend, so a read of the zip blocks its IO thread while the
 * next entry is found and opened. A stop of [context] ends it before the next step.
 */
private class Entries(
    private val walk: SourceWalk,
    private val report: PackingReport,
    private val context: CoroutineContext,
) : Iterator<NewEntry> {
    private var next: Packed? = null
    private var isFirst = true

    override fun hasNext(): Boolean {
        if (next == null) {
            if (!isFirst) report.packed()
            isFirst = false
            next = named { blocking { walk.next() } }
        }
        return next != null
    }

    override fun next(): NewEntry {
        if (!hasNext()) throw NoSuchElementException()
        val item = checkNotNull(next)
        next = null
        report.at(item.source)
        val size = item.entry.size
        return NewEntry(
            path = item.path,
            size = size,
            modified = item.entry.modified,
            open =
                if (item.entry.kind == Entry.Kind.Folder) {
                    null
                } else {
                    { WatchedFile(named { blocking { item.provider.openRead(item.source, 0).orThrow() } }, size) }
                },
        )
    }

    /** Without the job of [context]: what fails here is for the one who reads the zip, and must not end that job. */
    private fun <T> blocking(step: suspend () -> T): T {
        context.ensureActive()
        return runBlocking { step() }
    }

    /** Runs [read], and tells which entry it was when that fails. */
    private inline fun <T> named(read: () -> T): T =
        try {
            read()
        } catch (e: IOException) {
            report.failedAt(walk.current)
            throw e
        }

    /**
     * [file], which has to have [size] bytes. When it has not, it changed since its folder was listed, as a save does
     * while its game runs, and the zip starts over.
     */
    private inner class WatchedFile(
        private val file: InputStream,
        private val size: Long?,
    ) : InputStream() {
        private var length = 0L

        override fun read(): Int = throw UnsupportedOperationException("only read in pieces")

        override fun read(
            bytes: ByteArray,
            start: Int,
            count: Int,
        ): Int =
            named {
                context.ensureActive()
                val read = file.read(bytes, start, count)
                if (read > 0) length += read
                val isOther = size != null && (length > size || (read < 0 && length < size))
                if (isOther) throw StartOverException("a file changed while it was packed")
                if (read > 0) blocking { report.read(read) }
                read
            }

        override fun close() = file.close()
    }
}
