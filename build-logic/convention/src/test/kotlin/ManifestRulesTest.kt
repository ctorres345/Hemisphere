import org.junit.Assert.assertEquals
import org.junit.Test

class ManifestRulesTest {
    private fun others(vararg names: String): List<String> =
        ManifestRules.otherPermissions(
            names.joinToString("", "<manifest>", "</manifest>") {
                "<uses-permission\n        android:name=\"$it\"\n        android:maxSdkVersion=\"29\" />"
            },
        )

    @Test
    fun `takes the permissions we chose`() {
        assertEquals(emptyList<String>(), others(*ManifestRules.ALLOWED.toTypedArray()))
        assertEquals(emptyList<String>(), others("io.github.app.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"))
    }

    @Test
    fun `finds one that is not in the list`() {
        val more = listOf("android.permission.CHANGE_NETWORK_STATE", "android.permission.RECEIVE_BOOT_COMPLETED")
        assertEquals(more, others("android.permission.INTERNET", *more.toTypedArray()))
    }

    @Test
    fun `finds one that is asked for from an API level on`() {
        val manifest = """<uses-permission-sdk-23 android:name="android.permission.CAMERA" />"""
        assertEquals(listOf("android.permission.CAMERA"), ManifestRules.otherPermissions(manifest))
    }
}
