package com.cray.childcare.admin

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.cray.childcare.shared.model.ActivityEventType
import com.cray.childcare.shared.model.ActivityLog

/**
 * Posts local Android notifications on CRayAdmin whenever a child's device reports
 * an important event (Time's Up lock, Bedtime lock, Healthy Break, Blocked App,
 * Tamper/Uninstall attempt, Math Quiz solved, More Time request, New App installed, etc.).
 */
object AdminAlertNotifier {
    private const val CHANNEL_ID = "cray_admin_child_alerts"
    private const val CHANNEL_NAME = "Child Device Alerts"
    private const val PREFS_NAME = "cray_admin_alert_notifier"
    private const val KEY_NOTIFIED_IDS = "notified_log_ids"
    private const val KEY_INITIALIZED = "notifier_initialized"

    private val sessionStartedAtMs: Long = System.currentTimeMillis()
    private var hasSeededInitialLogs = false

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    CHANNEL_NAME,
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Alerts when a child's device locks (Time's Up, Bedtime, Break), requests time, or detects tampering."
                    enableVibration(true)
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    fun processIncomingLogs(context: Context, logs: List<ActivityLog>) {
        if (logs.isEmpty()) return
        ensureChannel(context)

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val alreadyNotified = prefs.getStringSet(KEY_NOTIFIED_IDS, emptySet())?.toMutableSet() ?: mutableSetOf()
        val wasInitialized = prefs.getBoolean(KEY_INITIALIZED, false)

        // First-ever launch: seed existing historical logs without spamming notifications
        if (!wasInitialized) {
            logs.forEach { if (it.id.isNotBlank()) alreadyNotified.add(it.id) }
            prefs.edit()
                .putStringSet(KEY_NOTIFIED_IDS, alreadyNotified.take(150).toSet())
                .putBoolean(KEY_INITIALIZED, true)
                .apply()
            hasSeededInitialLogs = true
            return
        }

        // On app restart, only notify for fresh events (within last 10 minutes) that weren't notified before
        val freshnessCutoffMs = if (!hasSeededInitialLogs) {
            hasSeededInitialLogs = true
            sessionStartedAtMs - 10 * 60_000L
        } else {
            sessionStartedAtMs - 10 * 60_000L
        }

        val newLogs = logs
            .filter { it.id.isNotBlank() && it.id !in alreadyNotified && it.timestamp >= freshnessCutoffMs }
            .sortedBy { it.timestamp }

        if (newLogs.isEmpty()) return

        var postedAny = false
        for (log in newLogs) {
            alreadyNotified.add(log.id)
            val content = formatNotification(log) ?: continue
            postNotification(context, log.id.hashCode(), content.first, content.second)
            postedAny = true
        }

        // Keep the persisted set bounded
        val trimmed = if (alreadyNotified.size > 200) {
            logs.mapNotNull { it.id.takeIf { id -> id.isNotBlank() } }.take(150).toSet() +
                newLogs.map { it.id }
        } else {
            alreadyNotified
        }
        prefs.edit().putStringSet(KEY_NOTIFIED_IDS, trimmed).apply()
        val _ignore = postedAny
    }

    private fun formatNotification(log: ActivityLog): Pair<String, String>? {
        val dev = log.deviceName.ifBlank { "Child's device" }
        val child = log.childName?.takeIf { it.isNotBlank() }
        val subject = when {
            child != null && !dev.contains(child, ignoreCase = true) -> "$child's $dev"
            else -> dev
        }

        return when (log.eventType) {
            ActivityEventType.LOCKED_TIME_UP ->
                "⏰ Time's Up — Locked" to "$subject locked due to daily time limit."
            ActivityEventType.LOCKED_BEDTIME ->
                "🌙 Bedtime — Locked" to "$subject locked due to bedtime."
            ActivityEventType.SHORT_BREAK_STARTED ->
                "💧 Healthy Break Started" to "$subject locked for a healthy short break."
            ActivityEventType.SHORT_BREAK_ENDED ->
                "✅ Healthy Break Finished" to "$subject auto-unlocked after short break."
            ActivityEventType.APP_LIMIT_REACHED ->
                "⏳ App Limit Reached" to (log.message.ifBlank { "$subject reached an app time limit." })
            ActivityEventType.BLOCKED_APP_OPENED ->
                "🚫 Blocked App Attempt" to (log.message.ifBlank { "Blocked app opened on $subject." })
            ActivityEventType.CAMERA_COVERED_TAMPER ->
                "📷 Camera Covered Alert" to (log.message.ifBlank { "Camera covered on $subject!" })
            ActivityEventType.PERMISSION_TAMPER ->
                "🛡️ Tamper / Uninstall Alert" to (log.message.ifBlank { "Tamper attempt detected on $subject!" })
            ActivityEventType.MATH_REWARD_EARNED ->
                "🧮 Math Quiz Solved!" to (log.message.ifBlank { "$subject earned bonus time via Math Quiz!" })
            ActivityEventType.TIME_REQUEST_SENT ->
                "🙋 More Time Requested" to (log.message.ifBlank { "${child ?: "Child"} asked for more time on $dev." })
            ActivityEventType.NEW_APP_INSTALLED ->
                "🆕 New App Installed" to (log.message.ifBlank { "New app installed on $subject." })
            ActivityEventType.UNLOCKED_PIN ->
                "🔓 Unlocked with Parent PIN" to (log.message.ifBlank { "$subject was unlocked with Parent PIN." })
            ActivityEventType.UNLOCKED_REMOTE -> {
                if (log.message.contains("Auto-unlocked", ignoreCase = true)) {
                    "🔓 Device Auto-Unlocked" to log.message
                } else {
                    null
                }
            }
            else -> null
        }
    }

    private fun postNotification(context: Context, notificationId: Int, title: String, body: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }

        val openIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pi = PendingIntent.getActivity(
            context,
            notificationId,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()

        try {
            NotificationManagerCompat.from(context).notify(notificationId, notification)
        } catch (_: SecurityException) {
        }
    }
}
