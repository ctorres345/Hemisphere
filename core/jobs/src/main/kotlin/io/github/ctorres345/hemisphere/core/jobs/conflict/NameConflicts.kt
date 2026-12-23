package io.github.ctorres345.hemisphere.core.jobs.conflict

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.jobs.AskedConflict
import io.github.ctorres345.hemisphere.core.jobs.JobContext
import io.github.ctorres345.hemisphere.core.jobs.trash.entries
import io.github.ctorres345.hemisphere.core.jobs.trash.isRootOrTrash
import io.github.ctorres345.hemisphere.core.model.ConflictChoice
import io.github.ctorres345.hemisphere.core.model.ConflictDetails
import io.github.ctorres345.hemisphere.core.model.ConflictSide
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.EntryKey
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.KeepBothNames
import io.github.ctorres345.hemisphere.core.model.VolumeLimits
import io.github.ctorres345.hemisphere.core.model.asConflictSide
import io.github.ctorres345.hemisphere.core.model.isSamePlaceAs

/** Where an entry goes once its name is settled. */
internal sealed interface Placement {
    /**
     * Write it as [name]. [replacing] is the conflict whose old file goes first; [notOurs] is an entry
     * known to have been there before this job wrote anything, so it is never taken for the job's own.
     * [mergesInto] is the folder that already has the name, when a folder goes there too. [keptBefore]: an
     * earlier run chose this name for Keep both, so a folder that has it is the one that run made.
     */
    data class Write(
        val name: String,
        val replacing: ConflictDetails? = null,
        val notOurs: ConflictSide? = null,
        val mergesInto: FsPath? = null,
        val keptBefore: Boolean = false,
    ) : Placement

    /** The user left it out. */
    data object Skip : Placement

    /** No free name was found. */
    data object NoName : Placement
}

/** An entry a job is about to write as [name] in [parent]. */
internal class Incoming(
    val source: FsPath,
    val name: String,
    val side: ConflictSide,
    val parent: FsPath,
)

/**
 * Finds names that are taken in the destination and asks what to do (architecture §4 "Conflicts"). One
 * per run of a job; [target] serves the destination and [limits] are its volume's. A folder onto a folder
 * is no conflict where the job [merges] them. [oldFiles] is `null` for a rename, which never replaces.
 */
internal class NameConflicts(
    private val job: JobContext,
    private val target: FileSystemProvider,
    val limits: VolumeLimits,
    private val oldFiles: OldFiles?,
    private val merges: Boolean = oldFiles != null,
) {
    private var hasTrash: Boolean? = null

    /**
     * The names in the destination folders the walk is in now, as they are written there; `null` for a
     * folder that cannot be listed.
     */
    private val names = mutableMapOf<FsPath, MutableMap<EntryKey, String>?>()

    /**
     * The places to try for [entry]. [beforeAsking] saves the job's place, as a wait may end in a pause.
     * [isOurs] tells a file this job itself put there, in a run that died before saving so.
     */
    fun placesFor(
        entry: Incoming,
        beforeAsking: suspend () -> Unit = {},
        isOurs: (Entry) -> Boolean = { false },
    ) = Places(entry, beforeAsking, isOurs)

    /** The name [source] was given by a Keep both answer, else [name]. */
    fun nameOf(
        source: FsPath,
        name: String,
    ): String = job.conflictOf(source)?.keptName ?: name

    /** One entry's way to a name. */
    inner class Places(
        private val entry: Incoming,
        private val beforeAsking: suspend () -> Unit,
        private val isOurs: (Entry) -> Boolean,
    ) {
        private val refused = mutableSetOf<EntryKey>()
        private var last: String? = null
        private var tries = 0

        /**
         * The first place, or, when called again, the next one: the provider answered `AlreadyExists` for
         * the last, so that name is a conflict whatever a look at the volume says.
         */
        suspend fun next(): Placement {
            last?.let { refused += keyOf(it) }
            val placement = if (tries++ > MAX_TRIES) Placement.NoName else find()
            val write = placement as? Placement.Write
            last = write?.name
            if (write != null && write.mergesInto == null) namesIn(entry.parent)?.put(keyOf(write.name), write.name)
            return placement
        }

        /**
         * The place an earlier run was already writing to, with its answer; nothing is asked. [replaced]
         * says that run removed the old file, so what has the name now is not that one.
         */
        fun resumed(replaced: Boolean): Placement.Write {
            val asked = job.conflictOf(entry.source)
            val replacing = asked?.details?.takeIf { asked.choice == ConflictChoice.Replace }
            val name = asked?.keptName ?: entry.name
            last = name
            val old = asked?.details?.existing.takeIf { asked?.keptName == null && !replaced }
            return Placement.Write(name, replacing, old)
        }

        private suspend fun find(): Placement {
            val asked = job.conflictOf(entry.source)
            return when (asked?.choice) {
                ConflictChoice.KeepBoth -> {
                    asked.keptName?.takeIf { keyOf(it) !in refused }?.let { Placement.Write(it, keptBefore = true) }
                        ?: keepBoth(freeName())
                }

                ConflictChoice.Skip -> {
                    Placement.Skip
                }

                else -> {
                    look(asked)
                }
            }
        }

        private suspend fun look(asked: AskedConflict?): Placement {
            val path = entry.parent.child(entry.name)
            val there = if (mayBeTaken()) (target.stat(path) as? FsResult.Ok)?.value else null
            val merged = there?.let { mergesInto(path, it) }
            val refusedBefore = keyOf(entry.name) in refused
            val same = there != null && asked?.details?.existing?.matches(there.asConflictSide()) == true
            val replacing =
                asked?.details?.takeIf {
                    asked.choice == ConflictChoice.Replace && !refusedBefore && (there == null || same)
                }
            return when {
                replacing != null -> Placement.Write(entry.name, replacing, replacing.existing)
                merged != null -> Placement.Write(entry.name, mergesInto = merged)
                refusedBefore || same || there?.let(isOurs) == false -> ask(path, there)
                else -> Placement.Write(entry.name)
            }
        }

        private fun mergesInto(
            path: FsPath,
            there: Entry,
        ): FsPath? =
            path
                .withRefOf(there)
                .takeIf { merges && there.kind == Entry.Kind.Folder && entry.side.kind == Entry.Kind.Folder }
                ?.takeUnless { it.isSamePlaceAs(entry.source) }

        private suspend fun mayBeTaken(): Boolean {
            val key = keyOf(entry.name)
            return key in refused || namesIn(entry.parent)?.containsKey(key) != false
        }

        private suspend fun ask(
            path: FsPath,
            there: Entry?,
        ): Placement {
            val replaceable =
                oldFiles != null && entry.side.kind == Entry.Kind.File && there?.kind == Entry.Kind.File &&
                    !path.isRootOrTrash() && !path.withRefOf(there).isSamePlaceAs(entry.source)
            val details =
                ConflictDetails(
                    source = entry.source,
                    target = entry.parent.child(namesIn(entry.parent)?.get(keyOf(entry.name)) ?: entry.name),
                    incoming = entry.side,
                    existing = there?.asConflictSide(),
                    canReplace = replaceable,
                    permanent = replaceable && !volumeHasTrash(path),
                    keepBothName = freeName(),
                )
            beforeAsking()
            return when (job.ask(details)) {
                ConflictChoice.Skip -> Placement.Skip
                ConflictChoice.Replace -> Placement.Write(entry.name, details, details.existing)
                ConflictChoice.KeepBoth -> keepBoth(details.keepBothName)
            }
        }

        private suspend fun keepBoth(name: String?): Placement {
            if (name == null) return Placement.NoName
            job.keepName(entry.source, name)
            return Placement.Write(name)
        }

        private suspend fun freeName(): String? {
            val taken = namesIn(entry.parent).orEmpty().keys
            return KeepBothNames.next(entry.name, entry.side.kind, limits) {
                val key = keyOf(it)
                key in taken || key in refused
            }
        }

        private fun keyOf(name: String) = limits.nameKey(entry.parent, name)
    }

    private suspend fun namesIn(folder: FsPath): MutableMap<EntryKey, String>? {
        if (folder !in names) {
            // HEM-48: the walk is depth first, so only the folders above this one are used again.
            names.keys.retainAll { it.segments == folder.segments.take(it.segments.size) }
            names[folder] =
                target.entries(folder)?.associateTo(mutableMapOf()) { limits.nameKey(folder, it.name) to it.name }
        }
        return names[folder]
    }

    private suspend fun volumeHasTrash(path: FsPath): Boolean =
        hasTrash ?: (oldFiles?.trashOn(path.volume) != null).also { hasTrash = it }

    private companion object {
        const val MAX_TRIES = 50
    }
}

private fun FsPath.withRefOf(entry: Entry): FsPath = parent().child(entry.name, entry.ref)

/** The key of [name] in [folder]: two names with one key are the same entry on this volume. */
internal fun VolumeLimits.nameKey(
    folder: FsPath,
    name: String,
): EntryKey = EntryKey.of(folder.volume, listOf(name), caseInsensitive || folder.caseInsensitive)
