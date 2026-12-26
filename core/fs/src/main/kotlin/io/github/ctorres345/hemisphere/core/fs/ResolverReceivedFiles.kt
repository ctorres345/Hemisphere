package io.github.ctorres345.hemisphere.core.fs

import android.content.ContentResolver
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.CancellationSignal
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.core.net.toUri
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.ReceivedFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException
import java.io.IOException

/** [ReceivedFiles] through the `ContentResolver`. */
internal class ResolverReceivedFiles(
    private val context: Context,
    private val ioDispatcher: CoroutineDispatcher,
) : ReceivedFiles {
    private val openings = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val resolver: ContentResolver get() = context.contentResolver

    override suspend fun describe(uri: String): FsResult<ReceivedFile> =
        reading(uri) { parsed ->
            val told = resolver.query(parsed, COLUMNS, null, null, null)?.use(::rowOf)
            ReceivedFile(uri, told?.name ?: nameFrom(parsed), told?.size)
        }

    override suspend fun open(uri: String): FsResult<Source> {
        val signal = CancellationSignal()
        // On its own: the other app may take as long as it likes, as to download the file first.
        val opening = openings.async { reading(uri) { openStream(it, signal) } }
        return try {
            opening.await()
        } catch (e: CancellationException) {
            signal.cancel()
            openings.launch { closeLate(opening) }
            throw e
        }
    }

    private fun openStream(
        uri: Uri,
        signal: CancellationSignal,
    ): Source =
        LentSource.of(resolver.openAssetFileDescriptor(uri, "r", signal) ?: throw FileNotFoundException("no stream"))

    /** Closes a stream that came after nobody waited for it any more. */
    private suspend fun closeLate(opening: Deferred<FsResult<Source>>) {
        val opened = opening.await()
        try {
            if (opened is FsResult.Ok) opened.value.close()
        } catch (ignored: IOException) {
            return
        }
    }

    /** Runs [read] on a URI that may be read. A provider is another app's code. */
    private suspend fun <T> reading(
        uri: String,
        read: (Uri) -> T,
    ): FsResult<T> =
        withContext(ioDispatcher) {
            val parsed = uri.toUri()
            if (!isOfAnotherApp(parsed)) return@withContext FsResult.Err(FsError.Unsupported)
            @Suppress("TooGenericExceptionCaught", "SwallowedException") // A provider can throw anything.
            try {
                FsResult.Ok(read(parsed))
            } catch (e: CancellationException) {
                throw e
            } catch (e: SecurityException) {
                FsResult.Err(FsError.NotLent)
            } catch (e: FileNotFoundException) {
                FsResult.Err(FsError.NotLent)
            } catch (e: IOException) {
                FsResult.Err(fsErrorOf(e))
            } catch (e: RuntimeException) {
                FsResult.Err(FsError.Io(e.message))
            }
        }

    private fun isOfAnotherApp(uri: Uri): Boolean {
        // "10@media" is the provider of another user of the device.
        val authority = uri.authority?.substringAfterLast('@')
        if (uri.scheme != ContentResolver.SCHEME_CONTENT || authority.isNullOrEmpty()) return false
        return context.packageManager.resolveContentProvider(authority, 0)?.packageName != context.packageName
    }

    private class Row(
        val name: String?,
        val size: Long?,
    )

    private fun rowOf(cursor: Cursor): Row? {
        if (!cursor.moveToFirst()) return null
        val name = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        val size = cursor.getColumnIndex(OpenableColumns.SIZE)
        return Row(
            name = if (name >= 0) cursor.getString(name)?.takeIf { it.isNotBlank() } else null,
            // Some apps say 0 or -1 for a size they do not know.
            size = if (size >= 0 && !cursor.isNull(size)) cursor.getLong(size).takeIf { it > 0 } else null,
        )
    }

    /** The end of the URI, with the ending its type calls for when it has none. */
    private fun nameFrom(uri: Uri): String {
        val name = uri.lastPathSegment.orEmpty().substringAfterLast('/')
        val ending = MimeTypeMap.getSingleton().getExtensionFromMimeType(resolver.getType(uri))
        return if ('.' in name || ending == null) name else "$name.$ending"
    }

    private companion object {
        val COLUMNS = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
    }
}
