package io.github.ctorres345.hemisphere.feature.browser

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import io.github.ctorres345.hemisphere.core.designsystem.FileTypeColors
import io.github.ctorres345.hemisphere.core.designsystem.FileTypePalette
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereShapes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.InputMode
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.model.FileType

/**
 * A row's icon for its [type], a solid shape in that type's color, or the file's [preview] as a square. It keeps its
 * color in the inactive pane. TalkBack does not read it: the name and the row label say the type (design-system §14).
 */
@Composable
internal fun EntryIcon(
    type: FileType,
    modifier: Modifier = Modifier,
    preview: ImageBitmap? = null,
) {
    val gamepad = LocalInputMode.current == InputMode.Gamepad
    val slot = modifier.size(if (gamepad) HemisphereSizes.fileTileGamepad else HemisphereSizes.fileTile)
    if (preview == null) {
        Box(slot, contentAlignment = Alignment.Center) {
            TypeIcon(type, if (gamepad) HemisphereSizes.fileIconGamepad else HemisphereSizes.fileIcon)
        }
    } else {
        // An APK's icon can be see-through, so it needs the tile's color behind it.
        TypeTile(type, preview = preview, modifier = slot)
    }
}

/** A grid's square: the file's [preview], or its type's icon, on a pale tile of the type's color. */
@Composable
internal fun TypeTile(
    type: FileType,
    preview: ImageBitmap?,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier =
            modifier.background(
                HemisphereTheme.colors.fileTypes
                    .of(type)
                    .tile,
                HemisphereShapes.tile,
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (preview == null) {
            TypeIcon(type, HemisphereSizes.gridIcon)
        } else {
            Image(
                bitmap = preview,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().clip(HemisphereShapes.tile),
            )
        }
    }
}

@Composable
private fun TypeIcon(
    type: FileType,
    size: Dp,
) {
    Icon(
        painter = painterResource(type.icon()),
        contentDescription = null,
        tint =
            HemisphereTheme.colors.fileTypes
                .of(type)
                .icon,
        modifier = Modifier.size(size),
    )
}

private fun FileTypePalette.of(type: FileType): FileTypeColors =
    when (type) {
        FileType.Folder -> folder
        FileType.Image -> image
        FileType.Video -> video
        FileType.Audio -> audio
        FileType.Archive -> archive
        FileType.Apk -> apk
        FileType.Rom -> rom
        FileType.Document -> document
        FileType.Code -> code
        FileType.Other -> other
    }

@DrawableRes
private fun FileType.icon(): Int =
    when (this) {
        FileType.Folder -> R.drawable.ic_file_folder
        FileType.Image -> R.drawable.ic_file_image
        FileType.Video -> R.drawable.ic_file_video
        FileType.Audio -> R.drawable.ic_file_audio
        FileType.Archive -> R.drawable.ic_file_archive
        FileType.Apk -> R.drawable.ic_file_apk
        FileType.Rom -> R.drawable.ic_file_rom
        FileType.Document -> R.drawable.ic_file_document
        FileType.Code -> R.drawable.ic_file_code
        FileType.Other -> R.drawable.ic_file_other
    }
