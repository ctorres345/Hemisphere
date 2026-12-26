package io.github.ctorres345.hemisphere.core.archive

import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset

/** A name from an archive that does not say how it wrote it: UTF-8 when it is valid, else the old DOS letters. */
internal fun dosOrUtf8(name: ByteArray): String =
    try {
        name.decodeToString(throwOnInvalidSequence = true)
    } catch (
        @Suppress("SwallowedException") e: CharacterCodingException, // it is not UTF-8
    ) {
        String(name, DOS_LETTERS)
    }

private val DOS_LETTERS: Charset =
    if (Charset.isSupported("IBM437")) Charset.forName("IBM437") else Charsets.ISO_8859_1
