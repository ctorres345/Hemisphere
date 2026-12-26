package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.fs.AppHomeVolume
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.root
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import javax.inject.Inject

/** A folder Android makes on internal storage for one kind of file, by the name it has there on every device. */
enum class CommonFolder(
    val folderName: String,
) {
    Downloads("Download"),
    Documents("Documents"),
    Pictures("Pictures"),
    Camera("DCIM"),
    Videos("Movies"),
    Music("Music"),
}

/**
 * Streams where each [CommonFolder] is, for those that exist, in the enum's order. They are looked for again when the
 * volumes change and on each [refresh][invoke]. There are none while the app cannot read internal storage.
 */
class ObserveCommonFoldersUseCase
    @Inject
    constructor(
        private val observeVolumes: ObserveVolumesUseCase,
        private val volumes: VolumeRepository,
    ) {
        operator fun invoke(refresh: Flow<Unit> = emptyFlow()): Flow<Map<CommonFolder, FsPath>> =
            combine(internalStorage(), refresh.onStart { emit(Unit) }) { volume, _ -> volume }
                .map { volume -> volume?.let { foldersOn(it) }.orEmpty() }
                .distinctUntilChanged()

        private fun internalStorage(): Flow<Volume?> =
            observeVolumes()
                .map { list ->
                    list.firstOrNull {
                        it.kind == Volume.Kind.Internal && it.access.browsable && it.id != AppHomeVolume
                    }
                }.distinctUntilChanged()

        private suspend fun foldersOn(volume: Volume): Map<CommonFolder, FsPath> {
            val provider = (volumes.providerFor(volume.id) as? FsResult.Ok)?.value ?: return emptyMap()
            return CommonFolder.entries
                .associateWith { volume.root().child(it.folderName) }
                .filterValues { (provider.stat(it) as? FsResult.Ok)?.value?.kind == Entry.Kind.Folder }
        }
    }
