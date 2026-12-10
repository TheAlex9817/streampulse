package com.iptvplayer.core.common

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper

/** The Activity behind a Compose LocalContext, unwrapping any context wrapper. */
fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return current as? Activity
}
