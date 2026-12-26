package io.github.ctorres345.hemisphere.core.model

/**
 * A file that another app sent. [uri] says where to read it: only `core:fs` looks into it. [name] is what the other
 * app calls it, not checked in any way and blank when it does not say. [size] is null when it does not say either.
 */
data class ReceivedFile(
    val uri: String,
    val name: String,
    val size: Long? = null,
)
