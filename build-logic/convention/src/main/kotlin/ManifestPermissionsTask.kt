import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

abstract class ManifestPermissionsTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val mergedManifest: RegularFileProperty

    @get:OutputFile
    abstract val marker: RegularFileProperty

    @TaskAction
    fun check() {
        val others = ManifestRules.otherPermissions(mergedManifest.get().asFile.readText())
        if (others.isNotEmpty()) {
            throw GradleException(
                "The merged manifest requests ${others.joinToString()}, which is not in the list of ADR 0008 and 0010 " +
                    "(ManifestRules.ALLOWED). When a library adds it (build/intermediates/.../manifest-merger report), " +
                    "remove the library or strip it with tools:node=\"remove\". A permission the app needs changes what " +
                    "we promise the user: it needs an ADR and the README, then the list.",
            )
        }
        marker.get().asFile.writeText("Only the permissions we chose.\n")
    }
}

internal object ManifestRules {
    /** Every permission the app may ask for. `INTERNET` is there for the FTP server alone (ADR 0010). */
    val ALLOWED =
        setOf(
            // Files (ADR 0002).
            "android.permission.MANAGE_EXTERNAL_STORAGE",
            "android.permission.READ_EXTERNAL_STORAGE",
            "android.permission.WRITE_EXTERNAL_STORAGE",
            "android.permission.REQUEST_INSTALL_PACKAGES",
            // Long jobs (ADR 0005).
            "android.permission.FOREGROUND_SERVICE",
            "android.permission.FOREGROUND_SERVICE_DATA_SYNC",
            "android.permission.POST_NOTIFICATIONS",
            "android.permission.WAKE_LOCK",
            // The FTP server (ADR 0010).
            "android.permission.INTERNET",
            "android.permission.ACCESS_NETWORK_STATE",
            "android.permission.ACCESS_LOCAL_NETWORK",
            "android.permission.FOREGROUND_SERVICE_SPECIAL_USE",
        )

    /** androidx.core adds it under the app's own name; no other app can hold it. */
    private const val OWN = ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"

    private val requested = Regex("""<uses-permission[^>]*?android:name\s*=\s*"([^"]+)"""")

    /** The permissions [manifest] asks for that are not [ALLOWED]. */
    fun otherPermissions(manifest: String): List<String> =
        requested
            .findAll(manifest)
            .map { it.groupValues[1] }
            .filterNot { it in ALLOWED || it.endsWith(OWN) }
            .toList()
}
