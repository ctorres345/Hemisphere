package io.github.ctorres345.hemisphere.core.fs

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.storage.StorageManager

/**
 * Asks for the root of the first removable volume (the emulator's virtual SD card) and keeps the
 * grant. [SafTestTree] starts it and answers the picker with UiAutomator.
 */
class GrantActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return
        val card = getSystemService(StorageManager::class.java).storageVolumes.firstOrNull { it.isRemovable }
        if (card == null) {
            finish()
            return
        }
        @Suppress("DEPRECATION") // startActivityForResult keeps this test activity free of androidx
        startActivityForResult(card.createOpenDocumentTreeIntent(), REQUEST)
    }

    @Deprecated("Activity result API of the framework")
    override fun onActivityResult(
        requestCode: Int,
        resultCode: Int,
        data: Intent?,
    ) {
        @Suppress("DEPRECATION") // the framework result callback that startActivityForResult answers
        super.onActivityResult(requestCode, resultCode, data)
        val uri: Uri? = data?.data
        if (resultCode == RESULT_OK && uri != null) {
            contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
        finish()
    }

    private companion object {
        const val REQUEST = 41
    }
}
