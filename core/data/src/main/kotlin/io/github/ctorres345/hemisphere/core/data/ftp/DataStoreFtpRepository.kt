package io.github.ctorres345.hemisphere.core.data.ftp

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import io.github.ctorres345.hemisphere.core.data.dataOrDefaults
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.FtpSettings
import io.github.ctorres345.hemisphere.core.model.decodeFsPath
import io.github.ctorres345.hemisphere.core.model.encode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.security.SecureRandom

/** Both of the FTP server's stores over one file, `ftp`. The password is in it only as [cipher] writes it. */
internal class DataStoreFtpRepository(
    private val store: DataStore<Preferences>,
    private val cipher: PasswordCipher,
    private val random: SecureRandom = SecureRandom(),
) : FtpSettingsRepository,
    UploadJournal {
    override val settings: Flow<FtpSettings> =
        store
            .dataOrDefaults()
            .map { saved ->
                FtpSettings(
                    folder = saved[FOLDER]?.let(::pathOrNull),
                    allowsChanges = saved[ALLOWS_CHANGES] ?: false,
                    port = saved[PORT]?.takeIf { it in FtpSettings.PORTS } ?: FtpSettings.DEFAULT_PORT,
                )
            }.distinctUntilChanged()

    override suspend fun setFolder(folder: FsPath) {
        store.edit { it[FOLDER] = folder.encode() }
    }

    override suspend fun setAllowsChanges(allows: Boolean) {
        store.edit { it[ALLOWS_CHANGES] = allows }
    }

    override suspend fun setPort(port: Int) {
        require(port in FtpSettings.PORTS) { "not a port an app may open: $port" }
        store.edit { it[PORT] = port }
    }

    override suspend fun password(): String {
        var password = ""
        store.edit { saved ->
            password = saved[PASSWORD]?.let(cipher::decrypt) ?: randomPassword().also {
                saved[PASSWORD] = cipher.encrypt(it)
            }
        }
        return password
    }

    override suspend fun newPassword(): String {
        val password = randomPassword()
        store.edit { it[PASSWORD] = cipher.encrypt(password) }
        return password
    }

    private fun randomPassword(): String =
        String(CharArray(PASSWORD_LENGTH) { ALPHABET[random.nextInt(ALPHABET.length)] })

    override suspend fun pending(): Set<PendingUpload> =
        store.data
            .first()[UPLOADS]
            .orEmpty()
            .mapNotNullTo(mutableSetOf(), ::uploadOrNull)

    override suspend fun add(upload: PendingUpload) {
        store.edit { it[UPLOADS] = it[UPLOADS].orEmpty() + upload.saved() }
    }

    override suspend fun remove(upload: PendingUpload) {
        store.edit { it[UPLOADS] = it[UPLOADS].orEmpty() - upload.saved() }
    }

    private companion object {
        val FOLDER = stringPreferencesKey("folder")
        val ALLOWS_CHANGES = booleanPreferencesKey("allows_changes")
        val PORT = intPreferencesKey("port")
        val PASSWORD = stringPreferencesKey("password")
        val UPLOADS = stringSetPreferencesKey("uploads")

        /** 59 bits. Short enough to type on a computer, with no characters that look alike (0 and o, 1, i and l). */
        const val PASSWORD_LENGTH = 12
        const val ALPHABET = "23456789abcdefghjkmnpqrstuvwxyz"

        /** No file name holds a NUL. */
        const val SEPARATOR = '\u0000'

        fun pathOrNull(text: String): FsPath? = (decodeFsPath(text) as? FsResult.Ok)?.value

        fun PendingUpload.saved(): String = temp.encode() + SEPARATOR + target.encode()

        fun uploadOrNull(text: String): PendingUpload? {
            val temp = pathOrNull(text.substringBefore(SEPARATOR))
            val target = pathOrNull(text.substringAfter(SEPARATOR))
            return if (temp == null || target == null) null else PendingUpload(temp, target)
        }
    }
}
