package com.cray.childcare.shared

import com.cray.childcare.shared.model.ChildProfile
import com.cray.childcare.shared.model.ForegroundAppResolver
import com.cray.childcare.shared.model.LockPolicyHelper
import com.cray.childcare.shared.model.LockReason
import com.cray.childcare.shared.model.MathDifficulty
import com.cray.childcare.shared.model.MathQuizGenerator
import com.cray.childcare.shared.model.UsageEventKind
import com.cray.childcare.shared.model.UsageEventRecord
import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * Automated unit tests covering:
 * 1. Healthy Short Break lock retention (prevents instant auto-dismiss on sync/heartbeat)
 * 2. Strict 1x/day Math Quiz enforcement & stale-snapshot claim preservation
 * 3. 3-question age-suitable Math Quiz generator across EASY / MEDIUM / HARD / EXPERT
 * 4. Separate Daily Shared Limit vs Bedtime Lock messages (including legacy JSON safety)
 * 5. Uninstall Protected / Unprotected flag preservation across child heartbeats
 */
class NewFeaturesUnitTest {

    // =========================================================================
    // 1. HEALTHY SHORT BREAK — LOCK RETENTION POLICY
    // =========================================================================

    @Test
    fun shortBreakStaysLockedWhileActiveAndNotDismissedBySync() {
        val child = ChildProfile(id = "c1", name = "Phway Phway", breakEnabled = true, breakDurationMinutes = 10)
        val now = 1_000_000L
        val breakEndsAt = now + 5 * 60_000L

        assertTrue(
            "Active SHORT_BREAK must be retained so device/child sync cannot auto-dismiss it!",
            LockPolicyHelper.isLocalEnforcedLockActive(LockReason.SHORT_BREAK, child, breakEndsAt, now)
        )
    }

    @Test
    fun shortBreakAutoUnlocksWhenCountdownExpires() {
        val child = ChildProfile(id = "c1", name = "Phway Phway", breakEnabled = true)
        val breakEndsAt = 1_000_000L

        assertFalse(
            "Expired SHORT_BREAK must allow auto-unlock!",
            LockPolicyHelper.isLocalEnforcedLockActive(LockReason.SHORT_BREAK, child, breakEndsAt, breakEndsAt)
        )
        assertFalse(
            LockPolicyHelper.isLocalEnforcedLockActive(LockReason.SHORT_BREAK, child, breakEndsAt, breakEndsAt + 1000L)
        )
    }

    @Test
    fun shortBreakAutoUnlocksIfParentDisablesBreaks() {
        val child = ChildProfile(id = "c1", name = "Phway Phway", breakEnabled = false)
        val now = 1_000_000L
        val breakEndsAt = now + 5 * 60_000L

        assertFalse(
            "Turning breakEnabled OFF in Admin should allow SHORT_BREAK to unlock immediately!",
            LockPolicyHelper.isLocalEnforcedLockActive(LockReason.SHORT_BREAK, child, breakEndsAt, now)
        )
    }

    @Test
    fun localEnforcementAppliesOnlyToLocalLocksNotScheduleLocks() {
        val child = ChildProfile(id = "c1", name = "Phway Phway")
        assertTrue(LockPolicyHelper.isLocalEnforcedLockActive(LockReason.PROHIBITED_APP, child, 0L, 1000L))
        assertTrue(LockPolicyHelper.isLocalEnforcedLockActive(LockReason.APP_TIME_UP, child, 0L, 1000L))
        assertTrue(LockPolicyHelper.isLocalEnforcedLockActive(LockReason.CAMERA_TAMPER, child, 0L, 1000L))

        assertFalse(LockPolicyHelper.isLocalEnforcedLockActive(LockReason.TIME_UP, child, 0L, 1000L))
        assertFalse(LockPolicyHelper.isLocalEnforcedLockActive(LockReason.BEDTIME, child, 0L, 1000L))
        assertFalse(LockPolicyHelper.isLocalEnforcedLockActive(LockReason.FAMILY_TIME, child, 0L, 1000L))
        assertFalse(LockPolicyHelper.isLocalEnforcedLockActive(LockReason.REMOTE_LOCK, child, 0L, 1000L))
    }

    // =========================================================================
    // 2. STRICT 1X/DAY MATH QUIZ CLAIM PRESERVATION
    // =========================================================================

    @Test
    fun mathRewardCanOnlyBeClaimedOncePerDayEvenAfterStaleAdminSnapshot() {
        val today = LocalDate.now().toString()
        val yesterday = LocalDate.now().minusDays(1).toString()

        val freshChild = ChildProfile(
            id = "c1",
            name = "Phway Phway",
            mathRewardEnabled = true,
            mathRewardMinutes = 10,
            mathRewardClaimedDate = "",
            bonusMinutesToday = 0,
            lastUpdatedDate = today
        )
        assertTrue(freshChild.canClaimMathRewardToday())

        // Child solves the 3 math questions and claims +10m locally
        val localAfterClaim = freshChild.copy(
            mathRewardClaimedDate = today,
            bonusMinutesToday = 10,
            lastUpdatedDate = today
        )
        assertFalse(localAfterClaim.canClaimMathRewardToday())

        // Stale Admin snapshot arrives BEFORE Admin sees the claim
        val staleRemoteSnapshot = freshChild.copy(
            mathRewardClaimedDate = "",
            bonusMinutesToday = 0,
            lastUpdatedDate = today
        )
        val merged = LockPolicyHelper.preserveTodayMathClaim(
            remote = staleRemoteSnapshot,
            local = localAfterClaim,
            claimedLocallyInPrefs = true,
            today = today
        )

        assertEquals(today, merged.mathRewardClaimedDate)
        assertEquals(10, merged.bonusMinutesToday)
        assertFalse(
            "After stale Admin sync, child must STILL NOT be able to answer math quiz a second time today!",
            merged.canClaimMathRewardToday()
        )

        // Even if local in-memory child was null (after restart), SharedPreferences flag protects it
        val mergedAfterRestart = LockPolicyHelper.preserveTodayMathClaim(
            remote = staleRemoteSnapshot,
            local = null,
            claimedLocallyInPrefs = true,
            today = today
        )
        assertEquals(today, mergedAfterRestart.mathRewardClaimedDate)
        assertFalse(mergedAfterRestart.canClaimMathRewardToday())

        // Next day: yesterday's claim allows claiming again
        val nextDayChild = localAfterClaim.copy(mathRewardClaimedDate = yesterday)
        assertTrue(nextDayChild.canClaimMathRewardToday())
    }

    // =========================================================================
    // 3. 3-QUESTION AGE-SUITABLE MATH QUIZ GENERATOR
    // =========================================================================

    @Test
    fun mathQuizGenerates3DistinctValidQuestionsForEveryDifficultyLevel() {
        for (level in MathDifficulty.entries) {
            for (seed in 1L..50L) {
                val puzzles = MathQuizGenerator.generatePuzzles(level, count = 3, seed = seed * 31L)
                assertEquals("Must always generate 3 questions for $level", 3, puzzles.size)
                assertEquals(
                    "All 3 questions must be distinct for $level (seed=$seed)",
                    3,
                    puzzles.map { it.first }.distinct().size
                )

                for ((expr, expectedAns) in puzzles) {
                    val evaluated = evaluateMathExpression(expr)
                    assertEquals("Expression '$expr' evaluated wrong for $level", evaluated, expectedAns)
                    assertTrue("Answer $expectedAns for '$expr' must be non-negative", expectedAns >= 0)
                    assertTrue("Answer $expectedAns for '$expr' must fit 4-digit keypad", expectedAns <= 9999)

                    when (level) {
                        MathDifficulty.EASY -> {
                            assertFalse("EASY should not use multiplication: $expr", expr.contains("×"))
                            assertFalse("EASY should not use division: $expr", expr.contains("÷"))
                            assertFalse("EASY should not use squares: $expr", expr.contains("²"))
                        }
                        MathDifficulty.MEDIUM -> {
                            assertFalse("MEDIUM should not use squares: $expr", expr.contains("²"))
                        }
                        MathDifficulty.HARD, MathDifficulty.EXPERT -> {
                            // All operations valid
                        }
                    }
                }
            }
        }
    }

    /** Independent arithmetic evaluator supporting +, -, ×, ÷, ² with standard precedence. */
    private fun evaluateMathExpression(expr: String): Int {
        // Expand squares like "12²" -> "144"
        val expanded = Regex("""(\d+)²""").replace(expr) { m ->
            val n = m.groupValues[1].toInt()
            (n * n).toString()
        }
        val tokens = expanded.split(" ").filter { it.isNotBlank() }.toMutableList()
        // Pass 1: × and ÷
        var i = 1
        while (i < tokens.size - 1) {
            when (tokens[i]) {
                "×" -> {
                    val v = tokens[i - 1].toInt() * tokens[i + 1].toInt()
                    tokens[i - 1] = v.toString()
                    tokens.removeAt(i + 1)
                    tokens.removeAt(i)
                }
                "÷" -> {
                    val left = tokens[i - 1].toInt()
                    val right = tokens[i + 1].toInt()
                    assertEquals("Division must be exact in '$expr'", 0, left % right)
                    tokens[i - 1] = (left / right).toString()
                    tokens.removeAt(i + 1)
                    tokens.removeAt(i)
                }
                else -> i += 2
            }
        }
        // Pass 2: + and -
        var acc = tokens[0].toInt()
        var j = 1
        while (j < tokens.size - 1) {
            val rhs = tokens[j + 1].toInt()
            acc = when (tokens[j]) {
                "+" -> acc + rhs
                "-" -> acc - rhs
                else -> error("Unexpected operator '${tokens[j]}' in '$expr'")
            }
            j += 2
        }
        return acc
    }

    // =========================================================================
    // 4. TWO LOCK SCREEN MESSAGES (DAILY SHARED LIMIT VS BEDTIME LOCK)
    // =========================================================================

    @Test
    fun lockMessageResolvesSeparatelyForDailyLimitAndBedtime() {
        val child = ChildProfile(
            id = "c1",
            name = "Phway Phway",
            mockingMessage = "Daily limit reached! Go play outside!",
            bedtimeMessage = "Sweet dreams! Brush your teeth now!",
            parentLockMessage = "Locked by Mom & Dad! Come talk to us!",
            breakMessage = "Drink water for 5 minutes!",
            familyModeMessage = "Dinner time with Mom & Dad!"
        )

        assertEquals(
            "Daily limit reached! Go play outside!",
            LockPolicyHelper.resolveLockMessage(child, LockReason.TIME_UP)
        )
        assertEquals(
            "Locked by Mom & Dad! Come talk to us!",
            LockPolicyHelper.resolveLockMessage(child, LockReason.REMOTE_LOCK)
        )
        assertEquals(
            "Sweet dreams! Brush your teeth now!",
            LockPolicyHelper.resolveLockMessage(child, LockReason.BEDTIME)
        )
        assertEquals(
            "Drink water for 5 minutes!",
            LockPolicyHelper.resolveLockMessage(child, LockReason.SHORT_BREAK)
        )
        assertEquals(
            "Dinner time with Mom & Dad!",
            LockPolicyHelper.resolveLockMessage(child, LockReason.FAMILY_TIME)
        )
        assertEquals(
            "Custom override note",
            LockPolicyHelper.resolveLockMessage(child, LockReason.BEDTIME, extraNote = "Custom override note")
        )
    }

    @Test
    fun legacyJsonWithoutBedtimeMessageFallsBackSafely() {
        val legacyJson = """{"id":"c1","name":"Phway Phway","mockingMessage":"Time up!"}"""
        val parsed = Gson().fromJson(legacyJson, ChildProfile::class.java)
        assertEquals("Time up!", parsed.mockingMessage)
        assertTrue(
            "effectiveBedtimeMessage() must return non-blank default even for legacy JSON",
            parsed.effectiveBedtimeMessage().isNotBlank()
        )
    }

    // =========================================================================
    // 5. MULTI-APP USAGE PIE CHART (SPLIT-SCREEN / PiP YOUTUBE + GAME)
    // =========================================================================

    @Test
    fun simultaneousAppsBothAppearInUsagePieChartWithoutDoubleCountingTotalTime() {
        val today = LocalDate.now().toString()
        val yt = "com.google.android.youtube"
        val game = "com.roblox.client"
        val child = ChildProfile(
            id = "c1",
            name = "Phway Phway",
            usedSecondsToday = 0L,
            perAppLimitsMinutes = mapOf(yt to 30, game to 30),
            lastUpdatedDate = today
        )

        // Child plays Roblox while watching YouTube in PiP/Split-Screen for 10 minutes (600s)
        val after = LockPolicyHelper.applyMultiAppUsageIncrement(
            current = child,
            deltaSeconds = 600L,
            activePackages = listOf(game, yt, "com.android.systemui"),
            today = today
        )

        // Total wall-clock screen time must be 600s (10 min), NOT doubled to 1200s!
        assertEquals(600L, after.usedSecondsToday)
        assertEquals(10, after.dailyHistoryMinutes[today])

        // BOTH apps must be tracked in topAppsSecondsToday & dailyAppHistoryMinutes (Pie Chart!)
        assertEquals(600L, after.topAppsSecondsToday[game])
        assertEquals(600L, after.topAppsSecondsToday[yt])
        assertEquals(null, after.topAppsSecondsToday["com.android.systemui"])

        assertEquals(10, after.dailyAppHistoryMinutes[today]?.get(game))
        assertEquals(10, after.dailyAppHistoryMinutes[today]?.get(yt))

        // BOTH apps must also count toward their per-app daily limits
        assertEquals(600L, after.perAppUsedSecondsToday[game])
        assertEquals(600L, after.perAppUsedSecondsToday[yt])
    }

    // =========================================================================
    // 6. FOREGROUND APP DETECTION (COMPONENT-LEVEL USAGE EVENTS + A11Y MERGE)
    // =========================================================================

    @Test
    fun usageEventsPreserveActiveAppAcrossMultiActivityAndSystemOverlays() {
        val yt = "com.google.android.youtube"
        val home = "com.miui.home"
        val isHomeOrSettings: (String) -> Boolean = { it == home || it == "com.android.settings" }
        val isReportable: (String) -> Boolean = { it == yt || it == "com.roblox.client" }

        val events = listOf(
            UsageEventRecord(UsageEventKind.RESUMED, yt, "MainActivity", 1_000L),
            // In-app activity switch: WatchActivity resumes, then MainActivity pauses & stops!
            UsageEventRecord(UsageEventKind.RESUMED, yt, "WatchActivity", 2_000L),
            UsageEventRecord(UsageEventKind.PAUSED_OR_STOPPED, yt, "MainActivity", 2_100L),
            // Transient system overlay / permission controller should NOT clear YouTube
            UsageEventRecord(UsageEventKind.RESUMED, "com.android.systemui", "StatusBar", 3_000L)
        )

        val state = ForegroundAppResolver.resolveFromUsageEvents(events, isHomeOrSettings, isReportable)
        assertEquals(listOf(yt), state.activePackages)
        assertEquals(2_000L, state.latestResumedTimestampMs)
        assertTrue(state.sawAnyLifecycleEvent)

        // Going Home must clear active apps
        val afterHome = ForegroundAppResolver.resolveFromUsageEvents(
            events + UsageEventRecord(UsageEventKind.RESUMED, home, "Launcher", 4_000L),
            isHomeOrSettings,
            isReportable
        )
        assertTrue(afterHome.activePackages.isEmpty())
    }

    @Test
    fun mergeRecoversAppWhenA11yBlankOrMissedLaunchButRespectsConfirmedHome() {
        val yt = "com.google.android.youtube"
        val home = "com.miui.home"
        val isHomeOrSettings: (String) -> Boolean = { it == home || it == "com.android.settings" }
        val isReportable: (String) -> Boolean = { it == yt }

        val usageState = ForegroundAppResolver.resolveFromUsageEvents(
            listOf(UsageEventRecord(UsageEventKind.RESUMED, yt, "WatchActivity", 10_000L)),
            isHomeOrSettings,
            isReportable
        )

        // 1. A11y running but freshly connected (fg == "") -> must recover YouTube from UsageEvents
        val recoveredBlank = ForegroundAppResolver.mergeActivePackages(
            a11yVisibleWindows = emptySet(),
            a11yForegroundPackage = "",
            a11yRunning = true,
            a11yLastEventTimestampMs = 10_500L,
            usageState = usageState,
            isHomeOrSettings = isHomeOrSettings,
            isReportableUserApp = isReportable
        )
        assertEquals(listOf(yt), recoveredBlank)

        // 2. A11y stuck on old Home event (5_000ms), UsageEvents saw YouTube launch at 10_000ms -> recover!
        val recoveredMissed = ForegroundAppResolver.mergeActivePackages(
            a11yVisibleWindows = emptySet(),
            a11yForegroundPackage = home,
            a11yRunning = true,
            a11yLastEventTimestampMs = 5_000L,
            usageState = usageState,
            isHomeOrSettings = isHomeOrSettings,
            isReportableUserApp = isReportable
        )
        assertEquals(listOf(yt), recoveredMissed)

        // 3. A11y genuinely saw Home at 12_000ms (newer than UsageEvents' 10_000ms) -> stays Idle!
        val confirmedHome = ForegroundAppResolver.mergeActivePackages(
            a11yVisibleWindows = emptySet(),
            a11yForegroundPackage = home,
            a11yRunning = true,
            a11yLastEventTimestampMs = 12_000L,
            usageState = usageState,
            isHomeOrSettings = isHomeOrSettings,
            isReportableUserApp = isReportable
        )
        assertTrue(confirmedHome.isEmpty())
    }

    // =========================================================================
    // 7. NEXT-DAY EXTEND / BONUS TIME AUTO-RESET
    // =========================================================================

    @Test
    fun extendedBonusTimeAutomaticallyResetsNextDayEvenIfLastUpdatedDateChanges() {
        val yesterdayDate = LocalDate.of(2026, 12, 20)
        val todayDate = LocalDate.of(2026, 12, 21)
        val yesterday = yesterdayDate.toString()
        val today = todayDate.toString()

        // Day 1: 60m daily limit + parent tapped Extend +30m -> 1h 30m allowed on Day 1
        val extendedYesterday = ChildProfile(
            id = "c1",
            name = "Mya",
            dailyLimitMinutes = 60,
            usedSecondsToday = 5000L,
            bonusMinutesToday = 30,
            bonusMinutesDate = yesterday,
            lastUpdatedDate = yesterday
        )
        assertEquals(30, extendedYesterday.effectiveBonusMinutesToday(yesterday))
        assertEquals(90 * 60L, extendedYesterday.totalAllowedSeconds(yesterdayDate))
        assertEquals("1h 30m", extendedYesterday.formattedAllowedTime(yesterdayDate))

        // Day 2: Shared limit must automatically drop back to 1h (60m), NOT stay at 1h 30m!
        assertEquals(0, extendedYesterday.effectiveBonusMinutesToday(today))
        assertEquals(60 * 60L, extendedYesterday.totalAllowedSeconds(todayDate))
        assertEquals("1h", extendedYesterday.formattedAllowedTime(todayDate))

        // Even if a stale sync stamps lastUpdatedDate = today without clearing bonusMinutesToday,
        // bonusMinutesDate = yesterday still forces effectiveBonusMinutesToday(today) to 0!
        val staleDateStamped = extendedYesterday.copy(lastUpdatedDate = today)
        assertEquals(0, staleDateStamped.effectiveBonusMinutesToday(today))
        assertEquals(60 * 60L, staleDateStamped.totalAllowedSeconds(todayDate))
        assertEquals("1h", staleDateStamped.formattedAllowedTime(todayDate))

        // normalizedForDate(today) must wipe bonusMinutesToday, bonusMinutesDate, and yesterday's usage
        val normalized = extendedYesterday.normalizedForDate(today)
        assertEquals(0L, normalized.usedSecondsToday)
        assertEquals(0, normalized.bonusMinutesToday)
        assertEquals("", normalized.bonusMinutesDate)
        assertEquals(today, normalized.lastUpdatedDate)
        assertEquals(60 * 60L, normalized.totalAllowedSeconds(todayDate))

        // First usage tick on Day 2 on a legacy profile (no bonusMinutesDate) also resets bonus to 0
        val legacyYesterday = ChildProfile(
            id = "c2",
            name = "Kyaw",
            dailyLimitMinutes = 60,
            usedSecondsToday = 4200L,
            bonusMinutesToday = 25,
            bonusMinutesDate = "",
            lastUpdatedDate = yesterday
        )
        val afterDay2Tick = LockPolicyHelper.applyMultiAppUsageIncrement(
            current = legacyYesterday,
            deltaSeconds = 15L,
            activePackages = listOf("com.google.android.youtube"),
            today = today
        )
        assertEquals(15L, afterDay2Tick.usedSecondsToday)
        assertEquals(0, afterDay2Tick.bonusMinutesToday)
        assertEquals("", afterDay2Tick.bonusMinutesDate)
        assertEquals(today, afterDay2Tick.lastUpdatedDate)
        assertEquals(60 * 60L, afterDay2Tick.totalAllowedSeconds(todayDate))

        // Same-day Extend must still be preserved across usage ticks on the same day
        val extendedToday = afterDay2Tick.copy(bonusMinutesToday = 15, bonusMinutesDate = today)
        val afterSameDayTick = LockPolicyHelper.applyMultiAppUsageIncrement(
            current = extendedToday,
            deltaSeconds = 30L,
            activePackages = listOf("com.google.android.youtube"),
            today = today
        )
        assertEquals(45L, afterSameDayTick.usedSecondsToday)
        assertEquals(15, afterSameDayTick.bonusMinutesToday)
        assertEquals(today, afterSameDayTick.bonusMinutesDate)
        assertEquals(75 * 60L, afterSameDayTick.totalAllowedSeconds(todayDate))
    }

    @Test
    fun dynamicMonSunLimitsSurviveGsonRoundTripAndOverrideDefaultLimit() {
        val gson = com.google.gson.Gson()
        val mon = LocalDate.of(2026, 12, 21) // Monday
        val sat = LocalDate.of(2026, 12, 26) // Saturday
        val sun = LocalDate.of(2026, 12, 27) // Sunday

        val child = ChildProfile(
            id = "c1",
            name = "Mya",
            dailyLimitMinutes = 60,
            perDayLimitMinutes = mapOf(
                "MON" to 45, "TUE" to 60, "WED" to 60, "THU" to 60, "FRI" to 90,
                "SAT" to 180, "SUN" to 150
            ),
            lastUpdatedDate = mon.toString()
        )
        val restored = gson.fromJson(gson.toJson(child), ChildProfile::class.java)
        assertEquals(45, restored.effectiveDailyLimitMinutes(mon))
        assertEquals(180, restored.effectiveDailyLimitMinutes(sat))
        assertEquals(150, restored.effectiveDailyLimitMinutes(sun))
        assertEquals(45 * 60L, restored.totalAllowedSeconds(mon))
        assertEquals("3h", restored.formattedAllowedTime(sat))

        // Legacy JSON missing perDayLimitMinutes must not crash and must fall back cleanly to dailyLimitMinutes
        val legacyJson = """{"id":"c2","name":"Kyaw","dailyLimitMinutes":75,"lastUpdatedDate":"$mon"}"""
        val legacy = gson.fromJson(legacyJson, ChildProfile::class.java)
        assertEquals(emptyMap<String, Int>(), legacy.effectivePerDayLimitMinutes())
        assertEquals(75, legacy.effectiveDailyLimitMinutes(mon))
        assertEquals(75, legacy.effectiveDailyLimitMinutes(sat))
    }

    @Test
    fun weekendBedtimeFallsBackSafelyWhenGsonZeroesMissingHours() {
        val gson = com.google.gson.Gson()
        // Simulate legacy JSON saved before weekendBedtimeStartHour / weekendBedtimeEndHour existed,
        // then user toggled weekendBedtimeEnabled = true without moving the sliders.
        val legacyJson = """{"id":"c1","name":"Mya","bedtimeEnabled":true,"bedtimeStartHour":21,"bedtimeEndHour":7,"weekendBedtimeEnabled":true}"""
        val parsed = gson.fromJson(legacyJson, ChildProfile::class.java)

        // Gson sets missing Int fields to 0, but effective helpers must default to 22:00 -> 08:00
        assertEquals(22, parsed.effectiveWeekendBedtimeStartHour())
        assertEquals(8, parsed.effectiveWeekendBedtimeEndHour())

        val fri = LocalDate.of(2026, 12, 25) // Friday
        val sat = LocalDate.of(2026, 12, 26) // Saturday
        val sun = LocalDate.of(2026, 12, 27) // Sunday

        // Friday night: 21:30 allowed (weekend starts at 22:00), 22:15 locked
        assertFalse(parsed.isBedtimeNow(java.time.LocalTime.of(21, 30), fri))
        assertTrue(parsed.isBedtimeNow(java.time.LocalTime.of(22, 15), fri))
        // Saturday morning: 07:30 still locked (weekend ends at 08:00), 08:00 unlocked
        assertTrue(parsed.isBedtimeNow(java.time.LocalTime.of(7, 30), sat))
        assertFalse(parsed.isBedtimeNow(java.time.LocalTime.of(8, 0), sat))
        // Saturday night: 22:15 locked
        assertTrue(parsed.isBedtimeNow(java.time.LocalTime.of(22, 15), sat))
        // Sunday morning: 07:30 locked, 08:00 unlocked; Sunday night: 21:15 locked (school night)
        assertTrue(parsed.isBedtimeNow(java.time.LocalTime.of(7, 30), sun))
        assertFalse(parsed.isBedtimeNow(java.time.LocalTime.of(8, 0), sun))
        assertTrue(parsed.isBedtimeNow(java.time.LocalTime.of(21, 15), sun))
    }

    @Test
    fun allowedTimeWindowsHandleGsonNullAndLockOutsideHoursWithClearMessage() {
        val gson = com.google.gson.Gson()
        // Legacy JSON missing allowedTimeWindows list must not throw NPE even if flag is true
        val legacyJson = """{"id":"c1","name":"Mya","allowedTimeWindowsEnabled":true}"""
        val legacy = gson.fromJson(legacyJson, ChildProfile::class.java)
        assertEquals(emptyList<com.cray.childcare.shared.model.AllowedTimeWindow>(), legacy.effectiveAllowedTimeWindows())
        assertFalse(legacy.isOutsideAllowedWindows(java.time.LocalTime.of(11, 0)))

        // Configured windows: 7 AM - 10 AM and 12 PM - 5 PM
        val windowed = ChildProfile(
            id = "c2",
            name = "Mya",
            bedtimeEnabled = false,
            allowedTimeWindowsEnabled = true,
            allowedTimeWindows = listOf(
                com.cray.childcare.shared.model.AllowedTimeWindow(7, 0, 10, 0),
                com.cray.childcare.shared.model.AllowedTimeWindow(12, 0, 17, 0)
            )
        )
        val restored = gson.fromJson(gson.toJson(windowed), ChildProfile::class.java)
        assertFalse(restored.isOutsideAllowedWindows(java.time.LocalTime.of(8, 30)))
        assertTrue(restored.isOutsideAllowedWindows(java.time.LocalTime.of(10, 0)))
        assertTrue(restored.isOutsideAllowedWindows(java.time.LocalTime.of(11, 30)))
        assertFalse(restored.isOutsideAllowedWindows(java.time.LocalTime.of(12, 0)))
        assertTrue(restored.isOutsideAllowedWindows(java.time.LocalTime.of(17, 0)))
    }

    @Test
    fun healthyShortBreakDefaultsSafelyWhenGsonZeroesMissingFields() {
        val gson = com.google.gson.Gson()
        val legacyJson = """{"id":"c1","name":"Mya","breakEnabled":true}"""
        val parsed = gson.fromJson(legacyJson, ChildProfile::class.java)
        assertEquals(60, parsed.effectiveBreakAfterMinutes())
        assertEquals(10, parsed.effectiveBreakDurationMinutes())

        val custom = ChildProfile(id = "c2", name = "Mya", breakEnabled = true, breakAfterMinutes = 30, breakDurationMinutes = 5)
        assertEquals(30, custom.effectiveBreakAfterMinutes())
        assertEquals(5, custom.effectiveBreakDurationMinutes())
    }

    // =========================================================================
    // 8. FULL CHILDREN TAB SETTINGS & FEATURES REGRESSION TEST
    // =========================================================================

    @Test
    fun allChildrenTabSettingsAndFeaturesWorkTogetherAndSurviveJsonSync() {
        val gson = com.google.gson.Gson()
        val mon = LocalDate.of(2026, 12, 21)
        val sat = LocalDate.of(2026, 12, 26)
        val nowMs = 1_700_000_000_000L

        val child = ChildProfile(
            id = "child-full",
            name = "Mya",
            dailyLimitMinutes = 60,
            perDayLimitMinutes = mapOf("MON" to 45, "SAT" to 120, "SUN" to 120),
            usedSecondsToday = 600L,
            bonusMinutesToday = 15,
            bonusMinutesDate = mon.toString(),
            bedtimeEnabled = true,
            bedtimeStartHour = 21,
            bedtimeEndHour = 7,
            weekendBedtimeEnabled = true,
            weekendBedtimeStartHour = 22,
            weekendBedtimeEndHour = 8,
            allowedTimeWindowsEnabled = true,
            allowedTimeWindows = listOf(
                com.cray.childcare.shared.model.AllowedTimeWindow(7, 0, 10, 0),
                com.cray.childcare.shared.model.AllowedTimeWindow(12, 0, 17, 0)
            ),
            studyModeUntilMs = nowMs + 45 * 60_000L,
            familyModeUntilMs = nowMs + 30 * 60_000L,
            familyModeMessage = "🍽️ Dinner Time!",
            autoBlockNewApps = true,
            starsBalance = 3,
            minutesPerStar = 15,
            mockingMessage = "Daily time is up!",
            bedtimeMessage = "Sleep tight!",
            parentLockMessage = "Finish homework first!",
            mockingStyle = com.cray.childcare.shared.model.MockingStyle.COMO_CHICK,
            lockWallpaper = com.cray.childcare.shared.model.LockWallpaper.NIGHT_GALAXY,
            soundEnabled = true,
            warningMinutesBeforeLock = 10,
            cameraCoverLockEnabled = true,
            breakEnabled = true,
            breakAfterMinutes = 30,
            breakDurationMinutes = 5,
            breakMessage = "Drink water!",
            mathRewardEnabled = true,
            mathRewardMinutes = 10,
            mathDifficulty = com.cray.childcare.shared.model.MathDifficulty.HARD,
            rewardMode = com.cray.childcare.shared.model.RewardMode.BOTH,
            blockedPackages = listOf("com.tiktok.app"),
            allowedPackages = listOf("com.microsoft.teams"),
            countedPackages = listOf("com.google.android.youtube"),
            perAppLimitsMinutes = mapOf("com.roblox.client" to 20),
            perAppUsedSecondsToday = mapOf("com.roblox.client" to 1200L),
            lastUpdatedDate = mon.toString()
        )

        val restored = gson.fromJson(gson.toJson(child), ChildProfile::class.java)

        // 1. Dynamic Mon-Sun Limits + Extend
        assertEquals(45, restored.effectiveDailyLimitMinutes(mon))
        assertEquals(120, restored.effectiveDailyLimitMinutes(sat))
        assertEquals(15, restored.effectiveBonusMinutesToday(mon.toString()))
        assertEquals(60 * 60L, restored.totalAllowedSeconds(mon))
        assertEquals(0, restored.effectiveBonusMinutesToday(sat.toString()))
        assertEquals(120 * 60L, restored.totalAllowedSeconds(sat))

        // 2. Bedtime + Weekend Bedtime
        assertTrue(restored.isBedtimeNow(java.time.LocalTime.of(21, 5), mon))
        assertFalse(restored.isBedtimeNow(java.time.LocalTime.of(21, 30), sat))
        assertTrue(restored.isBedtimeNow(java.time.LocalTime.of(22, 5), sat))

        // 3. Allowed Time Windows
        assertFalse(restored.isOutsideAllowedWindows(java.time.LocalTime.of(8, 0)))
        assertTrue(restored.isOutsideAllowedWindows(java.time.LocalTime.of(11, 0)))

        // 4. App Rules (Blocked, Free/Study, Explicit Counted, Per-App Limit)
        assertFalse(restored.shouldCountPackage("com.microsoft.teams")) // Free/Study
        assertTrue(restored.shouldCountPackage("com.google.android.youtube")) // Explicit Counted
        assertTrue(restored.shouldCountPackage("com.roblox.client")) // Per-App Limited
        assertFalse(restored.shouldCountPackage("com.other.unlisted")) // Not in explicit Counted list
        assertTrue(restored.blockedPackages.contains("com.tiktok.app"))

        // 5. Study Mode & Family Mode timers
        assertTrue(restored.isStudyModeActive(nowMs + 1000L))
        assertFalse(restored.isStudyModeActive(nowMs + 50 * 60_000L))
        assertTrue(restored.isFamilyModeActive(nowMs + 1000L))
        assertFalse(restored.isFamilyModeActive(nowMs + 35 * 60_000L))

        // 6. Lock Screen Messages (3 distinct types + Short Break + Family Time)
        assertEquals("Daily time is up!", LockPolicyHelper.resolveLockMessage(restored, LockReason.TIME_UP))
        assertEquals("Finish homework first!", LockPolicyHelper.resolveLockMessage(restored, LockReason.REMOTE_LOCK))
        assertEquals("Drink water!", LockPolicyHelper.resolveLockMessage(restored, LockReason.SHORT_BREAK))
        assertEquals("🍽️ Dinner Time!", LockPolicyHelper.resolveLockMessage(restored, LockReason.FAMILY_TIME))

        // 7. Healthy Short Break & Stars & Math Reward settings
        assertEquals(30, restored.effectiveBreakAfterMinutes())
        assertEquals(5, restored.effectiveBreakDurationMinutes())
        assertEquals(3, restored.starsBalance)
        assertEquals(15, restored.minutesPerStar)
        assertTrue(restored.canClaimMathRewardToday())
    }

    @Test
    fun formattedAllowedTimeBreakdown_showsBaseAndBonusClearly() {
        val today = java.time.LocalDate.of(2026, 12, 21)
        val withBonus = ChildProfile(
            name = "May",
            dailyLimitMinutes = 240,
            bonusMinutesToday = 195,
            bonusMinutesDate = today.toString(),
            lastUpdatedDate = today.toString()
        )
        assertEquals("4h", withBonus.formattedBaseDailyLimit(today))
        assertEquals("+3h 15m", withBonus.formattedBonusTimeToday(today.toString()))
        assertEquals("7h 15m", withBonus.formattedAllowedTime(today))
        assertEquals("4h (+3h 15m bonus)", withBonus.formattedAllowedTimeBreakdown(today))

        val cleared = withBonus.copy(bonusMinutesToday = 0, bonusMinutesDate = "")
        assertEquals("0m", cleared.formattedBonusTimeToday(today.toString()))
        assertEquals("4h", cleared.formattedAllowedTime(today))
        assertEquals("4h", cleared.formattedAllowedTimeBreakdown(today))
    }
}
