package com.cray.childcare.shared.data

import android.util.Log
import com.cray.childcare.shared.model.ActivityLog
import com.cray.childcare.shared.model.ChildProfile
import com.cray.childcare.shared.model.FamilySettings
import com.cray.childcare.shared.model.ManagedDevice
import com.google.gson.Gson
import com.google.gson.JsonParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

data class CloudHttpResult(
    val ok: Boolean,
    val code: Int,
    val body: String? = null,
    val error: String? = null
)

/**
 * Zero-rebuild Cloud Sync over 4G/5G Mobile Data & Internet using Firebase Realtime Database REST API.
 * Safely encodes/decodes dots in package-name map keys (since Firebase RTDB forbids '.' in keys)
 * and reports clear diagnostic messages for connection or rules errors.
 */
class CloudRestSyncEngine {

    companion object {
        private const val TAG = "CloudRestSync"
        private const val DOT_TOKEN = "__DOT__"
    }

    private val gson = Gson()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollJob: Job? = null

    @Volatile
    var isConnected: Boolean = false
        private set

    @Volatile
    var lastStatusMessage: String = ""
        private set

    fun normalizeBaseUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim().trimEnd('/')
        if (trimmed.isBlank()) return ""
        val withScheme = if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else {
            "https://$trimmed"
        }
        // Strip accidental trailing /families/... or .json if user pasted a subpath
        return withScheme.substringBefore("/families").removeSuffix(".json").trimEnd('/')
    }

    fun startPolling(
        baseUrlProvider: () -> String,
        familyCodeProvider: () -> String,
        pollIntervalProvider: () -> Long = { 1500L },
        defaultFaceRecognitionProvider: () -> Boolean = { true },
        onStatusChanged: (connected: Boolean, statusMessage: String) -> Unit,
        onStateFetched: (settings: FamilySettings?, children: List<ChildProfile>, devices: List<ManagedDevice>, logs: List<ActivityLog>) -> Unit
    ) {
        stop()
        pollJob = scope.launch {
            var consecutiveFailures = 0
            while (isActive) {
                val base = normalizeBaseUrl(baseUrlProvider())
                val code = familyCodeProvider().trim().uppercase()
                if (base.isNotBlank() && code.isNotBlank()) {
                    val res = fetchFamilyTree(base, code, defaultFaceRecognitionProvider(), onStateFetched)
                    if (res.ok) {
                        consecutiveFailures = 0
                        isConnected = true
                        val standby = pollIntervalProvider() > 3_500L
                        lastStatusMessage = if (standby) {
                            "Auto • Home Wi-Fi + Cloud"
                        } else {
                            "Auto • Cloud Sync (4G/5G & Wi-Fi)"
                        }
                        onStatusChanged(true, lastStatusMessage)
                    } else {
                        consecutiveFailures++
                        // Tolerate up to 2 transient packet drops without flapping UI to disconnected
                        if (consecutiveFailures >= 3 || !isConnected) {
                            isConnected = false
                            lastStatusMessage = res.error ?: "Cloud sync error (HTTP ${res.code})"
                            onStatusChanged(false, lastStatusMessage)
                        }
                    }
                } else {
                    consecutiveFailures = 0
                    isConnected = false
                }
                // Sleep in 1s slices so if a device leaves Wi-Fi, fast 1.5s Cloud Sync wakes up within 1s!
                var waitedMs = 0L
                while (isActive) {
                    val targetMs = pollIntervalProvider().coerceAtLeast(1500L)
                    val remaining = targetMs - waitedMs
                    if (remaining <= 0L) break
                    val step = remaining.coerceAtMost(1000L)
                    delay(step)
                    waitedMs += step
                }
            }
        }
    }

    fun stop() {
        pollJob?.cancel()
        pollJob = null
        isConnected = false
    }

    fun patchDeviceUsageMaps(
        baseUrl: String,
        familyCode: String,
        deviceId: String,
        dailyUsedSecondsByChild: Map<String, Long>,
        dailySlotBitsByChild: Map<String, String>
    ): CloudHttpResult {
        val base = normalizeBaseUrl(baseUrl)
        if (base.isBlank() || familyCode.isBlank() || deviceId.isBlank()) {
            return CloudHttpResult(false, 0, error = "Missing params")
        }
        val payload = mapOf(
            "dailyUsedSecondsByChild" to dailyUsedSecondsByChild,
            "dailySlotBitsByChild" to dailySlotBitsByChild
        )
        return request("PATCH", "$base/families/$familyCode/devices/$deviceId.json", gson.toJson(payload))
    }

    fun putSettings(baseUrl: String, familyCode: String, settings: FamilySettings): CloudHttpResult {
        val base = normalizeBaseUrl(baseUrl)
        if (base.isBlank() || familyCode.isBlank()) return CloudHttpResult(false, 0, error = "No Cloud URL")
        return request("PUT", "$base/families/$familyCode/settings.json", gson.toJson(settings))
    }

    fun putChild(baseUrl: String, familyCode: String, child: ChildProfile): CloudHttpResult {
        val base = normalizeBaseUrl(baseUrl)
        if (base.isBlank() || familyCode.isBlank()) return CloudHttpResult(false, 0, error = "No Cloud URL")
        val safeChild = encodeChildForRtdb(child)
        return request("PUT", "$base/families/$familyCode/children/${child.id}.json", gson.toJson(safeChild))
    }

    fun patchChildVoiceReply(
        baseUrl: String,
        familyCode: String,
        childId: String,
        reply: com.cray.childcare.shared.model.VoiceAnnouncement
    ): CloudHttpResult {
        val base = normalizeBaseUrl(baseUrl)
        if (base.isBlank() || familyCode.isBlank()) return CloudHttpResult(false, 0, error = "No Cloud URL")
        val patch = mapOf("latestChildVoiceReply" to reply)
        return request("PATCH", "$base/families/$familyCode/children/$childId.json", gson.toJson(patch))
    }

    fun patchChildTimeRequest(
        baseUrl: String,
        familyCode: String,
        childId: String,
        req: com.cray.childcare.shared.model.TimeExtensionRequest
    ): CloudHttpResult {
        val base = normalizeBaseUrl(baseUrl)
        if (base.isBlank() || familyCode.isBlank()) return CloudHttpResult(false, 0, error = "No Cloud URL")
        val patch = mapOf("latestTimeRequest" to req)
        return request("PATCH", "$base/families/$familyCode/children/$childId.json", gson.toJson(patch))
    }

    fun deleteChild(baseUrl: String, familyCode: String, childId: String): CloudHttpResult {
        val base = normalizeBaseUrl(baseUrl)
        if (base.isBlank() || familyCode.isBlank()) return CloudHttpResult(false, 0, error = "No Cloud URL")
        return request("DELETE", "$base/families/$familyCode/children/$childId.json", null)
    }

    fun patchChildUsage(
        baseUrl: String,
        familyCode: String,
        childId: String,
        usedSecondsToday: Long,
        perAppUsedSecondsToday: Map<String, Long>,
        topAppsSecondsToday: Map<String, Long>,
        dailyHistoryMinutes: Map<String, Int>,
        dailyAppHistoryMinutes: Map<String, Map<String, Int>> = emptyMap(),
        lastUpdatedDate: String,
        bonusMinutesToday: Int? = null,
        bonusMinutesDate: String? = null
    ): CloudHttpResult {
        val base = normalizeBaseUrl(baseUrl)
        if (base.isBlank() || familyCode.isBlank()) return CloudHttpResult(false, 0, error = "No Cloud URL")
        val encodedAppHistory = dailyAppHistoryMinutes.mapValues { (_, appMap) ->
            appMap.mapKeys { it.key.replace(".", DOT_TOKEN) }
        }
        val payload = mutableMapOf<String, Any>(
            "usedSecondsToday" to usedSecondsToday,
            "perAppUsedSecondsToday" to perAppUsedSecondsToday.mapKeys { it.key.replace(".", DOT_TOKEN) },
            "topAppsSecondsToday" to topAppsSecondsToday.mapKeys { it.key.replace(".", DOT_TOKEN) },
            "dailyHistoryMinutes" to dailyHistoryMinutes,
            "dailyAppHistoryMinutes" to encodedAppHistory,
            "lastUpdatedDate" to lastUpdatedDate
        )
        if (bonusMinutesToday != null) {
            payload["bonusMinutesToday"] = bonusMinutesToday
        }
        if (bonusMinutesDate != null) {
            payload["bonusMinutesDate"] = bonusMinutesDate
        }
        return request("PATCH", "$base/families/$familyCode/children/$childId.json", gson.toJson(payload))
    }

    fun patchDeviceHeartbeatFromChild(baseUrl: String, familyCode: String, device: ManagedDevice): CloudHttpResult {
        val base = normalizeBaseUrl(baseUrl)
        if (base.isBlank() || familyCode.isBlank()) return CloudHttpResult(false, 0, error = "No Cloud URL")
        // NEVER overwrite Admin-controlled fields (remoteForceLock, iconHidden, faceRecognitionRequired, assignedChildId/Name)!
        val payload = mapOf(
            "deviceId" to device.deviceId,
            "deviceName" to device.deviceName,
            "manufacturer" to device.manufacturer,
            "model" to device.model,
            "lastSeenTimestamp" to device.lastSeenTimestamp,
            "activeChildId" to device.activeChildId,
            "activeChildName" to device.activeChildName,
            "isLocked" to device.isLocked,
            "currentForegroundApp" to device.currentForegroundApp,
            "activeRunningApps" to device.activeRunningApps,
            "batteryPercent" to device.batteryPercent,
            "cameraMonitoringActive" to device.cameraMonitoringActive,
            "installedApps" to device.installedApps,
            "newlyInstalledApps" to device.newlyInstalledApps,
            "mediaVolumePercent" to device.mediaVolumePercent,
            "dailyUsageDate" to device.dailyUsageDate,
            "dailyUsedSecondsByChild" to device.dailyUsedSecondsByChild,
            "dailySlotBitsByChild" to device.dailySlotBitsByChild
        )
        return request("PATCH", "$base/families/$familyCode/devices/${device.deviceId}.json", gson.toJson(payload))
    }

    fun patchDeviceAdminFlags(
        baseUrl: String,
        familyCode: String,
        deviceId: String,
        remoteForceLock: Boolean,
        remoteForceLockAtMs: Long = 0L,
        iconHidden: Boolean,
        uninstallProtected: Boolean = true,
        faceRecognitionRequired: Boolean,
        assignedChildId: String?,
        assignedChildName: String?
    ): CloudHttpResult {
        val base = normalizeBaseUrl(baseUrl)
        if (base.isBlank() || familyCode.isBlank()) return CloudHttpResult(false, 0, error = "No Cloud URL")
        val payload = mapOf(
            "remoteForceLock" to remoteForceLock,
            "remoteForceLockAtMs" to remoteForceLockAtMs,
            "iconHidden" to iconHidden,
            "uninstallProtected" to uninstallProtected,
            "faceRecognitionRequired" to faceRecognitionRequired,
            "assignedChildId" to assignedChildId,
            "assignedChildName" to assignedChildName
        )
        return request("PATCH", "$base/families/$familyCode/devices/$deviceId.json", gson.toJson(payload))
    }

    fun patchDeviceCommand(
        baseUrl: String,
        familyCode: String,
        deviceId: String,
        command: com.cray.childcare.shared.model.DeviceRemoteCommand
    ): CloudHttpResult {
        val base = normalizeBaseUrl(baseUrl)
        if (base.isBlank() || familyCode.isBlank()) return CloudHttpResult(false, 0, error = "No Cloud URL")
        val patch = mapOf("latestCommand" to command)
        return request("PATCH", "$base/families/$familyCode/devices/$deviceId.json", gson.toJson(patch))
    }

    fun deleteDevice(baseUrl: String, familyCode: String, deviceId: String): CloudHttpResult {
        val base = normalizeBaseUrl(baseUrl)
        if (base.isBlank() || familyCode.isBlank()) return CloudHttpResult(false, 0, error = "No Cloud URL")
        return request("DELETE", "$base/families/$familyCode/devices/$deviceId.json", null)
    }

    fun putDevice(baseUrl: String, familyCode: String, device: ManagedDevice): CloudHttpResult {
        val base = normalizeBaseUrl(baseUrl)
        if (base.isBlank() || familyCode.isBlank()) return CloudHttpResult(false, 0, error = "No Cloud URL")
        return request("PUT", "$base/families/$familyCode/devices/${device.deviceId}.json", gson.toJson(device))
    }

    fun putLog(baseUrl: String, familyCode: String, log: ActivityLog): CloudHttpResult {
        val base = normalizeBaseUrl(baseUrl)
        if (base.isBlank() || familyCode.isBlank()) return CloudHttpResult(false, 0, error = "No Cloud URL")
        return request("PUT", "$base/families/$familyCode/logs/${log.id}.json", gson.toJson(log))
    }

    fun getVideoCallSignal(baseUrl: String, familyCode: String, callId: String): CloudHttpResult {
        val base = normalizeBaseUrl(baseUrl)
        val code = familyCode.trim().uppercase()
        if (base.isBlank() || code.isBlank() || callId.isBlank()) return CloudHttpResult(false, 0, error = "Invalid call params")
        return request("GET", "$base/families/$code/videoCalls/$callId.json", null)
    }

    fun patchVideoCallSignal(baseUrl: String, familyCode: String, callId: String, payloadJson: String): CloudHttpResult {
        val base = normalizeBaseUrl(baseUrl)
        val code = familyCode.trim().uppercase()
        if (base.isBlank() || code.isBlank() || callId.isBlank()) return CloudHttpResult(false, 0, error = "Invalid call params")
        return request("PATCH", "$base/families/$code/videoCalls/$callId.json", payloadJson)
    }

    fun putVideoCallSubNode(baseUrl: String, familyCode: String, callId: String, subNode: String, payloadJson: String): CloudHttpResult {
        val base = normalizeBaseUrl(baseUrl)
        val code = familyCode.trim().uppercase()
        if (base.isBlank() || code.isBlank() || callId.isBlank()) return CloudHttpResult(false, 0, error = "Invalid call params")
        return request("PUT", "$base/families/$code/videoCalls/$callId/$subNode.json", payloadJson)
    }

    fun fetchFamilyState(
        baseUrl: String,
        familyCode: String,
        defaultFaceRecognition: Boolean = true,
        onStateFetched: (FamilySettings?, List<ChildProfile>, List<ManagedDevice>, List<ActivityLog>) -> Unit
    ): CloudHttpResult {
        val base = normalizeBaseUrl(baseUrl)
        val code = familyCode.trim().uppercase()
        if (base.isBlank() || code.isBlank()) return CloudHttpResult(false, 0, error = "No Cloud URL")
        return fetchFamilyTree(base, code, defaultFaceRecognition, onStateFetched)
    }

    private fun fetchFamilyTree(
        base: String,
        code: String,
        defaultFaceRecognition: Boolean = true,
        onStateFetched: (FamilySettings?, List<ChildProfile>, List<ManagedDevice>, List<ActivityLog>) -> Unit
    ): CloudHttpResult {
        val res = request("GET", "$base/families/$code.json", null)
        if (!res.ok) return res
        val raw = res.body?.trim().orEmpty()
        if (raw.isBlank() || raw == "null") {
            onStateFetched(null, emptyList(), emptyList(), emptyList())
            return res
        }
        return try {
            val rootObj = JsonParser.parseString(raw).asJsonObject

            val settingsObj = if (rootObj.has("settings") && rootObj.get("settings").isJsonObject) {
                runCatching { gson.fromJson(rootObj.get("settings"), FamilySettings::class.java) }.getOrNull()
            } else null

            val children = mutableListOf<ChildProfile>()
            if (rootObj.has("children") && rootObj.get("children").isJsonObject) {
                for ((_, el) in rootObj.getAsJsonObject("children").entrySet()) {
                    if (el.isJsonObject) {
                        val childObj = el.asJsonObject
                        runCatching { gson.fromJson(childObj, ChildProfile::class.java) }
                            .getOrNull()
                            ?.let { parsed ->
                                val fixed = parsed.copy(
                                    perDayLimitMinutes = parsed.effectivePerDayLimitMinutes(),
                                    allowedTimeWindows = parsed.effectiveAllowedTimeWindows(),
                                    weekendBedtimeStartHour = if (childObj.has("weekendBedtimeStartHour") && parsed.weekendBedtimeStartHour in 1..23) parsed.weekendBedtimeStartHour else 22,
                                    weekendBedtimeEndHour = if (childObj.has("weekendBedtimeEndHour") && parsed.weekendBedtimeEndHour in 1..23) parsed.weekendBedtimeEndHour else 8,
                                    soundEnabled = if (childObj.has("soundEnabled")) parsed.soundEnabled else true,
                                    warningMinutesBeforeLock = if (childObj.has("warningMinutesBeforeLock") && parsed.warningMinutesBeforeLock in 5..30) parsed.warningMinutesBeforeLock else 15,
                                    cameraCoverLockEnabled = if (childObj.has("cameraCoverLockEnabled")) parsed.cameraCoverLockEnabled else true,
                                    breakEnabled = if (childObj.has("breakEnabled")) parsed.breakEnabled else true,
                                    breakAfterMinutes = if (childObj.has("breakAfterMinutes") && parsed.breakAfterMinutes in 5..240) parsed.breakAfterMinutes else 60,
                                    breakDurationMinutes = if (childObj.has("breakDurationMinutes") && parsed.breakDurationMinutes in 1..60) parsed.breakDurationMinutes else 10,
                                    mathRewardEnabled = if (childObj.has("mathRewardEnabled")) parsed.mathRewardEnabled else true,
                                    mathRewardMinutes = if (childObj.has("mathRewardMinutes") && parsed.mathRewardMinutes in 5..30) parsed.mathRewardMinutes else 10,
                                    minutesPerStar = if (childObj.has("minutesPerStar") && parsed.minutesPerStar > 0) parsed.minutesPerStar else 10,
                                    mockingStyle = (parsed.mockingStyle as com.cray.childcare.shared.model.MockingStyle?) ?: com.cray.childcare.shared.model.MockingStyle.TONGUE_OUT,
                                    lockWallpaper = (parsed.lockWallpaper as com.cray.childcare.shared.model.LockWallpaper?) ?: com.cray.childcare.shared.model.LockWallpaper.PINK_CHICKS,
                                    mathDifficulty = (parsed.mathDifficulty as com.cray.childcare.shared.model.MathDifficulty?) ?: com.cray.childcare.shared.model.MathDifficulty.MEDIUM,
                                    rewardMode = (parsed.rewardMode as com.cray.childcare.shared.model.RewardMode?) ?: com.cray.childcare.shared.model.RewardMode.BOTH
                                )
                                children.add(decodeChildFromRtdb(fixed))
                            }
                    }
                }
            }

            val devices = mutableListOf<ManagedDevice>()
            if (rootObj.has("devices") && rootObj.get("devices").isJsonObject) {
                for ((_, el) in rootObj.getAsJsonObject("devices").entrySet()) {
                    if (el.isJsonObject) {
                        val devObj = el.asJsonObject
                        runCatching { gson.fromJson(devObj, ManagedDevice::class.java) }
                            .getOrNull()
                            ?.let { parsed ->
                                if (parsed.deviceId.isNotBlank()) {
                                    // Gson sets missing primitive Booleans to false (bypassing Kotlin `= true` defaults).
                                    // Preserve true defaults whenever CRayAdmin hasn't explicitly written the flag yet!
                                    val fixed = parsed.copy(
                                        uninstallProtected = if (devObj.has("uninstallProtected")) parsed.uninstallProtected else true,
                                        faceRecognitionRequired = if (devObj.has("faceRecognitionRequired")) parsed.faceRecognitionRequired else defaultFaceRecognition
                                    )
                                    devices.add(fixed)
                                }
                            }
                    }
                }
            }

            val logs = mutableListOf<ActivityLog>()
            if (rootObj.has("logs") && rootObj.get("logs").isJsonObject) {
                for ((_, el) in rootObj.getAsJsonObject("logs").entrySet()) {
                    if (el.isJsonObject) {
                        runCatching { gson.fromJson(el, ActivityLog::class.java) }
                            .getOrNull()
                            ?.let { logs.add(it) }
                    }
                }
            }

            onStateFetched(
                settingsObj,
                children.sortedBy { it.name.lowercase() },
                devices.sortedWith(compareBy<ManagedDevice>({ it.deviceName.lowercase() }, { it.deviceId })),
                logs.sortedByDescending { it.timestamp }.take(80)
            )
            res
        } catch (e: Exception) {
            Log.e(TAG, "Failed parsing cloud snapshot: ${e.message}")
            CloudHttpResult(false, 200, error = "Parse error: ${e.message}")
        }
    }

    private fun encodeChildForRtdb(child: ChildProfile): ChildProfile {
        return child.copy(
            perAppLimitsMinutes = child.perAppLimitsMinutes.mapKeys { it.key.replace(".", DOT_TOKEN) },
            perAppUsedSecondsToday = child.perAppUsedSecondsToday.mapKeys { it.key.replace(".", DOT_TOKEN) },
            topAppsSecondsToday = child.topAppsSecondsToday.mapKeys { it.key.replace(".", DOT_TOKEN) },
            dailyAppHistoryMinutes = (child.dailyAppHistoryMinutes ?: emptyMap()).mapValues { (_, appMap) ->
                appMap.mapKeys { it.key.replace(".", DOT_TOKEN) }
            }
        )
    }

    private fun decodeChildFromRtdb(child: ChildProfile): ChildProfile {
        return child.copy(
            perAppLimitsMinutes = child.perAppLimitsMinutes.mapKeys { it.key.replace(DOT_TOKEN, ".") },
            perAppUsedSecondsToday = child.perAppUsedSecondsToday.mapKeys { it.key.replace(DOT_TOKEN, ".") },
            topAppsSecondsToday = child.topAppsSecondsToday.mapKeys { it.key.replace(DOT_TOKEN, ".") },
            dailyAppHistoryMinutes = (child.dailyAppHistoryMinutes ?: emptyMap()).mapValues { (_, appMap) ->
                appMap.mapKeys { it.key.replace(DOT_TOKEN, ".") }
            }
        )
    }

    private fun request(method: String, urlStr: String, body: String?): CloudHttpResult {
        val first = requestOnce(method, urlStr, body)
        if (first.ok || (first.code in 400..499)) return first
        // Fast single retry on transient network/socket blips or 5xx
        try { Thread.sleep(250L) } catch (_: InterruptedException) {}
        return requestOnce(method, urlStr, body)
    }

    private fun requestOnce(method: String, urlStr: String, body: String?): CloudHttpResult {
        return try {
            // Android's HttpURLConnection rejects "PATCH" on some API levels; Firebase RTDB supports
            // POST with X-HTTP-Method-Override: PATCH cleanly on every Android version!
            val actualMethod = if (method == "PATCH") "POST" else method
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = actualMethod
                connectTimeout = 8000
                readTimeout = 10000
                setRequestProperty("Accept", "application/json")
                setRequestProperty("Accept-Encoding", "gzip")
                if (method == "PATCH") {
                    setRequestProperty("X-HTTP-Method-Override", "PATCH")
                }
                if (body != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                }
            }
            if (body != null) {
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val isGzip = conn.contentEncoding?.contains("gzip", ignoreCase = true) == true
            val rawStream = if (code in 200..299) conn.inputStream else conn.errorStream
            val resultBody = rawStream?.let { stream ->
                val decoded = if (isGzip) GZIPInputStream(stream) else stream
                decoded.bufferedReader(Charsets.UTF_8).use { it.readText() }
            }
            conn.disconnect()
            if (code in 200..299) {
                CloudHttpResult(true, code, body = resultBody)
            } else {
                val hint = when (code) {
                    401, 403 -> "HTTP $code Permission Denied — in Firebase Realtime DB -> Rules, set \".read\": true and \".write\": true"
                    404 -> "HTTP 404 — check your Firebase Realtime Database URL"
                    else -> "HTTP $code: ${resultBody?.take(80) ?: "Failed"}"
                }
                CloudHttpResult(false, code, error = hint)
            }
        } catch (e: Exception) {
            Log.w(TAG, "$method $urlStr failed: ${e.message}")
            CloudHttpResult(false, 0, error = "Network error: ${e.message ?: "No internet"}")
        }
    }
}
