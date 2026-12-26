package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.model.ArchivePassword
import io.github.ctorres345.hemisphere.core.model.EntryKey
import io.github.ctorres345.hemisphere.core.model.FsPath
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The passwords that opened an archive, by its path. Only in memory: when the app is closed they are gone, and are
 * asked for again.
 */
@Singleton
class ArchivePasswords
    @Inject
    constructor() {
        private val known = ConcurrentHashMap<EntryKey, ArchivePassword>()

        internal fun of(archive: FsPath): ArchivePassword? = known[archive.key]

        internal fun remember(
            archive: FsPath,
            password: ArchivePassword,
        ) {
            known[archive.key] = password
        }

        /** Another archive took the place of the one that [password] opened. */
        internal fun forget(
            archive: FsPath,
            password: ArchivePassword,
        ) {
            known.remove(archive.key, password)
        }
    }
