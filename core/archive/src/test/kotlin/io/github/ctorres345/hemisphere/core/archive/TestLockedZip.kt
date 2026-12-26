package io.github.ctorres345.hemisphere.core.archive

import net.lingala.zip4j.io.outputstream.ZipOutputStream
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.AesVersion
import net.lingala.zip4j.model.enums.CompressionMethod
import net.lingala.zip4j.model.enums.EncryptionMethod
import java.io.ByteArrayOutputStream

internal const val PASSWORD = "secret"

/** The ways to lock a file in a zip. */
internal enum class ZipLock(
    val method: EncryptionMethod,
    val aes: AesVersion = AesVersion.TWO,
) {
    None(EncryptionMethod.NONE),
    Old(EncryptionMethod.ZIP_STANDARD),
    Aes(EncryptionMethod.AES),
    AesWithSum(EncryptionMethod.AES, AesVersion.ONE),
}

/** A zip with [files], each locked its own way with [password]. Its files' own headers have no sizes. */
internal fun lockedZipOf(
    files: List<Triple<String, ByteArray, ZipLock>>,
    packing: CompressionMethod = CompressionMethod.DEFLATE,
    password: String = PASSWORD,
): ByteArray =
    ByteArrayOutputStream()
        .also { out ->
            ZipOutputStream(out, password.toCharArray()).use { zip ->
                for ((name, bytes, lock) in files) {
                    zip.putNextEntry(
                        ZipParameters().apply {
                            fileNameInZip = name
                            compressionMethod = packing
                            isEncryptFiles = lock != ZipLock.None
                            encryptionMethod = lock.method
                            aesVersion = lock.aes
                            if (packing == CompressionMethod.STORE) entrySize = bytes.size.toLong()
                        },
                    )
                    // zip4j locks the bytes in the array it is given.
                    zip.write(bytes.clone())
                    zip.closeEntry()
                }
            }
        }.toByteArray()
