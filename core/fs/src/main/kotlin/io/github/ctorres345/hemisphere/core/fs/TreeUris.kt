package io.github.ctorres345.hemisphere.core.fs

import java.net.URLDecoder

/** The authority of Android's own storage provider, whose document ids are `<volume>:<relative path>`. */
internal const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"

/**
 * A SAF tree URI split into its provider and the document id of the folder it grants. Plain Kotlin, so
 * the grant rules run in JVM tests; it reads the `content://<authority>/tree/<document id>` form that
 * `DocumentsContract.buildTreeDocumentUri` writes.
 */
internal data class TreeRef(
    val authority: String,
    val documentId: String,
) {
    /**
     * The volume part of a path-structured id (`primary` in `primary:Music`), or `null` when this is not
     * Android's storage provider, whose ids are the only ones with that form.
     */
    val storageVolume: String?
        get() =
            documentId.substringBefore(':', "").ifEmpty { null }.takeIf { authority == EXTERNAL_STORAGE_AUTHORITY }

    /** The path inside that volume (`Music` in `primary:Music`), empty at its root. */
    val storagePath: String get() = documentId.substringAfter(':', "")

    companion object {
        private val TREE = Regex("""^content://([^/]+)/tree/([^/]+)(?:/.*)?$""")

        fun parse(uri: String): TreeRef? =
            TREE.matchEntire(uri)?.let { match ->
                percentDecode(match.groupValues[2])?.let { TreeRef(match.groupValues[1], it) }
            }

        /** `Uri.decode` without Android: `%XX` as UTF-8 bytes, `+` kept as is. `null` for a broken escape. */
        private fun percentDecode(text: String): String? =
            runCatching { URLDecoder.decode(text.replace("+", "%2B"), Charsets.UTF_8.name()) }.getOrNull()
    }
}
