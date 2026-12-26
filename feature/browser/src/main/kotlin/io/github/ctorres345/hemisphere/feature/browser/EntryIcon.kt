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
 * A row's icon for its [type], in that type's color on a pale tile of it, or the file's [preview] on that tile. It
 * keeps its color in the inactive pane. TalkBack does not read it: the name and the row label say the type
 * (design-system §14).
 */
@Composable
internal fun EntryIcon(
    type: FileType,
    modifier: Modifier = Modifier,
    preview: ImageBitmap? = null,
) {
    val gamepad = LocalInputMode.current == InputMode.Gamepad
    TypeTile(
        type = type,
        iconSize = if (gamepad) HemisphereSizes.fileIconGamepad else HemisphereSizes.fileIcon,
        preview = preview,
        modifier = modifier.size(if (gamepad) HemisphereSizes.fileTileGamepad else HemisphereSizes.fileTile),
    )
}

/** As [EntryIcon], as large as [modifier] makes it. */
@Composable
internal fun TypeTile(
    type: FileType,
    iconSize: Dp,
    preview: ImageBitmap?,
    modifier: Modifier = Modifier,
) {
    val colors = HemisphereTheme.colors.fileTypes.of(type)
    Box(
        modifier = modifier.background(colors.tile, HemisphereShapes.tile),
        contentAlignment = Alignment.Center,
    ) {
        if (preview == null) {
            Icon(
                painter = painterResource(type.icon()),
                contentDescription = null,
                tint = colors.icon,
                modifier = Modifier.size(iconSize),
            )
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
        FileType.Folder -> R.drawable.ic_type_folder
        FileType.Image -> R.drawable.ic_type_image
        FileType.Video -> R.drawable.ic_type_video
        FileType.Audio -> R.drawable.ic_type_audio
        FileType.Archive -> R.drawable.ic_type_archive
        FileType.Apk -> R.drawable.ic_type_apk
        FileType.Rom -> R.drawable.ic_type_rom
        FileType.Document -> R.drawable.ic_type_document
        FileType.Code -> R.drawable.ic_type_code
        FileType.Other -> R.drawable.ic_type_other
    }
