package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.jobs.InternalEntries
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.EntryKey
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.KeepBothNames
import io.github.ctorres345.hemisphere.core.model.ReceivedFile
import io.github.ctorres345.hemisphere.core.model.VolumeLimits
import io.github.ctorres345.hemisphere.core.model.stemLength

/**
 * The files with names that can be saved in [destination]. What the other app calls a file may lead to another
 * folder, may be one of this app's own names, or may be refused by the volume ([limits]). Two files with one name
 * get a number, since the user never saw a clash there.
 */
internal fun List<ReceivedFile>.namedFor(
    destination: FsPath,
    limits: VolumeLimits,
): List<ReceivedFile> {
    val taken = HashSet<EntryKey>()
    return map { file ->
        val name = savedName(file.name, limits)
        val free =
            if (destination.child(name).key !in taken) {
                name
            } else {
                KeepBothNames.next(name, Entry.Kind.File, limits) { destination.child(it).key in taken } ?: name
            }
        taken += destination.child(free).key
        file.copy(name = free)
    }
}

/** The name under which a file that another app calls [sent] is saved. */
internal fun savedName(
    sent: String,
    limits: VolumeLimits,
): String {
    val last = sent.substringAfterLast('/').substringAfterLast('\\')
    val allowed =
        last
            .filterNot { it in TEXT_DIRECTION }
            .map {
                if (it.isISOControl() || it in VolumeLimits.ALWAYS_FORBIDDEN ||
                    it in limits.forbiddenNameChars
                ) {
                    '_'
                } else {
                    it
                }
            }.joinToString("")
            .trim()
            .let { if (limits.rejectsTrailingDotOrSpace) it.trimEnd('.', ' ') else it }
    val told = if (allowed.isEmpty() || allowed == "." || allowed == "..") NAMELESS else allowed
    return shortened(if (InternalEntries.isReserved(told)) "_$told" else told, limits)
}

/** [name] with as much of its stem as fits, so that it keeps its ending; an ending that long is cut too. */
private fun shortened(
    name: String,
    limits: VolumeLimits,
): String {
    val stem = name.take(stemLength(name, Entry.Kind.File))
    val ending = name.drop(stem.length)
    return KeepBothNames.shortened(stem.take(TOO_LONG), ending.take(TOO_LONG), limits)
        ?: checkNotNull(KeepBothNames.shortened(name.take(TOO_LONG), "", limits))
}

/** No volume takes a name of this length, so the rest of a longer one is never tried: another app chose it. */
private const val TOO_LONG = 256

private const val NAMELESS = "file"

/** Characters that turn text around, with which "photo<RLO>gpj.apk" looks like "photokpa.jpg". */
private val TEXT_DIRECTION = ('\u202A'..'\u202E') + ('\u2066'..'\u2069')
