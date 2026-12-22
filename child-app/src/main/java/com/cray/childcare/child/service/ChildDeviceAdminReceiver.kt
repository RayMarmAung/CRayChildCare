package com.cray.childcare.child.service

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.widget.Toast

/**
 * Prevents children from uninstalling CRayChild without Parent deactivation.
 * If uninstall protection is active and the parent has not authorized changes,
 * attempting to deactivate Device Admin immediately locks the screen and alerts CRayAdmin.
 */
class ChildDeviceAdminReceiver : DeviceAdminReceiver() {
    override fun onEnabled(context: Context, intent: Intent) {
        val prefs = context.getSharedPreferences("cray_child_app_monitor", Context.MODE_PRIVATE)
        val isProtected = prefs.getBoolean("uninstall_protected", true)
        val osBlocked = DeviceOwnerProtectionHelper.applyProtectionState(context, isProtected)
        val msg = if (osBlocked && isProtected) {
            "CRayChild OS-level uninstall lock enabled (Device Owner)"
        } else {
            "CRayChild uninstall protection enabled"
        }
        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
    }

    override fun onDisableRequested(context: Context, intent: Intent): CharSequence {
        val prefs = context.getSharedPreferences("cray_child_app_monitor", Context.MODE_PRIVATE)
        val isProtected = prefs.getBoolean("uninstall_protected", true) &&
            ChildLockAccessibilityService.uninstallProtected
        val isParentAuthorized = System.currentTimeMillis() <= ChildLockAccessibilityService.parentAuthorizedUntilMs

        if (isProtected && !isParentAuthorized) {
            ChildLockAccessibilityService.onTamperAttemptDetected?.invoke(
                "Blocked attempt to deactivate Device Admin uninstall protection"
            )
            try {
                val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
                dpm?.lockNow()
            } catch (_: Exception) {
            }
        }
        return "Disabling CRayChild protection requires parent permission."
    }

    override fun onDisabled(context: Context, intent: Intent) {
        val prefs = context.getSharedPreferences("cray_child_app_monitor", Context.MODE_PRIVATE)
        val isProtected = prefs.getBoolean("uninstall_protected", true)
        val isParentAuthorized = System.currentTimeMillis() <= ChildLockAccessibilityService.parentAuthorizedUntilMs
        if (isProtected && !isParentAuthorized) {
            ChildLockAccessibilityService.onTamperAttemptDetected?.invoke(
                "Warning: Device Admin uninstall protection was deactivated"
            )
        }
    }
}
