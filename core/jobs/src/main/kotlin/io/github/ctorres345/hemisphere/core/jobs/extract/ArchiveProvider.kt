package io.github.ctorres345.hemisphere.core.jobs.extract

import io.github.ctorres345.hemisphere.core.archive.Archive
import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.fs.Sink
import io.github.ctorres345.hemisphere.core.fs.Source
import io.github.ctorres345.hemisphere.core.fs.WriteMode
import io.github.ctorres345.hemisphere.core.jobs.copy.OtherTempException
import io.github.ctorres345.hemisphere.core.jobs.copy.WalkPosition
import io.github.ctorres345.hemisphere.core.model.Capabilities
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.andThen
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import java.io.DataInputStream
import java.io.InputStream
import java.time.Instant
import kotlin.coroutines.CoroutineContext

/**
 * The open [archive] at [root] as a folder called [name], read-only, so that a copy's walk can take its files out as
 * it takes them from any folder. A path in it is the archive's own path, then the names inside. [written] opens what
 * an earlier run already took out of the file that is then read from an offset.
 */
internal class ArchiveProvider(
    private val archive: Archive,
    private val root: FsPath,
    private val name: String,
    private val written: suspend () -> FsResult<Source>,
) : FileSystemProvider {
    override val capabilities = Capabilities(resume = true)

    override fun list(dir: FsPath): Flow<FsResult<List<Entry>>> =
        flowOf(archive.list(inside(dir))?.let { FsResult.Ok(it) } ?: FsResult.Err(FsError.NotFound))

    override suspend fun stat(path: FsPath): FsResult<Entry> {
        val at = inside(path)
        val entry = archive.entry(at) ?: return FsResult.Err(FsError.NotFound)
        return FsResult.Ok(if (at.isEmpty()) entry.copy(name = name) else entry)
    }

    override suspend fun openRead(
        path: FsPath,
        offset: Long,
    ): FsResult<Source> {
        val at = inside(path)
        // The walk only goes forward, so what comes before this file is done or was left out.
        val position = WalkPosition(0, at)
        val file = archive.read(at) { WalkPosition(0, it) > position } ?: return FsResult.Err(FsError.NotFound)
        return if (offset == 0L) {
            FsResult.Ok(file)
        } else {
            written().andThen { FsResult.Ok(LaterPart(file, it, offset, currentCoroutineContext())) }
        }
    }

    private fun inside(path: FsPath): List<String> = path.segments.drop(root.segments.size)

    override suspend fun isLink(path: FsPath): Boolean = false

    override fun observe(dir: FsPath): Flow<Unit> = emptyFlow()

    override suspend fun freeSpace(volume: VolumeId): FsResult<Long?> = FsResult.Ok(null)

    override suspend fun openWrite(
        path: FsPath,
        mode: WriteMode,
        sizeHint: Long?,
    ): FsResult<Sink> = readOnly

    override suspend fun createDirectory(path: FsPath): FsResult<Entry> = readOnly

    override suspend fun rename(
        path: FsPath,
        newName: String,
    ): FsResult<Entry> = readOnly

    override suspend fun move(
        from: FsPath,
        to: FsPath,
    ): FsResult<Entry> = readOnly

    override suspend fun copy(
        from: FsPath,
        to: FsPath,
    ): FsResult<Entry> = readOnly

    override suspend fun setTimes(
        path: FsPath,
        modified: Instant,
    ): FsResult<Unit> = readOnly

    override suspend fun delete(path: FsPath): FsResult<Unit> = readOnly

    private companion object {
        val readOnly = FsResult.Err(FsError.ReadOnly)
    }
}

/**
 * [file] from byte [offset]. A packed file has no way to start in the middle, so the first read goes through all
 * that comes before, which takes a while for a large file: a stop of [context] ends that too. Reading it also keeps
 * the checksum right. It fails with [OtherTempException] when [written], what an earlier run took out, is not the
 * same: the archive was replaced since, or a power cut lost the end of the temp file.
 */
private class LaterPart(
    private val file: InputStream,
    private val written: InputStream,
    private var offset: Long,
    private val context: CoroutineContext,
) : InputStream() {
    override fun read(): Int {
        passOver()
        return file.read()
    }

    override fun read(
        bytes: ByteArray,
        start: Int,
        length: Int,
    ): Int {
        passOver()
        return file.read(bytes, start, length)
    }

    private fun passOver() {
        if (offset == 0L) return
        val passed = ByteArray(minOf(offset, CHUNK).toInt())
        val before = ByteArray(passed.size)
        val earlier = DataInputStream(written)
        while (offset > 0) {
            context.ensureActive()
            val count = minOf(offset, CHUNK).toInt()
            DataInputStream(file).readFully(passed, 0, count)
            earlier.readFully(before, 0, count)
            if (!passed.contentEquals(before)) throw OtherTempException()
            offset -= count
        }
    }

    override fun close() = written.use { file.close() }

    private companion object {
        const val CHUNK = 64L * 1024
    }
}
