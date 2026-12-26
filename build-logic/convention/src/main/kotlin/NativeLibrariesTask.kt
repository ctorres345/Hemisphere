import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

/** Fails when the APK would have no rar unpacker for one of the processors it runs on: opening a rar would crash there. */
abstract class NativeLibrariesTask : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val mergedLibraries: DirectoryProperty

    @get:OutputFile
    abstract val marker: RegularFileProperty

    @TaskAction
    fun check() {
        val files = mergedLibraries.get().asFileTree.files
        val missing = NativeLibraryRules.abisWithoutRar(files.groupBy({ it.parentFile.name }, { it.name }))
        if (missing.isNotEmpty()) {
            throw GradleException(
                "The APK has no ${NativeLibraryRules.RAR} for ${missing.joinToString()}. " +
                    "See abiFilters in core/archive/build.gradle.kts.",
            )
        }
        marker.get().asFile.writeText("Every processor has its rar unpacker.\n")
    }
}

internal object NativeLibraryRules {
    const val RAR = "libhemisphere-rar.so"

    /** What Android runs on. The NDK's defaults, without riscv64, which has no phones yet. */
    private val shippedAbis = setOf("arm64-v8a", "armeabi-v7a", "x86", "x86_64")

    /**
     * Those of the shipped ABIs, and of any other in [libraries] (the file names per ABI), that have no rar unpacker.
     * Android picks an ABI when any library has it, so one more from a dependency counts too.
     */
    fun abisWithoutRar(libraries: Map<String, List<String>>): List<String> =
        (shippedAbis + libraries.keys).filter { RAR !in libraries[it].orEmpty() }.sorted()
}
