package com.cray.childcare.child.service

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/**
 * Hides or shows the CRayChild launcher icon so the app can run as a stealth background daemon.
 */
object LauncherIconHelper {
    private const val ALIAS_CLASS = "com.cray.childcare.child.LauncherAlias"

    fun setIconHidden(context: Context, hidden: Boolean) {
        val pm = context.packageManager
        val alias = ComponentName(context.packageName, ALIAS_CLASS)
        val newState = if (hidden) {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        }
        if (pm.getComponentEnabledSetting(alias) != newState) {
            pm.setComponentEnabledSetting(alias, newState, PackageManager.DONT_KILL_APP)
        }
    }

    fun isIconHidden(context: Context): Boolean {
        val pm = context.packageManager
        val alias = ComponentName(context.packageName, ALIAS_CLASS)
        return pm.getComponentEnabledSetting(alias) == PackageManager.COMPONENT_ENABLED_STATE_DISABLED
    }
}
