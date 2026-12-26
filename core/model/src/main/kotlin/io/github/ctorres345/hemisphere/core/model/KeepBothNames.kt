package io.github.ctorres345.hemisphere.core.model

/**
 * The one naming rule for "Keep both" (architecture §4 "Conflicts"): the stem gets ` (n)`, with n
 * from 2 up to the first free name. The stem is everything before the last dot (`a (2).txt`,
 * `archive.tar (2).gz`). A folder, a name with no dot and a name whose only dot comes first get it at
 * the end (`Folder (2)`, `.bashrc (2)`). A name the volume would refuse for its length gets a shorter stem.
 */
object KeepBothNames {
    private const val FIRST = 2

    /** [name] when it is free, else what comes [next]; a taken [name] that no number makes allowed stays as it is. */
    fun free(
        name: String,
        kind: Entry.Kind,
        limits: VolumeLimits,
        isTaken: (String) -> Boolean,
    ): String = if (isTaken(name)) next(name, kind, limits, isTaken) ?: name else name

    /**
     * The first name after [name] that [limits] allow and [isTaken] does not know, or `null` when no
     * numbered form of [name] is allowed. [isTaken] compares by `EntryKey`, as the volume does.
     */
    fun next(
        name: String,
        kind: Entry.Kind,
        limits: VolumeLimits,
        isTaken: (String) -> Boolean,
    ): String? =
        generateSequence(FIRST) { it + 1 }
            .map { numbered(name, kind, it, limits) }
            .first { it == null || !isTaken(it) }

    private fun numbered(
        name: String,
        kind: Entry.Kind,
        n: Int,
        limits: VolumeLimits,
    ): String? {
        val stem = name.take(stemLength(name, kind))
        val number = " ($n)"
        val next = shortened(stem, number + name.drop(stem.length), limits) ?: shortened(name, number, limits)
        return next?.takeIf { limits.check(it) == null }
    }

    /** [stem], shortened until it fits before [tail]; `null` when not even one character does. */
    fun shortened(
        stem: String,
        tail: String,
        limits: VolumeLimits,
    ): String? =
        generateSequence(stem) { it.dropLast(if (it.last().isLowSurrogate()) 2 else 1) }
            .takeWhile { it.isNotEmpty() }
            .map { it + tail }
            .firstOrNull(limits::fitsLength)
}
