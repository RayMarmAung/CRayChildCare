package com.cray.childcare.shared.model

/**
 * Pure-Kotlin classifier and text matcher for CRayChild uninstall/tamper protection.
 * Covers standard Android plus Xiaomi HyperOS / MIUI (e.g., Mi Pad 8 Pro),
 * Samsung, Honor/Huawei, and Oppo/ColorOS system packages, dialogs, and locales
 * (English, Myanmar/Burmese, Simplified Chinese).
 */
object UninstallGuardMatcher {

    enum class PackageRole {
        INSTALLER,
        SETTINGS,
        LAUNCHER,
        SYSTEM_DIALOG,
        OTHER
    }

    private val INSTALLER_PACKAGES = setOf(
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.samsung.android.packageinstaller",
        "com.miui.packageinstaller",
        "com.xiaomi.packageinstaller",
        "com.huawei.packageinstaller",
        "com.hihonor.packageinstaller",
        "com.oplus.packageinstaller",
        "com.coloros.packageinstaller"
    )

    private val SETTINGS_PACKAGES = setOf(
        "com.android.settings",
        "com.miui.securitycenter",
        "com.miui.securityadd",
        "com.miui.cleanmaster",
        "com.xiaomi.mipicks",
        "com.xiaomi.market",
        "com.xiaomi.discover",
        "com.android.vending",
        "com.huawei.systemmanager",
        "com.hihonor.systemmanager",
        "com.coloros.safecenter",
        "com.samsung.android.lool"
    )

    private val LAUNCHER_PACKAGES = setOf(
        "com.miui.home",
        "com.mi.android.globallauncher",
        "com.miui.miuilite",
        "com.xiaomi.launcher"
    )

    private val ACTION_SUBSTRINGS_LOWER = listOf(
        // English: Specific Uninstall, Force Stop, Clear Data, Deactivate, Stop Accessibility
        "uninstall",
        "force stop",
        "clear data",
        "clear all data",
        "clear storage",
        "do you want to uninstall",
        // English: Device Admin & Accessibility Service disable
        "deactivate",
        "use craychild",
        "use system guard",
        "stop craychild",
        "stop system guard",
        // Myanmar (Burmese)
        "ဖြုတ်",
        "ဒေတာရှင်း",
        // Simplified Chinese (Xiaomi CN ROM)
        "卸载",
        "强行停止",
        "取消激活",
        "清除数据",
        "清除全部数据",
        "停止使用"
    )

    /**
     * Queries used with AccessibilityNodeInfo.findAccessibilityNodeInfosByText()
     * for fast native C++ tree lookup.
     */
    val NATIVE_ACTION_QUERIES = listOf(
        "Uninstall",
        "Force stop",
        "Clear data",
        "Deactivate",
        "Use CRayChild",
        "Use System Guard",
        "Stop CRayChild",
        "Stop System Guard",
        "ဖြုတ်",
        "卸载",
        "强行停止",
        "取消激活"
    )

    fun isLauncherPackage(packageName: String): Boolean {
        val lower = packageName.lowercase()
        return LAUNCHER_PACKAGES.contains(lower) ||
            lower.contains("launcher") ||
            lower.contains(".home") ||
            lower.contains("trebuchet")
    }

    fun classifyPackage(packageName: String): PackageRole {
        val lower = packageName.lowercase()
        if (lower.isBlank()) return PackageRole.OTHER
        if (INSTALLER_PACKAGES.contains(lower) ||
            lower.contains("packageinstaller") ||
            lower.contains("appinstaller") ||
            lower.contains("uninstaller")
        ) {
            return PackageRole.INSTALLER
        }
        if (SETTINGS_PACKAGES.contains(lower) ||
            lower.contains("settings") ||
            lower.contains("securitycenter") ||
            lower.contains("securityadd") ||
            lower.contains("cleanmaster") ||
            lower.contains("systemmanager") ||
            lower.contains("safecenter") ||
            lower.contains("appdetail")
        ) {
            return PackageRole.SETTINGS
        }
        if (isLauncherPackage(lower)) {
            return PackageRole.LAUNCHER
        }
        if (lower == "android") {
            return PackageRole.SYSTEM_DIALOG
        }
        return PackageRole.OTHER
    }

    /**
     * Returns true if the AccessibilityEvent className represents a modal dialog,
     * alert dialog, uninstall prompt, or popup menu (as opposed to the full Home screen grid).
     */
    fun isDialogOrPopupClass(className: String?): Boolean {
        val lower = className?.lowercase().orEmpty()
        if (lower.isBlank()) return false
        return lower.contains("dialog") ||
            lower.contains("popup") ||
            lower.contains("uninstall") ||
            lower.contains("delete") ||
            lower.contains("bottomsheet") ||
            lower.contains("actionmenu") ||
            lower.contains("shortcutmenu") ||
            lower.contains("sheet")
    }

    fun buildSelfLabels(appLabel: String?, packageName: String): List<String> {
        return listOfNotNull(
            appLabel?.trim(),
            "System Guard",
            "CRayChild",
            "CRay Child",
            "CRayChild Screen Lock Guard",
            "CRayChild Uninstall Protection",
            packageName
        )
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }
    }

    fun isDeviceOwnerManagedBanner(raw: String?): Boolean {
        val s = raw?.lowercase().orEmpty()
        if (s.isBlank()) return false
        return s.contains("managed by") ||
            s.contains("belongs to") ||
            s.contains("your organization") ||
            s.contains("it admin") ||
            s.contains("由") && s.contains("管理")
    }

    fun textMentionsSelf(raw: String?, selfLabelsLower: List<String>): Boolean {
        val s = raw?.lowercase().orEmpty()
        if (s.isBlank()) return false
        if (isDeviceOwnerManagedBanner(s)) return false
        return selfLabelsLower.any { s.contains(it) } ||
            s.contains("childlockaccessibility") ||
            s.contains("childdeviceadmin")
    }

    fun textMentionsAction(raw: String?): Boolean {
        val s = raw?.lowercase().orEmpty()
        if (s.isBlank()) return false
        return ACTION_SUBSTRINGS_LOWER.any { s.contains(it) }
    }

    /**
     * Returns true when a SINGLE text string mentions both CRayChild/System Guard
     * AND an uninstall/disable action (e.g., "Uninstall \"System Guard\"?").
     * Safe to check even inside a Launcher window because it cannot false-positive on other apps.
     */
    fun singleTextMentionsSelfAndAction(raw: String?, selfLabelsLower: List<String>): Boolean {
        if (raw.isNullOrBlank()) return false
        return textMentionsSelf(raw, selfLabelsLower) && textMentionsAction(raw)
    }

    /**
     * Evaluates a collection of strings (e.g., from an event or a single active dialog/window)
     * to determine whether it targets uninstalling, force-stopping, clearing data, or disabling
     * CRayChild / System Guard.
     */
    fun matchesSelfTamperTexts(
        texts: Iterable<String>,
        selfLabelsLower: List<String>,
        assumeSelf: Boolean = false
    ): Boolean {
        var mentionsSelf = assumeSelf
        var mentionsAction = false
        for (raw in texts) {
            if (raw.isBlank()) continue
            if (!mentionsSelf && textMentionsSelf(raw, selfLabelsLower)) {
                mentionsSelf = true
            }
            if (!mentionsAction && textMentionsAction(raw)) {
                mentionsAction = true
            }
            if (mentionsSelf && mentionsAction) return true
        }
        return mentionsSelf && mentionsAction
    }

    /**
     * Decides whether a Launcher event should trigger a window-tree scan.
     * To avoid false positives when uninstalling OTHER apps on the Home screen,
     * we only scan the launcher's active window when:
     *  - the user recently long-pressed System Guard itself, OR
     *  - the event is a dialog/popup window (e.g., MIUI/HyperOS "Uninstall System Guard?" AlertDialog),
     *    whose window root contains only the dialog and NOT the background home screen icons.
     */
    fun shouldScanLauncherWindow(
        recentSelfLongPress: Boolean,
        eventClassName: String?,
        eventTexts: Iterable<String>,
        selfLabelsLower: List<String>
    ): Boolean {
        if (recentSelfLongPress) return true
        if (isDialogOrPopupClass(eventClassName)) return true
        // Also scan if the event itself already mentions both self and an action (e.g. dialog title)
        if (matchesSelfTamperTexts(eventTexts, selfLabelsLower, assumeSelf = false)) return true
        return false
    }
}
