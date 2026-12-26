import org.junit.Assert.assertEquals
import org.junit.Test

class NativeLibraryRulesTest {
    private val rar = listOf("libhemisphere-rar.so")
    private val all = listOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64").associateWith { rar }

    @Test
    fun `every shipped processor has the unpacker`() {
        assertEquals(emptyList<String>(), NativeLibraryRules.abisWithoutRar(all))
    }

    @Test
    fun `a processor without it is found`() {
        assertEquals(listOf("x86"), NativeLibraryRules.abisWithoutRar(all - "x86"))
        assertEquals(listOf("x86"), NativeLibraryRules.abisWithoutRar(all + ("x86" to listOf("libother.so"))))
    }

    @Test
    fun `a processor that only another library knows is found`() {
        assertEquals(listOf("riscv64"), NativeLibraryRules.abisWithoutRar(all + ("riscv64" to listOf("libother.so"))))
    }
}
