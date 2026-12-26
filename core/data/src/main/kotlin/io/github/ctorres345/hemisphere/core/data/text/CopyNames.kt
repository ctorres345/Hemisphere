package io.github.ctorres345.hemisphere.core.data.text

import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.KeepBothNames
import io.github.ctorres345.hemisphere.core.model.VolumeLimits
import io.github.ctorres345.hemisphere.core.model.andThen

/** The first free name for a copy of the file at [path], in its folder, as Keep both gives it. None of [refused]. */
suspend fun VolumeRepository.copyNameFor(
    path: FsPath,
    refused: Set<String> = emptySet(),
): FsResult<String> {
    val folder = path.parent()
    val names =
        when (val provider = providerFor(path.volume)) {
            is FsResult.Ok -> provider.value.childNames(folder)
            is FsResult.Err -> provider
        }
    return names.andThen { taken -> limitsFor(path.volume).andThen { firstFree(path, taken + refused, it) } }
}

private fun firstFree(
    path: FsPath,
    names: List<String>,
    limits: VolumeLimits,
): FsResult<String> {
    val folder = path.parent()
    val taken = names.mapTo(mutableSetOf(path.key)) { folder.child(it).key }
    val name = KeepBothNames.next(path.name.orEmpty(), Entry.Kind.File, limits) { folder.child(it).key in taken }
    return if (name == null) FsResult.Err(FsError.InvalidName) else FsResult.Ok(name)
}
