package io.github.ctorres345.hemisphere.core.jobs

import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobRequest

/** The paths claimed now by [JobQueue.withClaim]. In memory: a claim ends with the process that holds it. */
class PathClaims {
    private val held = mutableListOf<List<FsPath>>()

    /** Claims [paths], or returns `false` when another claim overlaps. */
    fun take(paths: List<FsPath>): Boolean =
        synchronized(held) { held.none { PathOverlap.clashes(paths, it) } && held.add(paths) }

    /** Runs [block] once [claim] got [paths], and gives them back after it. Null when it did not get them. */
    suspend fun <T : Any> hold(
        paths: List<FsPath>,
        claim: suspend () -> Boolean = { take(paths) },
        block: suspend () -> T,
    ): T? {
        if (!claim()) return null
        return try {
            block()
        } finally {
            release(paths)
        }
    }

    private fun release(paths: List<FsPath>) {
        synchronized(held) { held.removeAll { it === paths } }
    }

    fun overlap(job: JobRequest): Boolean = synchronized(held) { held.any { PathOverlap.clashes(it, job) } }
}
