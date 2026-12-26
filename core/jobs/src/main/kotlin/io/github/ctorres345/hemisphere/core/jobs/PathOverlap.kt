package io.github.ctorres345.hemisphere.core.jobs

import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.archive
import io.github.ctorres345.hemisphere.core.model.isAtOrInside

/**
 * The overlap rule of [JobQueue.enqueue]. A job claims its roots and the entries it creates in the
 * destination (exclusive), and the destination folder (shared). Two exclusive claims clash when
 * one path is the other or an ancestor of it. A shared claim clashes only with an exclusive claim
 * on that folder or an ancestor; two shared claims never clash. The entries a job creates in a
 * shared folder are its own exclusive claims, so they still clash with another job's. A rename
 * also claims its new name next to the root, exclusively. A root inside an archive claims the archive too (shared):
 * two jobs may read it, but none may change it meanwhile.
 */
internal object PathOverlap {
    private class Claim(
        val path: FsPath,
        val shared: Boolean,
    ) {
        fun isInTheWayOf(other: Claim): Boolean =
            when {
                shared && other.shared -> false
                shared -> covers(other.path, path)
                other.shared -> covers(path, other.path)
                else -> covers(path, other.path) || covers(other.path, path)
            }
    }

    fun clashes(
        new: JobRequest,
        existing: JobRequest,
    ): Boolean = clash(claims(new), claims(existing))

    /** The same for a job and [paths] that are claimed exclusively without one ([JobQueue.withClaim]). */
    fun clashes(
        paths: List<FsPath>,
        job: JobRequest,
    ): Boolean = clash(paths.map { Claim(it, shared = false) }, claims(job))

    /** The same for the paths of two [JobQueue.withClaim] calls. */
    fun clashes(
        paths: List<FsPath>,
        others: List<FsPath>,
    ): Boolean = paths.any { a -> others.any { b -> covers(a, b) || covers(b, a) } }

    private fun clash(
        mine: List<Claim>,
        theirs: List<Claim>,
    ): Boolean = mine.any { a -> theirs.any(a::isInTheWayOf) }

    private fun claims(request: JobRequest): List<Claim> {
        val renamed =
            request.newName?.takeIf { request.destination == null }?.let { name ->
                request.roots.map { Claim(it.parent().child(name), shared = false) }
            }
        val archives =
            request.roots
                .mapNotNull { it.archive }
                .distinct()
                .map { Claim(it, shared = true) }
        val roots = request.roots.map { Claim(it, shared = false) } + renamed.orEmpty() + archives
        val destination = request.destination ?: return roots
        val created = request.createdNames.map { Claim(destination.child(it), shared = false) }
        return roots + created + Claim(destination, shared = true)
    }

    /** Whether [outer] is [inner] or an ancestor of it: by name-based key, or by equal id-based keys. */
    private fun covers(
        outer: FsPath,
        inner: FsPath,
    ): Boolean = inner.isAtOrInside(outer)
}
