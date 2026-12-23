package io.github.ctorres345.hemisphere.core.designsystem

import androidx.annotation.DrawableRes

/** The button of a [DangerDialog] that does what it asks about. */
class DangerAction(
    val label: String,
    @param:DrawableRes val icon: Int,
    val onClick: () -> Unit,
)
