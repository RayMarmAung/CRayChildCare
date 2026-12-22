package com.cray.childcare.child.service

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context

/**
 * Manages OS-level uninstall blocking via Android Device Owner (DevicePolicyManager.setUninstallBlocked).
 * When CRayChild is provisioned as Device Owner via one-time ADB:
 *   adb shell dpm set-device-owner com.cray.childcare.child/.service.ChildDeviceAdminReceiver
 * Android / Xiaomi HyperOS physically disables/hides the Uninstall button everywhere
 * (Home screen, Settings, PackageInstaller, and Safe Mode).
 */
object DeviceOwnerProtectionHelper {

    const val ADB_SET_DEVICE_OWNER_CMD =
        "adb shell dpm set-device-owner com.cray.childcare.child/.service.ChildDeviceAdminReceiver"

    fun adminComponent(context: Context): ComponentName =
        ComponentName(context.applicationContext, ChildDeviceAdminReceiver::class.java)

    fun isDeviceOwner(context: Context): Boolean {
        return try {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
            dpm?.isDeviceOwnerApp(context.packageName) == true
        } catch (_: Throwable) {
            false
        }
    }

    fun isUninstallBlocked(context: Context): Boolean {
        return try {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
            if (dpm?.isDeviceOwnerApp(context.packageName) == true) {
                dpm.isUninstallBlocked(adminComponent(context), context.packageName)
            } else {
                false
            }
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Enforces or lifts OS-level uninstall protection.
     * - When [protected] is true and app is Device Owner: calls setUninstallBlocked(true).
     * - When [protected] is false (Parent explicitly tapped Unprotect in CRayAdmin):
     *   lifts setUninstallBlocked(false) and clears Device Owner / Device Admin so parent can uninstall cleanly.
     */
    fun applyProtectionState(context: Context, protected: Boolean): Boolean {
        return try {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
                ?: return false
            val admin = adminComponent(context)
            if (dpm.isDeviceOwnerApp(context.packageName)) {
                dpm.setUninstallBlocked(admin, context.packageName, protected)
                if (protected) {
                    // Auto-grant Camera & Mic on Device Owner tablets so 2-way Video Call never stalls on a prompt
                    runCatching {
                        dpm.setPermissionGrantState(
                            admin,
                            context.packageName,
                            android.Manifest.permission.CAMERA,
                            DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED
                        )
                        dpm.setPermissionGrantState(
                            admin,
                            context.packageName,
                            android.Manifest.permission.RECORD_AUDIO,
                            DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED
                        )
                    }
                } else {
                    @Suppress("DEPRECATION")
                    dpm.clearDeviceOwnerApp(context.packageName)
                }
                true
            } else {
                if (!protected && dpm.isAdminActive(admin)) {
                    dpm.removeActiveAdmin(admin)
                }
                false
            }
        } catch (_: Throwable) {
            false
        }
    }
}
