package io.github.ctorres345.hemisphere.core.jobs.extract

import io.github.ctorres345.hemisphere.core.archive.Archive
import io.github.ctorres345.hemisphere.core.fs.ReadOnlyProvider
import io.github.ctorres345.hemisphere.core.fs.Source
import io.github.ctorres345.hemisphere.core.jobs.copy.StartOverException
import io.github.ctorres345.hemisphere.core.jobs.copy.WalkPosition
import io.github.ctorres345.hemisphere.core.model.Capabilities
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.andThen
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import java.io.DataInputStream
import java.io.InputStream
import kotlin.coroutines.CoroutineContext

/**
 * The open [archive], whose top is the folder [root] called [name], read-only, so that a copy's walk can take its
 * files out as it takes them from any folder. A path in it is [root], then the names inside. [positionOf] tells where
 * the walk comes by a file, `null` for one it does not copy. [written] opens what an earlier run already took out of
 * the file that is then read from an offset.
 */
internal class ArchiveProvider(
    private val archive: Archive,
    private val root: FsPath,
    private val name: String,
    private val positionOf: (List<String>) -> WalkPosition?,
    private val written: suspend () -> FsResult<Source>,
) : ReadOnlyProvider() {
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
        val position = positionOf(at)
        val isWantedLater = { other: List<String> ->
            val later = positionOf(other)
            position != null && later != null && later > position
        }
        val file = archive.read(at, isWantedLater) ?: return FsResult.Err(FsError.NotFound)
        return if (offset == 0L) {
            FsResult.Ok(file)
        } else {
            written().andThen { FsResult.Ok(LaterPart(file, it, offset, currentCoroutineContext())) }
        }
    }

    private fun inside(path: FsPath): List<String> = path.segments.drop(root.segments.size)
}

/**
 * [file] from byte [offset]. A packed file has no way to start in the middle, so the first read goes through all
 * that comes before, which takes a while for a large file: a stop of [context] ends that too. Reading it also keeps
 * the checksum right. It fails with [StartOverException] when [written], what an earlier run took out, is not the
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
            if (!passed.contentEquals(before)) throw StartOverException("the temp file is not the start of this file")
            offset -= count
        }
    }

    override fun close() = written.use { file.close() }

    private companion object {
        const val CHUNK = 64L * 1024
    }
}
