package io.github.ctorres345.hemisphere.feature.jobs

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.ZeroCornerSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereShapes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.reportsInput

/**
 * The window of the queue sheet and the conflict sheet: a bottom sheet on a phone, a centered dialog on a
 * handheld (prototype `.sheet`). Both are windows of their own, so they trap focus, close on Back, and hand
 * focus back to the chip. [content] puts the modifier it gets on its root.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun JobSheet(
    onClose: () -> Unit,
    content: @Composable (Modifier) -> Unit,
) {
    val window = LocalWindowInfo.current.containerSize
    val (width, height) = with(LocalDensity.current) { window.width.toDp() to window.height.toDp() }
    val colors = HemisphereTheme.colors
    if (width >= HemisphereSizes.dualMinWidth) {
        Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(
                shape = HemisphereShapes.sheet,
                color = colors.surfaceOverlay,
                contentColor = colors.textPrimary,
                modifier =
                    Modifier
                        .width(HemisphereSizes.sheetWidth)
                        .heightIn(max = height * MAX_SHARE_OF_WINDOW)
                        .reportsInput(),
            ) {
                content(Modifier.padding(top = HemisphereSpacing.l))
            }
        }
    } else {
        ModalBottomSheet(
            onDismissRequest = onClose,
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            shape = HemisphereShapes.sheet.copy(bottomStart = ZeroCornerSize, bottomEnd = ZeroCornerSize),
            containerColor = colors.surfaceOverlay,
            contentColor = colors.textPrimary,
            dragHandle = { Grab() },
        ) {
            content(Modifier.heightIn(max = height * MAX_SHARE_OF_WINDOW).reportsInput())
        }
    }
}

/** The handle on top of a phone's sheet (prototype `.grab`). */
@Composable
internal fun Grab() {
    Box(
        Modifier
            .padding(vertical = HemisphereSpacing.s)
            .width(HemisphereSizes.sheetGrabWidth)
            .height(HemisphereSizes.sheetGrab)
            .background(HemisphereTheme.colors.borderStrong, CircleShape),
    )
}

private const val MAX_SHARE_OF_WINDOW = 0.85f
