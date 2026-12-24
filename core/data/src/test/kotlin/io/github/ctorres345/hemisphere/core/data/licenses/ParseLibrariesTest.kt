package io.github.ctorres345.hemisphere.core.data.licenses

import io.github.ctorres345.hemisphere.core.model.License
import io.github.ctorres345.hemisphere.core.model.LicensedLibrary
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** On Robolectric, because AboutLibraries parses with Android's own JSON classes. */
@RunWith(RobolectricTestRunner::class)
// Robolectric needs Java 21 for API 35 and up; the build runs on JDK 17 (ADR 0003).
@Config(sdk = [34])
class ParseLibrariesTest {
    @Test
    fun `each library gets its name, version and license texts, sorted by name`() {
        val json =
            """
            {
              "libraries": [
                {"uniqueId": "g:zip", "artifactVersion": "2.0", "name": "Zip", "licenses": ["MIT", "Apache-2.0"]},
                {"uniqueId": "g:plain", "artifactVersion": "1.0", "name": "", "licenses": ["MIT"]}
              ],
              "licenses": {
                "MIT": {"name": "MIT License", "content": "MIT text"},
                "Apache-2.0": {"name": "Apache License 2.0", "content": "Apache text"}
              }
            }
            """.trimIndent()

        val mit = License("MIT License", "MIT text")
        assertEquals(
            listOf(
                LicensedLibrary("g:plain", "g:plain", "1.0", listOf(mit)),
                LicensedLibrary("g:zip", "Zip", "2.0", listOf(License("Apache License 2.0", "Apache text"), mit)),
            ),
            parseLibraries(json),
        )
    }
}
