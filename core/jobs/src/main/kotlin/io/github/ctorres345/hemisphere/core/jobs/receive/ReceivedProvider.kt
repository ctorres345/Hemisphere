package io.github.ctorres345.hemisphere.core.jobs.receive

import io.github.ctorres345.hemisphere.core.fs.ReceivedFiles
import io.github.ctorres345.hemisphere.core.fs.Source
import io.github.ctorres345.hemisphere.core.jobs.copy.ReadOnlyProvider
import io.github.ctorres345.hemisphere.core.model.Capabilities
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.ReceivedFile
import io.github.ctorres345.hemisphere.core.model.andThen
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.CoroutineContext

/**
 * The files that another app sent, by the path the job gave each, read-only, so that a copy's walk can take them as
 * it takes them from any folder. Nothing says that a file is still the same after a pause, so one starts over then.
 */
internal class ReceivedProvider(
    private val files: Map<FsPath, ReceivedFile>,
    private val received: ReceivedFiles,
    private val ioDispatcher: CoroutineDispatcher,
) : ReadOnlyProvider() {
    override val capabilities = Capabilities()

    override fun list(dir: FsPath): Flow<FsResult<List<Entry>>> = flowOf(FsResult.Err(FsError.Unsupported))

    override suspend fun stat(path: FsPath): FsResult<Entry> {
        val file = files[path] ?: return FsResult.Err(FsError.NotFound)
        return FsResult.Ok(Entry(file.name, Entry.Kind.File, file.size))
    }

    override suspend fun openRead(
        path: FsPath,
        offset: Long,
    ): FsResult<Source> {
        val file = files[path]
        return when {
            file == null -> {
                FsResult.Err(FsError.NotFound)
            }

            offset != 0L -> {
                FsResult.Err(FsError.Unsupported)
            }

            else -> {
                received
                    .open(
                        file.uri,
                    ).andThen { FsResult.Ok(StoppableStream(it, currentCoroutineContext(), ioDispatcher)) }
            }
        }
    }
}

/**
 * [stream], closed as soon as the job of [context] stops. The other app may send nothing for as long as it likes, and
 * only the close ends a read that waits for it.
 */
private class StoppableStream(
    private val stream: InputStream,
    private val context: CoroutineContext,
    ioDispatcher: CoroutineDispatcher,
) : InputStream() {
    private val closed = AtomicBoolean()
    private val untilStopped =
        CoroutineScope(context).launch(ioDispatcher, CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                closeQuietly()
            }
        }

    override fun read(): Int = orStopped { stream.read() }

    override fun read(
        bytes: ByteArray,
        start: Int,
        length: Int,
    ): Int = orStopped { stream.read(bytes, start, length) }

    private fun orStopped(read: () -> Int): Int =
        try {
            read()
        } catch (e: IOException) {
            context.ensureActive()
            throw e
        }

    override fun close() {
        untilStopped.cancel()
        closeOnce()
    }

    /** A file descriptor closed by two threads at once could be another file's by then. */
    private fun closeOnce() {
        if (!closed.getAndSet(true)) stream.close()
    }

    /** What goes wrong here matters no more, and must not fail the job in place of its stop. */
    private fun closeQuietly() {
        try {
            closeOnce()
        } catch (ignored: IOException) {
            return
        }
    }
}
