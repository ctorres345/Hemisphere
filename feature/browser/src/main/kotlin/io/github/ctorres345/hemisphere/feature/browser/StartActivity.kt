package io.github.ctorres345.hemisphere.feature.browser

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent

internal tailrec fun Context.findActivity(): Activity? =
    when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

/** Starts [intent]'s activity; false when no app has one. */
internal fun Context.tryStart(intent: Intent): Boolean =
    try {
        // From an activity the page joins our task, so Back returns here; only a bare context needs a new task.
        startActivity(if (findActivity() == null) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) else intent)
        true
    } catch (
        @Suppress("SwallowedException") e: ActivityNotFoundException,
    ) {
        false
    }
