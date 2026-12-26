package io.github.ctorres345.hemisphere.core.fs.testing

import io.github.ctorres345.hemisphere.core.fs.ReceivedFiles
import io.github.ctorres345.hemisphere.core.fs.Source
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.ReceivedFile
import kotlinx.coroutines.Job

/** Another app's files, in memory. A URI that is not here is one that is never read. */
class FakeReceivedFiles : ReceivedFiles {
    private class Sent(
        val file: ReceivedFile,
        val open: () -> FsResult<Source>,
    )

    private val sent = mutableMapOf<String, Sent>()

    /** Set it to hold [describe] until it completes, as an app that is slow to answer. */
    var answering: Job = Job().apply { complete() }

    /** Set it once the other app takes the right to read its files back. */
    var revoked = false

    /** Adds a file whose app says that it is [size] bytes long, and returns what [describe] tells about it. */
    fun send(
        uri: String,
        name: String,
        bytes: ByteArray = ByteArray(1),
        size: Long? = bytes.size.toLong(),
        open: () -> Source = { bytes.inputStream() },
    ): ReceivedFile {
        val file = ReceivedFile(uri, name, size)
        sent[uri] = Sent(file) { FsResult.Ok(open()) }
        return file
    }

    override suspend fun describe(uri: String): FsResult<ReceivedFile> {
        answering.join()
        return found(uri) { FsResult.Ok(it.file) }
    }

    override suspend fun open(uri: String): FsResult<Source> = found(uri) { it.open() }

    private fun <T> found(
        uri: String,
        then: (Sent) -> FsResult<T>,
    ): FsResult<T> {
        val file = sent[uri]
        return when {
            file == null -> FsResult.Err(FsError.Unsupported)
            revoked -> FsResult.Err(FsError.NotLent)
            else -> then(file)
        }
    }
}
