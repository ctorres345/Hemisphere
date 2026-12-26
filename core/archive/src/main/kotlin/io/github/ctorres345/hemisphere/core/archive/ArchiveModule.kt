package io.github.ctorres345.hemisphere.core.archive

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.github.ctorres345.hemisphere.core.fs.ScratchSpace
import io.github.ctorres345.hemisphere.core.model.ArchiveType

/** The format that reads archives of [type]: a new type does not compile until it has one here. */
private fun formatOf(
    type: ArchiveType,
    scratch: ScratchSpace,
): ArchiveFormat =
    when (type) {
        ArchiveType.Zip -> ZipFormat
        ArchiveType.SevenZip -> SevenZipFormat(scratch)
        ArchiveType.Rar -> RarFormat(scratch)
        ArchiveType.Tar -> TarFormat(scratch)
        ArchiveType.TarGzip -> TarFormat(scratch, Compression.Gzip)
        ArchiveType.TarBzip2 -> TarFormat(scratch, Compression.Bzip2)
        ArchiveType.TarXz -> TarFormat(scratch, Compression.Xz)
        ArchiveType.Iso -> IsoFormat
        ArchiveType.Gzip -> PackedFileFormat(Compression.Gzip)
        ArchiveType.Bzip2 -> PackedFileFormat(Compression.Bzip2)
        ArchiveType.Xz -> PackedFileFormat(Compression.Xz)
    }

/** Archives of every [ArchiveType]. Some keep files in [scratch] while they are open. */
fun allArchives(scratch: ScratchSpace): Archives = CheckedArchives { formatOf(it, scratch) }

/** Binds [Archives]. */
@Module
@InstallIn(SingletonComponent::class)
internal object ArchiveModule {
    @Provides
    fun archives(scratch: ScratchSpace): Archives = allArchives(scratch)
}
