package com.cray.childcare.shared.model

import java.time.LocalDate

/**
 * Pure policy helpers shared between CRayChild and unit tests so lock retention,
 * lock message selection, and daily math-reward claim merging are 100% deterministic and testable.
 */
object LockPolicyHelper {

    /**
     * Returns true when the currently displayed lock overlay is locally enforced
     * (e.g. an active Healthy Short Break, Prohibited App, App Time Up, or Camera Tamper)
     * and must NOT be auto-dismissed by background device/child sync snapshots.
     */
    fun isLocalEnforcedLockActive(
        lastLockReason: LockReason,
        child: ChildProfile?,
        breakEndsAtMs: Long,
        nowMs: Long = System.currentTimeMillis()
    ): Boolean {
        return when (lastLockReason) {
            LockReason.SHORT_BREAK -> (child == null || child.breakEnabled) && nowMs < breakEndsAtMs
            LockReason.PROHIBITED_APP,
            LockReason.APP_TIME_UP,
            LockReason.CAMERA_TAMPER -> true
            else -> false
        }
    }

    /**
     * Resolves the appropriate lock screen message for a given [LockReason].
     * Keeps Daily Shared Limit (`mockingMessage`) and Bedtime Lock (`bedtimeMessage`) distinct.
     */
    fun resolveLockMessage(
        child: ChildProfile?,
        reason: LockReason,
        extraNote: String? = null
    ): String {
        return when {
            extraNote != null -> extraNote
            reason == LockReason.REMOTE_LOCK && child != null -> child.effectiveParentLockMessage()
            reason == LockReason.BEDTIME && child != null && !child.isBedtimeNow() && child.isOutsideAllowedWindows() -> {
                val windowsText = child.effectiveAllowedTimeWindows().joinToString(", ") { it.formatted() }
                if (windowsText.isNotBlank()) "🕒 Outside Allowed Hours! Allowed: $windowsText"
                else "🕒 Outside Allowed Hours! Please check back during allowed play time."
            }
            reason == LockReason.BEDTIME && child != null -> child.effectiveBedtimeMessage()
            reason == LockReason.SHORT_BREAK && child != null -> child.breakMessage.ifBlank {
                "Break time! Drink a glass of water & exercise 5 min before continuing! 💧🤸"
            }
            reason == LockReason.FAMILY_TIME && child != null -> child.familyModeMessage
            else -> child?.mockingMessage ?: "Haha! Time's up! Go play outside!"
        }
    }

    /**
     * Preserves a child's 1x/day math reward claim (and earned bonus minutes) if either the local
     * device or the remote snapshot has already recorded a claim for [today].
     */
    fun preserveTodayMathClaim(
        remote: ChildProfile,
        local: ChildProfile?,
        claimedLocallyInPrefs: Boolean,
        today: String = LocalDate.now().toString()
    ): ChildProfile {
        val claimedRemotely = remote.mathRewardClaimedDate == today
        if (claimedRemotely) return remote
        val claimedLocally = local?.mathRewardClaimedDate == today || claimedLocallyInPrefs
        if (!claimedLocally) return remote
        val mergedBonus = maxOf(remote.effectiveBonusMinutesToday(today), local?.effectiveBonusMinutesToday(today) ?: 0)
        return remote.normalizedForDate(today).copy(
            mathRewardClaimedDate = today,
            bonusMinutesToday = mergedBonus,
            bonusMinutesDate = if (mergedBonus > 0) today else "",
            lastUpdatedDate = today
        )
    }

    /**
     * Applies a screen-time tick for ALL simultaneously active user apps (e.g., split-screen or
     * PiP YouTube + Game at the same time):
     * - Wall-clock [ChildProfile.usedSecondsToday] increments ONCE by [deltaSeconds] (never double-counted!)
     * - Every active user app in [activePackages] is credited in [ChildProfile.topAppsSecondsToday],
     *   [ChildProfile.dailyAppHistoryMinutes] (powers the Pie Chart!), and [ChildProfile.perAppUsedSecondsToday].
     */
    fun applyMultiAppUsageIncrement(
        current: ChildProfile,
        deltaSeconds: Long,
        activePackages: List<String>,
        today: String = LocalDate.now().toString(),
        skipTotalUsedIncrement: Boolean = false
    ): ChildProfile {
        if (deltaSeconds <= 0L) return current
        val normalized = current.normalizedForDate(today)
        val baseUsed = normalized.usedSecondsToday
        val newUsedSeconds = if (skipTotalUsedIncrement) baseUsed else baseUsed + deltaSeconds
        val newUsedMinutes = (newUsedSeconds / 60L).toInt()
        val baseBonus = normalized.effectiveBonusMinutesToday(today)
        val baseBonusDate = if (baseBonus > 0) today else ""
        val basePerApp = normalized.perAppUsedSecondsToday.toMutableMap()
        val baseTopApps = normalized.topAppsSecondsToday.toMutableMap()

        val validPkgs = activePackages
            .filter { it.isNotBlank() && !SystemAppFilter.isSystemOrNonUserPackage(it) }
            .distinct()

        for (pkg in validPkgs) {
            baseTopApps[pkg] = (baseTopApps[pkg] ?: 0L) + deltaSeconds
            if (current.perAppLimitsMinutes.containsKey(pkg)) {
                basePerApp[pkg] = (basePerApp[pkg] ?: 0L) + deltaSeconds
            }
        }

        val history = current.dailyHistoryMinutes.toMutableMap()
        history[today] = newUsedMinutes
        val trimmedHistory = history.entries.sortedByDescending { it.key }.take(365).associate { it.key to it.value }

        val appHistory = (current.dailyAppHistoryMinutes ?: emptyMap()).toMutableMap()
        val todayAppMins = baseTopApps.entries
            .filter { it.value >= 60L }
            .sortedByDescending { it.value }
            .take(8)
            .associate { it.key to (it.value / 60L).toInt() }
        if (todayAppMins.isNotEmpty()) {
            appHistory[today] = todayAppMins
        }
        val trimmedAppHistory = appHistory.entries.sortedByDescending { it.key }.take(365).associate { it.key to it.value }

        return normalized.copy(
            usedSecondsToday = newUsedSeconds,
            bonusMinutesToday = baseBonus,
            bonusMinutesDate = baseBonusDate,
            perAppUsedSecondsToday = basePerApp,
            topAppsSecondsToday = baseTopApps,
            dailyHistoryMinutes = trimmedHistory,
            dailyAppHistoryMinutes = trimmedAppHistory,
            lastUpdatedDate = today
        )
    }
}
