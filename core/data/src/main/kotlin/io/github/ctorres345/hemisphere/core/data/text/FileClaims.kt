package io.github.ctorres345.hemisphere.core.data.text

import io.github.ctorres345.hemisphere.core.model.FsPath

/** Keeps a file from being used by two at once. `core:jobs` implements it, as it knows what its jobs use. */
interface FileClaims {
    /**
     * Runs [block] while no job may use [path], a folder that holds it, or anything in it. Null, and [block] does not
     * run, when a job that is not finished does.
     */
    suspend fun <T : Any> claim(
        path: FsPath,
        block: suspend () -> T,
    ): T?
}
