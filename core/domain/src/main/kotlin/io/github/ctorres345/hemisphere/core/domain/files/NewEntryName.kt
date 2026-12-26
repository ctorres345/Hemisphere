package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.jobs.InternalEntries
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult

/** Why a new [entry] cannot be made: its volume, or a name that is refused or taken. Null when it can. */
internal suspend fun VolumeRepository.refusalOf(entry: FsPath): FsError? {
    val limits = limitsFor(entry.volume)
    val provider = providerFor(entry.volume)
    return when {
        limits is FsResult.Err -> limits.error
        provider is FsResult.Err -> provider.error
        InternalEntries.checkName(entry.name.orEmpty(), (limits as FsResult.Ok).value) != null -> FsError.InvalidName
        (provider as FsResult.Ok).value.stat(entry) is FsResult.Ok -> FsError.AlreadyExists
        else -> null
    }
}
