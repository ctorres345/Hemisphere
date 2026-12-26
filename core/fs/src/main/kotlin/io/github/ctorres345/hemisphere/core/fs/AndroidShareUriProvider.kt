package io.github.ctorres345.hemisphere.core.fs

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.andThen
import io.github.ctorres345.hemisphere.core.model.archive
import io.github.ctorres345.hemisphere.core.platform.ShareUriProvider
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File

/**
 * [ShareUriProvider] over the volumes: the document's own URI for a file served by SAF, and a
 * [FileProvider] URI for one read by path or, for a file inside an archive, for a copy of it ([OpenedCopies]). The manifest declares that `FileProvider` under [authority]
 * with the roots in `res/xml/share_paths.xml`; it resolves links first and refuses a file outside them.
 */
internal class AndroidShareUriProvider(
    private val context: Context,
    private val volumes: VolumeRepository,
    private val ioDispatcher: CoroutineDispatcher,
    private val copies: OpenedCopies,
    private val authority: String = context.packageName + AUTHORITY_SUFFIX,
) : ShareUriProvider {
    override suspend fun shareableUri(path: FsPath): FsResult<Uri> {
        volumes.awaitVolume(path.volume)
        return volumes
            .providerFor(path.volume)
            .andThen { provider ->
                val archive = path.archive
                if (archive == null) {
                    provider.shareSourceOf(path)
                } else {
                    volumes
                        .providerFor(archive.volume)
                        .andThen { it.stat(archive) }
                        .andThen { copies.copyOf(provider, path, it) }
                        .andThen { FsResult.Ok(ShareSource.LocalFile(it)) }
                }
            }.andThen { source ->
                when (source) {
                    is ShareSource.Document -> FsResult.Ok(source.uri.toUri())
                    is ShareSource.LocalFile -> fileUri(source.file)
                }
            }
    }

    /** On the IO dispatcher: `FileProvider` resolves the file's real path on disk. */
    private suspend fun fileUri(file: File): FsResult<Uri> =
        withContext(ioDispatcher) {
            try {
                FsResult.Ok(FileProvider.getUriForFile(context, authority, file))
            } catch (
                @Suppress("SwallowedException") e: IllegalArgumentException, // outside every shared root
            ) {
                FsResult.Err(FsError.AccessDenied)
            }
        }

    private companion object {
        /** The rest of the authority the app manifest gives the `FileProvider`. */
        const val AUTHORITY_SUFFIX = ".files"
    }
}
