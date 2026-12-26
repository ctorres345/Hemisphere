package io.github.ctorres345.hemisphere.core.jobs.receive

import io.github.ctorres345.hemisphere.core.jobs.db.PathList
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.ReceivedFile
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.UUID

/** How a [JobKind.Receive] job saves where its files are read: `JobRequest.options`, one line for each root. */
object ReceivedSources {
    private const val UTF_8 = "UTF-8"
    private const val NO_SIZE = "-"

    /** SQLite on Android reads no row over 2 MB, and then the whole queue would not load. */
    private const val MAX_BYTES = 1_000_000

    /**
     * The request that saves [files] in [destination], each under its name there, which the caller has checked. The
     * roots lie in a folder that is made up for this one job, so that no other job seems to use them. `null` for so
     * many files, or such long URIs, that the queue could not read the saved job again.
     */
    fun request(
        files: List<ReceivedFile>,
        destination: FsPath,
    ): JobRequest? {
        val folder = destination.child(UUID.randomUUID().toString())
        val roots = files.map { folder.child(it.name) }
        val options = encode(files)
        val bytes = PathList.encode(roots).toByteArray().size + options.length
        return JobRequest(JobKind.Receive, roots, destination, options = options).takeIf { bytes <= MAX_BYTES }
    }

    /** What the job writes from: each root's file, or null for a request that cannot be read. */
    internal fun of(request: JobRequest): Map<FsPath, ReceivedFile>? {
        val lines = request.options.lines()
        val files = request.roots.zip(lines).mapNotNull { (root, line) -> decode(root, line)?.let { root to it } }
        return files.toMap().takeIf { lines.size == request.roots.size && files.size == lines.size }
    }

    /** A URI is another app's text, which can hold a line break, so it is encoded. */
    private fun encode(files: List<ReceivedFile>): String =
        files.joinToString("\n") { "${it.size ?: NO_SIZE} ${URLEncoder.encode(it.uri, UTF_8)}" }

    private fun decode(
        root: FsPath,
        line: String,
    ): ReceivedFile? {
        val size = line.substringBefore(' ')
        val uri = line.substringAfter(' ', "")
        if (uri.isEmpty() || (size != NO_SIZE && size.toLongOrNull() == null)) return null
        return ReceivedFile(URLDecoder.decode(uri, UTF_8), root.name.orEmpty(), size.toLongOrNull())
    }
}
