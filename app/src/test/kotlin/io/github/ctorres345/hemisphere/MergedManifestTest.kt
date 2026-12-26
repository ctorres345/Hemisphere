package io.github.ctorres345.hemisphere

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.FileInputStream
import java.io.FileNotFoundException
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Reads the app's merged manifests, as Android gets them: the storage permissions of ADR 0002, that it asks for no
 * permission but those we chose (ADR 0008 and 0010), the backup rules, the services and the `FileProvider`, including
 * anything a library merges in.
 */
class MergedManifestTest {
    private val android = "http://schemas.android.com/apk/res/android"

    private fun manifest(variant: String): Element {
        val path =
            checkNotNull(System.getProperty("hemisphere.mergedManifest.$variant")) {
                "The build did not pass the merged $variant manifest to the test."
            }
        val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
        val input =
            try {
                FileInputStream(path)
            } catch (e: FileNotFoundException) {
                throw AssertionError("The merged $variant manifest is missing: $path", e)
            }
        return input.use { factory.newDocumentBuilder().parse(it).documentElement }
    }

    private fun Element.permissions(): Map<String, Element> =
        (0 until getElementsByTagName("uses-permission").length)
            .map { getElementsByTagName("uses-permission").item(it) as Element }
            .associateBy { it.getAttributeNS(android, "name") }

    private fun Element.components(tag: String): Map<String, Element> =
        (0 until getElementsByTagName(tag).length)
            .map { getElementsByTagName(tag).item(it) as Element }
            .associateBy { it.getAttributeNS(android, "name").substringAfterLast('.') }

    private fun forEachVariant(check: (variant: String, manifest: Element) -> Unit) {
        listOf("debug", "release").forEach { check(it, manifest(it)) }
    }

    @Test
    fun `requests the storage permissions`() =
        forEachVariant { variant, manifest ->
            val permissions = manifest.permissions()
            listOf(
                "android.permission.MANAGE_EXTERNAL_STORAGE",
                "android.permission.READ_EXTERNAL_STORAGE",
                "android.permission.WRITE_EXTERNAL_STORAGE",
            ).forEach { assertTrue("$variant manifest lacks $it", it in permissions) }
        }

    @Test
    fun `write permission stops at Android 10`() =
        forEachVariant { variant, manifest ->
            val write = manifest.permissions().getValue("android.permission.WRITE_EXTERNAL_STORAGE")
            assertEquals("$variant maxSdkVersion", "29", write.getAttributeNS(android, "maxSdkVersion"))
        }

    @Test
    fun `keeps legacy external storage for Android 10`() =
        forEachVariant { variant, manifest ->
            val application = manifest.getElementsByTagName("application").item(0) as Element
            assertEquals(
                "$variant requestLegacyExternalStorage",
                "true",
                application.getAttributeNS(android, "requestLegacyExternalStorage"),
            )
        }

    @Test
    fun `backup follows the allowlist rules`() =
        forEachVariant { variant, manifest ->
            val application = manifest.getElementsByTagName("application").item(0) as Element
            mapOf(
                "allowBackup" to "true",
                "dataExtractionRules" to "@xml/data_extraction_rules",
                "fullBackupContent" to "@xml/full_backup_content",
                // An agent of its own would skip the rule files.
                "backupAgent" to "",
            ).forEach { (name, value) ->
                assertEquals("$variant $name", value, application.getAttributeNS(android, name))
            }
        }

    @Test
    fun `the job service is private and may run as dataSync`() =
        forEachVariant { variant, manifest ->
            listOf("FOREGROUND_SERVICE", "FOREGROUND_SERVICE_DATA_SYNC", "POST_NOTIFICATIONS", "WAKE_LOCK").forEach {
                assertTrue("$variant manifest lacks $it", "android.permission.$it" in manifest.permissions())
            }
            val service = manifest.components("service").getValue("JobService")
            assertEquals("dataSync", service.getAttributeNS(android, "foregroundServiceType"))
            assertEquals("false", service.getAttributeNS(android, "exported"))
            val receiver = manifest.components("receiver").getValue("JobActionReceiver")
            assertEquals("false", receiver.getAttributeNS(android, "exported"))
        }

    @Test
    fun `the debug receiver is in debug builds only, for the adb shell`() {
        val receiver = manifest("debug").components("receiver").getValue("DebugJobReceiver")
        assertEquals("android.permission.DUMP", receiver.getAttributeNS(android, "permission"))
        assertFalse("DebugJobReceiver" in manifest("release").components("receiver"))
    }

    @Test
    fun `the FileProvider is private and lends one file at a time`() =
        forEachVariant { variant, manifest ->
            val provider = manifest.components("provider").getValue("FileProvider")
            assertEquals("$variant exported", "false", provider.getAttributeNS(android, "exported"))
            assertEquals("$variant grants", "true", provider.getAttributeNS(android, "grantUriPermissions"))
            assertEquals(
                "$variant authority",
                "${manifest.getAttribute("package")}.files",
                provider.getAttributeNS(android, "authorities"),
            )
            val paths = provider.getElementsByTagName("meta-data").item(0) as Element
            assertEquals("@xml/share_paths", paths.getAttributeNS(android, "resource"))
        }

    @Test
    fun `may hand an app's file to Android's installer, and not install by itself`() =
        forEachVariant { variant, manifest ->
            val permissions = manifest.permissions()
            assertTrue(variant, "android.permission.REQUEST_INSTALL_PACKAGES" in permissions)
            assertFalse(variant, "android.permission.INSTALL_PACKAGES" in permissions)
        }

    @Test
    fun `asks to see the apps that can open a file, and no others`() =
        forEachVariant { variant, manifest ->
            val queries = manifest.getElementsByTagName("queries").item(0) as Element
            val action = queries.getElementsByTagName("action").item(0) as Element
            assertEquals("$variant query", "android.intent.action.VIEW", action.getAttributeNS(android, "name"))
            assertFalse(variant, "android.permission.QUERY_ALL_PACKAGES" in manifest.permissions())
        }

    @Test
    fun `has a version, which Settings shows`() =
        forEachVariant { variant, manifest ->
            assertTrue("$variant versionName", manifest.getAttributeNS(android, "versionName").isNotBlank())
            assertTrue("$variant versionCode", manifest.getAttributeNS(android, "versionCode").toInt() > 0)
        }

    @Test
    fun `requests these permissions and no others`() =
        forEachVariant { variant, manifest ->
            // androidx.core adds this one, which only the app itself can hold.
            val own = "${manifest.getAttribute("package")}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
            val files = listOf("MANAGE_EXTERNAL_STORAGE", "READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE")
            val jobs =
                listOf("FOREGROUND_SERVICE", "FOREGROUND_SERVICE_DATA_SYNC", "POST_NOTIFICATIONS", "WAKE_LOCK")
            // A new one here is a new promise to the user: change ADR 0010 and the README too.
            val ftp =
                listOf("INTERNET", "ACCESS_NETWORK_STATE", "ACCESS_LOCAL_NETWORK", "FOREGROUND_SERVICE_SPECIAL_USE")
            assertEquals(
                variant,
                (files + jobs + ftp + "REQUEST_INSTALL_PACKAGES").map { "android.permission.$it" }.toSet() + own,
                manifest.permissions().keys,
            )
        }

    @Test
    fun `the FTP service is private, and of the type that Android does not end after 6 hours`() =
        forEachVariant { variant, manifest ->
            val service = manifest.components("service").getValue("FtpService")
            assertEquals(variant, "specialUse", service.getAttributeNS(android, "foregroundServiceType"))
            assertEquals(variant, "false", service.getAttributeNS(android, "exported"))
            val property = service.getElementsByTagName("property").item(0) as Element
            assertEquals(
                "android.app.PROPERTY_SPECIAL_USE_FGS_SUBTYPE",
                property.getAttributeNS(android, "name"),
            )
        }

    @Test
    fun `nothing starts by itself when the device starts`() =
        forEachVariant { variant, manifest ->
            val actions = manifest.getElementsByTagName("action")
            val names = (0 until actions.length).map { (actions.item(it) as Element).getAttributeNS(android, "name") }
            assertFalse(variant, names.any { "BOOT_COMPLETED" in it })
        }
}
