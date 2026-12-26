package io.github.ctorres345.hemisphere.feature.browser.preview

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import io.github.ctorres345.hemisphere.core.model.LocatedEntry
import io.github.ctorres345.hemisphere.core.platform.FilePreviews
import kotlinx.coroutines.delay
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/** Where rows get their previews from. Without it every row keeps its type's icon. */
@Suppress("ComposeCompositionLocalUsage") // One cache for the whole app, read only by the rows.
val LocalFilePreviews = staticCompositionLocalOf<FilePreviews?> { null }

/**
 * The preview of [file] at [size], for as long as its row is on screen: null until it is loaded, and when it has none.
 * A row that leaves the screen stops waiting for its own.
 */
@Composable
internal fun rememberPreview(
    file: LocatedEntry,
    size: Dp,
): ImageBitmap? {
    val previews = LocalFilePreviews.current ?: return null
    val sizePx = with(LocalDensity.current) { size.roundToPx() }
    var preview by remember(previews, file, sizePx) {
        mutableStateOf(previews.ready(file, sizePx)?.asImageBitmap())
    }
    LaunchedEffect(previews, file, sizePx) {
        if (preview == null) {
            delay(SHOWN_SETTLES)
            preview = previews.load(file, sizePx)?.asImageBitmap()
        }
    }
    return preview
}

/** How long a row must be on screen before its preview is read, so a fling reads none. */
private val SHOWN_SETTLES: Duration = 100.milliseconds
