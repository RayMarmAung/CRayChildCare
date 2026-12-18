package com.cray.childcare.child.service

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo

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
        var lastEventTimestampMs: Long = 0L

        @Volatile
        var onForegroundAppChanged: ((packageName: String) -> Unit)? = null

        @Volatile
        var parentAuthorizedUntilMs: Long = 0L

        @Volatile
        var uninstallProtected: Boolean = true

        @Volatile
        private var lastUninstallBlockLogMs: Long = 0L

        @Volatile
        private var lastLongPressedSelfMs: Long = 0L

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
            "com.miui.packageinstaller",
            "com.huawei.packageinstaller",
            "com.hihonor.packageinstaller",
            "com.oplus.packageinstaller",
            "com.coloros.packageinstaller"
        )

        private val SETTINGS_PACKAGES = setOf(
            "com.android.settings",
            "com.miui.securitycenter",
            "com.huawei.systemmanager",
            "com.hihonor.systemmanager",
            "com.coloros.safecenter",
            "com.samsung.android.lool"
        )
    }

    private var lastVisibleWindowsRefreshMs: Long = 0L
    private var lastUninstallContentScanMs: Long = 0L

    private fun isTransientSystemOverlay(lowerPkg: String): Boolean {
        return lowerPkg == "com.android.systemui" ||
            lowerPkg.contains("inputmethod") ||
            lowerPkg.contains("keyboard") ||
            lowerPkg.contains("gesture") ||
            lowerPkg.contains("navibar") ||
            lowerPkg.contains("navigationbar") ||
            lowerPkg.contains("touchassistant") ||
            lowerPkg.contains("controlcenter") ||
            lowerPkg.contains("freeform") ||
            lowerPkg.contains("screenshot") ||
            lowerPkg.contains("hiboard") ||
            lowerPkg.contains("powerkeeper") ||
            lowerPkg.contains("totemweather") ||
            lowerPkg.contains("wallpaper") ||
            lowerPkg.contains("statusbar") ||
            lowerPkg.contains("keyguard") ||
            lowerPkg.contains("lockscreen")
    }

    private fun isLauncherPackage(lowerPkg: String): Boolean {
        return lowerPkg.contains("launcher") ||
            lowerPkg.contains(".home") ||
            lowerPkg == "com.miui.home" ||
            lowerPkg.contains("trebuchet")
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        isRunning = true
        lastEventTimestampMs = System.currentTimeMillis()
        try {
            val prefs = getSharedPreferences("cray_child_app_monitor", Context.MODE_PRIVATE)
            uninstallProtected = prefs.getBoolean("uninstall_protected", true)
        } catch (_: Exception) {
        }
        refreshVisibleWindows(force = true)
        try {
            val activePkg = rootInActiveWindow?.packageName?.toString().orEmpty()
            if (activePkg.isNotBlank() &&
                activePkg != packageName &&
                !isTransientSystemOverlay(activePkg.lowercase())
            ) {
                currentForegroundPackage = activePkg
            }
        } catch (_: Exception) {
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val now = System.currentTimeMillis()
        lastEventTimestampMs = now

        val eventType = event.eventType
        val isWindowChange = eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
            eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED

        // Refresh ALL visible app windows (catches Split-Screen + Floating/PiP YouTube + Game simultaneously!)
        // Throttled on content-changed events so background widgets cannot flood IPC.
        refreshVisibleWindows(force = isWindowChange)

        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName) return

        // Track live foreground app (ignore transient system UI / gesture / keyboard / background widget overlays)
        val lowerPkg = pkg.lowercase()
        if (!isTransientSystemOverlay(lowerPkg) && pkg != currentForegroundPackage) {
            val shouldUpdateForeground = if (isWindowChange) {
                true
            } else {
                // On content/click events, NEVER let a background launcher/widget overwrite the foreground app;
                // only update if it's a non-launcher app matching the active window (or if foreground is blank).
                !isLauncherPackage(lowerPkg) && (
                    currentForegroundPackage.isBlank() ||
                        try {
                            rootInActiveWindow?.packageName?.toString() == pkg
                        } catch (_: Exception) {
                            false
                        }
                    )
            }
            if (shouldUpdateForeground) {
                currentForegroundPackage = pkg
                onForegroundAppChanged?.invoke(pkg)
            }
        }

        val isWhitelisted = EMERGENCY_PACKAGES.contains(pkg) || allowedPackages.contains(pkg)

        // 1. If device is locked, allow whitelisted emergency/study apps and keep other apps behind lock
        if (isDeviceLocked) {
            if (!isWhitelisted) {
                onNonWhitelistedAppWhileLocked?.invoke(pkg)
            }
            return
        }

        // 2. If Uninstall Protection is ON, block Settings/Installer/Launcher attempts to uninstall, force-stop, or deactivate CRayChild!
        if (uninstallProtected && now > parentAuthorizedUntilMs) {
            val isInstaller = INSTALLER_PACKAGES.contains(pkg) ||
                lowerPkg.contains("packageinstaller") ||
                lowerPkg.contains("appinstaller") ||
                lowerPkg.contains("uninstaller")
            val isSettings = SETTINGS_PACKAGES.contains(pkg) ||
                lowerPkg.contains("settings") ||
                lowerPkg.contains("securitycenter") ||
                lowerPkg.contains("systemmanager") ||
                lowerPkg.contains("safecenter") ||
                lowerPkg.contains("appdetail") ||
                lowerPkg == "com.android.vending"
            val isLauncher = isLauncherPackage(lowerPkg)

            // Track long-press on our own app icon on Xiaomi MIUI / Samsung / Honor / Pixel launchers!
            if (isLauncher && eventType == AccessibilityEvent.TYPE_VIEW_LONG_CLICKED) {
                if (eventMentionsSelf(event)) {
                    lastLongPressedSelfMs = now
                    // Immediately cancel the long-press menu on Xiaomi/MIUI before Uninstall can be tapped!
                    performGlobalAction(GLOBAL_ACTION_BACK)
                    performGlobalAction(GLOBAL_ACTION_HOME)
                    logTamperRateLimited()
                    return
                }
            }

            if (isInstaller || isSettings || isLauncher) {
                val recentSelfLongPress = (now - lastLongPressedSelfMs) < 12_000L
                val isContentChanged = eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
                val shouldScan = when {
                    isLauncher && !isInstaller && !isSettings ->
                        !isContentChanged || recentSelfLongPress || eventMentionsSelf(event)
                    isContentChanged -> {
                        if (now - lastUninstallContentScanMs >= 250L) {
                            lastUninstallContentScanMs = now
                            true
                        } else {
                            false
                        }
                    }
                    else -> true
                }
                if (shouldScan && isTargetingSelfUninstallOrDisable(
                        event,
                        requireActionKeyword = isLauncher,
                        assumeSelfFromRecentLongPress = isLauncher && recentSelfLongPress
                    )
                ) {
                    performGlobalAction(GLOBAL_ACTION_BACK)
                    performGlobalAction(GLOBAL_ACTION_HOME)
                    logTamperRateLimited()
                    return
                }
            }
        }

        // 3. If the foreground app is prohibited (and not whitelisted), kick to Home & show Mocking Face!
        if (!isWhitelisted && blockedPackages.contains(pkg)) {
            performGlobalAction(GLOBAL_ACTION_HOME)
            onProhibitedAppDetected?.invoke(pkg)
        }
    }

    private fun logTamperRateLimited() {
        val now = System.currentTimeMillis()
        if (now - lastUninstallBlockLogMs > 30_000L) {
            lastUninstallBlockLogMs = now
            onTamperAttemptDetected?.invoke("Blocked attempt to uninstall or disable CRayChild")
        }
    }

    private fun getSelfLabels(): List<String> {
        val appLabel = try {
            applicationInfo.loadLabel(packageManager)?.toString()?.trim().orEmpty()
        } catch (_: Exception) {
            "System Guard"
        }
        return listOf(appLabel, "System Guard", "CRayChild", "CRay Child", packageName)
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }
    }

    private fun eventMentionsSelf(event: AccessibilityEvent): Boolean {
        val labels = getSelfLabels().map { it.lowercase() }
        fun matches(raw: String?): Boolean {
            val s = raw?.lowercase().orEmpty()
            if (s.isBlank()) return false
            return labels.any { s.contains(it) }
        }
        if (event.text?.any { matches(it?.toString()) } == true) return true
        if (matches(event.contentDescription?.toString())) return true
        val src = try { event.source } catch (_: Exception) { null }
        if (src != null) {
            if (matches(src.text?.toString()) || matches(src.contentDescription?.toString())) return true
            for (i in 0 until src.childCount) {
                val c = src.getChild(i) ?: continue
                if (matches(c.text?.toString()) || matches(c.contentDescription?.toString())) return true
            }
        }
        return false
    }

    private fun isTargetingSelfUninstallOrDisable(
        event: AccessibilityEvent,
        requireActionKeyword: Boolean,
        assumeSelfFromRecentLongPress: Boolean = false
    ): Boolean {
        var mentionsSelf = assumeSelfFromRecentLongPress
        var mentionsAction = !requireActionKeyword
        val selfLabels = getSelfLabels()
        val selfLabelsLower = selfLabels.map { it.lowercase() }

        fun checkText(raw: String) {
            if (raw.isBlank()) return
            val s = raw.lowercase()
            if (!mentionsSelf && (selfLabelsLower.any { s.contains(it) } || s.contains("childlockaccessibility"))) {
                mentionsSelf = true
            }
            if (!mentionsAction && (
                    s.contains("uninstall") ||
                        s.contains("app info") ||
                        s.contains("force stop") ||
                        s.contains("deactivate") ||
                        s.contains("disable") ||
                        s.contains("remove") ||
                        s.contains("delete") ||
                        s.contains("do you want to") ||
                        s.contains("ဖြုတ်") ||
                        s.contains("ဖျက်")
                    )
            ) {
                mentionsAction = true
            }
        }

        // 1. Check event text directly (fastest — catches dialog titles like "Uninstall System Guard?")
        event.text?.forEach { checkText(it?.toString().orEmpty()) }
        event.contentDescription?.toString()?.let { checkText(it) }
        if (mentionsSelf && mentionsAction) return true

        // 2. Collect roots from event.source, rootInActiveWindow, and all interactive windows
        val roots = linkedSetOf<AccessibilityNodeInfo>()
        try { event.source?.let { roots.add(it) } } catch (_: Exception) {}
        try { rootInActiveWindow?.let { roots.add(it) } } catch (_: Exception) {}
        try {
            for (win in windows) {
                val r = win.root ?: continue
                val rPkg = r.packageName?.toString().orEmpty()
                if (rPkg != packageName && rPkg != "com.android.systemui") {
                    roots.add(r)
                }
            }
        } catch (_: Exception) {}

        // 3. Fast native C++ text search across the ENTIRE window tree (no 240-node cutoff!)
        val actionQueries = listOf("Uninstall", "App info", "Force stop", "Deactivate", "Remove", "ဖြုတ်")
        for (root in roots) {
            if (!mentionsSelf) {
                for (label in selfLabels) {
                    val found = try { root.findAccessibilityNodeInfosByText(label) } catch (_: Exception) { null }
                    if (!found.isNullOrEmpty()) {
                        mentionsSelf = true
                        break
                    }
                }
            }
            if (!mentionsAction) {
                for (q in actionQueries) {
                    val found = try { root.findAccessibilityNodeInfosByText(q) } catch (_: Exception) { null }
                    if (!found.isNullOrEmpty()) {
                        mentionsAction = true
                        break
                    }
                }
            }
            if (mentionsSelf && mentionsAction) return true
        }

        // 4. Fallback BFS for contentDescription-only nodes (icon buttons without text)
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        roots.forEach { queue.add(it) }
        var visited = 0
        while (queue.isNotEmpty() && visited < 240) {
            val node = queue.removeFirst()
            visited++
            node.text?.toString()?.let { checkText(it) }
            node.contentDescription?.toString()?.let { checkText(it) }
            if (mentionsSelf && mentionsAction) return true
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return mentionsSelf && mentionsAction
    }

    private fun refreshVisibleWindows(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastVisibleWindowsRefreshMs < 1000L) return
        lastVisibleWindowsRefreshMs = now
        try {
            val found = linkedSetOf<String>()
            var sawAnyAppWindow = false
            for (win in windows) {
                if (win.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
                val rootPkg = win.root?.packageName?.toString() ?: continue
                sawAnyAppWindow = true
                val lower = rootPkg.lowercase()
                if (rootPkg != packageName &&
                    !isTransientSystemOverlay(lower) &&
                    !isLauncherPackage(lower)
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
            } else if (sawAnyAppWindow && visibleWindowPackages.isNotEmpty()) {
                // Active TYPE_APPLICATION windows were inspected and only Home/Launcher is visible.
                visibleWindowPackages = emptySet()
                onForegroundAppChanged?.invoke("")
            }
        } catch (_: Exception) {
        }
    }

    override fun onInterrupt() {
        // No-op
    }

    override fun onUnbind(intent: Intent?): Boolean {
        isRunning = false
        instance = null
        currentForegroundPackage = ""
        visibleWindowPackages = emptySet()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        super.onDestroy()
        isRunning = false
        instance = null
        currentForegroundPackage = ""
        visibleWindowPackages = emptySet()
    }
}
