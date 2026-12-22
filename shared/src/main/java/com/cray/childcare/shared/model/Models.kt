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
    SHORT_BREAK,
    FAMILY_TIME
}

enum class TimeRequestStatus {
    PENDING,
    APPROVED,
    DENIED
}

data class TimeExtensionRequest(
    val id: String = UUID.randomUUID().toString(),
    val requestedMinutes: Int = 10,
    val reason: String = "",
    val deviceId: String = "",
    val deviceName: String = "",
    val status: TimeRequestStatus = TimeRequestStatus.PENDING,
    val timestamp: Long = System.currentTimeMillis()
)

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

enum class MathDifficulty(val displayName: String, val ageRange: String) {
    EASY("Easy", "Age 5–7"),
    MEDIUM("Medium", "Age 8–10"),
    HARD("Hard", "Age 11–13"),
    EXPERT("Expert", "Age 14+")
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
    val profilePhotoBase64: String = "",
    val profilePhotoUpdatedAtMs: Long = 0L,
    val dailyLimitMinutes: Int = 60,
    val perDayLimitMinutes: Map<String, Int> = emptyMap(),
    val usedSecondsToday: Long = 0L,
    val bonusMinutesToday: Int = 0,
    val bonusMinutesDate: String = "",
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
    val forceLockedAtMs: Long = 0L,
    val studyModeUntilMs: Long = 0L,
    val familyModeUntilMs: Long = 0L,
    val familyModeMessage: String = "🍽️ Family / Dinner Time! Come join Mom & Dad!",
    val autoBlockNewApps: Boolean = false,
    val latestTimeRequest: TimeExtensionRequest? = null,
    val starsBalance: Int = 0,
    val minutesPerStar: Int = 10,
    val usageResetAtMs: Long = 0L,
    val mockingMessage: String = "Haha! Time's up! Go play outside!",
    val bedtimeMessage: String = "🌙 Bedtime! Put the tablet away & go brush your teeth! 🪥😴",
    val parentLockMessage: String = "🔒 Locked by Mom / Dad! Please come talk to your parents! ❤️",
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
    val mathDifficulty: MathDifficulty = MathDifficulty.MEDIUM,
    val rewardMode: RewardMode = RewardMode.BOTH,
    val reviewSheet: ReviewSheet? = null,
    val latestVoiceAnnouncement: VoiceAnnouncement? = null,
    val latestChildVoiceReply: VoiceAnnouncement? = null,
    val faceEmbeddings: List<List<Float>> = emptyList(),
    val blockedPackages: List<String> = emptyList(),
    val allowedPackages: List<String> = emptyList(),
    val countedPackages: List<String> = emptyList(),
    val perAppLimitsMinutes: Map<String, Int> = emptyMap(),
    val perAppUsedSecondsToday: Map<String, Long> = emptyMap(),
    val topAppsSecondsToday: Map<String, Long> = emptyMap(),
    val dailyHistoryMinutes: Map<String, Int> = emptyMap(),
    val dailyAppHistoryMinutes: Map<String, Map<String, Int>> = emptyMap(),
    val lastUpdatedDate: String = LocalDate.now().toString()
) {
    fun effectiveBedtimeMessage(): String {
        val raw: String? = bedtimeMessage
        return if (raw.isNullOrBlank()) "🌙 Bedtime! Put the tablet away & go brush your teeth! 🪥😴" else raw
    }

    fun effectiveParentLockMessage(): String {
        val raw: String? = parentLockMessage
        return if (raw.isNullOrBlank()) "🔒 Locked by Mom / Dad! Please come talk to your parents! ❤️" else raw
    }

    fun effectivePerAppUsedSecondsToday(today: String = LocalDate.now().toString()): Map<String, Long> {
        val raw: Map<String, Long>? = perAppUsedSecondsToday
        return if (lastUpdatedDate == today) (raw ?: emptyMap()) else emptyMap()
    }

    fun effectiveTopAppsSecondsToday(today: String = LocalDate.now().toString()): Map<String, Long> {
        val raw: Map<String, Long>? = topAppsSecondsToday
        return if (lastUpdatedDate == today) (raw ?: emptyMap()) else emptyMap()
    }

    fun effectiveCountedPackages(): List<String> {
        val raw: List<String>? = countedPackages
        return raw ?: emptyList()
    }

    fun effectivePerDayLimitMinutes(): Map<String, Int> {
        val raw: Map<String, Int>? = perDayLimitMinutes
        return raw ?: emptyMap()
    }

    fun effectiveAllowedTimeWindows(): List<AllowedTimeWindow> {
        val raw: List<AllowedTimeWindow>? = allowedTimeWindows
        return raw ?: emptyList()
    }

    /**
     * Returns true if [pkg] should count toward Shared Today screen time and break timers.
     * - Free / Study apps (allowedPackages) never count.
     * - If the parent explicitly selected Counted Apps (countedPackages is non-empty),
     *   ONLY those selected APKs (plus any per-app time-limited APKs) count!
     * - Otherwise (default when countedPackages is empty), all normal non-Free user apps count.
     */
    fun shouldCountPackage(pkg: String): Boolean {
        if (pkg.isBlank()) return false
        if (allowedPackages.contains(pkg)) return false
        val explicit = effectiveCountedPackages()
        if (explicit.isEmpty()) return true
        return explicit.contains(pkg) || perAppLimitsMinutes.containsKey(pkg)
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
    fun effectiveUsedSecondsToday(today: String = LocalDate.now().toString()): Long {
        return if (lastUpdatedDate == today) usedSecondsToday else 0L
    }

    fun effectiveBonusMinutesToday(today: String = LocalDate.now().toString()): Int {
        val bDate: String? = bonusMinutesDate
        return if (!bDate.isNullOrBlank()) {
            if (bDate == today) bonusMinutesToday else 0
        } else {
            if (lastUpdatedDate == today) bonusMinutesToday else 0
        }
    }

    /**
     * Returns a copy normalized to [today]:
     * - If [lastUpdatedDate] is from a previous day, resets all per-day counters
     *   (`usedSecondsToday`, `bonusMinutesToday`, `bonusMinutesDate`, `perAppUsedSecondsToday`,
     *   `topAppsSecondsToday`) and stamps `lastUpdatedDate = today`.
     * - Even if [lastUpdatedDate] is already [today], clears stale `bonusMinutesToday` if
     *   `bonusMinutesDate` belongs to a different day.
     */
    fun normalizedForDate(today: String = LocalDate.now().toString()): ChildProfile {
        val bDate: String? = bonusMinutesDate
        if (lastUpdatedDate != today) {
            return copy(
                usedSecondsToday = 0L,
                bonusMinutesToday = 0,
                bonusMinutesDate = "",
                perAppUsedSecondsToday = emptyMap(),
                topAppsSecondsToday = emptyMap(),
                lastUpdatedDate = today
            )
        }
        if (!bDate.isNullOrBlank() && bDate != today && bonusMinutesToday != 0) {
            return copy(
                bonusMinutesToday = 0,
                bonusMinutesDate = ""
            )
        }
        return this
    }

    fun effectiveDailyLimitMinutes(date: LocalDate = LocalDate.now()): Int {
        val key = dayOfWeekKey(date)
        return (effectivePerDayLimitMinutes()[key] ?: dailyLimitMinutes).coerceIn(15, 360)
    }

    companion object {
        fun dayOfWeekKey(date: LocalDate = LocalDate.now()): String = when (date.dayOfWeek) {
            java.time.DayOfWeek.MONDAY -> "MON"
            java.time.DayOfWeek.TUESDAY -> "TUE"
            java.time.DayOfWeek.WEDNESDAY -> "WED"
            java.time.DayOfWeek.THURSDAY -> "THU"
            java.time.DayOfWeek.FRIDAY -> "FRI"
            java.time.DayOfWeek.SATURDAY -> "SAT"
            java.time.DayOfWeek.SUNDAY -> "SUN"
        }
    }

    fun totalAllowedSeconds(date: LocalDate = LocalDate.now()): Long {
        return (effectiveDailyLimitMinutes(date) + effectiveBonusMinutesToday(date.toString())).coerceAtLeast(1) * 60L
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

    fun effectiveWeekendBedtimeStartHour(): Int =
        if (weekendBedtimeStartHour in 1..23) weekendBedtimeStartHour else 22

    fun effectiveWeekendBedtimeEndHour(): Int =
        if (weekendBedtimeEndHour in 1..23) weekendBedtimeEndHour else 8

    fun effectiveBreakAfterMinutes(): Int =
        if (breakAfterMinutes in 5..240) breakAfterMinutes else 60

    fun effectiveBreakDurationMinutes(): Int =
        if (breakDurationMinutes in 1..60) breakDurationMinutes else 10

    fun isBedtimeNow(now: LocalTime = LocalTime.now(), date: LocalDate = LocalDate.now()): Boolean {
        if (!bedtimeEnabled) return false
        val dow = date.dayOfWeek
        val isWeekendEvening = weekendBedtimeEnabled &&
            (dow == java.time.DayOfWeek.FRIDAY || dow == java.time.DayOfWeek.SATURDAY)
        val isWeekendMorning = weekendBedtimeEnabled &&
            (dow == java.time.DayOfWeek.SATURDAY || dow == java.time.DayOfWeek.SUNDAY)

        val startH = if (isWeekendEvening) effectiveWeekendBedtimeStartHour() else bedtimeStartHour
        val endH = if (isWeekendMorning) effectiveWeekendBedtimeEndHour() else bedtimeEndHour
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
        val windows = effectiveAllowedTimeWindows()
        if (!allowedTimeWindowsEnabled || windows.isEmpty()) return false
        return windows.none { it.contains(now) }
    }

    /**
     * Returns true when bedtime is enabled, we are currently past today's morning bedtime unlock time
     * (i.e. bedtime has finished for today), and the manual parent lock was placed BEFORE that unlock time.
     * This guarantees a parent lock placed yesterday / last night auto-unlocks after bedtime finishes tomorrow!
     */
    fun didBedtimeEndAfter(
        lockedAtMs: Long,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: java.time.ZoneId = java.time.ZoneId.systemDefault()
    ): Boolean {
        if (!bedtimeEnabled) return false
        val nowZdt = java.time.Instant.ofEpochMilli(nowMs).atZone(zoneId)
        val today = nowZdt.toLocalDate()
        val nowTime = nowZdt.toLocalTime()
        if (isBedtimeNow(nowTime, today)) return false

        val dow = today.dayOfWeek
        val isWeekendMorning = weekendBedtimeEnabled &&
            (dow == java.time.DayOfWeek.SATURDAY || dow == java.time.DayOfWeek.SUNDAY)
        val endH = (if (isWeekendMorning) effectiveWeekendBedtimeEndHour() else bedtimeEndHour).coerceIn(0, 23)
        val endM = bedtimeEndMinute.coerceIn(0, 59)
        val todayBedtimeEndMs = today.atTime(endH, endM).atZone(zoneId).toInstant().toEpochMilli()

        if (nowMs < todayBedtimeEndMs) return false
        if (lockedAtMs <= 0L) {
            return lastUpdatedDate.isNotBlank() && lastUpdatedDate < today.toString()
        }
        return lockedAtMs < todayBedtimeEndMs
    }

    fun effectiveForceLocked(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!forceLocked) return false
        return !didBedtimeEndAfter(forceLockedAtMs, nowMs)
    }

    fun isStudyModeActive(nowMs: Long = System.currentTimeMillis()): Boolean = studyModeUntilMs > nowMs

    fun isFamilyModeActive(nowMs: Long = System.currentTimeMillis()): Boolean = familyModeUntilMs > nowMs

    fun currentLockReason(): LockReason = when {
        effectiveForceLocked() -> LockReason.REMOTE_LOCK
        isFamilyModeActive() -> LockReason.FAMILY_TIME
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
        return formatMinutesCompact(effectiveDailyLimitMinutes(date) + effectiveBonusMinutesToday(date.toString()))
    }

    fun formattedBaseDailyLimit(date: LocalDate = LocalDate.now()): String {
        return formatMinutesCompact(effectiveDailyLimitMinutes(date))
    }

    fun formattedBonusTimeToday(today: String = LocalDate.now().toString()): String {
        val bonus = effectiveBonusMinutesToday(today)
        return if (bonus > 0) "+${formatMinutesCompact(bonus)}" else "0m"
    }

    fun formattedAllowedTimeBreakdown(date: LocalDate = LocalDate.now()): String {
        val baseMins = effectiveDailyLimitMinutes(date)
        val bonusMins = effectiveBonusMinutesToday(date.toString())
        val baseText = formatMinutesCompact(baseMins)
        return if (bonusMins > 0) "$baseText (+${formatMinutesCompact(bonusMins)} bonus)" else baseText
    }

    private fun formatMinutesCompact(totalMins: Int): String {
        val clamped = totalMins.coerceAtLeast(0)
        val hrs = clamped / 60
        val remMins = clamped % 60
        return when {
            hrs > 0 && remMins > 0 -> "${hrs}h ${remMins}m"
            hrs > 0 -> "${hrs}h"
            else -> "${clamped}m"
        }
    }
}

enum class DeviceCommandType {
    NONE,
    STOP_CURRENT_APP,
    VOLUME_UP,
    VOLUME_DOWN,
    VOLUME_MUTE,
    SHOW_MESSAGE,
    RING_DEVICE,
    UNLOCK_NOW,
    START_VIDEO_CALL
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
    val remoteForceLockAtMs: Long = 0L,
    val currentForegroundApp: String = "",
    val activeRunningApps: List<String> = emptyList(),
    val batteryPercent: Int = 100,
    val cameraMonitoringActive: Boolean = false,
    val faceRecognitionRequired: Boolean = true,
    val assignedChildId: String? = null,
    val assignedChildName: String? = null,
    val iconHidden: Boolean = false,
    val uninstallProtected: Boolean = true,
    val installedApps: List<InstalledAppInfo> = emptyList(),
    val newlyInstalledApps: List<InstalledAppInfo> = emptyList(),
    val mediaVolumePercent: Int = -1,
    val latestCommand: DeviceRemoteCommand? = null,
    val dailyUsageDate: String = LocalDate.now().toString(),
    val dailyUsedSecondsByChild: Map<String, Long> = emptyMap(),
    val dailySlotBitsByChild: Map<String, String> = emptyMap()
) {
    // Allow up to 10 minutes so screen-locked tablets in Android/HyperOS Doze mode (9-min OS alarm floor) stay Online
    fun isOnline(): Boolean = (System.currentTimeMillis() - lastSeenTimestamp) < 600_000L

    fun effectiveRemoteForceLock(child: ChildProfile?, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!remoteForceLock) return false
        if (child != null && child.didBedtimeEndAfter(remoteForceLockAtMs, nowMs)) return false
        return true
    }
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
    MATH_REWARD_EARNED,
    TIME_REQUEST_SENT,
    NEW_APP_INSTALLED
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
