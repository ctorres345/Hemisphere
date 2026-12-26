package io.github.ctorres345.hemisphere.feature.editor

import io.github.ctorres345.hemisphere.core.domain.text.ReadOnlyReason
import io.github.ctorres345.hemisphere.core.domain.text.TextFile
import io.github.ctorres345.hemisphere.core.domain.text.TextRows
import io.github.ctorres345.hemisphere.core.model.FileVersion
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.Settings
import io.github.ctorres345.hemisphere.core.model.TextFormat
import io.github.ctorres345.hemisphere.core.model.VolumeId

internal object EditorSamples {
    val path = FsPath.root(VolumeId("sd")).child("RetroArch").child("retroarch.cfg")
    val unread = EditorUiState(path, settings = Settings())

    /** What a user of an emulator edits. */
    val config =
        buildString {
            appendLine("# RetroArch settings")
            appendLine("video_driver = \"vulkan\"")
            appendLine("video_fullscreen = \"true\"")
            appendLine("video_smooth = \"false\"")
            appendLine("video_scale_integer = \"true\"")
            appendLine()
            appendLine("# Sound")
            appendLine("audio_enable = \"true\"")
            appendLine("audio_latency = \"64\"")
            appendLine()
            appendLine("# Folders")
            appendLine("savefile_directory = \"/storage/emulated/0/RetroArch/saves\"")
            appendLine("savestate_directory = \"/storage/emulated/0/RetroArch/states\"")
            repeat(30) { appendLine("input_player1_button_$it = \"nul\"") }
        }

    fun file(
        text: String,
        readOnly: ReadOnlyReason? = null,
        format: TextFormat = TextFormat(),
    ) = TextFile(text, format, FileVersion("1"), readOnly, if (readOnly == null) null else TextRows.of(text))

    fun opened(
        text: String = config,
        readOnly: ReadOnlyReason? = null,
        format: TextFormat = TextFormat(),
    ) = reduce(unread, EditorResult.Opened(file(text, readOnly, format), draft = null))
}
