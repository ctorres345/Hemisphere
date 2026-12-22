package io.github.ctorres345.hemisphere.core.jobs.db

import io.github.ctorres345.hemisphere.core.model.ConflictChoice
import io.github.ctorres345.hemisphere.core.model.ConflictDetails
import io.github.ctorres345.hemisphere.core.model.ConflictSide
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.encode
import java.time.Instant

internal fun ConflictDetails.toEntity(
    job: JobId,
    choice: ConflictChoice?,
): ConflictEntity =
    ConflictEntity(
        jobId = job.value,
        source = source.encode(),
        target = target.encode(),
        sourceKind = incoming.kind.name,
        sourceSize = incoming.size,
        sourceModified = incoming.modified?.toEpochMilli(),
        targetKind = existing?.kind?.name,
        targetSize = existing?.size,
        targetModified = existing?.modified?.toEpochMilli(),
        canReplace = canReplace,
        permanent = permanent,
        choice = choice?.name,
    )

/** The conflict this row was saved from, or `null` when the row is damaged. */
internal fun ConflictEntity.savedDetails(): ConflictDetails? {
    val savedSource = pathOrNull(source)
    val savedTarget = pathOrNull(target)
    val incoming = side(sourceKind, sourceSize, sourceModified)
    return if (savedSource != null && savedTarget != null && incoming != null) {
        val existing = side(targetKind, targetSize, targetModified)
        ConflictDetails(savedSource, savedTarget, incoming, existing, canReplace, permanent)
    } else {
        null
    }
}

internal fun conflictChoice(name: String?): ConflictChoice? = ConflictChoice.entries.firstOrNull { it.name == name }

/** What a row saved of an entry; `null` when it saved none. */
internal fun side(
    kind: String?,
    size: Long?,
    modified: Long?,
): ConflictSide? =
    Entry.Kind.entries
        .firstOrNull { it.name == kind }
        ?.let { ConflictSide(it, size, modified?.let(Instant::ofEpochMilli)) }
