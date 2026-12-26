package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.fs.FsErrorException
import io.github.ctorres345.hemisphere.core.fs.SeekableSource
import io.github.ctorres345.hemisphere.core.model.ArchivePassword
import io.github.ctorres345.hemisphere.core.model.FsError
import net.lingala.zip4j.exception.ZipException
import net.lingala.zip4j.io.inputstream.ZipInputStream
import net.lingala.zip4j.model.FileHeader
import net.lingala.zip4j.model.enums.EncryptionMethod
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import java.io.ByteArrayInputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream

/**
 * The bytes of [file], a file of the zip [source] that is locked the old way (ZipCrypto) or with AES. zip4j reads it
 * from its own header on; the sizes are those of the zip's list, as a zip that was streamed has them only there.
 * `PasswordNeeded` when [password] is seen to be wrong at once.
 */
internal fun unlocked(
    file: ZipArchiveEntry,
    source: SeekableSource,
    password: ArchivePassword,
): InputStream {
    if (file.generalPurposeBit.usesStrongEncryption()) throw FsErrorException(FsError.Unsupported)
    val listed =
        FileHeader().apply {
            isEncrypted = true
            encryptionMethod = EncryptionMethod.ZIP_STANDARD
            crc = file.crc
            compressedSize = file.compressedSize
            uncompressedSize = file.size
        }
    val locked = LockedBytes(PartStream(source, file.localHeaderOffset, source.size()))
    val zip = ZipInputStream(locked.buffered(), password.text.toCharArray())
    // Without a file there it is as one that ends too soon.
    val isThere = locked.orItsFailure { zip.starts(listed) }
    return if (isThere) UnlockedBytes(zip, locked) else ByteArrayInputStream(ByteArray(0))
}

private fun ZipInputStream.starts(listed: FileHeader): Boolean =
    try {
        getNextEntry(listed, false) != null
    } catch (e: ZipException) {
        throw e.asKnown()
    }

/** What zip4j reads. It keeps the [failure] of the storage: zip4j calls any a wrong password, and drops the reason. */
private class LockedBytes(
    bytes: InputStream,
) : FilterInputStream(bytes) {
    private var failure: IOException? = null

    override fun read(
        bytes: ByteArray,
        offset: Int,
        length: Int,
    ): Int =
        try {
            super.read(bytes, offset, length)
        } catch (e: IOException) {
            failure = e
            throw e
        }

    /** Runs [block], which has zip4j read this. */
    inline fun <T> orItsFailure(block: () -> T): T =
        try {
            block()
        } catch (e: IOException) {
            throw failure ?: e
        }
}

private class UnlockedBytes(
    zip: ZipInputStream,
    private val locked: LockedBytes,
) : FilterInputStream(zip) {
    override fun read(): Int = locked.orItsFailure { super.read() }

    override fun read(
        bytes: ByteArray,
        offset: Int,
        length: Int,
    ): Int = locked.orItsFailure { super.read(bytes, offset, length) }
}

private fun ZipException.asKnown(): IOException =
    when (type) {
        ZipException.Type.WRONG_PASSWORD -> FsErrorException(FsError.PasswordNeeded)
        ZipException.Type.UNSUPPORTED_ENCRYPTION -> FsErrorException(FsError.Unsupported)
        ZipException.Type.UNKNOWN_COMPRESSION_METHOD -> FsErrorException(FsError.Unsupported)
        else -> this
    }
