package com.cray.childcare.shared.data

import android.content.Context
import android.util.Log
import com.cray.childcare.shared.model.ActivityEventType
import com.cray.childcare.shared.model.ActivityLog
import com.cray.childcare.shared.model.ChildProfile
import com.cray.childcare.shared.model.DailyTimeSlots
import com.cray.childcare.shared.model.DeviceCommandType
import com.cray.childcare.shared.model.DeviceRemoteCommand
import com.cray.childcare.shared.model.FamilySettings
import com.cray.childcare.shared.model.InstalledAppInfo
import com.cray.childcare.shared.model.LockPolicyHelper
import com.cray.childcare.shared.model.LockWallpaper
import com.cray.childcare.shared.model.ManagedDevice
import com.cray.childcare.shared.model.MathDifficulty
import com.cray.childcare.shared.model.MockingStyle
import com.cray.childcare.shared.model.ReviewSheet
import com.cray.childcare.shared.model.RewardMode
import com.cray.childcare.shared.model.SystemAppFilter
import com.cray.childcare.shared.model.TimeExtensionRequest
import com.cray.childcare.shared.model.TimeRequestStatus
import com.cray.childcare.shared.model.VoiceAnnouncement
import com.google.firebase.FirebaseApp
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap
import java.util.UUID

data class InstantActionEvent(
    val commandId: String,
    val action: String,
    val targetId: String,
    val payload: String = ""
)

/**
 * Real-time sync repository backed by Firebase Firestore when google-services.json is present,
 * with automatic Home Wi-Fi LAN Sync (Admin Host <-> Child Client) when running without Firebase!
 */
class FamilyRepository(
    private val context: Context,
    private val isAdminHost: Boolean = false
) {

    companion object {
        private const val TAG = "FamilyRepository"
        private const val PREFS_NAME = "cray_childcare_prefs"
        private const val KEY_FAMILY_CODE = "family_code"
        private const val KEY_DEVICE_ID = "device_id"
        private const val KEY_DEVICE_NAME = "device_name"
        private const val KEY_FACE_RECOG_REQUIRED = "face_recog_required"
        private const val KEY_ADMIN_HOST_IP = "admin_host_ip"
        private const val KEY_CLOUD_SYNC_URL = "cloud_sync_url"
        const val FIXED_CLOUD_SYNC_URL = "http://209.74.82.117:8787"
        private const val KEY_WIFI_ONLY_MODE = "wifi_only_mode"
        private const val KEY_LOCAL_CHILDREN = "local_children_json"
        private const val KEY_LOCAL_DEVICES = "local_devices_json"
        private const val KEY_LOCAL_LOGS = "local_logs_json"
        private const val KEY_LOCAL_SETTINGS = "local_settings_json"
        private const val KEY_ADMIN_UPDATED_AT = "local_admin_updated_at"
        private const val KEY_LOCAL_DEVICE_USAGE_DATE = "local_device_usage_date"
        private const val KEY_LOCAL_DEVICE_USAGE_MAP = "local_device_usage_map_json"
        private const val KEY_LOCAL_DEVICE_SLOTS_MAP = "local_device_slots_map_json"
        private const val KEY_PEER_DEVICE_SLOTS_MAP = "peer_device_slots_map_json"
        private const val KEY_APPLIED_RESET_MAP = "applied_child_reset_ms_json"
        private const val KEY_ADMIN_APP_LOCK_ENABLED = "admin_app_lock_enabled"
        private const val KEY_CACHED_INSTALLED_APPS = "cached_installed_apps_json"
    }

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val gson = Gson()
    private val lanSync = LanSyncEngine(context, isAdminHost)
    private val cloudRestSync = CloudRestSyncEngine()
    private val bgScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _instantAction = MutableSharedFlow<InstantActionEvent>(extraBufferCapacity = 16)
    val instantAction: SharedFlow<InstantActionEvent> = _instantAction.asSharedFlow()

    @Volatile
    private var localAdminUpdatedAt: Long = prefs.getLong(KEY_ADMIN_UPDATED_AT, 0L)

    /** Timestamp of the last local admin child save so in-flight cloud polls never clobber fresh edits/photos. */
    @Volatile
    private var lastLocalChildSaveAtMs: Long = 0L

    /** Highest adminUpdatedAt received on CRayChild so a stale peer Admin never reverts a newer Lock/Unlock! */
    @Volatile
    private var lastAppliedAdminUpdatedAt: Long = 0L

    /** Offline-resilient buffer of unsent usage seconds per child (childId -> (pendingSec, lastFgPkg, activePkgs)). */
    private val pendingLanTimeDeltas = ConcurrentHashMap<String, Triple<Long, String, List<String>>>()
    private val deletedDeviceIds = ConcurrentHashMap.newKeySet<String>()
    @Volatile
    private var lastStandbyCloudUsagePushMs: Long = 0L
    @Volatile
    private var lastStandbyCloudHeartbeatPushMs: Long = 0L

    private val _lanConnected = MutableStateFlow(false)
    val lanConnected: StateFlow<Boolean> = _lanConnected.asStateFlow()

    private val _cloudRestConnected = MutableStateFlow(false)
    val cloudRestConnected: StateFlow<Boolean> = _cloudRestConnected.asStateFlow()

    private val _syncStatusMessage = MutableStateFlow("Ready")
    val syncStatusMessage: StateFlow<String> = _syncStatusMessage.asStateFlow()

    val isCloudAvailable: Boolean = try {
        FirebaseApp.getApps(context).isNotEmpty()
    } catch (e: Exception) {
        Log.w(TAG, "Firebase not configured yet, using local mode: ${e.message}")
        false
    }

    private val firestore: FirebaseFirestore? = if (isCloudAvailable) {
        try {
            FirebaseFirestore.getInstance()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to get Firestore instance: ${e.message}")
            null
        }
    } else null

    private val _children = MutableStateFlow<List<ChildProfile>>(emptyList())
    val children: StateFlow<List<ChildProfile>> = _children.asStateFlow()

    private val _devices = MutableStateFlow<List<ManagedDevice>>(emptyList())
    val devices: StateFlow<List<ManagedDevice>> = _devices.asStateFlow()

    private val _cachedInstalledApps = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    val cachedInstalledApps: StateFlow<List<InstalledAppInfo>> = _cachedInstalledApps.asStateFlow()

    private val _logs = MutableStateFlow<List<ActivityLog>>(emptyList())
    val logs: StateFlow<List<ActivityLog>> = _logs.asStateFlow()

    private val _settings = MutableStateFlow(FamilySettings())
    val settings: StateFlow<FamilySettings> = _settings.asStateFlow()

    private var childrenListener: ListenerRegistration? = null
    private var devicesListener: ListenerRegistration? = null
    private var logsListener: ListenerRegistration? = null
    private var settingsListener: ListenerRegistration? = null

    fun getSavedFamilyCode(): String = prefs.getString(KEY_FAMILY_CODE, "") ?: ""

    fun saveFamilyCode(code: String) {
        prefs.edit().putString(KEY_FAMILY_CODE, code.trim().uppercase()).apply()
    }

    fun getOrCreateDeviceId(): String {
        val existing = prefs.getString(KEY_DEVICE_ID, null)
        if (!existing.isNullOrBlank()) return existing
        val created = UUID.randomUUID().toString()
        prefs.edit().putString(KEY_DEVICE_ID, created).apply()
        return created
    }

    fun getSavedDeviceName(): String {
        return prefs.getString(KEY_DEVICE_NAME, null)
            ?: "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}".trim()
    }

    fun saveDeviceName(name: String) {
        prefs.edit().putString(KEY_DEVICE_NAME, name.trim()).apply()
    }

    fun getLocalFaceRecognitionRequired(): Boolean {
        return prefs.getBoolean(KEY_FACE_RECOG_REQUIRED, true)
    }

    fun saveLocalFaceRecognitionRequired(required: Boolean) {
        prefs.edit().putBoolean(KEY_FACE_RECOG_REQUIRED, required).apply()
    }

    fun getSavedAdminHostIp(): String = prefs.getString(KEY_ADMIN_HOST_IP, "") ?: ""

    fun saveAdminHostIp(ip: String) {
        prefs.edit().putString(KEY_ADMIN_HOST_IP, ip.trim()).apply()
    }

    fun getSavedCloudSyncUrl(): String = FIXED_CLOUD_SYNC_URL

    fun saveCloudSyncUrl(url: String) {
        // Cloud Sync URL is fixed to FIXED_CLOUD_SYNC_URL.
    }

    fun isWifiOnlyMode(): Boolean = false

    fun setWifiOnlyMode(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_WIFI_ONLY_MODE, enabled).apply()
    }

    fun isAdminAppLockEnabled(): Boolean = prefs.getBoolean(KEY_ADMIN_APP_LOCK_ENABLED, false)

    fun setAdminAppLockEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_ADMIN_APP_LOCK_ENABLED, enabled).apply()
    }

    private fun activeCloudUrl(): String {
        return if (isWifiOnlyMode()) "" else FIXED_CLOUD_SYNC_URL
    }

    /**
     * True when local Wi-Fi LAN should be the primary transport:
     * - Always true in Wi-Fi Only Mode.
     * - In Auto mode: true when all known devices are actively communicating on the same Wi-Fi,
     *   in which case Cloud Sync drops to a lightweight 20s standby check (waking up in <=1s if
     *   any device moves to 4G/5G or another Wi-Fi).
     */
    fun isUsingLocalWifiPrimary(): Boolean {
        if (isWifiOnlyMode()) return true
        return if (isAdminHost) {
            lanSync.areAllDevicesOnSameWifi(_devices.value.map { it.deviceId })
        } else {
            lanSync.isChildOnSameWifiAsAdmin()
        }
    }

    fun getLocalWifiIp(): String = lanSync.getLocalWifiIpAddress()

    /**
     * Disk-persisted daily usage seconds counted on THIS child device per childId.
     * Survives service restarts, tablet reboots, and Mom/Dad's phone sleeping for hours!
     */
    fun getLocalDeviceUsageByChildToday(): Map<String, Long> {
        ensureLocalDeviceUsageDateIsToday()
        val json = prefs.getString(KEY_LOCAL_DEVICE_USAGE_MAP, null) ?: return emptyMap()
        val type = object : TypeToken<Map<String, Long>>() {}.type
        return runCatching<Map<String, Long>> { gson.fromJson(json, type) }.getOrDefault(emptyMap())
    }

    /**
     * Disk-persisted 5-second slot bitsets per childId for THIS child device today.
     * Bitwise-ORing across multiple tablets ensures simultaneous use on 2 tablets counts as 1x wall-clock time!
     */
    fun getLocalDeviceSlotBitsByChildToday(): Map<String, String> {
        ensureLocalDeviceUsageDateIsToday()
        val json = prefs.getString(KEY_LOCAL_DEVICE_SLOTS_MAP, null) ?: return emptyMap()
        val type = object : TypeToken<Map<String, String>>() {}.type
        return runCatching<Map<String, String>> { gson.fromJson(json, type) }.getOrDefault(emptyMap())
    }

    private fun ensureLocalDeviceUsageDateIsToday() {
        val today = LocalDate.now().toString()
        val savedDate = prefs.getString(KEY_LOCAL_DEVICE_USAGE_DATE, "") ?: ""
        if (savedDate != today) {
            prefs.edit()
                .putString(KEY_LOCAL_DEVICE_USAGE_DATE, today)
                .putString(KEY_LOCAL_DEVICE_USAGE_MAP, "{}")
                .putString(KEY_LOCAL_DEVICE_SLOTS_MAP, "{}")
                .putString(KEY_PEER_DEVICE_SLOTS_MAP, "{}")
                .apply()
        }
    }

    /**
     * Merges a peer child tablet's 5-second slot bitset received directly over Wi-Fi UDP
     * so 2+ tablets share the exact combined "Shared Today" usage even if all Admin phones are locked/off!
     */
    private fun mergePeerChildTabletSlots(date: String, childId: String, peerEncodedSlots: String) {
        if (isAdminHost || childId.isBlank() || peerEncodedSlots.isBlank()) return
        val today = LocalDate.now().toString()
        if (date != today) return
        ensureLocalDeviceUsageDateIsToday()

        val peerMap = getPeerChildSlotBitsToday().toMutableMap()
        val existingPeer = peerMap[childId]
        val unionPeer = if (existingPeer.isNullOrBlank()) {
            peerEncodedSlots
        } else {
            DailyTimeSlots.unionEncoded(listOf(existingPeer, peerEncodedSlots))
        }
        peerMap[childId] = unionPeer
        prefs.edit().putString(KEY_PEER_DEVICE_SLOTS_MAP, gson.toJson(peerMap)).apply()

        // Immediately reflect the combined shared usage in _children so Time's Up locks right away!
        val combinedSec = getSharedUsedSecondsForChildToday(childId)
        val current = _children.value.find { it.id == childId } ?: return
        val normalized = current.normalizedForDate(today)
        if (combinedSec > normalized.usedSecondsToday) {
            val updated = normalized.copy(usedSecondsToday = combinedSec)
            _children.value = (_children.value.filterNot { it.id == updated.id } + updated)
                .sortedBy { it.name.lowercase() }
            saveLocalChildren()
        }
    }

    private fun getPeerChildSlotBitsToday(): Map<String, String> {
        ensureLocalDeviceUsageDateIsToday()
        val json = prefs.getString(KEY_PEER_DEVICE_SLOTS_MAP, null) ?: return emptyMap()
        val type = object : TypeToken<Map<String, String>>() {}.type
        return runCatching<Map<String, String>> { gson.fromJson(json, type) }.getOrDefault(emptyMap())
    }

    /**
     * Returns this child's exact deduplicated Shared Today seconds across THIS tablet + ALL peer tablets
     * on Wi-Fi (simultaneous use on 2 tablets counted only once!).
     */
    fun getSharedUsedSecondsForChildToday(childId: String): Long {
        if (childId.isBlank()) return 0L
        val ownSlots = getLocalDeviceSlotBitsByChildToday()[childId]
        val peerSlots = getPeerChildSlotBitsToday()[childId]
        val list = listOfNotNull(ownSlots, peerSlots).filter { it.isNotBlank() }
        if (list.isEmpty()) return getLocalDeviceUsageByChildToday()[childId] ?: 0L
        val union = DailyTimeSlots.unionEncoded(list)
        return DailyTimeSlots.countSecondsFromEncoded(union)
    }

    /**
     * Returns the bitwise-OR union of THIS tablet's slots + all peer tablets' slots per child today.
     * Sent in every heartbeat so even if Tablet 1 is powered off, Tablet 2 still reports the full
     * combined Shared Today usage to CRayAdmin (and bitwise-OR is 100% idempotent — zero double counting!).
     */
    fun getCombinedSharedSlotBitsByChildToday(): Map<String, String> {
        val own = getLocalDeviceSlotBitsByChildToday()
        val peer = getPeerChildSlotBitsToday()
        return mergeSlotBitMaps(own, peer)
    }

    fun getCombinedSharedUsageByChildToday(): Map<String, Long> {
        val combinedSlots = getCombinedSharedSlotBitsByChildToday()
        val ownSec = getLocalDeviceUsageByChildToday()
        val keys = combinedSlots.keys + ownSec.keys
        return keys.associateWith { cid ->
            val slotSec = combinedSlots[cid]?.let { DailyTimeSlots.countSecondsFromEncoded(it) } ?: 0L
            maxOf(slotSec, ownSec[cid] ?: 0L)
        }
    }

    /** Marks exact wall-clock interval [fromMs, toMs] in this device's 5-second slot bitset! */
    private fun recordLocalDeviceUsageRange(childId: String, fromMs: Long, toMs: Long): Long {
        if (isAdminHost || childId.isBlank()) return 0L
        val today = LocalDate.now().toString()
        val slotsMap = getLocalDeviceSlotBitsByChildToday().toMutableMap()
        val bits = DailyTimeSlots.decode(slotsMap[childId])
        DailyTimeSlots.markRange(bits, fromMs, toMs)
        val encoded = DailyTimeSlots.encode(bits)
        val exactSec = DailyTimeSlots.countSeconds(bits)
        slotsMap[childId] = encoded

        val secMap = getLocalDeviceUsageByChildToday().toMutableMap()
        secMap[childId] = exactSec

        prefs.edit()
            .putString(KEY_LOCAL_DEVICE_USAGE_DATE, today)
            .putString(KEY_LOCAL_DEVICE_SLOTS_MAP, gson.toJson(slotsMap))
            .putString(KEY_LOCAL_DEVICE_USAGE_MAP, gson.toJson(secMap))
            .apply()
        return exactSec
    }

    private fun mergeSlotBitMaps(a: Map<String, String>, b: Map<String, String>): Map<String, String> {
        val keys = a.keys + b.keys
        val out = mutableMapOf<String, String>()
        for (k in keys) {
            val list = listOfNotNull(a[k], b[k]).filter { it.isNotBlank() }
            if (list.isNotEmpty()) {
                out[k] = DailyTimeSlots.unionEncoded(list)
            }
        }
        return out
    }

    /** Clears this child tablet's disk-persisted slots when Parent taps "Reset Today" in CRayAdmin! */
    private fun applyChildUsageResetIfNeeded(childId: String, resetAtMs: Long) {
        if (isAdminHost || childId.isBlank() || resetAtMs <= 0L) return
        val mapJson = prefs.getString(KEY_APPLIED_RESET_MAP, null)
        val type = object : TypeToken<MutableMap<String, Long>>() {}.type
        val appliedMap: MutableMap<String, Long> = if (mapJson != null) {
            runCatching<MutableMap<String, Long>> { gson.fromJson(mapJson, type) }.getOrDefault(mutableMapOf())
        } else mutableMapOf()

        val lastApplied = appliedMap[childId] ?: 0L
        if (resetAtMs <= lastApplied) return

        appliedMap[childId] = resetAtMs
        pendingLanTimeDeltas.remove(childId)

        val ownSlots = getLocalDeviceSlotBitsByChildToday().toMutableMap().apply { remove(childId) }
        val ownSec = getLocalDeviceUsageByChildToday().toMutableMap().apply { remove(childId) }
        val peerSlots = getPeerChildSlotBitsToday().toMutableMap().apply { remove(childId) }

        prefs.edit()
            .putString(KEY_APPLIED_RESET_MAP, gson.toJson(appliedMap))
            .putString(KEY_LOCAL_DEVICE_SLOTS_MAP, gson.toJson(ownSlots))
            .putString(KEY_LOCAL_DEVICE_USAGE_MAP, gson.toJson(ownSec))
            .putString(KEY_PEER_DEVICE_SLOTS_MAP, gson.toJson(peerSlots))
            .apply()
    }

    /** Parent one-tap reset of a child's today usage back to 0m across all devices! */
    suspend fun resetChildUsageToday(child: ChildProfile) {
        val fresh = _children.value.find { it.id == child.id } ?: child
        val today = LocalDate.now().toString()
        val now = System.currentTimeMillis()
        // Clear this child's slot bitsets from all tracked devices on Admin AND Cloud so old slots don't immediately re-add
        val cleanedDevices = _devices.value.map { dev ->
            if (dev.dailyUsedSecondsByChild.containsKey(fresh.id) || dev.dailySlotBitsByChild.containsKey(fresh.id)) {
                dev.copy(
                    dailyUsedSecondsByChild = dev.dailyUsedSecondsByChild - fresh.id,
                    dailySlotBitsByChild = dev.dailySlotBitsByChild - fresh.id
                )
            } else dev
        }
        _devices.value = cleanedDevices
        saveLocalDevices()
        val cloudUrl = activeCloudUrl()
        val code = getSavedFamilyCode()
        if (cloudUrl.isNotBlank() && code.isNotBlank()) {
            withContext(Dispatchers.IO) {
                cleanedDevices.forEach { dev ->
                    cloudRestSync.patchDeviceUsageMaps(
                        baseUrl = cloudUrl,
                        familyCode = code,
                        deviceId = dev.deviceId,
                        dailyUsedSecondsByChild = dev.dailyUsedSecondsByChild,
                        dailySlotBitsByChild = dev.dailySlotBitsByChild
                    )
                }
            }
        }

        val history = fresh.dailyHistoryMinutes.toMutableMap().apply { put(today, 0) }
        val resetChild = fresh.copy(
            usedSecondsToday = 0L,
            bonusMinutesToday = 0,
            bonusMinutesDate = "",
            perAppUsedSecondsToday = emptyMap(),
            topAppsSecondsToday = emptyMap(),
            dailyHistoryMinutes = history,
            forceLocked = false,
            forceLockedAtMs = 0L,
            lastUpdatedDate = today,
            usageResetAtMs = now
        )
        saveChild(resetChild)
        unlockLinkedDevicesForChild(fresh.id)
        logActivity(
            ActivityLog(
                childId = fresh.id,
                childName = fresh.name,
                deviceId = getOrCreateDeviceId(),
                deviceName = "CRayAdmin",
                eventType = ActivityEventType.BONUS_TIME_ADDED,
                message = "Parent reset ${fresh.name}'s today usage back to 0m"
            )
        )
    }

    /** Clears device-level remoteForceLock and fires instant UDP UNLOCK_CHILD for all devices linked to [childId]. */
    private suspend fun unlockLinkedDevicesForChild(childId: String) {
        _devices.value
            .filter { it.remoteForceLock && (it.assignedChildId == childId || it.activeChildId == childId || _children.value.size == 1) }
            .forEach { dev ->
                updateDeviceStatus(dev.copy(remoteForceLock = false, remoteForceLockAtMs = 0L))
            }
        val code = getSavedFamilyCode()
        if (code.isNotBlank()) {
            lanSync.sendInstantActionToChildren(code, "UNLOCK_CHILD", childId)
        }
    }

    /** Star / Chore Rewards: award +1 star for chores or good behavior! */
    suspend fun awardStar(child: ChildProfile, reason: String) {
        val fresh = _children.value.find { it.id == child.id } ?: child
        val updated = fresh.copy(starsBalance = (fresh.starsBalance + 1).coerceAtMost(999))
        saveChild(updated)
        logActivity(
            ActivityLog(
                childId = fresh.id,
                childName = fresh.name,
                deviceId = getOrCreateDeviceId(),
                deviceName = "CRayAdmin",
                eventType = ActivityEventType.BONUS_TIME_ADDED,
                message = "⭐ Awarded +1 star to ${fresh.name}: ${reason.ifBlank { "Great job!" }}"
            )
        )
    }

    /** Star / Chore Rewards: redeem 1 star for +minutesPerStar bonus screen time & unlock! */
    suspend fun redeemStarForBonusTime(child: ChildProfile): Boolean {
        val today = LocalDate.now().toString()
        val fresh = (_children.value.find { it.id == child.id } ?: child).normalizedForDate(today)
        if (fresh.starsBalance <= 0) return false
        val bonus = fresh.minutesPerStar.coerceIn(5, 30)
        val currentBonus = fresh.effectiveBonusMinutesToday(today)
        val updated = fresh.copy(
            starsBalance = (fresh.starsBalance - 1).coerceAtLeast(0),
            bonusMinutesToday = currentBonus + bonus,
            bonusMinutesDate = today,
            forceLocked = false,
            forceLockedAtMs = 0L,
            lastUpdatedDate = today
        )
        saveChild(updated)
        unlockLinkedDevicesForChild(fresh.id)
        logActivity(
            ActivityLog(
                childId = fresh.id,
                childName = fresh.name,
                deviceId = getOrCreateDeviceId(),
                deviceName = "CRayAdmin",
                eventType = ActivityEventType.BONUS_TIME_ADDED,
                message = "⭐ Redeemed 1 star for +${bonus}m bonus time for ${fresh.name}!"
            )
        )
        return true
    }

    fun getDiscoveredAdminIp(): String = lanSync.getDiscoveredAdminHostsSummary(getSavedAdminHostIp())

    /** Manual one-tap refresh from CRayAdmin top bar: triggers LAN beacon + peer sync + Cloud pull! */
    suspend fun refreshNow() {
        val code = getSavedFamilyCode()
        if (code.isBlank()) return
        if (isAdminHost) {
            lanSync.triggerImmediateAdminRefresh(code) { peerSnap ->
                mergePeerAdminSnapshot(peerSnap)
            }
        }
        val cloudUrl = activeCloudUrl()
        if (cloudUrl.isNotBlank()) {
            withContext(Dispatchers.IO) {
                val res = cloudRestSync.fetchFamilyState(
                    baseUrl = cloudUrl,
                    familyCode = code
                ) { s, c, d, l ->
                    if (s != null) {
                        _settings.value = s.copy(familyCode = code)
                        prefs.edit().putString(KEY_LOCAL_SETTINGS, gson.toJson(_settings.value)).apply()
                    }
                    if (c.isNotEmpty() || isAdminHost) {
                        applyCloudFetchedChildren(c)
                    }
                    if (d.isNotEmpty() || isAdminHost) {
                        applyCloudFetchedDevices(d)
                    }
                    if (l.isNotEmpty()) {
                        _logs.value = l
                        saveLocalLogs()
                    }
                }
                _cloudRestConnected.value = res.ok
                if (res.ok) {
                    _syncStatusMessage.value = "Refreshed via Cloud Sync"
                } else if (res.error != null) {
                    _syncStatusMessage.value = res.error
                }
            }
        } else if (isAdminHost) {
            _syncStatusMessage.value = "Wi-Fi Only Mode • Host IP: ${getLocalWifiIp().ifBlank { "Connect to Wi-Fi" }}"
        }
    }

    private fun buildCurrentLanSnapshot(): LanSyncSnapshot {
        return LanSyncSnapshot(
            settings = _settings.value.copy(familyCode = getSavedFamilyCode()),
            children = _children.value,
            devices = _devices.value,
            logs = _logs.value,
            adminUpdatedAt = localAdminUpdatedAt
        )
    }

    private fun markAdminStateChangedAndBroadcast() {
        if (!isAdminHost) return
        val now = System.currentTimeMillis().coerceAtLeast(localAdminUpdatedAt + 1L)
        localAdminUpdatedAt = now
        prefs.edit().putLong(KEY_ADMIN_UPDATED_AT, now).apply()
        val code = getSavedFamilyCode()
        if (code.isNotBlank()) {
            lanSync.pushSnapshotToPeerAdmins(code, buildCurrentLanSnapshot())
        }
    }

    private fun mergeMaxLongMaps(a: Map<String, Long>, b: Map<String, Long>): Map<String, Long> {
        val out = a.toMutableMap()
        for ((k, v) in b) {
            out[k] = maxOf(out[k] ?: 0L, v)
        }
        return out
    }

    private fun resolveLatestProfilePhoto(local: ChildProfile?, remote: ChildProfile): Pair<String, Long> {
        val rPhoto = remote.profilePhotoBase64.orEmpty()
        val rTs = remote.profilePhotoUpdatedAtMs
        if (local == null) return rPhoto to rTs
        val lPhoto = local.profilePhotoBase64.orEmpty()
        val lTs = local.profilePhotoUpdatedAtMs
        return when {
            lTs > rTs -> lPhoto to lTs
            rTs > lTs -> rPhoto to rTs
            rPhoto.isNotBlank() -> rPhoto to rTs
            else -> lPhoto to lTs
        }
    }

    fun isMathRewardClaimedLocallyToday(childId: String): Boolean {
        if (childId.isBlank()) return false
        val today = LocalDate.now().toString()
        return prefs.getString("math_reward_claimed_$childId", "") == today
    }

    fun markMathRewardClaimedLocallyToday(childId: String) {
        if (childId.isBlank()) return
        val today = LocalDate.now().toString()
        prefs.edit().putString("math_reward_claimed_$childId", today).apply()
    }

    private fun preserveTodayMathClaim(remote: ChildProfile, local: ChildProfile?): ChildProfile {
        val today = LocalDate.now().toString()
        if (remote.mathRewardClaimedDate == today) {
            markMathRewardClaimedLocallyToday(remote.id)
        }
        return LockPolicyHelper.preserveTodayMathClaim(
            remote = remote,
            local = local,
            claimedLocallyInPrefs = isMathRewardClaimedLocallyToday(remote.id),
            today = today
        )
    }

    private fun applyIncomingMathRewardClaimOnAdmin(req: LanMathRewardClaimRequest) {
        if (!isAdminHost) return
        val existing = _children.value.find { it.id == req.childId } ?: return
        if (existing.mathRewardClaimedDate == req.claimedDate) return
        val rewardMins = req.rewardMinutes.coerceIn(5, 30)
        val normalized = existing.normalizedForDate(req.claimedDate)
        val updated = normalized.copy(
            bonusMinutesToday = normalized.effectiveBonusMinutesToday(req.claimedDate) + rewardMins,
            bonusMinutesDate = req.claimedDate,
            mathRewardClaimedDate = req.claimedDate,
            forceLocked = false,
            lastUpdatedDate = req.claimedDate
        )
        markMathRewardClaimedLocallyToday(req.childId)
        _children.value = (_children.value.filterNot { it.id == updated.id } + updated)
            .sortedBy { it.name.lowercase() }
        saveLocalChildren()
        markAdminStateChangedAndBroadcast()
        val code = getSavedFamilyCode()
        val cloudUrl = activeCloudUrl()
        if (cloudUrl.isNotBlank() && code.isNotBlank()) {
            bgScope.launch {
                cloudRestSync.putChild(cloudUrl, code, updated)
            }
        }
    }

    private fun applyCloudFetchedChildren(remoteChildren: List<ChildProfile>) {
        // Avoid letting an in-flight GET poll overwrite a local save that is still uploading / propagating
        if (isAdminHost && (System.currentTimeMillis() - lastLocalChildSaveAtMs) < 4_500L) {
            return
        }
        val today = LocalDate.now().toString()
        val localById = _children.value.associateBy { it.id }
        val merged = remoteChildren.map { rc ->
            // Apply Parent's "Reset Today" command immediately on child tablets over Cloud Sync too!
            applyChildUsageResetIfNeeded(rc.id, rc.usageResetAtMs)
            val lc = localById[rc.id]
            val (photo, photoTs) = resolveLatestProfilePhoto(lc, rc)
            val baseMerged = if (lc != null) {
                when {
                    // Explicit parent Reset Today on remote wins
                    rc.usageResetAtMs > lc.usageResetAtMs -> rc
                    // Explicit parent Reset Today on local wins until cloud catches up
                    lc.usageResetAtMs > rc.usageResetAtMs -> rc.copy(
                        usedSecondsToday = lc.usedSecondsToday,
                        bonusMinutesToday = lc.bonusMinutesToday,
                        perAppUsedSecondsToday = lc.perAppUsedSecondsToday,
                        topAppsSecondsToday = lc.topAppsSecondsToday,
                        dailyHistoryMinutes = lc.dailyHistoryMinutes,
                        lastUpdatedDate = lc.lastUpdatedDate,
                        usageResetAtMs = lc.usageResetAtMs
                    )
                    // Normal sync: preserve max today usage so stale Cloud snapshots NEVER wipe Shared Today back to 0!
                    lc.lastUpdatedDate == today && rc.lastUpdatedDate == today -> {
                        val nrc = rc.normalizedForDate(today)
                        val nlc = lc.normalizedForDate(today)
                        val bestUsedSec = maxOf(nrc.usedSecondsToday, nlc.usedSecondsToday)
                        val mergedHistory = nrc.dailyHistoryMinutes.toMutableMap().apply {
                            nlc.dailyHistoryMinutes.forEach { (date, mins) ->
                                put(date, maxOf(get(date) ?: 0, mins))
                            }
                            put(today, maxOf(get(today) ?: 0, (bestUsedSec / 60L).toInt()))
                        }
                        nrc.copy(
                            usedSecondsToday = bestUsedSec,
                            topAppsSecondsToday = mergeMaxLongMaps(nrc.topAppsSecondsToday, nlc.topAppsSecondsToday),
                            perAppUsedSecondsToday = mergeMaxLongMaps(nrc.perAppUsedSecondsToday, nlc.perAppUsedSecondsToday),
                            dailyHistoryMinutes = mergedHistory
                        )
                    }
                    lc.lastUpdatedDate == today && rc.lastUpdatedDate != today -> {
                        val nrc = rc.normalizedForDate(today)
                        val nlc = lc.normalizedForDate(today)
                        val bestUsedSec = nlc.usedSecondsToday
                        val todayBonus = nlc.effectiveBonusMinutesToday(today)
                        val mergedHistory = nrc.dailyHistoryMinutes.toMutableMap().apply {
                            nlc.dailyHistoryMinutes.forEach { (date, mins) ->
                                put(date, maxOf(get(date) ?: 0, mins))
                            }
                            put(today, maxOf(get(today) ?: 0, (bestUsedSec / 60L).toInt()))
                        }
                        nrc.copy(
                            usedSecondsToday = bestUsedSec,
                            bonusMinutesToday = todayBonus,
                            bonusMinutesDate = if (todayBonus > 0) today else "",
                            topAppsSecondsToday = nlc.topAppsSecondsToday,
                            perAppUsedSecondsToday = nlc.perAppUsedSecondsToday,
                            dailyHistoryMinutes = mergedHistory,
                            lastUpdatedDate = today
                        )
                    }
                    else -> rc
                }
            } else {
                rc
            }
            preserveTodayMathClaim(
                baseMerged.copy(
                    profilePhotoBase64 = photo,
                    profilePhotoUpdatedAtMs = photoTs
                ),
                lc
            )
        }.sortedBy { it.name.lowercase() }
        _children.value = merged
        saveLocalChildren()
    }

    private fun applyCloudFetchedDevices(remoteDevices: List<ManagedDevice>) {
        val localById = _devices.value.associateBy { it.deviceId }
        val mergedById = LinkedHashMap<String, ManagedDevice>()

        // Keep local devices (e.g. recently seen on Home Wi-Fi) unless explicitly deleted
        for ((id, localDev) in localById) {
            if (!deletedDeviceIds.contains(id)) {
                mergedById[id] = localDev
            }
        }

        // Merge cloud devices, keeping whichever heartbeat is fresher
        for (remoteDev in remoteDevices) {
            if (remoteDev.deviceId.isBlank() || deletedDeviceIds.contains(remoteDev.deviceId)) continue
            val localDev = mergedById[remoteDev.deviceId]
            mergedById[remoteDev.deviceId] = if (localDev == null) {
                remoteDev
            } else if (remoteDev.lastSeenTimestamp >= localDev.lastSeenTimestamp) {
                remoteDev.copy(
                    installedApps = remoteDev.installedApps.ifEmpty { localDev.installedApps }
                )
            } else {
                localDev.copy(
                    remoteForceLock = remoteDev.remoteForceLock,
                    remoteForceLockAtMs = maxOf(localDev.remoteForceLockAtMs, remoteDev.remoteForceLockAtMs),
                    iconHidden = remoteDev.iconHidden,
                    uninstallProtected = remoteDev.uninstallProtected,
                    faceRecognitionRequired = remoteDev.faceRecognitionRequired,
                    assignedChildId = remoteDev.assignedChildId ?: localDev.assignedChildId,
                    assignedChildName = remoteDev.assignedChildName ?: localDev.assignedChildName,
                    latestCommand = if ((remoteDev.latestCommand?.timestamp ?: 0L) > (localDev.latestCommand?.timestamp ?: 0L)) {
                        remoteDev.latestCommand
                    } else {
                        localDev.latestCommand
                    },
                    installedApps = localDev.installedApps.ifEmpty { remoteDev.installedApps }
                )
            }
        }

        _devices.value = mergedById.values.sortedWith(compareBy<ManagedDevice>({ it.deviceName.lowercase() }, { it.deviceId }))
        saveLocalDevices()
        if (isAdminHost) {
            recalculateSharedChildTotalsFromDevices()
        }
    }

    /**
     * Merges a snapshot received from a peer CRayAdmin phone (e.g. Mom's phone <-> Dad's phone)
     * so both parents always see the latest rules, locks, children, devices, and activity logs!
     */
    private fun mergePeerAdminSnapshot(peer: LanSyncSnapshot) {
        if (!isAdminHost) return
        // 1. If peer admin has newer parent edits, adopt settings & children (preserving max screen-time used today)
        if (peer.adminUpdatedAt > localAdminUpdatedAt) {
            localAdminUpdatedAt = peer.adminUpdatedAt
            prefs.edit().putLong(KEY_ADMIN_UPDATED_AT, peer.adminUpdatedAt).apply()

            _settings.value = peer.settings.copy(familyCode = getSavedFamilyCode())
            prefs.edit().putString(KEY_LOCAL_SETTINGS, gson.toJson(_settings.value)).apply()

            val localById = _children.value.associateBy { it.id }
            val mergedChildren = peer.children.map { pc ->
                val lc = localById[pc.id]
                val (photo, photoTs) = resolveLatestProfilePhoto(lc, pc)
                if (lc != null && lc.lastUpdatedDate == pc.lastUpdatedDate) {
                    preserveTodayMathClaim(
                        pc.copy(
                            profilePhotoBase64 = photo,
                            profilePhotoUpdatedAtMs = photoTs,
                            usedSecondsToday = maxOf(pc.usedSecondsToday, lc.usedSecondsToday),
                            topAppsSecondsToday = mergeMaxLongMaps(pc.topAppsSecondsToday, lc.topAppsSecondsToday),
                            perAppUsedSecondsToday = mergeMaxLongMaps(pc.perAppUsedSecondsToday, lc.perAppUsedSecondsToday)
                        ),
                        lc
                    )
                } else {
                    preserveTodayMathClaim(
                        pc.copy(
                            profilePhotoBase64 = photo,
                            profilePhotoUpdatedAtMs = photoTs
                        ),
                        lc
                    )
                }
            }.sortedBy { it.name.lowercase() }
            _children.value = mergedChildren
            saveLocalChildren()
        } else if (peer.children.isNotEmpty()) {
            // Even when parent rules didn't change, always merge higher live usage seconds, newer profile photos & newer child voice replies from peer Admin!
            val peerById = peer.children.associateBy { it.id }
            var changed = false
            val updated = _children.value.map { lc ->
                val pc = peerById[lc.id]
                var next = lc
                if (pc != null) {
                    val (photo, photoTs) = resolveLatestProfilePhoto(next, pc)
                    if (photo != next.profilePhotoBase64.orEmpty() || photoTs != next.profilePhotoUpdatedAtMs) {
                        changed = true
                        next = next.copy(
                            profilePhotoBase64 = photo,
                            profilePhotoUpdatedAtMs = photoTs
                        )
                    }
                }
                if (pc != null && pc.lastUpdatedDate == lc.lastUpdatedDate && pc.usedSecondsToday > lc.usedSecondsToday) {
                    changed = true
                    next = next.copy(
                        usedSecondsToday = pc.usedSecondsToday,
                        topAppsSecondsToday = mergeMaxLongMaps(next.topAppsSecondsToday, pc.topAppsSecondsToday),
                        perAppUsedSecondsToday = mergeMaxLongMaps(next.perAppUsedSecondsToday, pc.perAppUsedSecondsToday),
                        dailyHistoryMinutes = next.dailyHistoryMinutes + (pc.lastUpdatedDate to (pc.usedSecondsToday / 60L).toInt())
                    )
                }
                val peerReply = pc?.latestChildVoiceReply
                if (peerReply != null && peerReply.timestamp > (next.latestChildVoiceReply?.timestamp ?: 0L)) {
                    changed = true
                    next = next.copy(latestChildVoiceReply = peerReply)
                }
                val peerReq = pc?.latestTimeRequest
                if (peerReq != null && peerReq.timestamp > (next.latestTimeRequest?.timestamp ?: 0L)) {
                    changed = true
                    next = next.copy(latestTimeRequest = peerReq)
                }
                next
            }
            if (changed) {
                _children.value = updated
                saveLocalChildren()
            }
        }

        // 2. Always merge devices (newest heartbeat wins, while newer admin flags win if peer is newer)
        if (peer.devices.isNotEmpty()) {
            val today = LocalDate.now().toString()
            val existingById = _devices.value.associateBy { it.deviceId }.toMutableMap()
            for (pd in peer.devices) {
                val cur = existingById[pd.deviceId]
                val mergedDaily = when {
                    cur != null && cur.dailyUsageDate == today && pd.dailyUsageDate == today ->
                        mergeMaxLongMaps(cur.dailyUsedSecondsByChild, pd.dailyUsedSecondsByChild)
                    pd.dailyUsageDate == today -> pd.dailyUsedSecondsByChild
                    cur != null && cur.dailyUsageDate == today -> cur.dailyUsedSecondsByChild
                    else -> emptyMap()
                }
                val mergedSlots = when {
                    cur != null && cur.dailyUsageDate == today && pd.dailyUsageDate == today ->
                        mergeSlotBitMaps(cur.dailySlotBitsByChild, pd.dailySlotBitsByChild)
                    pd.dailyUsageDate == today -> pd.dailySlotBitsByChild
                    cur != null && cur.dailyUsageDate == today -> cur.dailySlotBitsByChild
                    else -> emptyMap()
                }
                existingById[pd.deviceId] = when {
                    cur == null -> pd
                    peer.adminUpdatedAt >= localAdminUpdatedAt -> pd.copy(
                        lastSeenTimestamp = maxOf(pd.lastSeenTimestamp, cur.lastSeenTimestamp),
                        activeRunningApps = if (cur.lastSeenTimestamp > pd.lastSeenTimestamp) cur.activeRunningApps else pd.activeRunningApps,
                        currentForegroundApp = if (cur.lastSeenTimestamp > pd.lastSeenTimestamp) cur.currentForegroundApp else pd.currentForegroundApp,
                        dailyUsageDate = today,
                        dailyUsedSecondsByChild = mergedDaily,
                        dailySlotBitsByChild = mergedSlots
                    )
                    pd.lastSeenTimestamp > cur.lastSeenTimestamp -> cur.copy(
                        lastSeenTimestamp = pd.lastSeenTimestamp,
                        activeChildId = pd.activeChildId,
                        activeChildName = pd.activeChildName,
                        isLocked = pd.isLocked,
                        currentForegroundApp = pd.currentForegroundApp,
                        activeRunningApps = pd.activeRunningApps,
                        installedApps = pd.installedApps.ifEmpty { cur.installedApps },
                        dailyUsageDate = today,
                        dailyUsedSecondsByChild = mergedDaily,
                        dailySlotBitsByChild = mergedSlots
                    )
                    else -> cur.copy(
                        dailyUsageDate = today,
                        dailyUsedSecondsByChild = mergedDaily,
                        dailySlotBitsByChild = mergedSlots
                    )
                }
            }
            _devices.value = existingById.values.sortedWith(compareBy<ManagedDevice>({ it.deviceName.lowercase() }, { it.deviceId }))
            saveLocalDevices()
            recalculateSharedChildTotalsFromDevices()
        }

        // 3. Always merge activity logs by ID
        if (peer.logs.isNotEmpty()) {
            _logs.value = (peer.logs + _logs.value)
                .distinctBy { it.id }
                .sortedByDescending { it.timestamp }
                .take(80)
            saveLocalLogs()
        }
    }

    fun generateFamilyCode(): String {
        val chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        return (1..6).map { chars.random() }.joinToString("")
    }

    fun startListening(familyCode: String) {
        val code = familyCode.trim().uppercase()
        if (code.isBlank()) return
        saveFamilyCode(code)
        stopListening()

        val db = firestore
        if (db == null) {
            loadLocalState(code)
            val cloudUrl = activeCloudUrl()
            if (cloudUrl.isNotBlank()) {
                // Smart Auto Sync: fast 1.5s Cloud Sync on 4G/5G or remote Wi-Fi,
                // lightweight 20s Cloud Standby when all devices are on the same Home Wi-Fi!
                cloudRestSync.startPolling(
                    baseUrlProvider = { activeCloudUrl() },
                    familyCodeProvider = { getSavedFamilyCode() },
                    pollIntervalProvider = { if (isUsingLocalWifiPrimary()) 6_000L else 1_500L },
                    defaultFaceRecognitionProvider = { if (isAdminHost) true else getLocalFaceRecognitionRequired() },
                    onStatusChanged = { connected, msg ->
                        _cloudRestConnected.value = connected
                        _syncStatusMessage.value = msg
                    },
                    onStateFetched = { s, c, d, l ->
                        _cloudRestConnected.value = true
                        if (s != null) {
                            _settings.value = s
                            prefs.edit().putString(KEY_LOCAL_SETTINGS, gson.toJson(s)).apply()
                        }
                        if (c.isNotEmpty() || !isAdminHost) {
                            applyCloudFetchedChildren(c)
                        }
                        if (d.isNotEmpty() || !isAdminHost) {
                            applyCloudFetchedDevices(d)
                        }
                        if (l.isNotEmpty()) {
                            _logs.value = l
                            saveLocalLogs()
                        }
                    }
                )
            }
            if (isAdminHost) {
                lanSync.startAdminHost(
                    familyCodeProvider = { getSavedFamilyCode() },
                    snapshotProvider = { buildCurrentLanSnapshot() },
                    onDeviceHeartbeat = { incoming ->
                        mergeIncomingDeviceOnAdmin(incoming)
                    },
                    onTimeIncrement = { req ->
                        applyLocalTimeIncrement(req.childId, req.deltaSeconds, req.foregroundPackage, req.effectivePackages())
                    },
                    onActivityLog = { log ->
                        _logs.value = (listOf(log) + _logs.value).distinctBy { it.id }.take(80)
                        saveLocalLogs()
                    },
                    onPeerAdminSnapshot = { peerSnap ->
                        mergePeerAdminSnapshot(peerSnap)
                    },
                    onChildVoiceReply = { req ->
                        applyIncomingChildVoiceReplyOnAdmin(req.childId, req.reply)
                    },
                    onDeviceLockAck = { devId, locked ->
                        applyInstantDeviceLockAckOnAdmin(devId, locked)
                    },
                    onMathRewardClaim = { req ->
                        applyIncomingMathRewardClaimOnAdmin(req)
                    }
                )
                _lanConnected.value = true
                if (cloudUrl.isBlank()) {
                    _syncStatusMessage.value = "Wi-Fi Only Mode • Host IP: ${getLocalWifiIp().ifBlank { "Connect to Wi-Fi" }}"
                }
            } else {
                lanSync.startChildClient(
                    familyCodeProvider = { getSavedFamilyCode() },
                    manualHostIpProvider = { getSavedAdminHostIp() },
                    selfDeviceIdProvider = { getOrCreateDeviceId() },
                    localSlotsProvider = {
                        LocalDate.now().toString() to getCombinedSharedSlotBitsByChildToday()
                    },
                    onPeerChildSlotsReceived = { _, date, childId, encodedSlots ->
                        mergePeerChildTabletSlots(date, childId, encodedSlots)
                    },
                    onInstantActionReceived = { commandId, action, targetId, payload ->
                        _instantAction.tryEmit(InstantActionEvent(commandId, action, targetId, payload))
                    },
                    onSnapshotReceived = { snap ->
                        _lanConnected.value = true
                        if (activeCloudUrl().isBlank()) {
                            _syncStatusMessage.value = "Wi-Fi Only Mode • Connected to CRayAdmin (${getDiscoveredAdminIp()})"
                        }
                        // Ignore stale older snapshots from a 2nd Admin phone that hasn't caught up yet!
                        if (snap.adminUpdatedAt > 0L && snap.adminUpdatedAt < lastAppliedAdminUpdatedAt) {
                            return@startChildClient
                        }
                        val isSameVersion = snap.adminUpdatedAt > 0L && snap.adminUpdatedAt == lastAppliedAdminUpdatedAt
                        if (snap.adminUpdatedAt > lastAppliedAdminUpdatedAt) {
                            lastAppliedAdminUpdatedAt = snap.adminUpdatedAt
                        }
                        // Skip redundant heavy disk writes when nothing changed on Admin since last poll!
                        if (isSameVersion && _children.value.isNotEmpty()) {
                            flushPendingLanTimeDeltas(getSavedFamilyCode())
                            return@startChildClient
                        }
                        _settings.value = snap.settings
                        // Preserve this child device's + peer tablets' disk-persisted daily usage slots
                        // so a stale Admin snapshot NEVER erases time already counted on any tablet!
                        val todayStr = LocalDate.now().toString()
                        val localChildrenById = _children.value.associateBy { it.id }
                        val mergedForChild = snap.children.map { sc ->
                            // Apply Parent's "Reset Today" command immediately before merging local slots!
                            applyChildUsageResetIfNeeded(sc.id, sc.usageResetAtMs)
                            val sharedLocalSec = getSharedUsedSecondsForChildToday(sc.id)
                            val pending = pendingLanTimeDeltas[sc.id]?.first ?: 0L
                            val withUsage = if (sc.lastUpdatedDate == todayStr) {
                                val normalizedSc = sc.normalizedForDate(todayStr)
                                val effectiveSec = maxOf(normalizedSc.usedSecondsToday + pending, sharedLocalSec)
                                normalizedSc.copy(usedSecondsToday = effectiveSec)
                            } else if (sharedLocalSec > 0L) {
                                sc.normalizedForDate(todayStr).copy(usedSecondsToday = sharedLocalSec)
                            } else {
                                sc
                            }
                            preserveTodayMathClaim(withUsage, localChildrenById[sc.id])
                        }.sortedBy { it.name.lowercase() }
                        _children.value = mergedForChild
                        _devices.value = snap.devices.sortedWith(compareBy<ManagedDevice>({ it.deviceName.lowercase() }, { it.deviceId }))
                        _logs.value = snap.logs
                        prefs.edit().putString(KEY_LOCAL_SETTINGS, gson.toJson(snap.settings)).apply()
                        saveLocalChildren()
                        saveLocalDevices()
                        saveLocalLogs()

                        // Flush any buffered offline usage seconds now that Admin is reachable!
                        flushPendingLanTimeDeltas(getSavedFamilyCode())
                    }
                )
            }
            return
        }

        val familyDoc = db.collection("families").document(code)

        settingsListener = familyDoc.addSnapshotListener { snap, err ->
            if (err != null) {
                Log.e(TAG, "Settings listener error", err)
                return@addSnapshotListener
            }
            if (snap != null && snap.exists()) {
                _settings.value = FamilySettings(
                    familyCode = code,
                    parentPin = snap.getString("parentPin") ?: "1234",
                    checkIntervalSeconds = (snap.getLong("checkIntervalSeconds") ?: 15L).toInt(),
                    faceMatchThreshold = (snap.getDouble("faceMatchThreshold") ?: 0.72).toFloat()
                )
            } else {
                _settings.value = FamilySettings(familyCode = code)
            }
        }

        childrenListener = familyDoc.collection("children").addSnapshotListener { snap, err ->
            if (err != null) {
                Log.e(TAG, "Children listener error", err)
                return@addSnapshotListener
            }
            val list = snap?.documents?.mapNotNull { doc ->
                try {
                    val rawEmbeddings = doc.get("faceEmbeddings") as? Map<*, *>
                    val embeddings = rawEmbeddings?.values?.mapNotNull { arr ->
                        (arr as? List<*>)?.mapNotNull { (it as? Number)?.toFloat() }
                    } ?: emptyList()

                    ChildProfile(
                        id = doc.id,
                        name = doc.getString("name") ?: "Child",
                        avatarColorHex = doc.getLong("avatarColorHex") ?: 0xFF6C63FF,
                        profilePhotoBase64 = doc.getString("profilePhotoBase64") ?: "",
                        profilePhotoUpdatedAtMs = doc.getLong("profilePhotoUpdatedAtMs") ?: 0L,
                        dailyLimitMinutes = (doc.getLong("dailyLimitMinutes") ?: 60L).toInt(),
                        perDayLimitMinutes = (doc.get("perDayLimitMinutes") as? Map<*, *>)
                            ?.mapNotNull { (k, v) ->
                                val key = k as? String ?: return@mapNotNull null
                                val value = (v as? Number)?.toInt() ?: return@mapNotNull null
                                key to value
                            }?.toMap() ?: emptyMap(),
                        usedSecondsToday = doc.getLong("usedSecondsToday") ?: 0L,
                        bonusMinutesToday = (doc.getLong("bonusMinutesToday") ?: 0L).toInt(),
                        bonusMinutesDate = doc.getString("bonusMinutesDate") ?: "",
                        bedtimeEnabled = doc.getBoolean("bedtimeEnabled") ?: true,
                        bedtimeStartHour = (doc.getLong("bedtimeStartHour") ?: 21L).toInt(),
                        bedtimeStartMinute = (doc.getLong("bedtimeStartMinute") ?: 0L).toInt(),
                        bedtimeEndHour = (doc.getLong("bedtimeEndHour") ?: 7L).toInt(),
                        bedtimeEndMinute = (doc.getLong("bedtimeEndMinute") ?: 0L).toInt(),
                        weekendBedtimeEnabled = doc.getBoolean("weekendBedtimeEnabled") ?: false,
                        weekendBedtimeStartHour = (doc.getLong("weekendBedtimeStartHour") ?: 22L).toInt(),
                        weekendBedtimeEndHour = (doc.getLong("weekendBedtimeEndHour") ?: 8L).toInt(),
                        allowedTimeWindowsEnabled = doc.getBoolean("allowedTimeWindowsEnabled") ?: false,
                        allowedTimeWindows = (doc.get("allowedTimeWindows") as? List<*>)
                            ?.mapNotNull { item ->
                                val m = item as? Map<*, *> ?: return@mapNotNull null
                                com.cray.childcare.shared.model.AllowedTimeWindow(
                                    startHour = (m["startHour"] as? Number)?.toInt() ?: 7,
                                    startMinute = (m["startMinute"] as? Number)?.toInt() ?: 0,
                                    endHour = (m["endHour"] as? Number)?.toInt() ?: 10,
                                    endMinute = (m["endMinute"] as? Number)?.toInt() ?: 0
                                )
                            } ?: emptyList(),
                        starsBalance = (doc.getLong("starsBalance") ?: 0L).toInt(),
                        minutesPerStar = (doc.getLong("minutesPerStar") ?: 10L).toInt(),
                        usageResetAtMs = doc.getLong("usageResetAtMs") ?: 0L,
                        forceLocked = doc.getBoolean("forceLocked") ?: false,
                        forceLockedAtMs = doc.getLong("forceLockedAtMs") ?: 0L,
                        studyModeUntilMs = doc.getLong("studyModeUntilMs") ?: 0L,
                        familyModeUntilMs = doc.getLong("familyModeUntilMs") ?: 0L,
                        familyModeMessage = doc.getString("familyModeMessage")
                            ?: "🍽️ Family / Dinner Time! Come join Mom & Dad!",
                        autoBlockNewApps = doc.getBoolean("autoBlockNewApps") ?: false,
                        mockingMessage = doc.getString("mockingMessage") ?: "Haha! Time's up! Go play outside!",
                        bedtimeMessage = doc.getString("bedtimeMessage")
                            ?: "🌙 Bedtime! Put the tablet away & go brush your teeth! 🪥😴",
                        parentLockMessage = doc.getString("parentLockMessage")
                            ?: "🔒 Locked by Mom / Dad! Please come talk to your parents! ❤️",
                        mockingStyle = runCatching {
                            MockingStyle.valueOf(doc.getString("mockingStyle") ?: MockingStyle.TONGUE_OUT.name)
                        }.getOrDefault(MockingStyle.TONGUE_OUT),
                        lockWallpaper = runCatching {
                            LockWallpaper.valueOf(doc.getString("lockWallpaper") ?: LockWallpaper.PINK_CHICKS.name)
                        }.getOrDefault(LockWallpaper.PINK_CHICKS),
                        soundEnabled = doc.getBoolean("soundEnabled") ?: true,
                        warningMinutesBeforeLock = (doc.getLong("warningMinutesBeforeLock") ?: 15L).toInt(),
                        cameraCoverLockEnabled = doc.getBoolean("cameraCoverLockEnabled") ?: true,
                        breakEnabled = doc.getBoolean("breakEnabled") ?: true,
                        breakAfterMinutes = (doc.getLong("breakAfterMinutes") ?: 60L).toInt(),
                        breakDurationMinutes = (doc.getLong("breakDurationMinutes") ?: 10L).toInt(),
                        breakMessage = doc.getString("breakMessage")
                            ?: "Break time! Drink a glass of water & exercise 5 min before continuing! 💧🤸",
                        mathRewardEnabled = doc.getBoolean("mathRewardEnabled") ?: true,
                        mathRewardMinutes = (doc.getLong("mathRewardMinutes") ?: 10L).toInt(),
                        mathRewardClaimedDate = doc.getString("mathRewardClaimedDate") ?: "",
                        mathDifficulty = runCatching {
                            MathDifficulty.valueOf(doc.getString("mathDifficulty") ?: MathDifficulty.MEDIUM.name)
                        }.getOrDefault(MathDifficulty.MEDIUM),
                        rewardMode = runCatching {
                            RewardMode.valueOf(doc.getString("rewardMode") ?: RewardMode.BOTH.name)
                        }.getOrDefault(RewardMode.BOTH),
                        reviewSheet = (doc.get("reviewSheet") as? Map<*, *>)?.let { m ->
                            ReviewSheet(
                                id = m["id"] as? String ?: "",
                                title = m["title"] as? String ?: "Class Review Sheet",
                                pageImageBase64 = m["pageImageBase64"] as? String ?: "",
                                answerKey = (m["answerKey"] as? List<*>)?.mapNotNull { it as? String } ?: emptyList(),
                                updatedAt = (m["updatedAt"] as? Number)?.toLong() ?: 0L
                            )
                        },
                        latestVoiceAnnouncement = (doc.get("latestVoiceAnnouncement") as? Map<*, *>)?.let { m ->
                            VoiceAnnouncement(
                                id = m["id"] as? String ?: "",
                                senderName = m["senderName"] as? String ?: "Mom / Dad",
                                textMessage = m["textMessage"] as? String ?: "",
                                audioPcmGzipBase64 = m["audioPcmGzipBase64"] as? String ?: "",
                                sampleRate = (m["sampleRate"] as? Number)?.toInt() ?: 8000,
                                timestamp = (m["timestamp"] as? Number)?.toLong() ?: 0L,
                                targetDeviceId = m["targetDeviceId"] as? String ?: ""
                            )
                        },
                        faceEmbeddings = embeddings,
                        blockedPackages = (doc.get("blockedPackages") as? List<*>)
                            ?.mapNotNull { it as? String }
                            ?: emptyList(),
                        allowedPackages = (doc.get("allowedPackages") as? List<*>)
                            ?.mapNotNull { it as? String }
                            ?: emptyList(),
                        countedPackages = (doc.get("countedPackages") as? List<*>)
                            ?.mapNotNull { it as? String }
                            ?: emptyList(),
                        perAppLimitsMinutes = (doc.get("perAppLimitsMinutes") as? Map<*, *>)
                            ?.mapNotNull { (k, v) ->
                                val key = k as? String ?: return@mapNotNull null
                                val value = (v as? Number)?.toInt() ?: return@mapNotNull null
                                key to value
                            }?.toMap() ?: emptyMap(),
                        perAppUsedSecondsToday = (doc.get("perAppUsedSecondsToday") as? Map<*, *>)
                            ?.mapNotNull { (k, v) ->
                                val key = k as? String ?: return@mapNotNull null
                                val value = (v as? Number)?.toLong() ?: return@mapNotNull null
                                key to value
                            }?.toMap() ?: emptyMap(),
                        topAppsSecondsToday = (doc.get("topAppsSecondsToday") as? Map<*, *>)
                            ?.mapNotNull { (k, v) ->
                                val key = k as? String ?: return@mapNotNull null
                                val value = (v as? Number)?.toLong() ?: return@mapNotNull null
                                key to value
                            }?.toMap() ?: emptyMap(),
                        dailyHistoryMinutes = (doc.get("dailyHistoryMinutes") as? Map<*, *>)
                            ?.mapNotNull { (k, v) ->
                                val key = k as? String ?: return@mapNotNull null
                                val value = (v as? Number)?.toInt() ?: return@mapNotNull null
                                key to value
                            }?.toMap() ?: emptyMap(),
                        lastUpdatedDate = doc.getString("lastUpdatedDate") ?: LocalDate.now().toString()
                    )
                } catch (e: Exception) {
                    Log.e(TAG, "Failed parsing child ${doc.id}", e)
                    null
                }
            } ?: emptyList()
            _children.value = list.sortedBy { it.name.lowercase() }
        }

        devicesListener = familyDoc.collection("devices").addSnapshotListener { snap, err ->
            if (err != null) {
                Log.e(TAG, "Devices listener error", err)
                return@addSnapshotListener
            }
            val list = snap?.documents?.mapNotNull { doc ->
                try {
                    ManagedDevice(
                        deviceId = doc.id,
                        deviceName = doc.getString("deviceName") ?: "Device",
                        manufacturer = doc.getString("manufacturer") ?: "",
                        model = doc.getString("model") ?: "",
                        lastSeenTimestamp = doc.getLong("lastSeenTimestamp") ?: 0L,
                        activeChildId = doc.getString("activeChildId"),
                        activeChildName = doc.getString("activeChildName"),
                        isLocked = doc.getBoolean("isLocked") ?: false,
                        remoteForceLock = doc.getBoolean("remoteForceLock") ?: false,
                        remoteForceLockAtMs = doc.getLong("remoteForceLockAtMs") ?: 0L,
                        currentForegroundApp = doc.getString("currentForegroundApp") ?: "",
                        activeRunningApps = (doc.get("activeRunningApps") as? List<*>)
                            ?.mapNotNull { it as? String } ?: emptyList(),
                        batteryPercent = (doc.getLong("batteryPercent") ?: 100L).toInt(),
                        cameraMonitoringActive = doc.getBoolean("cameraMonitoringActive") ?: false,
                        faceRecognitionRequired = doc.getBoolean("faceRecognitionRequired") ?: true,
                        assignedChildId = doc.getString("assignedChildId"),
                        assignedChildName = doc.getString("assignedChildName"),
                        iconHidden = doc.getBoolean("iconHidden") ?: false,
                        uninstallProtected = doc.getBoolean("uninstallProtected") ?: true,
                        installedApps = (doc.get("installedApps") as? List<*>)
                            ?.mapNotNull { item ->
                                val map = item as? Map<*, *> ?: return@mapNotNull null
                                val pkg = map["packageName"] as? String ?: return@mapNotNull null
                                val name = map["appName"] as? String ?: pkg
                                InstalledAppInfo(packageName = pkg, appName = name)
                            } ?: emptyList()
                    )
                } catch (e: Exception) {
                    null
                }
            } ?: emptyList()
            _devices.value = list.sortedWith(compareBy<ManagedDevice>({ it.deviceName.lowercase() }, { it.deviceId }))
            cacheInstalledAppsFromDevices(_devices.value)
        }

        logsListener = familyDoc.collection("logs")
            .orderBy("timestamp", Query.Direction.DESCENDING)
            .limit(80)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    Log.e(TAG, "Logs listener error", err)
                    return@addSnapshotListener
                }
                val list = snap?.documents?.mapNotNull { doc ->
                    try {
                        ActivityLog(
                            id = doc.id,
                            childId = doc.getString("childId"),
                            childName = doc.getString("childName"),
                            deviceId = doc.getString("deviceId") ?: "",
                            deviceName = doc.getString("deviceName") ?: "",
                            eventType = runCatching {
                                ActivityEventType.valueOf(
                                    doc.getString("eventType") ?: ActivityEventType.FACE_DETECTED.name
                                )
                            }.getOrDefault(ActivityEventType.FACE_DETECTED),
                            message = doc.getString("message") ?: "",
                            timestamp = doc.getLong("timestamp") ?: 0L
                        )
                    } catch (e: Exception) {
                        null
                    }
                } ?: emptyList()
                _logs.value = list
            }
    }

    fun stopListening() {
        childrenListener?.remove()
        devicesListener?.remove()
        logsListener?.remove()
        settingsListener?.remove()
        lanSync.stop()
        cloudRestSync.stop()
        _lanConnected.value = false
        _cloudRestConnected.value = false
    }

    suspend fun saveSettings(settings: FamilySettings) {
        val code = settings.familyCode.trim().uppercase()
        if (code.isBlank()) return
        saveFamilyCode(code)
        _settings.value = settings.copy(familyCode = code)

        val db = firestore
        if (db == null) {
            prefs.edit().putString(KEY_LOCAL_SETTINGS, gson.toJson(_settings.value)).apply()
            markAdminStateChangedAndBroadcast()
            val cloudUrl = activeCloudUrl()
            if (cloudUrl.isNotBlank()) {
                withContext(Dispatchers.IO) {
                    val res = cloudRestSync.putSettings(cloudUrl, code, _settings.value)
                    _cloudRestConnected.value = res.ok
                    if (!res.ok && res.error != null) _syncStatusMessage.value = res.error
                }
            }
            return
        }

        val data = mapOf(
            "familyCode" to code,
            "parentPin" to settings.parentPin,
            "checkIntervalSeconds" to settings.checkIntervalSeconds,
            "faceMatchThreshold" to settings.faceMatchThreshold.toDouble()
        )
        db.collection("families").document(code).set(data, SetOptions.merge()).await()
    }

    suspend fun saveChild(child: ChildProfile) {
        val code = getSavedFamilyCode()
        if (code.isBlank()) return
        val normalizedChild = child.normalizedForDate(LocalDate.now().toString())

        val db = firestore
        if (db == null) {
            if (isAdminHost) {
                lastLocalChildSaveAtMs = System.currentTimeMillis()
            }
            val updated = _children.value.filterNot { it.id == normalizedChild.id } + normalizedChild
            _children.value = updated.sortedBy { it.name.lowercase() }
            saveLocalChildren()
            markAdminStateChangedAndBroadcast()
            val cloudUrl = activeCloudUrl()
            if (cloudUrl.isNotBlank()) {
                bgScope.launch {
                    val res = cloudRestSync.putChild(cloudUrl, code, normalizedChild)
                    _cloudRestConnected.value = res.ok
                    if (!res.ok && res.error != null) _syncStatusMessage.value = res.error
                }
            }
            return
        }

        val embeddingsMap = child.faceEmbeddings.mapIndexed { idx, vec ->
            "sample_$idx" to vec.map { it.toDouble() }
        }.toMap()

        val data = mapOf(
            "name" to child.name,
            "avatarColorHex" to child.avatarColorHex,
            "profilePhotoBase64" to child.profilePhotoBase64.orEmpty(),
            "profilePhotoUpdatedAtMs" to child.profilePhotoUpdatedAtMs,
            "dailyLimitMinutes" to normalizedChild.dailyLimitMinutes,
            "perDayLimitMinutes" to normalizedChild.effectivePerDayLimitMinutes(),
            "usedSecondsToday" to normalizedChild.effectiveUsedSecondsToday(),
            "bonusMinutesToday" to normalizedChild.effectiveBonusMinutesToday(),
            "bonusMinutesDate" to normalizedChild.bonusMinutesDate,
            "bedtimeEnabled" to child.bedtimeEnabled,
            "bedtimeStartHour" to child.bedtimeStartHour,
            "bedtimeStartMinute" to child.bedtimeStartMinute,
            "bedtimeEndHour" to normalizedChild.bedtimeEndHour,
            "bedtimeEndMinute" to normalizedChild.bedtimeEndMinute,
            "weekendBedtimeEnabled" to normalizedChild.weekendBedtimeEnabled,
            "weekendBedtimeStartHour" to normalizedChild.weekendBedtimeStartHour,
            "weekendBedtimeEndHour" to normalizedChild.weekendBedtimeEndHour,
            "allowedTimeWindowsEnabled" to normalizedChild.allowedTimeWindowsEnabled,
            "allowedTimeWindows" to normalizedChild.allowedTimeWindows.map { w ->
                mapOf(
                    "startHour" to w.startHour,
                    "startMinute" to w.startMinute,
                    "endHour" to w.endHour,
                    "endMinute" to w.endMinute
                )
            },
            "starsBalance" to normalizedChild.starsBalance,
            "minutesPerStar" to normalizedChild.minutesPerStar,
            "usageResetAtMs" to normalizedChild.usageResetAtMs,
            "forceLocked" to child.forceLocked,
            "forceLockedAtMs" to child.forceLockedAtMs,
            "studyModeUntilMs" to child.studyModeUntilMs,
            "familyModeUntilMs" to child.familyModeUntilMs,
            "familyModeMessage" to child.familyModeMessage,
            "autoBlockNewApps" to child.autoBlockNewApps,
            "mockingMessage" to child.mockingMessage,
            "bedtimeMessage" to normalizedChild.effectiveBedtimeMessage(),
            "parentLockMessage" to normalizedChild.effectiveParentLockMessage(),
            "mockingStyle" to child.mockingStyle.name,
            "lockWallpaper" to child.lockWallpaper.name,
            "soundEnabled" to child.soundEnabled,
            "warningMinutesBeforeLock" to child.warningMinutesBeforeLock,
            "cameraCoverLockEnabled" to child.cameraCoverLockEnabled,
            "breakEnabled" to child.breakEnabled,
            "breakAfterMinutes" to child.breakAfterMinutes,
            "breakDurationMinutes" to child.breakDurationMinutes,
            "breakMessage" to child.breakMessage,
            "mathRewardEnabled" to child.mathRewardEnabled,
            "mathRewardMinutes" to child.mathRewardMinutes,
            "mathRewardClaimedDate" to child.mathRewardClaimedDate,
            "mathDifficulty" to child.mathDifficulty.name,
            "rewardMode" to child.rewardMode.name,
            "reviewSheet" to child.reviewSheet?.let { rs ->
                mapOf(
                    "id" to rs.id,
                    "title" to rs.title,
                    "pageImageBase64" to rs.pageImageBase64,
                    "answerKey" to rs.answerKey,
                    "updatedAt" to rs.updatedAt
                )
            },
            "latestVoiceAnnouncement" to child.latestVoiceAnnouncement?.let { v ->
                mapOf(
                    "id" to v.id,
                    "senderName" to v.senderName,
                    "textMessage" to v.textMessage,
                    "audioPcmGzipBase64" to v.audioPcmGzipBase64,
                    "sampleRate" to v.sampleRate,
                    "timestamp" to v.timestamp,
                    "targetDeviceId" to v.targetDeviceId
                )
            },
            "faceEmbeddings" to embeddingsMap,
            "blockedPackages" to child.blockedPackages.distinct(),
            "allowedPackages" to child.allowedPackages.distinct(),
            "countedPackages" to child.effectiveCountedPackages().distinct(),
            "perAppLimitsMinutes" to child.perAppLimitsMinutes,
            "perAppUsedSecondsToday" to child.effectivePerAppUsedSecondsToday(),
            "topAppsSecondsToday" to child.effectiveTopAppsSecondsToday(),
            "dailyHistoryMinutes" to child.dailyHistoryMinutes,
            "lastUpdatedDate" to LocalDate.now().toString()
        )
        db.collection("families").document(code)
            .collection("children").document(child.id)
            .set(data, SetOptions.merge()).await()
    }

    suspend fun deleteChild(childId: String) {
        val code = getSavedFamilyCode()
        if (code.isBlank()) return

        val db = firestore
        if (db == null) {
            _children.value = _children.value.filterNot { it.id == childId }
            saveLocalChildren()
            markAdminStateChangedAndBroadcast()
            val cloudUrl = activeCloudUrl()
            if (cloudUrl.isNotBlank()) {
                withContext(Dispatchers.IO) {
                    cloudRestSync.deleteChild(cloudUrl, code, childId)
                }
            }
            return
        }
        db.collection("families").document(code)
            .collection("children").document(childId)
            .delete().await()
    }

    /**
     * Atomically increments a child's shared screen time across all devices,
     * updates 7-day daily history, and tracks per-app usage & top apps.
     */
    suspend fun incrementChildScreenTime(
        childId: String,
        deltaSeconds: Long,
        foregroundPackage: String = "",
        windowStartMs: Long = System.currentTimeMillis() - (deltaSeconds * 1000L),
        windowEndMs: Long = System.currentTimeMillis(),
        activePackages: List<String> = emptyList()
    ) {
        val code = getSavedFamilyCode()
        if (code.isBlank() || deltaSeconds <= 0L) return
        val today = LocalDate.now().toString()
        val current = _children.value.find { it.id == childId }
        val isDayRollover = current != null && current.lastUpdatedDate != today
        val explicitlyCounted = current?.effectiveCountedPackages()?.toSet() ?: emptySet()
        val resolvedPkgs = activePackages
            .filter {
                it.isNotBlank() && (
                    explicitlyCounted.contains(it) ||
                        !SystemAppFilter.isSystemOrNonUserPackage(it)
                    )
            }
            .ifEmpty {
                listOfNotNull(
                    foregroundPackage.takeIf {
                        it.isNotBlank() && (
                            explicitlyCounted.contains(it) ||
                                !SystemAppFilter.isSystemOrNonUserPackage(it)
                            )
                    }
                )
            }
            .distinct()
        val primaryPkg = resolvedPkgs.firstOrNull() ?: foregroundPackage

        val baseUsed = if (current != null && current.lastUpdatedDate == today) current.usedSecondsToday else 0L
        val newUsedSeconds = baseUsed + deltaSeconds
        val newUsedMinutes = (newUsedSeconds / 60L).toInt()

        val db = firestore
        if (db == null) {
            // Persist exact wall-clock 5-second time slots on this child device immediately!
            // Overlapping time across 2 tablets is automatically deduplicated to 1x on Admin!
            if (!isAdminHost) {
                recordLocalDeviceUsageRange(childId, windowStartMs, windowEndMs)
            }
            applyLocalTimeIncrement(childId, deltaSeconds, primaryPkg, resolvedPkgs)
            var lanOk = false
            if (!isAdminHost) {
                val prev = pendingLanTimeDeltas[childId]
                val totalToSend = (prev?.first ?: 0L) + deltaSeconds
                val pkgToSend = primaryPkg.ifBlank { prev?.second.orEmpty() }
                val pkgsToSend = (resolvedPkgs + prev?.third.orEmpty()).filter { it.isNotBlank() }.distinct()
                pendingLanTimeDeltas[childId] = Triple(totalToSend, pkgToSend, pkgsToSend)
                withContext(Dispatchers.IO) {
                    val ok = lanSync.pushTimeIncrement(
                        code,
                        getSavedAdminHostIp(),
                        LanTimeIncrementRequest(childId, totalToSend, pkgToSend, pkgsToSend)
                    )
                    if (ok) {
                        lanOk = true
                        _lanConnected.value = true
                        pendingLanTimeDeltas.remove(childId)
                    }
                }
            }
            val cloudUrl = activeCloudUrl()
            val nowMs = System.currentTimeMillis()
            val shouldPushCloudUsage = cloudUrl.isNotBlank() && (
                isAdminHost ||
                    !lanOk ||
                    !isUsingLocalWifiPrimary() ||
                    (nowMs - lastStandbyCloudUsagePushMs >= 6_000L)
                )
            if (shouldPushCloudUsage) {
                val updatedChild = _children.value.find { it.id == childId }
                if (updatedChild != null) {
                    lastStandbyCloudUsagePushMs = nowMs
                    withContext(Dispatchers.IO) {
                        cloudRestSync.patchChildUsage(
                            baseUrl = cloudUrl,
                            familyCode = code,
                            childId = updatedChild.id,
                            usedSecondsToday = updatedChild.usedSecondsToday,
                            perAppUsedSecondsToday = updatedChild.perAppUsedSecondsToday,
                            topAppsSecondsToday = updatedChild.topAppsSecondsToday,
                            dailyHistoryMinutes = updatedChild.dailyHistoryMinutes,
                            dailyAppHistoryMinutes = updatedChild.dailyAppHistoryMinutes,
                            lastUpdatedDate = updatedChild.lastUpdatedDate,
                            bonusMinutesToday = if (isDayRollover) 0 else null,
                            bonusMinutesDate = if (isDayRollover) "" else null
                        )
                    }
                }
            }
            return
        }

        val docRef = db.collection("families").document(code)
            .collection("children").document(childId)

        if (current != null && current.lastUpdatedDate != today) {
            val newPerApp = resolvedPkgs
                .filter { current.perAppLimitsMinutes.containsKey(it) }
                .associateWith { deltaSeconds }
            val newTopApps = resolvedPkgs.associateWith { deltaSeconds }
            val history = current.dailyHistoryMinutes.toMutableMap().apply { put(today, (deltaSeconds / 60L).toInt()) }
            docRef.set(
                mapOf(
                    "usedSecondsToday" to deltaSeconds,
                    "bonusMinutesToday" to 0,
                    "bonusMinutesDate" to "",
                    "perAppUsedSecondsToday" to newPerApp,
                    "topAppsSecondsToday" to newTopApps,
                    "dailyHistoryMinutes" to history,
                    "lastUpdatedDate" to today
                ),
                SetOptions.merge()
            ).await()
        } else {
            val updates = mutableMapOf<String, Any>(
                "usedSecondsToday" to FieldValue.increment(deltaSeconds),
                "dailyHistoryMinutes.$today" to newUsedMinutes,
                "lastUpdatedDate" to today
            )
            if (resolvedPkgs.isNotEmpty()) {
                val nextTop = (current?.effectiveTopAppsSecondsToday() ?: emptyMap()).toMutableMap()
                val nextPerApp = (current?.effectivePerAppUsedSecondsToday() ?: emptyMap()).toMutableMap()
                var perAppChanged = false
                for (pkg in resolvedPkgs) {
                    nextTop[pkg] = (nextTop[pkg] ?: 0L) + deltaSeconds
                    if (current?.perAppLimitsMinutes?.containsKey(pkg) == true) {
                        nextPerApp[pkg] = (nextPerApp[pkg] ?: 0L) + deltaSeconds
                        perAppChanged = true
                    }
                }
                updates["topAppsSecondsToday"] = nextTop
                if (perAppChanged) {
                    updates["perAppUsedSecondsToday"] = nextPerApp
                }
            }
            docRef.set(updates, SetOptions.merge()).await()
        }
    }

    suspend fun claimMathReward(child: ChildProfile, solvedQuestion: String) {
        val today = LocalDate.now().toString()
        val fresh = (_children.value.find { it.id == child.id } ?: child).normalizedForDate(today)
        if (!fresh.canClaimMathRewardToday() || isMathRewardClaimedLocallyToday(fresh.id)) return
        val rewardMins = fresh.mathRewardMinutes.coerceIn(5, 30)
        markMathRewardClaimedLocallyToday(fresh.id)
        val updated = fresh.copy(
            bonusMinutesToday = fresh.effectiveBonusMinutesToday(today) + rewardMins,
            bonusMinutesDate = today,
            mathRewardClaimedDate = today,
            forceLocked = false,
            lastUpdatedDate = today
        )
        saveChild(updated)
        if (!isAdminHost && firestore == null) {
            val code = getSavedFamilyCode()
            if (code.isNotBlank()) {
                withContext(Dispatchers.IO) {
                    lanSync.pushMathRewardClaim(
                        familyCode = code,
                        manualHostIp = getSavedAdminHostIp(),
                        req = LanMathRewardClaimRequest(
                            childId = fresh.id,
                            claimedDate = today,
                            rewardMinutes = rewardMins,
                            solvedQuestion = solvedQuestion
                        )
                    )
                }
            }
        }
        logActivity(
            ActivityLog(
                childId = fresh.id,
                childName = fresh.name,
                deviceId = getOrCreateDeviceId(),
                deviceName = getSavedDeviceName(),
                eventType = ActivityEventType.MATH_REWARD_EARNED,
                message = "🎉 ${fresh.name} solved ($solvedQuestion) and earned +${rewardMins}m reward!"
            )
        )
    }

    suspend fun addBonusMinutes(child: ChildProfile, minutes: Int) {
        val today = LocalDate.now().toString()
        val fresh = (_children.value.find { it.id == child.id } ?: child).normalizedForDate(today)
        val updated = fresh.copy(
            bonusMinutesToday = (fresh.effectiveBonusMinutesToday(today) + minutes).coerceAtLeast(0),
            bonusMinutesDate = today,
            forceLocked = false,
            forceLockedAtMs = 0L,
            lastUpdatedDate = today
        )
        saveChild(updated)
        unlockLinkedDevicesForChild(fresh.id)
        logActivity(
            ActivityLog(
                childId = fresh.id,
                childName = fresh.name,
                deviceId = getOrCreateDeviceId(),
                deviceName = "Parent Admin",
                eventType = ActivityEventType.BONUS_TIME_ADDED,
                message = "Added +$minutes min bonus time for ${fresh.name}"
            )
        )
    }

    /** Directly sets today's accumulated bonus minutes (e.g. reduce by -15m/-30m/-60m or clear to 0m) without wiping usedSecondsToday. */
    suspend fun setBonusMinutes(child: ChildProfile, newBonusMinutes: Int) {
        val today = LocalDate.now().toString()
        val fresh = (_children.value.find { it.id == child.id } ?: child).normalizedForDate(today)
        val prevBonus = fresh.effectiveBonusMinutesToday(today)
        val clamped = newBonusMinutes.coerceIn(0, 1440)
        if (clamped == prevBonus) return
        val updated = fresh.copy(
            bonusMinutesToday = clamped,
            bonusMinutesDate = if (clamped > 0) today else "",
            forceLocked = if (clamped > prevBonus) false else fresh.forceLocked,
            forceLockedAtMs = if (clamped > prevBonus) 0L else fresh.forceLockedAtMs,
            lastUpdatedDate = today
        )
        saveChild(updated)
        if (clamped > prevBonus) {
            unlockLinkedDevicesForChild(fresh.id)
        }
        val msg = when {
            clamped == 0 -> "Cleared ${fresh.name}'s today bonus time (${prevBonus}m -> 0m)"
            clamped < prevBonus -> "Reduced ${fresh.name}'s today bonus time (${prevBonus}m -> ${clamped}m)"
            else -> "Adjusted ${fresh.name}'s today bonus time (${prevBonus}m -> ${clamped}m)"
        }
        logActivity(
            ActivityLog(
                childId = fresh.id,
                childName = fresh.name,
                deviceId = getOrCreateDeviceId(),
                deviceName = "Parent Admin",
                eventType = ActivityEventType.BONUS_TIME_ADDED,
                message = msg
            )
        )
    }

    /** Child -> Admin instant ~10ms UDP ACK right after lock overlay is shown or dismissed! */
    fun sendInstantLockAck(isLocked: Boolean) {
        if (isAdminHost) return
        val code = getSavedFamilyCode()
        val devId = getOrCreateDeviceId()
        if (code.isBlank() || devId.isBlank()) return
        lanSync.sendLockAckToAdmins(code, getSavedAdminHostIp(), devId, isLocked)
    }

    /** Admin receives instant ~10ms UDP lock/unlock ACK from child device! */
    private fun applyInstantDeviceLockAckOnAdmin(deviceId: String, isLocked: Boolean) {
        if (!isAdminHost) return
        val existing = _devices.value.find { it.deviceId == deviceId } ?: return
        val updated = existing.copy(
            isLocked = isLocked,
            lastSeenTimestamp = System.currentTimeMillis()
        )
        _devices.value = (_devices.value.filterNot { it.deviceId == deviceId } + updated)
            .sortedWith(compareBy<ManagedDevice>({ it.deviceName.lowercase() }, { it.deviceId }))
        saveLocalDevices()
    }

    /** Atomic Lock All / Unlock All — updates all children + all devices cleanly in one shot without stale overwrites! */
    suspend fun setAllDevicesLocked(locked: Boolean, lockMessage: String? = null) {
        val code = getSavedFamilyCode()
        if (code.isBlank()) return
        val lockTs = if (locked) System.currentTimeMillis() else 0L
        val customMsg = if (locked) lockMessage?.trim()?.takeIf { it.isNotBlank() } else null
        val db = firestore
        if (db == null) {
            val unlockCmd = if (!locked) DeviceRemoteCommand(type = DeviceCommandType.UNLOCK_NOW) else null
            _children.value = _children.value.map {
                it.copy(
                    forceLocked = locked,
                    forceLockedAtMs = lockTs,
                    parentLockMessage = customMsg ?: it.parentLockMessage
                )
            }
                .sortedBy { it.name.lowercase() }
            _devices.value = _devices.value.map {
                it.copy(
                    remoteForceLock = locked,
                    remoteForceLockAtMs = lockTs,
                    latestCommand = unlockCmd ?: it.latestCommand
                )
            }.sortedWith(compareBy<ManagedDevice>({ it.deviceName.lowercase() }, { it.deviceId }))
            saveLocalChildren()
            saveLocalDevices()
            markAdminStateChangedAndBroadcast()
            // Fire ONE direct UDP broadcast/unicast for ALL devices (~10ms)!
            lanSync.sendInstantActionToChildren(code, if (locked) "LOCK_DEV" else "UNLOCK_DEV", "ALL")
            val cloudUrl = activeCloudUrl()
            if (cloudUrl.isNotBlank()) {
                withContext(Dispatchers.IO) {
                    _children.value.forEach { cloudRestSync.putChild(cloudUrl, code, it) }
                    _devices.value.forEach { d ->
                        cloudRestSync.patchDeviceAdminFlags(
                            baseUrl = cloudUrl,
                            familyCode = code,
                            deviceId = d.deviceId,
                            remoteForceLock = locked,
                            remoteForceLockAtMs = lockTs,
                            iconHidden = d.iconHidden,
                            uninstallProtected = d.uninstallProtected,
                            faceRecognitionRequired = d.faceRecognitionRequired,
                            assignedChildId = d.assignedChildId,
                            assignedChildName = d.assignedChildName
                        )
                        if (unlockCmd != null) {
                            cloudRestSync.patchDeviceCommand(cloudUrl, code, d.deviceId, unlockCmd)
                        }
                    }
                }
            }
            return
        }
        _children.value.forEach { setChildForceLock(it, locked, customMsg) }
        _devices.value.forEach { setDeviceRemoteForceLock(it, locked, customMsg) }
    }

    /**
     * Immediately patches local _devices and _children on the child tablet when an instant UDP
     * LOCK / UNLOCK arrives so devices.collect and children.collect never fight each other with stale state!
     */
    fun applyInstantLockStateLocally(deviceId: String, childId: String?, locked: Boolean) {
        if (isAdminHost) return
        val lockTs = if (locked) System.currentTimeMillis() else 0L
        _devices.value = _devices.value.map { dev ->
            if (dev.deviceId == deviceId) dev.copy(remoteForceLock = locked, remoteForceLockAtMs = lockTs) else dev
        }
        if (!locked || childId != null) {
            _children.value = _children.value.map { c ->
                if (childId == null || c.id == childId) {
                    if (!locked) c.copy(forceLocked = false, forceLockedAtMs = 0L)
                    else c.copy(forceLocked = true, forceLockedAtMs = lockTs)
                } else c
            }
        }
    }

    suspend fun setChildForceLock(child: ChildProfile, locked: Boolean, parentMessage: String? = null) {
        val fresh = _children.value.find { it.id == child.id } ?: child
        val lockTs = if (locked) System.currentTimeMillis() else 0L
        // 1. Update Admin state FIRST so any immediate child /sync poll sees the new state!
        val updatedMsg = if (locked && !parentMessage.isNullOrBlank()) parentMessage.trim() else fresh.effectiveParentLockMessage()
        saveChild(fresh.copy(forceLocked = locked, forceLockedAtMs = lockTs, parentLockMessage = updatedMsg))
        if (!locked) {
            // Also clear remoteForceLock and send UNLOCK_NOW command so Bedtime / Time's Up locks unlock over Cloud & Wi-Fi!
            _devices.value
                .filter { it.assignedChildId == child.id || it.activeChildId == child.id || _children.value.size == 1 }
                .forEach { dev ->
                    if (dev.remoteForceLock) {
                        updateDeviceStatus(dev.copy(remoteForceLock = false, remoteForceLockAtMs = 0L))
                    }
                    sendDeviceCommand(dev, DeviceCommandType.UNLOCK_NOW)
                }
        }
        // 2. Fire 35-byte direct UDP action for instant (~10ms) Lock/Unlock!
        val code = getSavedFamilyCode()
        if (code.isNotBlank()) {
            lanSync.sendInstantActionToChildren(code, if (locked) "LOCK_CHILD" else "UNLOCK_CHILD", child.id)
        }
        logActivity(
            ActivityLog(
                childId = child.id,
                childName = child.name,
                deviceId = getOrCreateDeviceId(),
                deviceName = "Parent Admin",
                eventType = if (locked) ActivityEventType.LOCKED_REMOTE else ActivityEventType.UNLOCKED_REMOTE,
                message = if (locked) "Parent locked ${child.name}'s devices" else "Parent unlocked ${child.name}'s devices"
            )
        )
    }

    suspend fun updateDeviceStatus(device: ManagedDevice) {
        val code = getSavedFamilyCode()
        if (code.isBlank()) return

        val db = firestore
        if (db == null) {
            val existing = _devices.value.find { it.deviceId == device.deviceId }
            val toSave = if (!isAdminHost && existing != null) {
                device.copy(
                    remoteForceLock = existing.remoteForceLock,
                    remoteForceLockAtMs = existing.remoteForceLockAtMs,
                    iconHidden = existing.iconHidden,
                    uninstallProtected = existing.uninstallProtected,
                    faceRecognitionRequired = existing.faceRecognitionRequired,
                    assignedChildId = existing.assignedChildId,
                    assignedChildName = existing.assignedChildName
                )
            } else device
            val updated = _devices.value.filterNot { it.deviceId == toSave.deviceId } + toSave
            _devices.value = updated.sortedWith(compareBy<ManagedDevice>({ it.deviceName.lowercase() }, { it.deviceId }))
            saveLocalDevices()
            var lanOk = false
            if (isAdminHost) {
                markAdminStateChangedAndBroadcast()
            } else {
                withContext(Dispatchers.IO) {
                    val ok = lanSync.pushDeviceHeartbeat(code, getSavedAdminHostIp(), toSave)
                    if (ok) {
                        lanOk = true
                        _lanConnected.value = true
                    }
                }
            }
            val cloudUrl = activeCloudUrl()
            val nowMs = System.currentTimeMillis()
            val shouldPushCloudHeartbeat = cloudUrl.isNotBlank() && (
                isAdminHost ||
                    !lanOk ||
                    !isUsingLocalWifiPrimary() ||
                    (nowMs - lastStandbyCloudHeartbeatPushMs >= 6_000L)
                )
            if (shouldPushCloudHeartbeat) {
                if (!isAdminHost) lastStandbyCloudHeartbeatPushMs = nowMs
                withContext(Dispatchers.IO) {
                    val res = if (isAdminHost) {
                        cloudRestSync.patchDeviceAdminFlags(
                            baseUrl = cloudUrl,
                            familyCode = code,
                            deviceId = toSave.deviceId,
                            remoteForceLock = toSave.remoteForceLock,
                            remoteForceLockAtMs = toSave.remoteForceLockAtMs,
                            iconHidden = toSave.iconHidden,
                            uninstallProtected = toSave.uninstallProtected,
                            faceRecognitionRequired = toSave.faceRecognitionRequired,
                            assignedChildId = toSave.assignedChildId,
                            assignedChildName = toSave.assignedChildName
                        )
                    } else {
                        cloudRestSync.patchDeviceHeartbeatFromChild(cloudUrl, code, toSave)
                    }
                    _cloudRestConnected.value = res.ok
                    if (!res.ok && res.error != null) _syncStatusMessage.value = res.error
                }
            }
            return
        }

        val data = mapOf(
            "deviceName" to device.deviceName,
            "manufacturer" to device.manufacturer,
            "model" to device.model,
            "lastSeenTimestamp" to device.lastSeenTimestamp,
            "activeChildId" to device.activeChildId,
            "activeChildName" to device.activeChildName,
            "isLocked" to device.isLocked,
            "remoteForceLock" to device.remoteForceLock,
            "remoteForceLockAtMs" to device.remoteForceLockAtMs,
            "currentForegroundApp" to device.currentForegroundApp,
            "activeRunningApps" to device.activeRunningApps,
            "batteryPercent" to device.batteryPercent,
            "cameraMonitoringActive" to device.cameraMonitoringActive,
            "faceRecognitionRequired" to device.faceRecognitionRequired,
            "assignedChildId" to device.assignedChildId,
            "assignedChildName" to device.assignedChildName,
            "iconHidden" to device.iconHidden,
            "uninstallProtected" to device.uninstallProtected,
            "installedApps" to device.installedApps.map {
                mapOf("packageName" to it.packageName, "appName" to it.appName)
            }
        )
        db.collection("families").document(code)
            .collection("devices").document(device.deviceId)
            .set(data, SetOptions.merge()).await()
    }

    suspend fun sendDeviceCommand(
        device: ManagedDevice,
        commandType: DeviceCommandType,
        message: String = ""
    ) {
        val code = getSavedFamilyCode()
        if (code.isBlank() || device.deviceId.isBlank()) return
        val cmd = DeviceRemoteCommand(
            type = commandType,
            message = message.trim(),
            timestamp = System.currentTimeMillis()
        )
        // Fire direct UDP action FIRST for instant (~10ms) Stop App / Msg / Volume +/- / Mute!
        if (commandType != DeviceCommandType.NONE) {
            lanSync.sendInstantActionToChildren(
                familyCode = code,
                action = commandType.name,
                targetId = device.deviceId,
                commandId = cmd.id,
                payload = cmd.message
            )
        }
        val updatedDev = device.copy(latestCommand = cmd)
        val db = firestore
        if (db == null) {
            val list = _devices.value.filterNot { it.deviceId == updatedDev.deviceId } + updatedDev
            _devices.value = list.sortedWith(compareBy<ManagedDevice>({ it.deviceName.lowercase() }, { it.deviceId }))
            saveLocalDevices()
            markAdminStateChangedAndBroadcast()
            val cloudUrl = activeCloudUrl()
            if (cloudUrl.isNotBlank()) {
                bgScope.launch {
                    cloudRestSync.patchDeviceCommand(cloudUrl, code, device.deviceId, cmd)
                }
            }
            return
        }
        val cmdMap = mapOf(
            "id" to cmd.id,
            "type" to cmd.type.name,
            "message" to cmd.message,
            "timestamp" to cmd.timestamp
        )
        db.collection("families").document(code)
            .collection("devices").document(device.deviceId)
            .set(mapOf("latestCommand" to cmdMap), SetOptions.merge()).await()
    }

    suspend fun setDeviceRemoteForceLock(device: ManagedDevice, locked: Boolean, lockMessage: String? = null) {
        val lockTs = if (locked) System.currentTimeMillis() else 0L
        val customMsg = if (locked) lockMessage?.trim()?.takeIf { it.isNotBlank() } else null
        // 1. Always merge against the LATEST device in _devices.value so we never overwrite live isLocked!
        val latest = _devices.value.find { it.deviceId == device.deviceId } ?: device
        val linkedChild = _children.value.find {
            it.id == latest.assignedChildId || it.id == latest.activeChildId
        } ?: _children.value.firstOrNull()
        if (locked && customMsg != null && linkedChild != null) {
            saveChild(linkedChild.copy(parentLockMessage = customMsg))
        }
        updateDeviceStatus(latest.copy(remoteForceLock = locked, remoteForceLockAtMs = lockTs))
        if (!locked) {
            // Also clear forceLocked on the device's assigned/active child and send UNLOCK_NOW
            // so Bedtime / Time's Up / Short Break locks unlock immediately over BOTH Cloud and Wi-Fi!
            if (linkedChild != null && linkedChild.forceLocked) {
                saveChild(linkedChild.copy(forceLocked = false, forceLockedAtMs = 0L))
            }
            sendDeviceCommand(latest, DeviceCommandType.UNLOCK_NOW)
        }
        // 2. Fire 35-byte direct UDP action for instant (~10ms) Lock/Unlock!
        val code = getSavedFamilyCode()
        if (code.isNotBlank()) {
            lanSync.sendInstantActionToChildren(code, if (locked) "LOCK_DEV" else "UNLOCK_DEV", latest.deviceId)
        }
        logActivity(
            ActivityLog(
                deviceId = device.deviceId,
                deviceName = device.deviceName,
                eventType = if (locked) ActivityEventType.LOCKED_REMOTE else ActivityEventType.UNLOCKED_REMOTE,
                message = if (locked) "Parent remotely locked ${device.deviceName}" else "Parent remotely unlocked ${device.deviceName}"
            )
        )
    }

    suspend fun deleteDevice(deviceId: String) {
        val code = getSavedFamilyCode()
        if (code.isBlank() || deviceId.isBlank()) return

        val db = firestore
        if (db == null) {
            deletedDeviceIds.add(deviceId)
            _devices.value = _devices.value.filterNot { it.deviceId == deviceId }
            saveLocalDevices()
            markAdminStateChangedAndBroadcast()
            val cloudUrl = activeCloudUrl()
            if (cloudUrl.isNotBlank()) {
                withContext(Dispatchers.IO) {
                    cloudRestSync.deleteDevice(cloudUrl, code, deviceId)
                }
            }
            return
        }

        db.collection("families").document(code)
            .collection("devices").document(deviceId)
            .delete().await()
    }

    suspend fun logActivity(log: ActivityLog) {
        val code = getSavedFamilyCode()
        if (code.isBlank()) return

        val db = firestore
        if (db == null) {
            _logs.value = (listOf(log) + _logs.value).take(80)
            saveLocalLogs()
            val cloudUrl = activeCloudUrl()
            if (cloudUrl.isNotBlank()) {
                withContext(Dispatchers.IO) {
                    cloudRestSync.putLog(cloudUrl, code, log)
                }
            }
            if (!isAdminHost) {
                withContext(Dispatchers.IO) {
                    lanSync.pushActivityLog(code, getSavedAdminHostIp(), log)
                }
            }
            return
        }

        val data = mapOf(
            "childId" to log.childId,
            "childName" to log.childName,
            "deviceId" to log.deviceId,
            "deviceName" to log.deviceName,
            "eventType" to log.eventType.name,
            "message" to log.message,
            "timestamp" to log.timestamp
        )
        db.collection("families").document(code)
            .collection("logs").document(log.id)
            .set(data).await()
    }

    private fun mergeIncomingDeviceOnAdmin(incoming: ManagedDevice) {
        val today = LocalDate.now().toString()
        val existing = _devices.value.find { it.deviceId == incoming.deviceId }
        val mergedDailyMap = if (existing != null && existing.dailyUsageDate == today && incoming.dailyUsageDate == today) {
            mergeMaxLongMaps(existing.dailyUsedSecondsByChild, incoming.dailyUsedSecondsByChild)
        } else if (incoming.dailyUsageDate == today) {
            incoming.dailyUsedSecondsByChild
        } else if (existing != null && existing.dailyUsageDate == today) {
            existing.dailyUsedSecondsByChild
        } else {
            emptyMap()
        }
        val mergedSlotMap = if (existing != null && existing.dailyUsageDate == today && incoming.dailyUsageDate == today) {
            mergeSlotBitMaps(existing.dailySlotBitsByChild, incoming.dailySlotBitsByChild)
        } else if (incoming.dailyUsageDate == today) {
            incoming.dailySlotBitsByChild
        } else if (existing != null && existing.dailyUsageDate == today) {
            existing.dailySlotBitsByChild
        } else {
            emptyMap()
        }
        val merged = if (existing != null) {
            incoming.copy(
                remoteForceLock = existing.remoteForceLock,
                remoteForceLockAtMs = existing.remoteForceLockAtMs,
                iconHidden = existing.iconHidden,
                uninstallProtected = existing.uninstallProtected,
                faceRecognitionRequired = existing.faceRecognitionRequired,
                assignedChildId = existing.assignedChildId,
                assignedChildName = existing.assignedChildName,
                latestCommand = existing.latestCommand,
                installedApps = incoming.installedApps.ifEmpty { existing.installedApps },
                dailyUsageDate = today,
                dailyUsedSecondsByChild = mergedDailyMap,
                dailySlotBitsByChild = mergedSlotMap
            )
        } else {
            incoming.copy(
                dailyUsageDate = today,
                dailyUsedSecondsByChild = mergedDailyMap,
                dailySlotBitsByChild = mergedSlotMap
            )
        }
        val updated = _devices.value.filterNot { it.deviceId == merged.deviceId } + merged
        _devices.value = updated.sortedWith(compareBy<ManagedDevice>({ it.deviceName.lowercase() }, { it.deviceId }))
        saveLocalDevices()

        // Immediately recalculate every child's Shared Today total from all devices' deduplicated 5-second slots!
        recalculateSharedChildTotalsFromDevices()
    }

    /**
     * Authoritatively computes each child's Shared Today usage by bitwise-ORing every child device's
     * 5-second slot bitsets (`dailySlotBitsByChild[childId]`).
     * - Simultaneous use on 2 tablets at the same time counts as **1 device** (wall-clock time)!
     * - Non-overlapping use across 2 tablets adds together accurately!
     * - Survives offline periods, phone sleep, and background throttling with zero lost minutes!
     */
    private fun recalculateSharedChildTotalsFromDevices() {
        if (!isAdminHost) return
        val today = LocalDate.now().toString()
        val todayDevices = _devices.value.filter { it.dailyUsageDate == today }
        if (todayDevices.isEmpty()) return

        var changed = false
        val updatedChildren = _children.value.map { child ->
            // Ignore any device whose heartbeat is older than the parent's Reset Today timestamp
            // so pre-reset Cloud records or sleeping tablets never resurrect old minutes!
            val eligibleDevices = if (child.usageResetAtMs > 0L) {
                todayDevices.filter { it.lastSeenTimestamp > child.usageResetAtMs + 5_000L }
            } else {
                todayDevices
            }
            val slotBitsets = eligibleDevices.mapNotNull { it.dailySlotBitsByChild[child.id] }
                .filter { it.isNotBlank() }

            val authoritativeSec = if (slotBitsets.isNotEmpty()) {
                // Exact deduplicated union across all devices (overlapping use counted ONLY ONCE!)
                val union = DailyTimeSlots.unionEncoded(slotBitsets)
                DailyTimeSlots.countSecondsFromEncoded(union)
            } else {
                // Fallback for older child APKs without slot bitsets
                eligibleDevices.maxOfOrNull { it.dailyUsedSecondsByChild[child.id] ?: 0L } ?: 0L
            }

            val normalized = child.normalizedForDate(today)
            if (authoritativeSec > normalized.usedSecondsToday) {
                changed = true
                val newMins = (authoritativeSec / 60L).toInt()
                val history = normalized.dailyHistoryMinutes.toMutableMap()
                history[today] = newMins
                val trimmed = history.entries.sortedByDescending { it.key }.take(14).associate { it.key to it.value }
                normalized.copy(
                    usedSecondsToday = authoritativeSec,
                    dailyHistoryMinutes = trimmed,
                    lastUpdatedDate = today
                )
            } else {
                child
            }
        }
        if (changed) {
            _children.value = updatedChildren
            saveLocalChildren()
        }
    }

    private fun applyIncomingChildVoiceReplyOnAdmin(childId: String, reply: VoiceAnnouncement) {
        val current = _children.value.find { it.id == childId } ?: _children.value.firstOrNull() ?: return
        val updated = current.copy(latestChildVoiceReply = reply)
        _children.value = (_children.value.filterNot { it.id == updated.id } + updated)
            .sortedBy { it.name.lowercase() }
        saveLocalChildren()
    }

    /** Sends the child's voice talk-back reply from her tablet straight to Mom & Dad's CRayAdmin phones! */
    suspend fun sendChildVoiceReply(
        childId: String,
        childName: String,
        audioPcmGzipBase64: String,
        sampleRate: Int = 8000
    ): Boolean {
        val code = getSavedFamilyCode()
        if (code.isBlank() || audioPcmGzipBase64.isBlank()) return false
        val reply = VoiceAnnouncement(
            senderName = childName.ifBlank { getSavedDeviceName() },
            textMessage = "🎤 Voice reply from ${childName.ifBlank { getSavedDeviceName() }}",
            audioPcmGzipBase64 = audioPcmGzipBase64,
            sampleRate = sampleRate,
            timestamp = System.currentTimeMillis()
        )
        var anyOk = false
        val cloudUrl = activeCloudUrl()
        if (cloudUrl.isNotBlank()) {
            withContext(Dispatchers.IO) {
                val res = cloudRestSync.patchChildVoiceReply(cloudUrl, code, childId, reply)
                if (res.ok) anyOk = true
            }
        }
        if (!isAdminHost) {
            withContext(Dispatchers.IO) {
                val ok = lanSync.pushChildVoiceReply(
                    code,
                    getSavedAdminHostIp(),
                    LanChildVoiceReplyRequest(childId, reply)
                )
                if (ok) {
                    _lanConnected.value = true
                    anyOk = true
                }
            }
        }
        return anyOk
    }

    private fun flushPendingLanTimeDeltas(familyCode: String) {
        if (isAdminHost || familyCode.isBlank() || pendingLanTimeDeltas.isEmpty()) return
        val snapshotEntries = pendingLanTimeDeltas.entries.toList()
        for ((childId, triple) in snapshotEntries) {
            val (sec, pkg, pkgs) = triple
            if (sec <= 0L) {
                pendingLanTimeDeltas.remove(childId)
                continue
            }
            val ok = lanSync.pushTimeIncrement(
                familyCode,
                getSavedAdminHostIp(),
                LanTimeIncrementRequest(childId, sec, pkg, pkgs)
            )
            if (ok) {
                pendingLanTimeDeltas.remove(childId)
            }
        }
    }

    private fun applyLocalTimeIncrement(
        childId: String,
        deltaSeconds: Long,
        foregroundPackage: String,
        activePackages: List<String> = emptyList()
    ) {
        val today = LocalDate.now().toString()
        val current = _children.value.find { it.id == childId } ?: return
        // On Admin, if child devices are reporting exact 5-second slot bitsets, let
        // recalculateSharedChildTotalsFromDevices() be the single source of truth for usedSecondsToday
        // so simultaneous use on 2 tablets is NEVER double-counted by /time deltas!
        val hasSlotTrackingOnAdmin = isAdminHost && _devices.value.any {
            it.dailyUsageDate == today && !it.dailySlotBitsByChild[childId].isNullOrBlank()
        }
        val pkgs = activePackages.ifEmpty { listOfNotNull(foregroundPackage.takeIf { it.isNotBlank() }) }
        val updated = LockPolicyHelper.applyMultiAppUsageIncrement(
            current = current,
            deltaSeconds = deltaSeconds,
            activePackages = pkgs,
            today = today,
            skipTotalUsedIncrement = hasSlotTrackingOnAdmin
        )
        val list = _children.value.filterNot { it.id == updated.id } + updated
        _children.value = list.sortedBy { it.name.lowercase() }
        saveLocalChildren()
    }

    private fun loadLocalState(code: String) {
        val settingsJson = prefs.getString(KEY_LOCAL_SETTINGS, null)
        _settings.value = if (settingsJson != null) {
            runCatching { gson.fromJson(settingsJson, FamilySettings::class.java) }
                .getOrDefault(FamilySettings(familyCode = code))
        } else {
            FamilySettings(familyCode = code)
        }

        val childrenJson = prefs.getString(KEY_LOCAL_CHILDREN, null)
        if (childrenJson != null) {
            val type = object : TypeToken<List<ChildProfile>>() {}.type
            _children.value = runCatching<List<ChildProfile>> { gson.fromJson(childrenJson, type) }
                .getOrDefault(emptyList())
        }

        val devicesJson = prefs.getString(KEY_LOCAL_DEVICES, null)
        if (devicesJson != null) {
            val type = object : TypeToken<List<ManagedDevice>>() {}.type
            _devices.value = runCatching<List<ManagedDevice>> { gson.fromJson(devicesJson, type) }
                .getOrDefault(emptyList())
        }

        val cachedAppsJson = prefs.getString(KEY_CACHED_INSTALLED_APPS, null)
        if (cachedAppsJson != null) {
            val type = object : TypeToken<List<InstalledAppInfo>>() {}.type
            _cachedInstalledApps.value = runCatching<List<InstalledAppInfo>> { gson.fromJson(cachedAppsJson, type) }
                .getOrDefault(emptyList())
        }
        cacheInstalledAppsFromDevices(_devices.value)

        val logsJson = prefs.getString(KEY_LOCAL_LOGS, null)
        if (logsJson != null) {
            val type = object : TypeToken<List<ActivityLog>>() {}.type
            _logs.value = runCatching<List<ActivityLog>> { gson.fromJson(logsJson, type) }
                .getOrDefault(emptyList())
        }
    }

    /** Child taps "Ask Mom/Dad for More Time" on lock screen. */
    suspend fun sendTimeExtensionRequest(
        childId: String,
        childName: String,
        requestedMinutes: Int,
        reason: String
    ) {
        val code = getSavedFamilyCode()
        if (code.isBlank() || childId.isBlank()) return
        val req = TimeExtensionRequest(
            requestedMinutes = requestedMinutes.coerceIn(5, 30),
            reason = reason.ifBlank { "Please! 🙏" },
            deviceId = getOrCreateDeviceId(),
            deviceName = getSavedDeviceName(),
            status = TimeRequestStatus.PENDING,
            timestamp = System.currentTimeMillis()
        )
        _children.value = _children.value.map { c ->
            if (c.id == childId) c.copy(latestTimeRequest = req) else c
        }
        saveLocalChildren()

        val db = firestore
        if (db == null) {
            val cloudUrl = activeCloudUrl()
            if (cloudUrl.isNotBlank()) {
                withContext(Dispatchers.IO) {
                    cloudRestSync.patchChildTimeRequest(cloudUrl, code, childId, req)
                }
            }
        } else {
            val map = mapOf(
                "latestTimeRequest" to mapOf(
                    "id" to req.id,
                    "requestedMinutes" to req.requestedMinutes,
                    "reason" to req.reason,
                    "deviceId" to req.deviceId,
                    "deviceName" to req.deviceName,
                    "status" to req.status.name,
                    "timestamp" to req.timestamp
                )
            )
            db.collection("families").document(code)
                .collection("children").document(childId)
                .set(map, SetOptions.merge()).await()
        }

        logActivity(
            ActivityLog(
                childId = childId,
                childName = childName,
                deviceId = getOrCreateDeviceId(),
                deviceName = getSavedDeviceName(),
                eventType = ActivityEventType.TIME_REQUEST_SENT,
                message = "$childName requested +${req.requestedMinutes}m: \"${req.reason}\""
            )
        )
    }

    /** Parent approves or denies a child's pending "Ask for More Time" request. */
    suspend fun respondToTimeRequest(child: ChildProfile, approve: Boolean) {
        val fresh = _children.value.find { it.id == child.id } ?: child
        val req = fresh.latestTimeRequest ?: child.latestTimeRequest ?: return
        val updatedReq = req.copy(
            status = if (approve) TimeRequestStatus.APPROVED else TimeRequestStatus.DENIED
        )
        val today = LocalDate.now().toString()
        val updatedChild = if (approve) {
            val normalized = fresh.normalizedForDate(today)
            normalized.copy(
                bonusMinutesToday = normalized.effectiveBonusMinutesToday(today) + req.requestedMinutes,
                bonusMinutesDate = today,
                forceLocked = false,
                forceLockedAtMs = 0L,
                latestTimeRequest = updatedReq,
                lastUpdatedDate = today
            )
        } else {
            fresh.copy(latestTimeRequest = updatedReq)
        }
        saveChild(updatedChild)
        if (approve) {
            // Also clear any remoteForceLock on devices belonging to this child so it unlocks immediately
            _devices.value
                .filter { it.remoteForceLock && (it.assignedChildId == child.id || it.activeChildId == child.id || _children.value.size == 1) }
                .forEach { dev ->
                    updateDeviceStatus(dev.copy(remoteForceLock = false, remoteForceLockAtMs = 0L))
                }
            val code = getSavedFamilyCode()
            if (code.isNotBlank()) {
                lanSync.sendInstantActionToChildren(code, "UNLOCK_CHILD", child.id)
            }
        }
        logActivity(
            ActivityLog(
                childId = child.id,
                childName = child.name,
                deviceId = getOrCreateDeviceId(),
                deviceName = "Parent Admin",
                eventType = if (approve) ActivityEventType.BONUS_TIME_ADDED else ActivityEventType.LOCKED_REMOTE,
                message = if (approve) {
                    "Approved ${child.name}'s request (+${req.requestedMinutes}m bonus)"
                } else {
                    "Declined ${child.name}'s +${req.requestedMinutes}m request"
                }
            )
        )
    }

    /** One-tap Study Mode for all children (0 = turn off; >0 = only Free/Study apps allowed for N minutes). */
    suspend fun setStudyModeForAll(durationMinutes: Int) {
        val untilMs = if (durationMinutes > 0) System.currentTimeMillis() + durationMinutes * 60_000L else 0L
        _children.value.forEach { child ->
            saveChild(child.copy(studyModeUntilMs = untilMs))
        }
    }

    /** One-tap Family / Dinner Mode for all children (0 = turn off; >0 = timed friendly lock that auto-unlocks). */
    suspend fun setFamilyModeForAll(
        durationMinutes: Int,
        message: String = "🍽️ Family / Dinner Time! Come join Mom & Dad!"
    ) {
        val untilMs = if (durationMinutes > 0) System.currentTimeMillis() + durationMinutes * 60_000L else 0L
        _children.value.forEach { child ->
            saveChild(
                child.copy(
                    familyModeUntilMs = untilMs,
                    familyModeMessage = message
                )
            )
        }
    }

    /** Parent approves or blocks a newly installed app reported by a child device. */
    suspend fun resolveNewAppAlert(device: ManagedDevice, app: InstalledAppInfo, blockApp: Boolean) {
        val latestDev = _devices.value.find { it.deviceId == device.deviceId } ?: device
        val remaining = latestDev.newlyInstalledApps.filterNot { it.packageName == app.packageName }
        val updatedDev = latestDev.copy(newlyInstalledApps = remaining)
        _devices.value = _devices.value.filterNot { it.deviceId == updatedDev.deviceId } + updatedDev
        saveLocalDevices()
        markAdminStateChangedAndBroadcast()
        val code = getSavedFamilyCode()
        val cloudUrl = activeCloudUrl()
        if (firestore == null && cloudUrl.isNotBlank() && code.isNotBlank()) {
            bgScope.launch {
                cloudRestSync.patchDeviceHeartbeatFromChild(cloudUrl, code, updatedDev)
            }
        }
        if (blockApp) {
            val targetChildren = _children.value.filter {
                it.id == latestDev.assignedChildId || it.id == latestDev.activeChildId || _children.value.size == 1
            }.ifEmpty { _children.value }
            targetChildren.forEach { child ->
                if (!child.blockedPackages.contains(app.packageName)) {
                    saveChild(
                        child.copy(
                            blockedPackages = child.blockedPackages + app.packageName,
                            allowedPackages = child.allowedPackages - app.packageName
                        )
                    )
                }
            }
        }
    }

    private fun saveLocalChildren() {
        prefs.edit().putString(KEY_LOCAL_CHILDREN, gson.toJson(_children.value)).apply()
    }

    private fun saveLocalDevices() {
        prefs.edit().putString(KEY_LOCAL_DEVICES, gson.toJson(_devices.value)).apply()
        cacheInstalledAppsFromDevices(_devices.value)
    }

    private fun cacheInstalledAppsFromDevices(deviceList: List<ManagedDevice>) {
        val incoming = deviceList.flatMap { it.installedApps }.filter { it.packageName.isNotBlank() }
        if (incoming.isEmpty()) return
        val merged = LinkedHashMap<String, InstalledAppInfo>()
        _cachedInstalledApps.value.forEach { merged[it.packageName] = it }
        incoming.forEach { merged[it.packageName] = it }
        val sorted = merged.values.sortedBy { it.appName.lowercase() }
        if (sorted != _cachedInstalledApps.value) {
            _cachedInstalledApps.value = sorted
            prefs.edit().putString(KEY_CACHED_INSTALLED_APPS, gson.toJson(sorted)).apply()
        }
    }

    private fun saveLocalLogs() {
        prefs.edit().putString(KEY_LOCAL_LOGS, gson.toJson(_logs.value)).apply()
    }
}
