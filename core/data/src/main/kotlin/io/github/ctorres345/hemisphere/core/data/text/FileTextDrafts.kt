package io.github.ctorres345.hemisphere.core.data.text

import io.github.ctorres345.hemisphere.core.model.FileVersion
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.LineEnding
import io.github.ctorres345.hemisphere.core.model.TextDraft
import io.github.ctorres345.hemisphere.core.model.TextEncoding
import io.github.ctorres345.hemisphere.core.model.TextFormat
import io.github.ctorres345.hemisphere.core.model.encode
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.nio.ByteBuffer

/** One private file for each draft, named after the file's path so that the name says nothing. */
internal class FileTextDrafts(
    private val files: PrivateFiles,
    private val ioDispatcher: CoroutineDispatcher,
    private val clock: () -> Long = System::currentTimeMillis,
) : TextDraftRepository {
    override suspend fun get(path: FsPath): TextDraft? =
        withContext(ioDispatcher) { files.read(path.draftName())?.let(::decode) }

    override suspend fun save(
        path: FsPath,
        draft: TextDraft,
    ): Boolean =
        withContext(ioDispatcher) {
            // One the user never came back for does not stay for ever.
            files.deleteOlderThan(clock() - KEPT_MS)
            files.write(path.draftName(), encode(draft))
        }

    override suspend fun delete(path: FsPath) = withContext(ioDispatcher) { files.delete(path.draftName()) }

    private fun FsPath.draftName(): String =
        withoutRef()
            .key
            .encode()
            .encodeToByteArray()
            .sha256()

    /** The characters go as they are, two bytes each, so that nothing in the text can fail to be written. */
    private fun encode(draft: TextDraft): ByteArray {
        val header = ByteArrayOutputStream()
        DataOutputStream(header).apply {
            writeInt(FORMAT)
            writeUTF(draft.format.encoding.name)
            writeBoolean(draft.format.hasMark)
            writeUTF(draft.format.lineEnding.name)
            writeUTF(draft.version.sha256)
            flush()
        }
        val bytes = ByteBuffer.allocate(header.size() + draft.text.length * Char.SIZE_BYTES)
        bytes.put(header.toByteArray()).asCharBuffer().put(draft.text)
        return bytes.array()
    }

    @Suppress("SwallowedException") // A draft of another version of the app, or a broken one: as if there were none.
    private fun decode(bytes: ByteArray): TextDraft? =
        try {
            val stream = ByteArrayInputStream(bytes)
            val header = DataInputStream(stream)
            if (header.readInt() != FORMAT) {
                null
            } else {
                val format =
                    TextFormat(
                        encoding = TextEncoding.valueOf(header.readUTF()),
                        hasMark = header.readBoolean(),
                        lineEnding = LineEnding.valueOf(header.readUTF()),
                    )
                val version = FileVersion(header.readUTF())
                val start = bytes.size - stream.available()
                TextDraft(ByteBuffer.wrap(bytes, start, bytes.size - start).asCharBuffer().toString(), format, version)
            }
        } catch (e: IOException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }

    private companion object {
        const val FORMAT = 1
        const val KEPT_MS = 30L * 24 * 60 * 60 * 1000
    }
}
