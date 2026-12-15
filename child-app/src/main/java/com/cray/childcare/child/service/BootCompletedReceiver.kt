package com.cray.childcare.child.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.cray.childcare.shared.data.FamilyRepository

/**
 * Automatically restarts screen-time monitoring after device reboot if paired.
 */
class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED ||
            intent.action == Intent.ACTION_LOCKED_BOOT_COMPLETED
        ) {
            val repo = FamilyRepository(context)
            if (repo.getSavedFamilyCode().isNotBlank()) {
                val svcIntent = Intent(context, ScreenTimeMonitorService::class.java)
                ContextCompat.startForegroundService(context, svcIntent)
            }
        }
    }
}
