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
            breakMessage = "Drink water for 5 minutes!",
            familyModeMessage = "Dinner time with Mom & Dad!"
        )

        assertEquals(
            "Daily limit reached! Go play outside!",
            LockPolicyHelper.resolveLockMessage(child, LockReason.TIME_UP)
        )
        assertEquals(
            "Daily limit reached! Go play outside!",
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
}
