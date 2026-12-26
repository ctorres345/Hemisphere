@file:Suppress("ForbiddenImport") // It reads the source tree, not the user's files.

package io.github.ctorres345.hemisphere.architecture

import com.lemonappdev.konsist.api.Konsist
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Android keeps one text for each name in the whole app: when two modules use the same name, both show the text of one.
 */
class ResourceNamesTest {
    private val root = File(Konsist.projectRootPath)
    private val name = Regex("""<(?:string|plurals|string-array) name="(\w+)"""")

    @Test
    fun `no two modules name a text the same`() {
        val modules =
            listOf(File(root, "app")) +
                listOf("core", "feature").flatMap { File(root, it).listFiles().orEmpty().toList() }
        val owners =
            modules.flatMap { module ->
                val texts = File(module, "src/main/res/values/strings.xml").takeIf { it.exists() }?.readText().orEmpty()
                name.findAll(texts).map { it.groupValues[1] to module.name }
            }
        assertTrue(owners.size > 100)
        val shared = owners.groupBy({ it.first }, { it.second }).filterValues { it.size > 1 }
        assertEquals(emptyMap<String, List<String>>(), shared)
    }
}
