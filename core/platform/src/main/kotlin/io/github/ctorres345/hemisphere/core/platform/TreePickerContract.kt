package io.github.ctorres345.hemisphere.core.platform

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import androidx.activity.result.contract.ActivityResultContract

/**
 * What to open the SAF tree picker on: any folder, or the root of the removable volume whose
 * file-system UUID is [volumeUuid] (architecture §3, "Volume-root grant").
 */
data class TreePickerInput(
    val volumeUuid: String? = null,
)

/**
 * The system tree picker as an Activity result. The app owns the launcher; the result is the picked
 * tree URI, or `null` when the user backed out.
 *
 * For a volume root: `StorageVolume.createOpenDocumentTreeIntent` on Android 10+, which opens the
 * picker on that volume, and `StorageVolume.createAccessIntent` on Android 8 and 9, which asks for the
 * whole volume in one dialog. A volume the system no longer lists, or a picker the device lacks,
 * falls back to the plain tree picker.
 */
class TreePickerContract : ActivityResultContract<TreePickerInput, Uri?>() {
    override fun createIntent(
        context: Context,
        input: TreePickerInput,
    ): Intent {
        val volume = input.volumeUuid?.let { uuid -> volumeFor(context, uuid) }
        val intent = volume?.let(::rootIntent) ?: Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
        return intent.addFlags(
            Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION,
        )
    }

    override fun parseResult(
        resultCode: Int,
        intent: Intent?,
    ): Uri? = if (resultCode == Activity.RESULT_OK) intent?.data else null

    private fun volumeFor(
        context: Context,
        uuid: String,
    ): StorageVolume? =
        context
            .getSystemService(StorageManager::class.java)
            ?.storageVolumes
            ?.firstOrNull { it.isRemovable && it.uuid.equals(uuid, ignoreCase = true) }

    @Suppress("DEPRECATION") // createAccessIntent is the volume-root ask on Android 8 and 9
    private fun rootIntent(volume: StorageVolume): Intent? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            volume.createOpenDocumentTreeIntent()
        } else {
            volume.createAccessIntent(null)
        }
}
