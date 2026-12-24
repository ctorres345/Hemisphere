import org.junit.Assert.assertEquals
import org.junit.Test

class LicenseRulesTest {
    private fun listing(
        vararg libraries: String,
        text: String = "Apache text",
    ): String {
        val items = libraries.joinToString { """{"uniqueId":"${it.substringBeforeLast(':')}","artifactVersion":"${it.substringAfterLast(':')}"}""" }
        return """{"libraries":[$items],"licenses":{"Apache-2.0":{"content":"$text"}}}"""
    }

    @Test
    fun `a complete list has no problems`() {
        assertEquals(emptyList<String>(), LicenseRules.problems(mapOf("g:a:1.0" to "g:a"), listing("g:a:1.0")))
    }

    @Test
    fun `a shipped library that is not listed is a problem`() {
        val shipped = mapOf("g:a:1.0" to "g:a", "g:b:2.0" to "g:b")
        assertEquals(listOf("g:b:2.0 ships but is not listed."), LicenseRules.problems(shipped, listing("g:a:1.0")))
    }

    @Test
    fun `a library listed with another version is a problem`() {
        assertEquals(listOf("g:a:1.1 ships but is not listed."), LicenseRules.problems(mapOf("g:a:1.1" to "g:a"), listing("g:a:1.0")))
    }

    @Test
    fun `a platform module may be listed as the library it is published as`() {
        assertEquals(emptyList<String>(), LicenseRules.problems(mapOf("g:a-jvm:1.0" to "g:a"), listing("g:a:1.0")))
    }

    @Test
    fun `a local file is a problem`() {
        assertEquals(listOf("local.jar ships but is not listed."), LicenseRules.problems(mapOf("local.jar" to "local.jar"), listing("g:a:1.0")))
    }

    @Test
    fun `a license without a text is a problem`() {
        assertEquals(
            listOf("Apache-2.0 has no text. Add config/aboutlibraries/licenses/Apache-2.0.json."),
            LicenseRules.problems(mapOf("g:a:1.0" to "g:a"), listing("g:a:1.0", text = "")),
        )
    }

    @Test
    fun `comparing nothing is a problem`() {
        assertEquals(1, LicenseRules.problems(emptyMap(), listing("g:a:1.0")).size)
    }
}
