import org.gradle.api.GradleException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class LicenseRulesTest {
    private fun listing(
        vararg libraries: String,
        text: String = "Apache text",
    ): String {
        val items = libraries.joinToString { """{"uniqueId":"${it.substringBeforeLast(':')}","artifactVersion":"${it.substringAfterLast(':')}"}""" }
        return """{"libraries":[$items],"licenses":{"Apache-2.0":{"content":"$text"}}}"""
    }

    private fun problems(
        shipped: Map<String, String>,
        listing: String,
    ) = LicenseRules.problems(shipped, vendored = emptyMap(), listing)

    @Test
    fun `a complete list has no problems`() {
        assertEquals(emptyList<String>(), problems(mapOf("g:a:1.0" to "g:a"), listing("g:a:1.0")))
    }

    @Test
    fun `a shipped library that is not listed is a problem`() {
        val shipped = mapOf("g:a:1.0" to "g:a", "g:b:2.0" to "g:b")
        assertEquals(listOf("g:b:2.0 ships but is not listed."), problems(shipped, listing("g:a:1.0")))
    }

    @Test
    fun `a library listed with another version is a problem`() {
        assertEquals(listOf("g:a:1.1 ships but is not listed."), problems(mapOf("g:a:1.1" to "g:a"), listing("g:a:1.0")))
    }

    @Test
    fun `a platform module may be listed as the library it is published as`() {
        assertEquals(emptyList<String>(), problems(mapOf("g:a-jvm:1.0" to "g:a"), listing("g:a:1.0")))
    }

    @Test
    fun `a local file is a problem`() {
        assertEquals(listOf("local.jar ships but is not listed."), problems(mapOf("local.jar" to "local.jar"), listing("g:a:1.0")))
    }

    @Test
    fun `a license without a text is a problem`() {
        assertEquals(
            listOf("Apache-2.0 has no text. Add config/aboutlibraries/licenses/Apache-2.0.json."),
            problems(mapOf("g:a:1.0" to "g:a"), listing("g:a:1.0", text = "")),
        )
    }

    @Test
    fun `the version of libarchive is the one in its header`() {
        val header = "#define\tARCHIVE_VERSION_NUMBER 3008012\n#define\tARCHIVE_VERSION_ONLY_STRING \"3.8.12\"\n"
        assertEquals("3.8.12", LicenseRules.libarchiveVersion(header))
        assertThrows(GradleException::class.java) { LicenseRules.libarchiveVersion("") }
    }

    @Test
    fun `native code from unRAR is a problem, and so is finding none`() {
        val sources = mapOf("rar.c" to "int a;", "unpack.c" to "/* Copyright Alexander Roshal */", "UnRAR.h" to "")
        assertEquals(
            listOf("UnRAR.h", "unpack.c").map { "$it is from unRAR, which the GPL does not allow (ADR 0004)." },
            LicenseRules.fromUnrar(sources),
        )
        assertEquals(1, LicenseRules.fromUnrar(emptyMap()).size)
    }

    @Test
    fun `vendored code that is not listed is a problem`() {
        assertEquals(
            listOf("g:v:2.0 ships but is not listed."),
            LicenseRules.problems(mapOf("g:a:1.0" to "g:a"), mapOf("g:v:2.0" to "g:v"), listing("g:a:1.0")),
        )
    }

    @Test
    fun `comparing nothing is a problem, also with vendored code`() {
        assertEquals(1, LicenseRules.problems(emptyMap(), mapOf("g:a:1.0" to "g:a"), listing("g:a:1.0")).size)
    }
}
