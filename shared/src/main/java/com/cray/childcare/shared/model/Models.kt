package com.cray.childcare.shared.model

import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID

enum class MockingStyle(val displayName: String, val emoji: String) {
    TONGUE_OUT("Cheeky Tongue", "😜"),
    SILLY_WINK("Silly Wink", "🤪"),
    LAUGHING_CLOWN("Giggling Clown", "🤡"),
    SLEEPY_OWL("Sleepy Bedtime", "🦉"),
    COMO_CHICK("Como Chick", "🐤"),
    LARVA_RED("Larva Red", "🐛"),
    LARVA_YELLOW("Larva Yellow", "💛"),
    CHEEKY_BUNNY("Cheeky Bunny", "🐰"),
    SILLY_FROG("Silly Frog", "🐸")
}

enum class LockWallpaper(val displayName: String, val emoji: String, val previewColorHex: Long) {
    PINK_CHICKS("Pink Chicks", "🐣", 0xFFF8BBD0),
    COMO_GARDEN("Como Garden", "🐤", 0xFFFFF59D),
    LARVA_DUO("Larva Duo", "🐛", 0xFFFFCDD2),
    BUNNY_MEADOW("Bunny Meadow", "🐰", 0xFFF3E5F5),
    FROG_POND("Frog Pond", "🐸", 0xFFC8E6C9),
    RAINBOW_HEARTS("Rainbow Hearts", "🌈", 0xFFE1BEE7),
    SKY_CLOUDS("Sky Clouds", "☁️", 0xFFB3E5FC),
    MINT_STARS("Mint Stars", "✨", 0xFFB2DFDB),
    SUNSET_CANDY("Candy", "🍬", 0xFFFFCCBC),
    NIGHT_GALAXY("Night Galaxy", "🌙", 0xFF3B1E7A)
}

enum class LockReason {
    NONE,
    TIME_UP,
    BEDTIME,
    REMOTE_LOCK,
    PROHIBITED_APP,
    APP_TIME_UP,
    CAMERA_TAMPER,
    SHORT_BREAK
}

data class InstalledAppInfo(
    val packageName: String = "",
    val appName: String = ""
)

data class VoiceAnnouncement(
    val id: String = UUID.randomUUID().toString(),
    val senderName: String = "Mom / Dad",
    val textMessage: String = "",
    val audioPcmGzipBase64: String = "",
    val sampleRate: Int = 8000,
    val timestamp: Long = System.currentTimeMillis(),
    val targetDeviceId: String = ""
)

enum class RewardMode(val displayName: String) {
    MATH_QUIZ("Math Quiz"),
    REVIEW_SHEET("Class Review Sheet (PDF)"),
    BOTH("Both (Child Chooses)")
}

data class ReviewSheet(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "Class Review Sheet",
    val pageImageBase64: String = "",
    val answerKey: List<String> = emptyList(),
    val updatedAt: Long = System.currentTimeMillis()
) {
    fun isReady(): Boolean = pageImageBase64.isNotBlank() && answerKey.isNotEmpty()
}

data class AllowedTimeWindow(
    val startHour: Int = 7,
    val startMinute: Int = 0,
    val endHour: Int = 10,
    val endMinute: Int = 0
) {
    fun contains(now: LocalTime = LocalTime.now()): Boolean {
        val curMin = now.hour * 60 + now.minute
        val startMin = startHour.coerceIn(0, 23) * 60 + startMinute.coerceIn(0, 59)
        val endMin = endHour.coerceIn(0, 23) * 60 + endMinute.coerceIn(0, 59)
        return if (startMin <= endMin) {
            curMin in startMin until endMin
        } else {
            curMin >= startMin || curMin < endMin
        }
    }

    fun formatted(): String = "${format12h(startHour, startMinute)} – ${format12h(endHour, endMinute)}"

    companion object {
        fun format12h(h: Int, m: Int = 0): String {
            val amPm = if (h < 12) "AM" else "PM"
            val h12 = when {
                h == 0 -> 12
                h > 12 -> h - 12
                else -> h
            }
            return if (m == 0) "$h12 $amPm" else String.format("%d:%02d %s", h12, m, amPm)
        }
    }
}

data class ChildProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String = "",
    val avatarColorHex: Long = 0xFF6C63FF,
    val dailyLimitMinutes: Int = 60,
    val perDayLimitMinutes: Map<String, Int> = emptyMap(),
    val usedSecondsToday: Long = 0L,
    val bonusMinutesToday: Int = 0,
    val bedtimeEnabled: Boolean = true,
    val bedtimeStartHour: Int = 21,
    val bedtimeStartMinute: Int = 0,
    val bedtimeEndHour: Int = 7,
    val bedtimeEndMinute: Int = 0,
    val weekendBedtimeEnabled: Boolean = false,
    val weekendBedtimeStartHour: Int = 22,
    val weekendBedtimeEndHour: Int = 8,
    val allowedTimeWindowsEnabled: Boolean = false,
    val allowedTimeWindows: List<AllowedTimeWindow> = emptyList(),
    val forceLocked: Boolean = false,
    val starsBalance: Int = 0,
    val minutesPerStar: Int = 10,
    val usageResetAtMs: Long = 0L,
    val mockingMessage: String = "Haha! Time's up! Go play outside!",
    val mockingStyle: MockingStyle = MockingStyle.TONGUE_OUT,
    val lockWallpaper: LockWallpaper = LockWallpaper.PINK_CHICKS,
    val soundEnabled: Boolean = true,
    val warningMinutesBeforeLock: Int = 15,
    val cameraCoverLockEnabled: Boolean = true,
    val breakEnabled: Boolean = true,
    val breakAfterMinutes: Int = 60,
    val breakDurationMinutes: Int = 10,
    val breakMessage: String = "Break time! Drink a glass of water & exercise 5 min before continuing! 💧🤸",
    val mathRewardEnabled: Boolean = true,
    val mathRewardMinutes: Int = 10,
    val mathRewardClaimedDate: String = "",
    val rewardMode: RewardMode = RewardMode.BOTH,
    val reviewSheet: ReviewSheet? = null,
    val latestVoiceAnnouncement: VoiceAnnouncement? = null,
    val latestChildVoiceReply: VoiceAnnouncement? = null,
    val faceEmbeddings: List<List<Float>> = emptyList(),
    val blockedPackages: List<String> = emptyList(),
    val allowedPackages: List<String> = emptyList(),
    val perAppLimitsMinutes: Map<String, Int> = emptyMap(),
    val perAppUsedSecondsToday: Map<String, Long> = emptyMap(),
    val topAppsSecondsToday: Map<String, Long> = emptyMap(),
    val dailyHistoryMinutes: Map<String, Int> = emptyMap(),
    val lastUpdatedDate: String = LocalDate.now().toString()
) {
    fun effectivePerAppUsedSecondsToday(): Map<String, Long> {
        val today = LocalDate.now().toString()
        return if (lastUpdatedDate == today) perAppUsedSecondsToday else emptyMap()
    }

    fun effectiveTopAppsSecondsToday(): Map<String, Long> {
        val today = LocalDate.now().toString()
        return if (lastUpdatedDate == today) topAppsSecondsToday else emptyMap()
    }

    fun isAppOverLimit(packageName: String): Boolean {
        val limitMin = perAppLimitsMinutes[packageName] ?: return false
        val usedSec = effectivePerAppUsedSecondsToday()[packageName] ?: 0L
        return usedSec >= limitMin * 60L
    }

    fun canClaimMathRewardToday(): Boolean {
        val today = LocalDate.now().toString()
        return mathRewardEnabled && mathRewardClaimedDate != today
    }
    fun effectiveUsedSecondsToday(): Long {
        val today = LocalDate.now().toString()
        return if (lastUpdatedDate == today) usedSecondsToday else 0L
    }

    fun effectiveBonusMinutesToday(): Int {
        val today = LocalDate.now().toString()
        return if (lastUpdatedDate == today) bonusMinutesToday else 0
    }

    fun effectiveDailyLimitMinutes(date: LocalDate = LocalDate.now()): Int {
        val key = when (date.dayOfWeek) {
            java.time.DayOfWeek.MONDAY -> "MON"
            java.time.DayOfWeek.TUESDAY -> "TUE"
            java.time.DayOfWeek.WEDNESDAY -> "WED"
            java.time.DayOfWeek.THURSDAY -> "THU"
            java.time.DayOfWeek.FRIDAY -> "FRI"
            java.time.DayOfWeek.SATURDAY -> "SAT"
            java.time.DayOfWeek.SUNDAY -> "SUN"
        }
        return (perDayLimitMinutes[key] ?: dailyLimitMinutes).coerceIn(15, 360)
    }

    fun totalAllowedSeconds(date: LocalDate = LocalDate.now()): Long {
        return (effectiveDailyLimitMinutes(date) + effectiveBonusMinutesToday()).coerceAtLeast(1) * 60L
    }

    fun remainingSeconds(): Long {
        return (totalAllowedSeconds() - effectiveUsedSecondsToday()).coerceAtLeast(0L)
    }

    fun progressFraction(): Float {
        val total = totalAllowedSeconds().toFloat()
        if (total <= 0f) return 1f
        return (effectiveUsedSecondsToday().toFloat() / total).coerceIn(0f, 1f)
    }

    fun isTimeUp(): Boolean = effectiveUsedSecondsToday() >= totalAllowedSeconds()

    fun isBedtimeNow(now: LocalTime = LocalTime.now(), date: LocalDate = LocalDate.now()): Boolean {
        if (!bedtimeEnabled) return false
        val dow = date.dayOfWeek
        val isWeekendEvening = weekendBedtimeEnabled &&
            (dow == java.time.DayOfWeek.FRIDAY || dow == java.time.DayOfWeek.SATURDAY)
        val isWeekendMorning = weekendBedtimeEnabled &&
            (dow == java.time.DayOfWeek.SATURDAY || dow == java.time.DayOfWeek.SUNDAY)

        val startH = if (isWeekendEvening) weekendBedtimeStartHour else bedtimeStartHour
        val endH = if (isWeekendMorning) weekendBedtimeEndHour else bedtimeEndHour
        val start = LocalTime.of(startH.coerceIn(0, 23), bedtimeStartMinute.coerceIn(0, 59))
        val end = LocalTime.of(endH.coerceIn(0, 23), bedtimeEndMinute.coerceIn(0, 59))
        return if (start.isAfter(end)) {
            // Overnight window e.g. 21:00 -> 07:00 (or Fri/Sat 22:00 -> Sat/Sun 08:00)
            !now.isBefore(start) || now.isBefore(end)
        } else {
            !now.isBefore(start) && now.isBefore(end)
        }
    }

    fun isOutsideAllowedWindows(now: LocalTime = LocalTime.now()): Boolean {
        if (!allowedTimeWindowsEnabled || allowedTimeWindows.isEmpty()) return false
        return allowedTimeWindows.none { it.contains(now) }
    }

    fun currentLockReason(): LockReason = when {
        forceLocked -> LockReason.REMOTE_LOCK
        isBedtimeNow() -> LockReason.BEDTIME
        isOutsideAllowedWindows() -> LockReason.BEDTIME
        isTimeUp() -> LockReason.TIME_UP
        else -> LockReason.NONE
    }

    fun shouldLockNow(): Boolean = currentLockReason() != LockReason.NONE

    fun formattedUsedTime(): String {
        val totalSecs = effectiveUsedSecondsToday()
        val hrs = totalSecs / 3600
        val mins = (totalSecs % 3600) / 60
        val secs = totalSecs % 60
        return when {
            hrs > 0 -> String.format("%dh %02dm %02ds", hrs, mins, secs)
            mins > 0 -> String.format("%dm %02ds", mins, secs)
            else -> "${secs}s"
        }
    }

    fun formattedAllowedTime(date: LocalDate = LocalDate.now()): String {
        val totalMins = effectiveDailyLimitMinutes(date) + effectiveBonusMinutesToday()
        val hrs = totalMins / 60
        val remMins = totalMins % 60
        return if (hrs > 0 && remMins > 0) "${hrs}h ${remMins}m"
        else if (hrs > 0) "${hrs}h"
        else "${totalMins}m"
    }
}

enum class DeviceCommandType {
    NONE,
    STOP_CURRENT_APP,
    VOLUME_UP,
    VOLUME_DOWN,
    VOLUME_MUTE,
    SHOW_MESSAGE
}

data class DeviceRemoteCommand(
    val id: String = UUID.randomUUID().toString(),
    val type: DeviceCommandType = DeviceCommandType.NONE,
    val message: String = "",
    val timestamp: Long = System.currentTimeMillis()
)

data class ManagedDevice(
    val deviceId: String = "",
    val deviceName: String = "",
    val manufacturer: String = "",
    val model: String = "",
    val lastSeenTimestamp: Long = System.currentTimeMillis(),
    val activeChildId: String? = null,
    val activeChildName: String? = null,
    val isLocked: Boolean = false,
    val remoteForceLock: Boolean = false,
    val currentForegroundApp: String = "",
    val activeRunningApps: List<String> = emptyList(),
    val batteryPercent: Int = 100,
    val cameraMonitoringActive: Boolean = false,
    val faceRecognitionRequired: Boolean = true,
    val assignedChildId: String? = null,
    val assignedChildName: String? = null,
    val iconHidden: Boolean = false,
    val installedApps: List<InstalledAppInfo> = emptyList(),
    val mediaVolumePercent: Int = -1,
    val latestCommand: DeviceRemoteCommand? = null,
    val dailyUsageDate: String = LocalDate.now().toString(),
    val dailyUsedSecondsByChild: Map<String, Long> = emptyMap(),
    val dailySlotBitsByChild: Map<String, String> = emptyMap()
) {
    fun isOnline(): Boolean = (System.currentTimeMillis() - lastSeenTimestamp) < 180_000L
}

enum class ActivityEventType {
    FACE_DETECTED,
    LOCKED_TIME_UP,
    LOCKED_BEDTIME,
    LOCKED_REMOTE,
    UNLOCKED_PIN,
    UNLOCKED_REMOTE,
    BONUS_TIME_ADDED,
    DEVICE_PAIRED,
    BLOCKED_APP_OPENED,
    WARNING_SHOWN,
    APP_LIMIT_REACHED,
    CAMERA_COVERED_TAMPER,
    PERMISSION_TAMPER,
    SHORT_BREAK_STARTED,
    SHORT_BREAK_ENDED,
    VOICE_CALL_SENT,
    MATH_REWARD_EARNED
}

data class ActivityLog(
    val id: String = UUID.randomUUID().toString(),
    val childId: String? = null,
    val childName: String? = null,
    val deviceId: String = "",
    val deviceName: String = "",
    val eventType: ActivityEventType = ActivityEventType.FACE_DETECTED,
    val message: String = "",
    val timestamp: Long = System.currentTimeMillis()
)

data class FamilySettings(
    val familyCode: String = "",
    val parentPin: String = "1234",
    val checkIntervalSeconds: Int = 15,
    val faceMatchThreshold: Float = 0.72f
)
