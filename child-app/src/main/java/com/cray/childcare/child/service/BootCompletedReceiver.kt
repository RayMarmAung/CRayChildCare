package com.cray.childcare.child.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.cray.childcare.shared.data.FamilyRepository

/**
 * Automatically restarts screen-time monitoring after device reboot OR APK update,
 * and ensures the launcher alias is enabled on Android 10+ so tapping the icon opens
 * the Parent PIN screen instead of Android's App Info (Uninstall/Force Stop) screen.
 */
class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            // Re-enable launcher alias so tapping System Guard opens our Parent PIN screen
            LauncherIconHelper.setIconHidden(context, false)
        }
        if (action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_LOCKED_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            val repo = FamilyRepository(context)
            if (repo.getSavedFamilyCode().isNotBlank()) {
                try {
                    val svcIntent = Intent(context, ScreenTimeMonitorService::class.java)
                    ContextCompat.startForegroundService(context, svcIntent)
                } catch (_: Throwable) {
                }
            }
        }
    }
}
