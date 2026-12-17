package io.github.ctorres345.hemisphere.core.fs

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.storage.StorageManager
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertNotNull
import java.util.regex.Pattern

/**
 * A read and write grant on the `Documents` folder of the emulator's virtual SD card, kept across runs.
 * Not the card root: Android 11+ refuses the root of an SD card in the tree picker ("Can't use this
 * folder"), and a folder inside it serves the provider contract the same way. The first run opens the
 * picker on the card through [GrantActivity], opens `Documents` and accepts it with UiAutomator; later
 * runs find the persisted grant. Set-up steps: `core/fs/src/androidTest/README.md`.
 */
object SafTestTree {
    private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext

    /** The card's file-system UUID; fails the test with the set-up hint when there is no card. */
    fun cardUuid(): String {
        val uuid =
            context
                .getSystemService(StorageManager::class.java)
                .storageVolumes
                .firstOrNull { it.isRemovable }
                ?.uuid
        assertNotNull("No removable volume: make the virtual SD card first (core/fs/src/androidTest/README.md)", uuid)
        return uuid!!
    }

    /** The tree URI of the card's `Documents` folder. */
    fun cardRoot(): Uri = granted("${cardUuid()}:$FOLDER", FOLDER)

    /** The tree URI of the card's whole root, a volume-root grant. Android 8 to 10 only: 11+ refuses it. */
    fun cardVolumeRoot(): Uri = granted("${cardUuid()}:", folder = null)

    private fun granted(
        wanted: String,
        folder: String?,
    ): Uri {
        persisted(wanted)?.let { return it }
        grantWithPicker(folder)
        val granted = (0 until POLLS).firstNotNullOfOrNull { persisted(wanted) ?: null.also { Thread.sleep(POLL_MS) } }
        assertNotNull("The picker did not grant the SD card's ${folder ?: "root"}", granted)
        return granted!!
    }

    private fun persisted(documentId: String): Uri? =
        context.contentResolver.persistedUriPermissions
            .filter { it.isReadPermission && it.isWritePermission }
            .map { it.uri }
            .firstOrNull { TreeRef.parse(it.toString())?.documentId == documentId }

    private fun grantWithPicker(folder: String?) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val device = UiDevice.getInstance(instrumentation)
        context.startActivity(Intent(context, GrantActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        if (folder != null) {
            val row = device.wait(Until.findObject(By.text(folder)), WAIT_MS)
            assertNotNull("The tree picker did not show the card's $folder folder", row)
            row.click()
        }
        // On 11+ the button is disabled on the card root and turns on once the picker is inside a folder.
        val use = device.wait(Until.findObject(By.text(Pattern.compile("(?i)use this folder")).enabled(true)), WAIT_MS)
        assertNotNull("The tree picker did not show 'Use this folder'", use)
        use.click()
        val allow = device.wait(Until.findObject(By.text(Pattern.compile("(?i)allow"))), WAIT_MS)
        assertNotNull("The picker did not ask to allow access", allow)
        allow.click()
        device.wait(Until.gone(By.text(Pattern.compile("(?i)allow"))), WAIT_MS)
    }

    private const val FOLDER = "Documents"
    private const val WAIT_MS = 10_000L
    private const val POLLS = 25
    private const val POLL_MS = 200L
}
