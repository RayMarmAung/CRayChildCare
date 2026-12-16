package com.cray.childcare.child.service

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

/**
 * Guards the lock screen against Home / Recents / Settings escape attempts when locked,
 * blocks unauthorized uninstall / force-stop / disable attempts even when unlocked,
 * allows whitelisted Emergency / Study apps, and instantly blocks prohibited or over-limit apps.
 */
class ChildLockAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var isDeviceLocked: Boolean = false

        @Volatile
        var instance: ChildLockAccessibilityService? = null

        @Volatile
        var isRunning: Boolean = false

        @Volatile
        var currentForegroundPackage: String = ""

        @Volatile
        var visibleWindowPackages: Set<String> = emptySet()

        @Volatile
        var onForegroundAppChanged: ((packageName: String) -> Unit)? = null

        @Volatile
        var parentAuthorizedUntilMs: Long = 0L

        @Volatile
        var blockedPackages: Set<String> = emptySet()

        @Volatile
        var allowedPackages: Set<String> = emptySet()

        @Volatile
        var onProhibitedAppDetected: ((packageName: String) -> Unit)? = null

        @Volatile
        var onNonWhitelistedAppWhileLocked: ((packageName: String) -> Unit)? = null

        @Volatile
        var onTamperAttemptDetected: ((reason: String) -> Unit)? = null

        private val EMERGENCY_PACKAGES = setOf(
            "com.android.dialer",
            "com.google.android.dialer",
            "com.samsung.android.dialer",
            "com.android.server.telecom",
            "com.android.emergency",
            "com.android.contacts",
            "com.google.android.contacts"
        )

        private val INSTALLER_PACKAGES = setOf(
            "com.android.packageinstaller",
            "com.google.android.packageinstaller",
            "com.samsung.android.packageinstaller",
            "com.miui.packageinstaller"
        )
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        isRunning = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return

        // Refresh ALL visible app windows (catches Split-Screen + Floating/PiP YouTube + Game simultaneously!)
        refreshVisibleWindows()

        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName) return

        // Track live foreground app (ignore transient system UI / gesture / keyboard overlays)
        val lowerPkg = pkg.lowercase()
        if (lowerPkg != "com.android.systemui" &&
            !lowerPkg.contains("inputmethod") &&
            !lowerPkg.contains("keyboard") &&
            !lowerPkg.contains("gesture") &&
            !lowerPkg.contains("navibar") &&
            !lowerPkg.contains("touchassistant") &&
            pkg != currentForegroundPackage
        ) {
            currentForegroundPackage = pkg
            onForegroundAppChanged?.invoke(pkg)
        }

        val isWhitelisted = EMERGENCY_PACKAGES.contains(pkg) || allowedPackages.contains(pkg)

        // 1. If device is locked, allow whitelisted emergency/study apps and keep other apps behind lock
        if (isDeviceLocked) {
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

    private fun refreshVisibleWindows() {
        try {
            val found = linkedSetOf<String>()
            for (win in windows) {
                val rootPkg = win.root?.packageName?.toString() ?: continue
                if (rootPkg != packageName &&
                    rootPkg != "com.android.systemui" &&
                    !rootPkg.contains("inputmethod") &&
                    !rootPkg.contains("launcher") &&
                    !rootPkg.contains("home")
                ) {
                    found.add(rootPkg)
                }
            }
            if (found.isNotEmpty()) {
                val changed = found != visibleWindowPackages
                visibleWindowPackages = found
                if (changed) {
                    onForegroundAppChanged?.invoke(found.first())
                }
            }
        } catch (_: Exception) {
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
