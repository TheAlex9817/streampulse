package com.iptvplayer.core.common

import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration

/** Tells apart televisions (Android TV / Google TV) from phones and tablets. */
object DeviceType {

    fun isTv(context: Context): Boolean {
        val pm = context.packageManager
        return pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK) ||
            context.resources.configuration.uiMode and Configuration.UI_MODE_TYPE_MASK ==
            Configuration.UI_MODE_TYPE_TELEVISION
    }
}
