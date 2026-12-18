package com.cray.childcare.shared

import com.cray.childcare.shared.data.CloudRestSyncEngine
import com.cray.childcare.shared.model.ChildProfile
import com.cray.childcare.shared.model.DailyTimeSlots
import com.cray.childcare.shared.model.FamilySettings
import com.cray.childcare.shared.model.LockReason
import com.cray.childcare.shared.model.LockWallpaper
import com.cray.childcare.shared.model.ManagedDevice
import com.cray.childcare.shared.model.MathDifficulty
import com.cray.childcare.shared.model.MockingStyle
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.ServerSocket
import java.time.LocalDate
import java.time.LocalTime
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * End-to-end tests for CRayChildCare:
 * - Simulates a real Firebase Realtime Database HTTP server (strictly rejecting '.' in JSON keys
 *   and supporting X-HTTP-Method-Override: PATCH)
 * - Verifies Device Registration, Remote Lock/Unlock with concurrent Child heartbeats (zero race!),
 *   Live Lock Text, Extend Time 1-30m, App Rules (Block/Limit/Allow), Bedtime, 15m Warning,
 *   and Default Pink Chicks Wallpaper.
 */
class CRayChildCareEndToEndTest {

    private lateinit var mockServer: ServerSocket
    private var serverPort: Int = 0
    @Volatile
    private var running = false
    private val dbRoot = JsonObject()
    private val engine = CloudRestSyncEngine()

    @Before
    fun startMockFirebaseRtdb() {
        mockServer = ServerSocket(0)
        serverPort = mockServer.localPort
        running = true
        thread(isDaemon = true) {
            while (running && !mockServer.isClosed) {
                val client = try {
                    mockServer.accept()
                } catch (_: Exception) {
                    break
                }
                handleRequest(client)
            }
        }
    }

    @After
    fun stopMockFirebaseRtdb() {
        running = false
        engine.stop()
        try {
            mockServer.close()
        } catch (_: Exception) {
        }
    }

    private fun handleRequest(socket: java.net.Socket) {
        socket.use { s ->
            val rawIn = s.getInputStream()
            val headerBytes = java.io.ByteArrayOutputStream()
            var prev = 0
            var matched = 0
            while (true) {
                val b = rawIn.read()
                if (b == -1) break
                headerBytes.write(b)
                matched = when {
                    matched == 0 && b == '\r'.code -> 1
                    matched == 1 && b == '\n'.code -> 2
                    matched == 2 && b == '\r'.code -> 3
                    matched == 3 && b == '\n'.code -> 4
                    else -> if (b == '\r'.code) 1 else 0
                }
                if (matched == 4) break
                prev = b
            }
            val _ignorePrev = prev
            val headerLines = headerBytes.toString("UTF-8").split("\r\n").filter { it.isNotEmpty() }
            if (headerLines.isEmpty()) return
            val parts = headerLines.first().split(" ")
            if (parts.size < 2) return
            var method = parts[0]
            val rawPath = parts[1].removePrefix("/").removeSuffix(".json")

            var contentLength = 0
            for (line in headerLines.drop(1)) {
                if (line.startsWith("Content-Length:", ignoreCase = true)) {
                    contentLength = line.substringAfter(":").trim().toIntOrNull() ?: 0
                } else if (line.startsWith("X-HTTP-Method-Override:", ignoreCase = true)) {
                    method = line.substringAfter(":").trim().uppercase()
                }
            }

            val body = if (contentLength > 0) {
                val buf = ByteArray(contentLength)
                var read = 0
                while (read < contentLength) {
                    val n = rawIn.read(buf, read, contentLength - read)
                    if (n <= 0) break
                    read += n
                }
                String(buf, 0, read, Charsets.UTF_8)
            } else ""

            val segments = rawPath.split("/").filter { it.isNotBlank() }

            synchronized(dbRoot) {
                when (method) {
                    "GET" -> {
                        val node = navigateGet(dbRoot, segments)
                        respond(s, 200, node?.toString() ?: "null")
                    }
                    "PUT" -> {
                        val el = JsonParser.parseString(body)
                        if (hasForbiddenFirebaseDotKey(el)) {
                            respond(s, 400, """{"error":"Invalid key containing '.'"}""")
                        } else {
                            navigatePut(dbRoot, segments, el)
                            respond(s, 200, body)
                        }
                    }
                    "PATCH" -> {
                        val el = JsonParser.parseString(body).asJsonObject
                        if (hasForbiddenFirebaseDotKey(el)) {
                            respond(s, 400, """{"error":"Invalid key containing '.'"}""")
                        } else {
                            navigatePatch(dbRoot, segments, el)
                            respond(s, 200, body)
                        }
                    }
                    "DELETE" -> {
                        navigateDelete(dbRoot, segments)
                        respond(s, 200, "null")
                    }
                    else -> respond(s, 405, """{"error":"method_not_allowed"}""")
                }
            }
        }
    }

    private fun hasForbiddenFirebaseDotKey(el: JsonElement): Boolean {
        if (el.isJsonObject) {
            for ((k, v) in el.asJsonObject.entrySet()) {
                if (k.contains('.')) return true
                if (hasForbiddenFirebaseDotKey(v)) return true
            }
        } else if (el.isJsonArray) {
            for (item in el.asJsonArray) {
                if (hasForbiddenFirebaseDotKey(item)) return true
            }
        }
        return false
    }

    private fun navigateGet(root: JsonObject, path: List<String>): JsonElement? {
        var cur: JsonElement = root
        for (seg in path) {
            if (!cur.isJsonObject || !cur.asJsonObject.has(seg)) return null
            cur = cur.asJsonObject.get(seg)
        }
        return cur
    }

    private fun navigatePut(root: JsonObject, path: List<String>, value: JsonElement) {
        if (path.isEmpty()) return
        var cur = root
        for (i in 0 until path.lastIndex) {
            val seg = path[i]
            if (!cur.has(seg) || !cur.get(seg).isJsonObject) {
                cur.add(seg, JsonObject())
            }
            cur = cur.getAsJsonObject(seg)
        }
        cur.add(path.last(), value)
    }

    private fun navigatePatch(root: JsonObject, path: List<String>, patch: JsonObject) {
        var cur = root
        for (seg in path) {
            if (!cur.has(seg) || !cur.get(seg).isJsonObject) {
                cur.add(seg, JsonObject())
            }
            cur = cur.getAsJsonObject(seg)
        }
        for ((k, v) in patch.entrySet()) {
            cur.add(k, v)
        }
    }

    private fun navigateDelete(root: JsonObject, path: List<String>) {
        if (path.isEmpty()) return
        var cur = root
        for (i in 0 until path.lastIndex) {
            val seg = path[i]
            if (!cur.has(seg) || !cur.get(seg).isJsonObject) return
            cur = cur.getAsJsonObject(seg)
        }
        cur.remove(path.last())
    }

    private fun respond(socket: java.net.Socket, status: Int, json: String) {
        val bytes = json.toByteArray(Charsets.UTF_8)
        val header = "HTTP/1.1 $status OK\r\nContent-Type: application/json\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        val out = socket.getOutputStream()
        out.write(header.toByteArray(Charsets.UTF_8))
        out.write(bytes)
        out.flush()
    }

    @Test
    fun testEndToEnd_LockUnlock_ZeroRace_AppRules_LiveText_ExtendTime() {
        val baseUrl = "http://127.0.0.1:$serverPort"
        val familyCode = "CRAY99"
        val childId = "child-emma"
        val deviceId = "tablet-1"

        // 1. Admin creates family settings & child with App Rules (dot-keys!) & Pink Chicks default
        val settingsRes = engine.putSettings(baseUrl, familyCode, FamilySettings(familyCode, parentPin = "5678"))
        assertTrue("Settings PUT failed: ${settingsRes.error}", settingsRes.ok)

        val initialChild = ChildProfile(
            id = childId,
            name = "Emma",
            dailyLimitMinutes = 60,
            mockingStyle = MockingStyle.TONGUE_OUT,
            lockWallpaper = LockWallpaper.PINK_CHICKS,
            mockingMessage = "Haha! Time's up!",
            blockedPackages = listOf("com.zhiliaoapp.musically"),
            allowedPackages = listOf("com.duolingo"),
            perAppLimitsMinutes = mapOf("com.google.android.youtube" to 20),
            bedtimeEnabled = false
        )
        val childRes = engine.putChild(baseUrl, familyCode, initialChild)
        assertTrue("Child PUT with dot-keys failed: ${childRes.error}", childRes.ok)

        // 2. Child registers its tablet via PATCH heartbeat
        val heartbeat1 = ManagedDevice(
            deviceId = deviceId,
            deviceName = "Emma Tablet 1",
            manufacturer = "Samsung",
            model = "Tab A9",
            batteryPercent = 85,
            remoteForceLock = false
        )
        assertTrue(engine.patchDeviceHeartbeatFromChild(baseUrl, familyCode, heartbeat1).ok)

        // 3. Admin taps LOCK NOW (remoteForceLock = true) AND sets Dedicated Tablet Mode (faceRecognitionRequired = false)
        assertTrue(
            engine.patchDeviceAdminFlags(
                baseUrl = baseUrl,
                familyCode = familyCode,
                deviceId = deviceId,
                remoteForceLock = true,
                iconHidden = true,
                uninstallProtected = false,
                faceRecognitionRequired = false,
                assignedChildId = childId,
                assignedChildName = "Emma"
            ).ok
        )

        // 4. Child sends a concurrent heartbeat with stale remoteForceLock = false (MUST NOT overwrite Admin's lock or uninstallProtected!)
        val staleHeartbeat = heartbeat1.copy(
            batteryPercent = 84,
            remoteForceLock = false,
            iconHidden = false,
            uninstallProtected = true
        )
        assertTrue(engine.patchDeviceHeartbeatFromChild(baseUrl, familyCode, staleHeartbeat).ok)

        // 5. Admin updates Lock Screen Text live & locks child; Child simultaneously patches screen time usage!
        assertTrue(
            engine.putChild(
                baseUrl,
                familyCode,
                initialChild.copy(
                    forceLocked = true,
                    mockingMessage = "Dinner time! Come eat!",
                    bedtimeMessage = "Sleep tight! Bedtime now!",
                    mathDifficulty = MathDifficulty.HARD,
                    mathRewardClaimedDate = LocalDate.now().toString()
                )
            ).ok
        )
        assertTrue(
            engine.patchChildUsage(
                baseUrl = baseUrl,
                familyCode = familyCode,
                childId = childId,
                usedSecondsToday = 2700L, // 45 mins used -> 15 mins left!
                perAppUsedSecondsToday = mapOf("com.google.android.youtube" to 1200L),
                topAppsSecondsToday = mapOf("com.google.android.youtube" to 1200L),
                dailyHistoryMinutes = mapOf(LocalDate.now().toString() to 45),
                lastUpdatedDate = LocalDate.now().toString()
            ).ok
        )

        // 6. Poll via CloudRestSyncEngine and verify EVERYTHING survived cleanly!
        val latch = CountDownLatch(1)
        var fetchedSettings: FamilySettings? = null
        var fetchedChildren: List<ChildProfile> = emptyList()
        var fetchedDevices: List<ManagedDevice> = emptyList()

        engine.startPolling(
            baseUrlProvider = { baseUrl },
            familyCodeProvider = { familyCode },
            onStatusChanged = { _, _ -> },
            onStateFetched = { s, c, d, _ ->
                fetchedSettings = s
                fetchedChildren = c
                fetchedDevices = d
                latch.countDown()
            }
        )
        assertTrue("Timed out polling mock RTDB", latch.await(5, TimeUnit.SECONDS))
        engine.stop()

        assertEquals("5678", fetchedSettings?.parentPin)
        assertEquals(1, fetchedDevices.size)
        val dev = fetchedDevices.first()
        assertEquals("Emma Tablet 1", dev.deviceName)
        assertEquals(84, dev.batteryPercent)
        assertTrue("Admin remoteForceLock MUST stay true after child heartbeat!", dev.remoteForceLock)
        assertTrue("Admin iconHidden MUST stay true after child heartbeat!", dev.iconHidden)
        assertFalse("Admin uninstallProtected=false MUST survive stale child heartbeat!", dev.uninstallProtected)
        assertFalse("Dedicated tablet mode (faceRecognitionRequired=false) MUST stay false!", dev.faceRecognitionRequired)
        assertEquals(childId, dev.assignedChildId)

        assertEquals(1, fetchedChildren.size)
        val child = fetchedChildren.first()
        assertEquals("Dinner time! Come eat!", child.mockingMessage)
        assertEquals("Sleep tight! Bedtime now!", child.bedtimeMessage)
        assertEquals(MathDifficulty.HARD, child.mathDifficulty)
        assertFalse("Claimed math reward today must sync and block 2nd attempt!", child.canClaimMathRewardToday())
        assertTrue("Admin forceLocked MUST stay true after child usage PATCH!", child.forceLocked)
        assertEquals(LockWallpaper.PINK_CHICKS, child.lockWallpaper)
        assertEquals(2700L, child.usedSecondsToday)
        assertEquals(15L, child.remainingSeconds() / 60L) // 15-min warning mark!
        assertEquals(20, child.perAppLimitsMinutes["com.google.android.youtube"])
        assertTrue("YouTube 20m limit should be reached", child.isAppOverLimit("com.google.android.youtube"))
        assertTrue(child.blockedPackages.contains("com.zhiliaoapp.musically"))
        assertTrue(child.allowedPackages.contains("com.duolingo"))

        // 7. Admin taps UNLOCK ALL & Extend +10 min -> verify unlocked!
        assertTrue(
            engine.patchDeviceAdminFlags(
                baseUrl, familyCode, deviceId,
                remoteForceLock = false,
                iconHidden = true,
                faceRecognitionRequired = false,
                assignedChildId = childId,
                assignedChildName = "Emma"
            ).ok
        )
        val extendedChild = child.copy(forceLocked = false, bonusMinutesToday = 10)
        assertTrue(engine.putChild(baseUrl, familyCode, extendedChild).ok)
        assertFalse(extendedChild.shouldLockNow())
        assertEquals(70 * 60L, extendedChild.totalAllowedSeconds())
    }

    @Test
    fun testBedtimeAndLockReasons() {
        val child = ChildProfile(
            name = "Emma",
            dailyLimitMinutes = 60,
            usedSecondsToday = 1800L,
            bedtimeEnabled = true,
            bedtimeStartHour = 21,
            bedtimeEndHour = 7
        )
        assertTrue(child.isBedtimeNow(LocalTime.of(21, 0)))
        assertTrue(child.isBedtimeNow(LocalTime.of(22, 30)))
        assertTrue(child.isBedtimeNow(LocalTime.of(6, 59)))
        assertFalse(child.isBedtimeNow(LocalTime.of(7, 0)))
        assertFalse(child.isBedtimeNow(LocalTime.of(14, 0)))

        val timeUpChild = child.copy(usedSecondsToday = 3600L, bedtimeEnabled = false)
        assertEquals(LockReason.TIME_UP, timeUpChild.currentLockReason())
        assertTrue(timeUpChild.shouldLockNow())

        // Extending by 1 minute unlocks immediately
        val extended1m = timeUpChild.copy(bonusMinutesToday = 1)
        assertFalse(extended1m.shouldLockNow())
        assertEquals(60L, extended1m.remainingSeconds())

        // Math Quiz Reward: claimable once per day, disabled after claiming today
        assertTrue(timeUpChild.canClaimMathRewardToday())
        val claimedToday = timeUpChild.copy(
            bonusMinutesToday = timeUpChild.mathRewardMinutes,
            mathRewardClaimedDate = LocalDate.now().toString()
        )
        assertFalse(claimedToday.canClaimMathRewardToday())
        assertFalse(claimedToday.shouldLockNow())
    }

    @Test
    fun testAnswerMatcher_Vocab_Synonyms_Phrases_ShortSentences() {
        // Exact MCQ & numbers
        assertTrue(com.cray.childcare.shared.ui.AnswerMatcher.isAnswerCorrect("b", "B"))
        assertTrue(com.cray.childcare.shared.ui.AnswerMatcher.isAnswerCorrect("23", "23"))
        assertFalse(com.cray.childcare.shared.ui.AnswerMatcher.isAnswerCorrect("24", "23"))

        // Myanmar Unicode text preservation & matching
        assertTrue(com.cray.childcare.shared.ui.AnswerMatcher.isAnswerCorrect("မင်္ဂလာပါ", "မင်္ဂလာပါ"))
        assertTrue(com.cray.childcare.shared.ui.AnswerMatcher.isAnswerCorrect("ထမင်းစားမယ်", "ထမင်းစားမယ်"))
        assertFalse(com.cray.childcare.shared.ui.AnswerMatcher.isAnswerCorrect("ရေသောက်မယ်", "ထမင်းစားမယ်"))

        // Multi-device simultaneous usage deduplication (using 2 tablets at same time = 1x wall-clock!)
        val zone = java.time.ZoneId.systemDefault()
        val baseMs = LocalDate.now(zone).atTime(10, 0).atZone(zone).toInstant().toEpochMilli()
        // 1. Tablet 1 used 10:00 -> 10:35 (2100s = 35m)
        val tab1Bits = DailyTimeSlots.markRange(ByteArray(DailyTimeSlots.RAW_BYTES), baseMs, baseMs + 2_095_000L, zone)
        val tab1Enc = DailyTimeSlots.encode(tab1Bits)
        assertEquals(2100L, DailyTimeSlots.countSecondsFromEncoded(tab1Enc))

        // 2. Tablet 2 used simultaneously 10:25 -> 10:35 (10m overlap!) + sequentially 10:35 -> 11:00 (+25m)
        val tab2Start = baseMs + 1_500_000L // 10:25
        val tab2End = baseMs + 3_595_000L   // 10:59:55 -> 11:00
        val tab2Bits = DailyTimeSlots.markRange(ByteArray(DailyTimeSlots.RAW_BYTES), tab2Start, tab2End, zone)
        val tab2Enc = DailyTimeSlots.encode(tab2Bits)
        assertEquals(2100L, DailyTimeSlots.countSecondsFromEncoded(tab2Enc)) // 35m on Tablet 2 alone

        // 3. Shared across both tablets (Tablet 1 | Tablet 2): 10:00 -> 11:00 = EXACT 60m (3600s), NOT 70m!
        val sharedOnTab2 = DailyTimeSlots.unionEncoded(listOf(tab1Enc, tab2Enc))
        assertEquals(3600L, DailyTimeSlots.countSecondsFromEncoded(sharedOnTab2))

        // 4. Both tablets report combined slots to CRayAdmin -> idempotent (still EXACT 3600s, zero double-count!)
        val adminMerged = DailyTimeSlots.unionEncoded(listOf(tab1Enc, sharedOnTab2, sharedOnTab2))
        assertEquals(3600L, DailyTimeSlots.countSecondsFromEncoded(adminMerged))

        // 5. Child profile hits Time's Up at 60m limit automatically!
        val daughter = ChildProfile(
            name = "Daughter",
            dailyLimitMinutes = 60,
            usedSecondsToday = DailyTimeSlots.countSecondsFromEncoded(sharedOnTab2),
            bedtimeEnabled = false,
            lastUpdatedDate = LocalDate.now(zone).toString()
        )
        assertTrue(daughter.shouldLockNow())
        assertEquals(LockReason.TIME_UP, daughter.currentLockReason())

        // 6. Dynamic Mon-Sun daily limits (e.g. Mon=60m, Sat=180m)
        val dynamicChild = daughter.copy(
            dailyLimitMinutes = 60,
            perDayLimitMinutes = mapOf("MON" to 60, "SAT" to 180, "SUN" to 150)
        )
        assertEquals(60, dynamicChild.effectiveDailyLimitMinutes(LocalDate.of(2026, 12, 14))) // Monday
        assertEquals(180, dynamicChild.effectiveDailyLimitMinutes(LocalDate.of(2026, 12, 19))) // Saturday
        assertEquals(150, dynamicChild.effectiveDailyLimitMinutes(LocalDate.of(2026, 12, 20))) // Sunday
        assertEquals(60, dynamicChild.effectiveDailyLimitMinutes(LocalDate.of(2026, 12, 16))) // Wednesday fallback

        // 7. Allowed Time Windows (e.g. 7 AM - 10 AM, 12 PM - 5 PM)
        val windowedChild = dynamicChild.copy(
            allowedTimeWindowsEnabled = true,
            allowedTimeWindows = listOf(
                com.cray.childcare.shared.model.AllowedTimeWindow(7, 0, 10, 0),
                com.cray.childcare.shared.model.AllowedTimeWindow(12, 0, 17, 0)
            )
        )
        assertFalse(windowedChild.isOutsideAllowedWindows(LocalTime.of(8, 30)))  // Inside 7 AM - 10 AM
        assertTrue(windowedChild.isOutsideAllowedWindows(LocalTime.of(10, 30)))  // Outside (gap 10 AM - 12 PM)
        assertFalse(windowedChild.isOutsideAllowedWindows(LocalTime.of(12, 0)))  // Inside 12 PM - 5 PM
        assertTrue(windowedChild.isOutsideAllowedWindows(LocalTime.of(17, 0)))   // Outside at 5 PM!

        // 8. Weekend vs School-Night Bedtime (School 21:00-07:00, Weekend Fri/Sat 22:00-08:00)
        val wkndBedChild = dynamicChild.copy(
            bedtimeEnabled = true,
            bedtimeStartHour = 21,
            bedtimeEndHour = 7,
            weekendBedtimeEnabled = true,
            weekendBedtimeStartHour = 22,
            weekendBedtimeEndHour = 8
        )
        assertTrue(wkndBedChild.isBedtimeNow(LocalTime.of(21, 30), LocalDate.of(2026, 12, 16)))  // Wed 9:30 PM -> Bedtime
        assertFalse(wkndBedChild.isBedtimeNow(LocalTime.of(21, 30), LocalDate.of(2026, 12, 18))) // Fri 9:30 PM -> Still awake!
        assertTrue(wkndBedChild.isBedtimeNow(LocalTime.of(22, 15), LocalDate.of(2026, 12, 18)))  // Fri 10:15 PM -> Bedtime
        assertTrue(wkndBedChild.isBedtimeNow(LocalTime.of(7, 30), LocalDate.of(2026, 12, 19)))   // Sat 7:30 AM -> Still sleeping!
        assertFalse(wkndBedChild.isBedtimeNow(LocalTime.of(8, 0), LocalDate.of(2026, 12, 19)))   // Sat 8:00 AM -> Auto-unlocked!

        // Vocabulary with minor spelling typo
        assertTrue(com.cray.childcare.shared.ui.AnswerMatcher.isAnswerCorrect("photosinthesis", "photosynthesis"))
        assertTrue(com.cray.childcare.shared.ui.AnswerMatcher.isAnswerCorrect("beautifull", "beautiful"))

        // Built-in synonym match & parent '/' alternatives
        assertTrue(com.cray.childcare.shared.ui.AnswerMatcher.isAnswerCorrect("joyful", "happy"))
        assertTrue(com.cray.childcare.shared.ui.AnswerMatcher.isAnswerCorrect("large", "big"))
        assertTrue(com.cray.childcare.shared.ui.AnswerMatcher.isAnswerCorrect("glad", "happy / glad"))

        // Short sentence with similar meaning (ignores filler words + uses stems/synonyms)
        assertTrue(
            com.cray.childcare.shared.ui.AnswerMatcher.isAnswerCorrect(
                "sun give light and warm",
                "The sun gives us light and heat"
            )
        )
        assertTrue(
            com.cray.childcare.shared.ui.AnswerMatcher.isAnswerCorrect(
                "plants make food using sunlight",
                "Plants create food with sunlight"
            )
        )

        // Clearly wrong answer rejected
        assertFalse(com.cray.childcare.shared.ui.AnswerMatcher.isAnswerCorrect("elephant", "photosynthesis"))
        assertFalse(
            com.cray.childcare.shared.ui.AnswerMatcher.isAnswerCorrect(
                "cats like sleeping",
                "The sun gives us light and heat"
            )
        )
    }

    @Test
    fun parentLockAutoUnlocksAfterNextMorningBedtimeEnds() {
        val zone = java.time.ZoneId.of("UTC")
        val child = ChildProfile(
            name = "Emma",
            bedtimeEnabled = true,
            bedtimeStartHour = 21,
            bedtimeEndHour = 7,
            forceLocked = true
        )

        val lockedLastNight = LocalDate.of(2026, 12, 17).atTime(20, 30).atZone(zone).toInstant().toEpochMilli()
        val duringBedtime = LocalDate.of(2026, 12, 18).atTime(6, 59).atZone(zone).toInstant().toEpochMilli()
        val afterBedtimeEnds = LocalDate.of(2026, 12, 18).atTime(7, 5).atZone(zone).toInstant().toEpochMilli()
        val lockedThisMorning = LocalDate.of(2026, 12, 18).atTime(8, 0).atZone(zone).toInstant().toEpochMilli()
        val laterThisMorning = LocalDate.of(2026, 12, 18).atTime(8, 30).atZone(zone).toInstant().toEpochMilli()

        // Locked at 8:30 PM -> stays locked during bedtime (6:59 AM), auto-unlocks after bedtime ends (7:05 AM)
        assertFalse(child.didBedtimeEndAfter(lockedLastNight, duringBedtime, zone))
        assertTrue(child.didBedtimeEndAfter(lockedLastNight, afterBedtimeEnds, zone))

        // Locked at 8:00 AM (after today's bedtime ended) -> MUST stay locked at 8:30 AM!
        assertFalse(child.didBedtimeEndAfter(lockedThisMorning, laterThisMorning, zone))

        // ManagedDevice helper agrees
        val devLockedLastNight = ManagedDevice(deviceId = "d1", remoteForceLock = true, remoteForceLockAtMs = lockedLastNight)
        assertFalse(devLockedLastNight.effectiveRemoteForceLock(child, afterBedtimeEnds))
        val devLockedThisMorning = ManagedDevice(deviceId = "d1", remoteForceLock = true, remoteForceLockAtMs = lockedThisMorning)
        assertTrue(devLockedThisMorning.effectiveRemoteForceLock(child, laterThisMorning))
    }

    @Test
    fun usageReportBuilderComputesPeriodsAdviceAndPieSlices() {
        val today = LocalDate.of(2026, 12, 17)
        val history = mapOf(
            today.minusDays(1).toString() to 65,
            today.minusDays(2).toString() to 62,
            today.minusDays(3).toString() to 70,
            today.minusDays(10).toString() to 45,
            today.minusMonths(2).toString() to 50
        )
        val child = ChildProfile(
            name = "Emma",
            dailyLimitMinutes = 60,
            usedSecondsToday = 3600L, // 60m
            lastUpdatedDate = today.toString(),
            dailyHistoryMinutes = history,
            topAppsSecondsToday = mapOf(
                "com.google.android.youtube" to 2400L,
                "com.roblox.client" to 1200L
            )
        )

        val weekly = com.cray.childcare.shared.ui.UsageReportPdfExporter.buildUsageReportData(
            child = child,
            period = com.cray.childcare.shared.ui.UsagePeriod.WEEKLY,
            appNameResolver = { it.substringAfterLast('.') },
            today = today
        )
        assertEquals(7, weekly.buckets.size)
        assertEquals(com.cray.childcare.shared.ui.AdviceTone.REDUCE, weekly.advice.tone)
        assertEquals(2, weekly.appSlices.size)

        val monthly = com.cray.childcare.shared.ui.UsageReportPdfExporter.buildUsageReportData(
            child = child,
            period = com.cray.childcare.shared.ui.UsagePeriod.MONTHLY,
            appNameResolver = { it },
            today = today
        )
        assertEquals(4, monthly.buckets.size)

        val yearly = com.cray.childcare.shared.ui.UsageReportPdfExporter.buildUsageReportData(
            child = child,
            period = com.cray.childcare.shared.ui.UsagePeriod.YEARLY,
            appNameResolver = { it },
            today = today
        )
        assertEquals(12, yearly.buckets.size)
    }
}
