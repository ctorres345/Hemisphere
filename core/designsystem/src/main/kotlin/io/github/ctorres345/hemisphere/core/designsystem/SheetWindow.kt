package io.github.ctorres345.hemisphere.core.designsystem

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
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * The window of a sheet: a bottom sheet on a phone, a centered dialog on a handheld (prototype `.sheet`). Both are
 * windows of their own, so they trap focus, close on Back, and hand focus back to what opened them. [content] puts the
 * modifier it gets on its root.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SheetWindow(
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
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
                    modifier
                        .width(HemisphereSizes.sheetWidth)
                        .heightIn(max = height * MAX_SHARE_OF_WINDOW)
                        .reportsInput(),
            ) {
                content(Modifier.padding(top = HemisphereSpacing.l))
            }
        }
    } else {
        val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        var contentHeight by remember { mutableIntStateOf(0) }
        // A sheet that grows while it slides in stops too low, with its end off the screen: it goes on from there.
        LaunchedEffect(contentHeight) {
            val isClosing = sheet.isVisible && sheet.targetValue == SheetValue.Hidden
            if (contentHeight > 0 && !isClosing) sheet.expand()
        }
        ModalBottomSheet(
            onDismissRequest = onClose,
            modifier = modifier,
            sheetState = sheet,
            shape = HemisphereShapes.sheet.copy(bottomStart = ZeroCornerSize, bottomEnd = ZeroCornerSize),
            containerColor = colors.surfaceOverlay,
            contentColor = colors.textPrimary,
            dragHandle = { SheetGrab() },
        ) {
            content(
                Modifier
                    .onSizeChanged { contentHeight = it.height }
                    .heightIn(max = height * MAX_SHARE_OF_WINDOW)
                    .reportsInput(),
            )
        }
    }
}

/** The handle on top of a phone's sheet (prototype `.grab`). */
@Composable
fun SheetGrab(modifier: Modifier = Modifier) {
    Box(
        modifier
            .padding(vertical = HemisphereSpacing.s)
            .width(HemisphereSizes.sheetGrabWidth)
            .height(HemisphereSizes.sheetGrab)
            .background(HemisphereTheme.colors.borderStrong, CircleShape),
    )
}

private const val MAX_SHARE_OF_WINDOW = 0.85f
