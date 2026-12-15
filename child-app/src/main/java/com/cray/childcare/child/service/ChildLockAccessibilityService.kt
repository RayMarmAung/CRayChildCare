package com.cray.childcare.child.service

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

/**
 * Guards the lock screen against Home / Recents / Settings escape attempts when locked,
 * allows whitelisted Emergency / Study apps, and instantly blocks prohibited or over-limit apps.
 */
class ChildLockAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var isDeviceLocked: Boolean = false

        @Volatile
        var isRunning: Boolean = false

        @Volatile
        var blockedPackages: Set<String> = emptySet()

        @Volatile
        var allowedPackages: Set<String> = emptySet()

        @Volatile
        var onProhibitedAppDetected: ((packageName: String) -> Unit)? = null

        @Volatile
        var onNonWhitelistedAppWhileLocked: ((packageName: String) -> Unit)? = null

        private val EMERGENCY_PACKAGES = setOf(
            "com.android.dialer",
            "com.google.android.dialer",
            "com.samsung.android.dialer",
            "com.android.server.telecom",
            "com.android.emergency",
            "com.android.contacts",
            "com.google.android.contacts"
        )
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        isRunning = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName) return

        val isWhitelisted = EMERGENCY_PACKAGES.contains(pkg) || allowedPackages.contains(pkg)

        // 1. If device is locked, block Settings / Uninstall and any non-whitelisted app
        if (isDeviceLocked) {
            if (pkg == "com.android.settings" || pkg == "com.google.android.packageinstaller") {
                performGlobalAction(GLOBAL_ACTION_BACK)
                return
            }
            if (!isWhitelisted) {
                onNonWhitelistedAppWhileLocked?.invoke(pkg)
            }
            return
        }

        // 2. If the foreground app is prohibited (and not whitelisted), kick to Home & show Mocking Face!
        if (!isWhitelisted && blockedPackages.contains(pkg)) {
            performGlobalAction(GLOBAL_ACTION_HOME)
            onProhibitedAppDetected?.invoke(pkg)
        }
    }

    override fun onInterrupt() {
        // No-op
    }

    override fun onDestroy() {
        super.onDestroy()
        isRunning = false
    }
}
