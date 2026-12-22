package com.cray.childcare.shared

import com.cray.childcare.shared.model.UninstallGuardMatcher
import com.cray.childcare.shared.model.UninstallGuardMatcher.PackageRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UninstallGuardMatcherTest {

    private val selfLabelsLower = UninstallGuardMatcher
        .buildSelfLabels("System Guard", "com.cray.childcare.child")
        .map { it.lowercase() }

    @Test
    fun classifiesXiaomiHyperOsAndStandardPackagesCorrectly() {
        assertEquals(PackageRole.LAUNCHER, UninstallGuardMatcher.classifyPackage("com.miui.home"))
        assertEquals(PackageRole.LAUNCHER, UninstallGuardMatcher.classifyPackage("com.mi.android.globallauncher"))
        assertEquals(PackageRole.INSTALLER, UninstallGuardMatcher.classifyPackage("com.miui.packageinstaller"))
        assertEquals(PackageRole.INSTALLER, UninstallGuardMatcher.classifyPackage("com.google.android.packageinstaller"))
        assertEquals(PackageRole.SETTINGS, UninstallGuardMatcher.classifyPackage("com.miui.securitycenter"))
        assertEquals(PackageRole.SETTINGS, UninstallGuardMatcher.classifyPackage("com.miui.cleanmaster"))
        assertEquals(PackageRole.SETTINGS, UninstallGuardMatcher.classifyPackage("com.xiaomi.mipicks"))
        assertEquals(PackageRole.SETTINGS, UninstallGuardMatcher.classifyPackage("com.android.settings"))
        assertEquals(PackageRole.SYSTEM_DIALOG, UninstallGuardMatcher.classifyPackage("android"))
        assertEquals(PackageRole.OTHER, UninstallGuardMatcher.classifyPackage("com.google.android.youtube"))
    }

    @Test
    fun blocksHyperOsLauncherDragToUninstallDialogWithoutLongPressEvent() {
        val dialogTexts = listOf("Uninstall \"System Guard\"?", "Cancel", "Uninstall")
        assertTrue(
            UninstallGuardMatcher.shouldScanLauncherWindow(
                recentSelfLongPress = false,
                eventClassName = "miuix.appcompat.app.AlertDialog",
                eventTexts = dialogTexts,
                selfLabelsLower = selfLabelsLower
            )
        )
        assertTrue(
            UninstallGuardMatcher.matchesSelfTamperTexts(
                texts = dialogTexts,
                selfLabelsLower = selfLabelsLower
            )
        )
    }

    @Test
    fun allowsUninstallingOtherAppsFromHyperOsLauncherDialog() {
        val otherAppDialogTexts = listOf("Uninstall \"Roblox\"?", "Cancel", "Uninstall")
        // Dialog class allows scanning the dialog window itself, but matcher must NOT block other apps!
        assertTrue(
            UninstallGuardMatcher.shouldScanLauncherWindow(
                recentSelfLongPress = false,
                eventClassName = "miuix.appcompat.app.AlertDialog",
                eventTexts = otherAppDialogTexts,
                selfLabelsLower = selfLabelsLower
            )
        )
        assertFalse(
            UninstallGuardMatcher.matchesSelfTamperTexts(
                texts = otherAppDialogTexts,
                selfLabelsLower = selfLabelsLower
            )
        )
    }

    @Test
    fun doesNotScanFullHomeScreenWhenIdleOrTouchingOtherApps() {
        assertFalse(
            UninstallGuardMatcher.shouldScanLauncherWindow(
                recentSelfLongPress = false,
                eventClassName = "com.miui.home.launcher.Launcher",
                eventTexts = listOf("Home screen 1 of 3"),
                selfLabelsLower = selfLabelsLower
            )
        )
    }

    @Test
    fun blocksAccessibilityServiceToggleAndStopDialogOnHyperOs() {
        // HyperOS Accessibility -> Downloaded apps -> CRayChild Screen Lock Guard
        assertTrue(
            UninstallGuardMatcher.matchesSelfTamperTexts(
                texts = listOf("CRayChild Screen Lock Guard", "Use CRayChild Screen Lock Guard"),
                selfLabelsLower = selfLabelsLower
            )
        )
        // Confirmation dialog: "Stop CRayChild Screen Lock Guard?"
        assertTrue(
            UninstallGuardMatcher.matchesSelfTamperTexts(
                texts = listOf("Stop CRayChild Screen Lock Guard?", "Cancel", "Stop"),
                selfLabelsLower = selfLabelsLower
            )
        )
    }

    @Test
    fun blocksDeviceAdminDeactivationAndAppInfoClearData() {
        assertTrue(
            UninstallGuardMatcher.matchesSelfTamperTexts(
                texts = listOf("CRayChild Uninstall Protection", "Deactivate this device admin app"),
                selfLabelsLower = selfLabelsLower
            )
        )
        assertTrue(
            UninstallGuardMatcher.matchesSelfTamperTexts(
                texts = listOf("System Guard", "Clear all data"),
                selfLabelsLower = selfLabelsLower
            )
        )
    }

    @Test
    fun blocksUninstallInChineseAndMyanmarLocales() {
        // Xiaomi CN ROM
        assertTrue(
            UninstallGuardMatcher.matchesSelfTamperTexts(
                texts = listOf("卸载“System Guard”？", "取消", "卸载"),
                selfLabelsLower = selfLabelsLower
            )
        )
        // Myanmar locale
        assertTrue(
            UninstallGuardMatcher.matchesSelfTamperTexts(
                texts = listOf("System Guard", "အက်ပ်ကို ဖြုတ်မလား"),
                selfLabelsLower = selfLabelsLower
            )
        )
    }

    @Test
    fun singleTextCheckCatchesInlineHyperOsDialogWithoutFalsePositives() {
        assertTrue(
            UninstallGuardMatcher.singleTextMentionsSelfAndAction(
                "Uninstall \"System Guard\"?",
                selfLabelsLower
            )
        )
        assertTrue(
            UninstallGuardMatcher.singleTextMentionsSelfAndAction(
                "卸载“System Guard”？",
                selfLabelsLower
            )
        )
        assertFalse(
            UninstallGuardMatcher.singleTextMentionsSelfAndAction(
                "Uninstall \"Roblox\"?",
                selfLabelsLower
            )
        )
        assertFalse(
            UninstallGuardMatcher.singleTextMentionsSelfAndAction(
                "System Guard",
                selfLabelsLower
            )
        )
    }

    @Test
    fun ignoresDeviceOwnerManagedBannerInNormalSettingsPages() {
        val normalSettingsWithBanner = listOf(
            "This device is managed by System Guard",
            "Wi-Fi",
            "Bluetooth",
            "Turn off",
            "Remove network"
        )
        assertFalse(
            UninstallGuardMatcher.matchesSelfTamperTexts(
                texts = normalSettingsWithBanner,
                selfLabelsLower = selfLabelsLower
            )
        )
    }
}
