package io.github.ctorres345.hemisphere

import android.content.res.XmlResourceParser
import androidx.datastore.preferences.preferencesDataStoreFile
import com.lemonappdev.konsist.api.Konsist
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.xmlpull.v1.XmlPullParser

/**
 * The backup allowlist of architecture §8, read the way each Android version picks it: settings may go to the
 * cloud, `user.db` only straight to another device, and nothing else leaves (ADR 0008).
 */
@RunWith(RobolectricTestRunner::class)
class BackupRulesTest {
    private data class Rule(
        val section: String,
        val tag: String,
        val domain: String?,
        val path: String?,
        val flags: String? = null,
    )

    private val app = RuntimeEnvironment.getApplication()

    private fun rules(resource: Int): Set<Rule> =
        app.resources.getXml(resource).use { xml ->
            buildSet {
                val open = ArrayDeque<String>()
                while (xml.next() != XmlPullParser.END_DOCUMENT) {
                    when (xml.eventType) {
                        XmlPullParser.START_TAG -> {
                            if (xml.name == "include" || xml.name == "exclude") add(xml.rule(open.last()))
                            open.addLast(xml.name)
                        }

                        XmlPullParser.END_TAG -> {
                            open.removeLast()
                        }
                    }
                }
            }
        }

    private fun XmlResourceParser.rule(section: String) =
        Rule(
            section = section,
            tag = name,
            domain = getAttributeValue(null, "domain"),
            path = getAttributeValue(null, "path"),
            flags = getAttributeValue(null, "requireFlags"),
        )

    private fun settings(section: String) = Rule(section, "include", "file", "datastore/settings.preferences_pb")

    private fun userDb(
        section: String,
        flags: String? = null,
    ) = listOf("user.db", "user.db-wal", "user.db-shm").map { Rule(section, "include", "database", it, flags) }

    @Test
    @Config(sdk = [34])
    fun `Android 12 and later send settings to the cloud, and the folder views only to another device`() {
        assertEquals(
            setOf(settings("cloud-backup"), settings("device-transfer")) + userDb("device-transfer"),
            rules(R.xml.data_extraction_rules),
        )
    }

    @Test
    @Config(sdk = [28, 30])
    fun `Android 9 to 11 send the folder views only to another device`() {
        assertEquals(
            setOf(settings("full-backup-content")) + userDb("full-backup-content", "deviceToDeviceTransfer"),
            rules(R.xml.full_backup_content),
        )
    }

    @Test
    @Config(sdk = [26, 27])
    fun `Android 8 backs up the settings only, because it cannot keep a file out of the cloud`() {
        assertEquals(setOf(settings("full-backup-content")), rules(R.xml.full_backup_content))
    }

    @Test
    @Config(sdk = [34])
    fun `the rules name the files the app really writes`() {
        val sources = Konsist.scopeFromProduction().files.map { it.text }

        fun names(pattern: String) = sources.flatMap { Regex(pattern).findAll(it) }.map { it.groupValues[1] }

        // A new store shows up here: decide in architecture §8 whether it is backed up.
        assertEquals(setOf("state.db", "user.db", "volumes.db"), names("FILE_NAME = \"([^\"]+\\.db)\"").toSet())
        // A crash report leaves the device only when the user shares it (ADR 0008).
        assertEquals(setOf("crash-report.txt"), names("FILE_NAME = \"([^\"]+\\.txt)\"").toSet())
        // HEM-152: the user's own text must not reach a backup, so both folders are ones that Android leaves out.
        assertEquals(setOf("text-drafts", "text-saves"), names("PrivateFiles\\(context, \"([^\"]+)\"\\)").toSet())
        assertEquals(1, sources.count { "context.noBackupFilesDir.resolve(folder)" in it })
        // `access` holds what the user chose about this install's access, so a reinstall asks again.
        // `ftp` holds a path, and a password whose key stays on the device.
        assertEquals(setOf("settings", "access", "ftp"), names("preferencesDataStoreFile\\(\"([^\"]+)\"\\)").toSet())
        assertEquals(
            settings("cloud-backup").path,
            app.preferencesDataStoreFile("settings").relativeTo(app.filesDir).path,
        )
    }
}
