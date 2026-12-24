package io.github.ctorres345.hemisphere.core.designsystem

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.accessibility.AccessibilityManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult.ActionPerformed
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Shows [hostState]'s snackbars in the prototype's `.snack` style: the theme's text and canvas colors
 * swapped, flat, across the screen's width. Put it in a `Scaffold`'s `snackbarHost` slot, which keeps it
 * above the bottom bar. TalkBack reads each message as it shows.
 */
@Composable
fun HemisphereSnackbarHost(
    hostState: SnackbarHostState,
    modifier: Modifier = Modifier,
) {
    SnackbarHost(hostState = hostState, modifier = modifier) { data ->
        val action = data.visuals.actionLabel?.let { SnackbarAction(it, data::performAction) }
        HemisphereSnackbar(data.visuals.message, action = action)
    }
}

/** The button on a snackbar, such as Undo. */
class SnackbarAction(
    val label: String,
    val onClick: () -> Unit,
)

/**
 * Shows [text], with [action] if any, in place of the message showing. One with an action shows for longer, so
 * that it can be reached, and with TalkBack on until it is used or replaced. [onGone] runs when it is done. When
 * the user leaves the screen before that it runs too, so that a message never shows again on return, but not for one
 * with an action, and not when the activity of [context] is only made again: a rotation must not take a message away.
 */
suspend fun SnackbarHostState.showOnce(
    context: Context,
    text: String,
    action: SnackbarAction? = null,
    onGone: () -> Unit,
) {
    val duration =
        when {
            action == null -> SnackbarDuration.Short
            context.exploresByTouch() -> SnackbarDuration.Indefinite
            else -> SnackbarDuration.Long
        }
    var done = false
    try {
        val result = showSnackbar(text, action?.label, duration = duration)
        done = true
        if (result == ActionPerformed) action?.onClick?.invoke()
    } finally {
        if (done || (action == null && !context.isTurning())) onGone()
    }
}

/** Whether TalkBack or a like service is on, whose user needs time to find a snackbar's button. */
private fun Context.exploresByTouch(): Boolean =
    getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true

/** Whether Android is replacing the activity with a new one for a new configuration, such as a rotation. */
private tailrec fun Context.isTurning(): Boolean =
    when (this) {
        is Activity -> isChangingConfigurations
        is ContextWrapper -> baseContext.isTurning()
        else -> false
    }

/** One snackbar. `internal` for its goldens: [HemisphereSnackbarHost] fades it in and out. */
@Composable
internal fun HemisphereSnackbar(
    message: String,
    modifier: Modifier = Modifier,
    action: SnackbarAction? = null,
) {
    val colors = HemisphereTheme.colors
    Surface(
        modifier =
            modifier
                .fillMaxWidth()
                .padding(start = HemisphereSpacing.s, end = HemisphereSpacing.s, bottom = HemisphereSpacing.s),
        shape = HemisphereShapes.row,
        color = colors.textPrimary,
        contentColor = colors.surfaceCanvas,
    ) {
        Row(
            modifier =
                Modifier
                    .heightIn(min = HemisphereSizes.snackbar)
                    .padding(start = HemisphereSpacing.l, end = HemisphereSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(HemisphereSpacing.s),
        ) {
            Text(
                text = message,
                style = HemisphereTheme.typography.body,
                modifier =
                    Modifier
                        .weight(1f)
                        .padding(vertical = HemisphereSpacing.s)
                        .padding(end = if (action == null) HemisphereSpacing.m else 0.dp),
            )
            if (action != null) ActionButton(action)
        }
    }
}

@Composable
private fun ActionButton(action: SnackbarAction) {
    val color = HemisphereTheme.colors.surfaceCanvas
    // Material would reserve 48dp around the 40dp button; touch reaches 48dp anyway.
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
        TextButton(
            onClick = action.onClick,
            shape = HemisphereShapes.row,
            colors = ButtonDefaults.textButtonColors(contentColor = color),
            contentPadding = PaddingValues(horizontal = HemisphereSpacing.l),
            modifier = Modifier.focusRing(color = color).heightIn(min = HemisphereSizes.button),
        ) { Text(action.label, textDecoration = TextDecoration.Underline) }
    }
}
