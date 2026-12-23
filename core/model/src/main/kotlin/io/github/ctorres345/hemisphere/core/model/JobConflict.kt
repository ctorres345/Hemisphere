package io.github.ctorres345.hemisphere.core.model

import java.time.Instant

/** One conflict's id. An answer names it, so a late tap never answers the job's next conflict. */
@JvmInline
value class ConflictId(
    val value: Long,
)

/** The answers to a conflict (architecture §4 "Conflicts"). */
enum class ConflictChoice {
    /** Leave the existing entry; this one is not written. */
    Skip,

    /** Remove the existing file (to Trash where the volume has one), then put this one in its place. */
    Replace,

    /** Write this one under the next free name ([KeepBothNames]). */
    KeepBoth,
}

/** One of the two entries of a conflict, as it was when the job asked. */
data class ConflictSide(
    val kind: Entry.Kind,
    val size: Long? = null,
    val modified: Instant? = null,
) {
    /** Whether both describe the same entry, unchanged. Times compare to the millisecond, as they are saved. */
    fun matches(other: ConflictSide): Boolean =
        kind == other.kind && size == other.size && modified?.toEpochMilli() == other.modified?.toEpochMilli()
}

/** This entry as one side of a conflict. */
fun Entry.asConflictSide(): ConflictSide = ConflictSide(kind, size, modified)

/**
 * What a job asks when it wants to write [source] to [target] and that name is taken. [existing] is
 * `null` when the volume says the name is taken but cannot show what has it.
 */
data class ConflictDetails(
    val source: FsPath,
    val target: FsPath,
    val incoming: ConflictSide,
    val existing: ConflictSide?,
    /** Whether [ConflictChoice.Replace] is offered: a file onto another file, never a folder or a rename. */
    val canReplace: Boolean,
    /** Replace deletes the existing file for good, as its volume has no Trash. */
    val permanent: Boolean = false,
    /**
     * The name [ConflictChoice.KeepBoth] gives the incoming entry ([KeepBothNames]), or `null` when no numbered
     * name is allowed. Not saved with the question: the job works it out each time it asks. A name that is taken
     * before the entry is written gives way to the next free one.
     */
    val keepBothName: String? = null,
) {
    /** The answers the user may give. */
    val choices: Set<ConflictChoice>
        get() = ConflictChoice.entries.filterTo(mutableSetOf()) { it != ConflictChoice.Replace || canReplace }
}

/** A conflict a job waits on, as the conflict sheet shows it. */
data class JobConflict(
    val id: ConflictId,
    val details: ConflictDetails,
)
