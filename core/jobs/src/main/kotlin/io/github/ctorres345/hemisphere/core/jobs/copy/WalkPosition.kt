package io.github.ctorres345.hemisphere.core.jobs.copy

import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobRequest

/**
 * Where an entry sits in a copy's walk (architecture §4 "What is stored"): the index of its root in
 * the request, then its path from the root's parent, the root's own name first. Positions sort in
 * walk order: roots in request order, then a depth-first walk with each folder's children by
 * [compareCodePoints], a folder before everything inside it. Saved as text in the cursor.
 */
internal data class WalkPosition(
    val root: Int,
    val segments: List<String>,
) : Comparable<WalkPosition> {
    override fun compareTo(other: WalkPosition): Int {
        val shared = minOf(segments.size, other.segments.size)
        var i = 0
        while (i < shared && segments[i] == other.segments[i]) i++
        return when {
            root != other.root -> root.compareTo(other.root)
            i < shared -> compareCodePoints(segments[i], other.segments[i])
            else -> segments.size.compareTo(other.segments.size)
        }
    }

    /** The source entry at this position, or `null` when [request] has no such root. */
    fun sourceIn(request: JobRequest): FsPath? =
        request.roots.getOrNull(root)?.let { segments.drop(1).fold(it) { path, name -> path.child(name) } }

    /** Where the entry at this position goes in [destination]. */
    fun targetIn(destination: FsPath): FsPath = segments.fold(destination) { path, name -> path.child(name) }

    fun child(name: String): WalkPosition = copy(segments = segments + name)

    /** Whether [other] is inside this folder position (not this position itself). */
    fun holds(other: WalkPosition): Boolean =
        other.root == root && other.segments.size > segments.size &&
            other.segments.subList(0, segments.size) == segments

    /**
     * Whether this position and everything inside it were finished by a run that stopped after
     * [last]: it comes before [last] and does not lead to it. [last] itself may be a folder whose
     * contents come after it, so it is not finished here.
     */
    fun finishedBy(last: WalkPosition?): Boolean = last != null && this < last && !holds(last)

    /** `<root>/<segment>/<segment>`: names never hold `/` on the volumes we serve. */
    fun encode(): String = (listOf(root.toString()) + segments).joinToString(SEPARATOR)

    companion object {
        private const val SEPARATOR = "/"

        /** The position [text] encodes, or `null` for no text or text this class did not write. */
        fun decode(text: String?): WalkPosition? {
            val parts = text.orEmpty().split(SEPARATOR)
            val root = parts.first().toIntOrNull()
            return if (root != null && root >= 0 && parts.size > 1) WalkPosition(root, parts.drop(1)) else null
        }
    }
}

/** Orders names by Unicode code point, never by locale, so the walk order is the same everywhere. */
internal fun compareCodePoints(
    a: String,
    b: String,
): Int {
    var i = 0
    var j = 0
    while (i < a.length && j < b.length) {
        val ca = a.codePointAt(i)
        val cb = b.codePointAt(j)
        if (ca != cb) return ca.compareTo(cb)
        i += Character.charCount(ca)
        j += Character.charCount(cb)
    }
    return (a.length - i).compareTo(b.length - j)
}
