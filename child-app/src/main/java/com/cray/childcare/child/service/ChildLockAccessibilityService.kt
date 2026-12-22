package com.cray.childcare.child.service

import android.accessibilityservice.AccessibilityService
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.cray.childcare.shared.model.UninstallGuardMatcher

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
        var allowedAppLaunchGraceUntilMs: Long = 0L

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
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private var serviceConnectedAtMs: Long = 0L
    private var lastVisibleWindowsRefreshMs: Long = 0L
    private var lastUninstallContentScanMs: Long = 0L
    private var cachedSelfLabels: List<String> = listOf("System Guard", "CRayChild")
    private var cachedSelfLabelsLower: List<String> = listOf("system guard", "craychild")
    private var cachedQueryLabels: List<String> = listOf("System Guard", "CRayChild")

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
        return UninstallGuardMatcher.isLauncherPackage(lowerPkg)
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        isRunning = true
        serviceConnectedAtMs = System.currentTimeMillis()
        lastEventTimestampMs = serviceConnectedAtMs
        try {
            val prefs = getSharedPreferences("cray_child_app_monitor", Context.MODE_PRIVATE)
            uninstallProtected = prefs.getBoolean("uninstall_protected", true)
        } catch (_: Throwable) {
        }
        try {
            val appLabel = applicationInfo.loadLabel(packageManager)?.toString()?.trim().orEmpty()
            cachedSelfLabels = UninstallGuardMatcher.buildSelfLabels(appLabel, packageName)
            cachedSelfLabelsLower = cachedSelfLabels.map { it.lowercase() }
            // Minimal substring queries for fast native C++ findAccessibilityNodeInfosByText()
            cachedQueryLabels = listOf(appLabel, "System Guard", "CRayChild")
                .filter { it.isNotBlank() }
                .distinctBy { it.lowercase() }
        } catch (_: Throwable) {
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
        // Double-guarantee autostart: if paired and daemon isn't running yet (e.g., after reboot), start it!
        try {
            if (!ScreenTimeMonitorService.status.value.running) {
                val familyCode = com.cray.childcare.shared.data.FamilyRepository(applicationContext).getSavedFamilyCode()
                if (familyCode.isNotBlank()) {
                    androidx.core.content.ContextCompat.startForegroundService(
                        applicationContext,
                        Intent(applicationContext, ScreenTimeMonitorService::class.java)
                    )
                }
            }
        } catch (_: Throwable) {
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        try {
            handleAccessibilityEventSafe(event)
        } catch (_: Throwable) {
            // Never allow a stale AccessibilityNodeInfo or OEM quirk to crash the service
        }
    }

    private fun handleAccessibilityEventSafe(event: AccessibilityEvent) {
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

        val isWhitelisted = EMERGENCY_PACKAGES.contains(pkg) ||
            allowedPackages.contains(pkg) ||
            (pkg == packageName && com.cray.childcare.shared.ui.VideoCallActivity.isCallActive)

        // 1. If device is locked, allow whitelisted emergency/study apps (and transient keyboard/systemUI overlays)
        // and keep other apps behind lock
        if (isDeviceLocked) {
            if (!isWhitelisted &&
                !isTransientSystemOverlay(lowerPkg) &&
                now >= allowedAppLaunchGraceUntilMs
            ) {
                onNonWhitelistedAppWhileLocked?.invoke(pkg)
            }
            return
        }

        // 2. If Uninstall Protection is ON, block Settings/Installer/Launcher/SystemDialog attempts to uninstall, force-stop, clear data, or deactivate CRayChild!
        // Skip the first 4 seconds after onServiceConnected() so enabling the service in Accessibility Settings never kicks itself out mid-activation.
        if (uninstallProtected &&
            now > parentAuthorizedUntilMs &&
            (now - serviceConnectedAtMs) > 4_000L
        ) {
            val role = UninstallGuardMatcher.classifyPackage(pkg)

            // Track long-press on our own app icon on Xiaomi HyperOS/MIUI, Samsung, Honor, Pixel launchers
            if (role == UninstallGuardMatcher.PackageRole.LAUNCHER &&
                eventType == AccessibilityEvent.TYPE_VIEW_LONG_CLICKED
            ) {
                if (eventMentionsSelf(event)) {
                    lastLongPressedSelfMs = now
                    blockTamperAndKickHome("Blocked attempt to long-press uninstall CRayChild")
                    return
                } else {
                    // User long-pressed a DIFFERENT app — clear any previous self long-press state so other apps can be uninstalled!
                    lastLongPressedSelfMs = 0L
                }
            }

            if (role != UninstallGuardMatcher.PackageRole.OTHER) {
                val recentSelfLongPress = (now - lastLongPressedSelfMs) < 10_000L
                val isContentChanged = eventType == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
                val eventTexts = collectEventTexts(event)

                if (role == UninstallGuardMatcher.PackageRole.LAUNCHER) {
                    // Never run heavy IPC scans on every home-screen animation frame;
                    // always check state/window/click events, and throttle content-changed to 400ms.
                    val shouldCheckLauncher = if (isContentChanged) {
                        if (now - lastUninstallContentScanMs >= 400L) {
                            lastUninstallContentScanMs = now
                            true
                        } else {
                            false
                        }
                    } else {
                        true
                    }
                    if (shouldCheckLauncher && isLauncherTargetingSelfUninstall(
                            event = event,
                            eventTexts = eventTexts,
                            recentSelfLongPress = recentSelfLongPress,
                            isContentChanged = isContentChanged
                        )
                    ) {
                        blockTamperAndKickHome("Blocked attempt to uninstall CRayChild from Launcher")
                        return
                    }
                } else {
                    val shouldScan = if (isContentChanged) {
                        if (now - lastUninstallContentScanMs >= 250L) {
                            lastUninstallContentScanMs = now
                            true
                        } else {
                            false
                        }
                    } else {
                        true
                    }
                    if (shouldScan && isTargetingSelfUninstallOrDisable(
                            event = event,
                            eventTexts = eventTexts,
                            assumeSelfFromRecentLongPress = false
                        )
                    ) {
                        blockTamperAndKickHome("Blocked attempt to uninstall or disable CRayChild")
                        return
                    }
                }
            } else {
                // Zero-IPC safety net for any unknown OEM/HyperOS package (e.g., taskbar/systemui overlay)
                // that directly announces an uninstall/deactivate dialog targeting System Guard.
                val eventTexts = collectEventTexts(event)
                if (UninstallGuardMatcher.matchesSelfTamperTexts(eventTexts, getSelfLabelsLower())) {
                    blockTamperAndKickHome("Blocked attempt to uninstall or disable CRayChild")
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

    private fun blockTamperAndKickHome(reason: String) {
        performGlobalAction(GLOBAL_ACTION_BACK)
        performGlobalAction(GLOBAL_ACTION_HOME)
        // On Xiaomi HyperOS / MIUI, an inline uninstall dialog or AlertDialog may consume
        // the synchronous BACK while dropping HOME; delayed BACK + HOME guarantees dismissal.
        mainHandler.postDelayed({
            try {
                if (uninstallProtected && System.currentTimeMillis() > parentAuthorizedUntilMs) {
                    performGlobalAction(GLOBAL_ACTION_BACK)
                }
            } catch (_: Exception) {
            }
        }, 120L)
        mainHandler.postDelayed({
            try {
                if (uninstallProtected && System.currentTimeMillis() > parentAuthorizedUntilMs) {
                    performGlobalAction(GLOBAL_ACTION_HOME)
                }
            } catch (_: Exception) {
            }
        }, 220L)
        logTamperRateLimited(reason)
    }

    private fun logTamperRateLimited(reason: String = "Blocked attempt to uninstall or disable CRayChild") {
        val now = System.currentTimeMillis()
        if (now - lastUninstallBlockLogMs > 30_000L) {
            lastUninstallBlockLogMs = now
            onTamperAttemptDetected?.invoke(reason)
        }
    }

    private fun getSelfLabels(): List<String> = cachedSelfLabels

    private fun getSelfLabelsLower(): List<String> = cachedSelfLabelsLower

    private fun collectEventTexts(event: AccessibilityEvent): List<String> {
        val out = ArrayList<String>(6)
        event.text?.forEach { cs ->
            val s = cs?.toString()
            if (!s.isNullOrBlank()) out.add(s)
        }
        event.contentDescription?.toString()?.let { if (it.isNotBlank()) out.add(it) }
        return out
    }

    private fun eventMentionsSelf(event: AccessibilityEvent): Boolean {
        val labels = getSelfLabelsLower()
        fun matches(raw: String?): Boolean = UninstallGuardMatcher.textMentionsSelf(raw, labels)

        if (event.text?.any { matches(it?.toString()) } == true) return true
        if (matches(event.contentDescription?.toString())) return true
        val src = try { event.source } catch (_: Exception) { null }
        if (src != null) {
            if (matches(src.text?.toString()) || matches(src.contentDescription?.toString())) return true
            for (i in 0 until src.childCount) {
                val c = src.getChild(i) ?: continue
                if (matches(c.text?.toString()) || matches(c.contentDescription?.toString())) return true
            }
            // Xiaomi HyperOS / MIUI launcher icon ImageView often sits inside a 2-child ShortcutIcon container
            // whose sibling TextView holds the app label ("System Guard").
            val parent = try { src.parent } catch (_: Exception) { null }
            if (parent != null && parent.childCount in 1..4) {
                if (matches(parent.text?.toString()) || matches(parent.contentDescription?.toString())) return true
                for (i in 0 until parent.childCount) {
                    val sibling = parent.getChild(i) ?: continue
                    if (matches(sibling.text?.toString()) || matches(sibling.contentDescription?.toString())) return true
                }
            }
        }
        return false
    }

    /**
     * Resolves the root AccessibilityNodeInfo of the window that emitted [event]
     * using minimal Binder IPC (preferring windowId lookup -> rootInActiveWindow -> event.source).
     */
    private fun resolveTargetWindowRoot(event: AccessibilityEvent): AccessibilityNodeInfo? {
        try {
            val winId = event.windowId
            if (winId >= 0) {
                val matched = windows.firstOrNull { it.id == winId }?.root
                if (matched != null) return matched
            }
        } catch (_: Throwable) {
        }
        try {
            val active = rootInActiveWindow
            if (active != null) return active
        } catch (_: Throwable) {
        }
        return try {
            event.source
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Safely detects Xiaomi HyperOS / MIUI / OEM Launcher uninstall prompts targeting System Guard
     * (both separate AlertDialog windows AND inline overlay Views inside com.miui.home)
     * without false-positives when uninstalling other apps on the Home screen.
     */
    private fun isLauncherTargetingSelfUninstall(
        event: AccessibilityEvent,
        eventTexts: List<String>,
        recentSelfLongPress: Boolean,
        isContentChanged: Boolean
    ): Boolean {
        val selfLabelsLower = getSelfLabelsLower()

        // 1. If user just long-pressed System Guard itself, any action keyword on launcher is a tamper attempt
        if (recentSelfLongPress) {
            if (isTargetingSelfUninstallOrDisable(event, eventTexts, assumeSelfFromRecentLongPress = true)) {
                return true
            }
        }

        // 2. Zero-IPC event-text check: catches dialog announcements like "Uninstall \"System Guard\"?"
        if (eventTexts.any { UninstallGuardMatcher.singleTextMentionsSelfAndAction(it, selfLabelsLower) }) {
            return true
        }
        if (UninstallGuardMatcher.isDialogOrPopupClass(event.className?.toString()) &&
            UninstallGuardMatcher.matchesSelfTamperTexts(eventTexts, selfLabelsLower)
        ) {
            return true
        }

        // 2b. On Xiaomi HyperOS / MIUI launcher, the long-press popup menu ("Uninstall", "App info")
        // and drag-to-uninstall controls do NOT include the app name in the event or popup.
        // While Uninstall Protection is ON, block clicking Uninstall/Delete/Remove/App info on Launcher
        // (and block any Uninstall popup window on Launcher) regardless of Device Admin state.
        if (event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED ||
            event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        ) {
            val directAction = eventTexts.any { UninstallGuardMatcher.textMentionsAction(it) } ||
                try {
                    val src = event.source
                    var hit = UninstallGuardMatcher.textMentionsAction(src?.text?.toString()) ||
                        UninstallGuardMatcher.textMentionsAction(src?.contentDescription?.toString())
                    if (!hit && src != null) {
                        val cnt = src.childCount.coerceAtMost(4)
                        for (i in 0 until cnt) {
                            val c = src.getChild(i) ?: continue
                            if (UninstallGuardMatcher.textMentionsAction(c.text?.toString()) ||
                                UninstallGuardMatcher.textMentionsAction(c.contentDescription?.toString())
                            ) {
                                hit = true
                                break
                            }
                        }
                    }
                    hit
                } catch (_: Throwable) {
                    false
                }
            if (directAction) {
                return true
            }
        }

        // 3. On click / window-state events, also check small dialog windows in `windows` (HyperOS AlertDialog)
        if (!isContentChanged) {
            try {
                for (win in windows) {
                    val r = win.root ?: continue
                    val rPkg = r.packageName?.toString().orEmpty()
                    if (rPkg != packageName && rPkg != "com.android.systemui" &&
                        isSmallDialogTargetingSelf(r, selfLabelsLower)
                    ) {
                        return true
                    }
                }
            } catch (_: Throwable) {
            }
        }

        // 4. Lightweight single-window check (avoid multi-window IPC floods on content-changed events)
        val root = resolveTargetWindowRoot(event) ?: return false

        // 4a. On state/window/click events, check if this window is a small dialog/popup (<= 16 text nodes)
        if (!isContentChanged && isSmallDialogTargetingSelf(root, selfLabelsLower)) {
            return true
        }

        // 4b. Fast native C++ search for minimal self labels ("System Guard", "CRayChild")
        for (label in cachedQueryLabels) {
            val matches = try {
                root.findAccessibilityNodeInfosByText(label)
            } catch (_: Throwable) {
                null
            } ?: continue
            for (node in matches) {
                val t = try { node.text?.toString() } catch (_: Throwable) { null }
                val cd = try { node.contentDescription?.toString() } catch (_: Throwable) { null }
                // Single node mentions both self AND action (e.g., "Uninstall \"System Guard\"?")
                if (UninstallGuardMatcher.singleTextMentionsSelfAndAction(t, selfLabelsLower) ||
                    UninstallGuardMatcher.singleTextMentionsSelfAndAction(cd, selfLabelsLower)
                ) {
                    return true
                }
                // Or immediate dialog container (parent / grandparent with 2..8 children) contains an action button/text
                val parent = try { node.parent } catch (_: Throwable) { null }
                if (containerMentionsAction(parent)) return true
                val grandParent = try { parent?.parent } catch (_: Throwable) { null }
                if (containerMentionsAction(grandParent)) return true
            }
        }
        return false
    }

    private fun isDeviceAdminActiveSafe(): Boolean {
        return try {
            val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
            dpm?.isAdminActive(ComponentName(this, ChildDeviceAdminReceiver::class.java)) == true
        } catch (_: Throwable) {
            false
        }
    }

    private fun isSmallDialogTargetingSelf(
        root: AccessibilityNodeInfo,
        selfLabelsLower: List<String>
    ): Boolean {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var textNodesCount = 0
        var visited = 0
        var mentionsSelf = false
        var mentionsAction = false
        while (queue.isNotEmpty() && visited < 80) {
            val node = queue.removeFirst()
            visited++
            val t = node.text?.toString().orEmpty()
            val cd = node.contentDescription?.toString().orEmpty()
            if (t.isNotBlank() || cd.isNotBlank()) {
                textNodesCount++
                if (textNodesCount > 16) return false // Full Home screen grid, not a dialog!
                if (!mentionsSelf && (
                        UninstallGuardMatcher.textMentionsSelf(t, selfLabelsLower) ||
                            UninstallGuardMatcher.textMentionsSelf(cd, selfLabelsLower)
                        )
                ) {
                    mentionsSelf = true
                }
                if (!mentionsAction && (
                        UninstallGuardMatcher.textMentionsAction(t) ||
                            UninstallGuardMatcher.textMentionsAction(cd)
                        )
                ) {
                    mentionsAction = true
                }
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
        }
        return mentionsSelf && mentionsAction
    }

    private fun containerMentionsAction(container: AccessibilityNodeInfo?): Boolean {
        if (container == null) return false
        val childCount = container.childCount
        if (childCount !in 2..8) return false
        for (i in 0 until childCount) {
            val child = container.getChild(i) ?: continue
            if (UninstallGuardMatcher.textMentionsAction(child.text?.toString()) ||
                UninstallGuardMatcher.textMentionsAction(child.contentDescription?.toString())
            ) {
                return true
            }
            // Check 1 level deeper (e.g., button bar LinearLayout holding Cancel / Uninstall buttons)
            val subCount = child.childCount
            if (subCount in 1..4) {
                for (j in 0 until subCount) {
                    val sub = child.getChild(j) ?: continue
                    if (UninstallGuardMatcher.textMentionsAction(sub.text?.toString()) ||
                        UninstallGuardMatcher.textMentionsAction(sub.contentDescription?.toString())
                    ) {
                        return true
                    }
                }
            }
        }
        return false
    }

    private fun isTargetingSelfUninstallOrDisable(
        event: AccessibilityEvent,
        eventTexts: List<String>,
        assumeSelfFromRecentLongPress: Boolean = false
    ): Boolean {
        var mentionsSelf = assumeSelfFromRecentLongPress
        var mentionsAction = false
        val selfLabelsLower = getSelfLabelsLower()

        fun checkText(raw: String) {
            if (raw.isBlank()) return
            if (!mentionsSelf && UninstallGuardMatcher.textMentionsSelf(raw, selfLabelsLower)) {
                mentionsSelf = true
            }
            if (!mentionsAction && UninstallGuardMatcher.textMentionsAction(raw)) {
                mentionsAction = true
            }
        }

        // 1. Check event text directly (fastest — catches dialog titles like "Uninstall System Guard?")
        eventTexts.forEach { checkText(it) }
        if (mentionsSelf && mentionsAction) return true

        // 2. Inspect ONLY the exact window that fired this event (works in Split-Screen, Floating Window & Dialogs!)
        val activeRoot = resolveTargetWindowRoot(event) ?: return false

        // 3. Fast native C++ text search within THIS window only (skipping Device Owner "managed by" banners!)
        if (!mentionsSelf) {
            for (label in cachedQueryLabels) {
                val found = try { activeRoot.findAccessibilityNodeInfosByText(label) } catch (_: Throwable) { null }
                if (!found.isNullOrEmpty() && found.any { n ->
                        val t = try { n.text?.toString() } catch (_: Throwable) { null }
                        val cd = try { n.contentDescription?.toString() } catch (_: Throwable) { null }
                        UninstallGuardMatcher.textMentionsSelf(t, selfLabelsLower) ||
                            UninstallGuardMatcher.textMentionsSelf(cd, selfLabelsLower)
                    }
                ) {
                    mentionsSelf = true
                    break
                }
            }
        }
        if (!mentionsAction) {
            for (q in UninstallGuardMatcher.NATIVE_ACTION_QUERIES) {
                val found = try { activeRoot.findAccessibilityNodeInfosByText(q) } catch (_: Exception) { null }
                if (!found.isNullOrEmpty()) {
                    mentionsAction = true
                    break
                }
            }
        }
        if (mentionsSelf && mentionsAction) return true

        // 4. Fallback BFS for contentDescription-only nodes within THIS window only
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(activeRoot)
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
