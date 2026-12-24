package io.github.ctorres345.hemisphere.core.designsystem

import android.view.KeyEvent
import android.view.View
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyInputModifierNode
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.requireView
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.IntSize
import androidx.core.view.ViewCompat
import androidx.compose.ui.input.key.KeyEvent as ComposeKeyEvent

/**
 * Takes input from windows the Activity does not see: a menu, popup or dialog has its own window, so
 * its keys and touches skip the Activity's tracker. The app provides it as [LocalInputReporter].
 */
interface InputReporter {
    /**
     * A key reached the popup that holds [view]; the reporter classifies it as the Activity does. True when it
     * took the key, as it does with a gamepad's buttons: the popup must not see it then.
     */
    fun onKey(
        event: KeyEvent,
        view: View,
    ): Boolean

    /** The last finger was lifted from the popup: touch mode. Not before, as rows behind it change height then. */
    fun onPointer()
}

/**
 * The app's [InputReporter], or null (previews, tests): then nothing is reported. A local like
 * [LocalInputMode], since popups anywhere in the tree need it and it never changes.
 */
@Suppress("ComposeCompositionLocalUsage")
val LocalInputReporter = staticCompositionLocalOf<InputReporter?> { null }

/**
 * Reports this subtree's keys and touches to [LocalInputReporter], so last input wins inside a
 * popup window too (docs/design-system.md §3). Put it on the content of every menu, popup and dialog.
 */
fun Modifier.reportsInput(): Modifier = this then ReportsInputElement

private data object ReportsInputElement : ModifierNodeElement<ReportsInputNode>() {
    override fun create() = ReportsInputNode()

    override fun update(node: ReportsInputNode) = Unit

    override fun InspectorInfo.inspectableProperties() {
        name = "reportsInput"
    }
}

private class ReportsInputNode :
    Modifier.Node(),
    KeyInputModifierNode,
    PointerInputModifierNode,
    CompositionLocalConsumerModifierNode {
    /**
     * Compose passes a key along to the focused node only, and after a touch the popup has none: Android offers
     * the window's unhandled keys here, from Android 9 on. One that was reported before and not taken comes twice,
     * which changes nothing.
     */
    private val unhandled = ViewCompat.OnUnhandledKeyEventListenerCompat { _, event -> report(event) }

    override fun onAttach() = ViewCompat.addOnUnhandledKeyEventListener(requireView(), unhandled)

    override fun onDetach() = ViewCompat.removeOnUnhandledKeyEventListener(requireView(), unhandled)

    override fun onPreKeyEvent(event: ComposeKeyEvent): Boolean = report(event.nativeKeyEvent)

    private fun report(event: KeyEvent) = currentValueOf(LocalInputReporter)?.onKey(event, requireView()) == true

    override fun onKeyEvent(event: ComposeKeyEvent): Boolean = false

    override fun onPointerEvent(
        pointerEvent: PointerEvent,
        pass: PointerEventPass,
        bounds: IntSize,
    ) {
        val lifted = pointerEvent.type == PointerEventType.Release && pointerEvent.changes.none { it.pressed }
        if (pass == PointerEventPass.Initial && lifted) {
            currentValueOf(LocalInputReporter)?.onPointer()
        }
    }

    override fun onCancelPointerInput() = Unit
}
