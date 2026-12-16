package com.cray.childcare.shared.model

/**
 * Shared filter for Android system / OEM / gesture / keyboard / launcher packages
 * that should NOT be counted toward screen time or shown in Top Apps / Activity reports.
 */
object SystemAppFilter {

    private val IGNORED_EXACT = setOf(
        "android",
        "com.cray.childcare.child",
        "com.cray.childcare.admin",
        "com.android.systemui",
        "com.android.settings",
        "com.android.shell",
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller",
        "com.miui.packageinstaller",
        "com.samsung.android.packageinstaller",
        "com.android.documentsui",
        "com.google.android.documentsui",
        "com.android.keyguard",
        "com.miui.home",
        "com.miui.securitycenter",
        "com.miui.powerkeeper",
        "com.miui.touchassistant",
        "com.miui.freeform",
        "com.miui.core",
        "com.miui.guardprovider",
        "com.miui.screenshot",
        "com.miui.notification",
        "com.hihonor.android.launcher",
        "com.huawei.android.launcher",
        "com.hihonor.systemmanager",
        "com.huawei.systemmanager",
        "com.hihonor.hiboard",
        "com.huawei.hiboard",
        "com.hihonor.awareness",
        "com.hihonor.android.totemweather",
        "com.hihonor.android.thememanager",
        "com.hihonor.controlcenter",
        "com.hihonor.systemui"
    )

    private val IGNORED_SUBSTRINGS = listOf(
        "launcher",
        ".home",
        "systemui",
        "gesture",
        "navibar",
        "navigationbar",
        "inputmethod",
        "keyboard",
        "keyguard",
        "lockscreen",
        "recents",
        "statusbar",
        "screenshot",
        "touchassistant",
        "freeform",
        "splitscreen",
        "wallpaper",
        "permissioncontroller",
        "packageinstaller",
        "controlcenter",
        "systemmanager",
        "securitycenter",
        "powerkeeper",
        "hiboard",
        ".ime",
        ".aod",
        "com.android.providers."
    )

    fun isSystemOrNonUserPackage(pkg: String): Boolean {
        if (pkg.isBlank()) return true
        val lower = pkg.lowercase().trim()
        if (IGNORED_EXACT.contains(lower)) return true
        return IGNORED_SUBSTRINGS.any { lower.contains(it) }
    }
}
