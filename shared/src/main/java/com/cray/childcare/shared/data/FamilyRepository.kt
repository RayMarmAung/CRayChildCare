package com.cray.childcare.shared.data

import android.content.Context
import android.util.Log
import com.cray.childcare.shared.model.ActivityEventType
import com.cray.childcare.shared.model.ActivityLog
import com.cray.childcare.shared.model.ChildProfile
import com.cray.childcare.shared.model.FamilySettings
import com.cray.childcare.shared.model.InstalledAppInfo
import com.cray.childcare.shared.model.LockWallpaper
import com.cray.childcare.shared.model.ManagedDevice
import com.cray.childcare.shared.model.MockingStyle
import com.cray.childcare.shared.model.ReviewSheet
import com.cray.childcare.shared.model.RewardMode
import com.cray.childcare.shared.model.VoiceAnnouncement
import com.google.firebase.FirebaseApp
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.util.UUID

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
        private const val KEY_WIFI_ONLY_MODE = "wifi_only_mode"
        private const val KEY_LOCAL_CHILDREN = "local_children_json"
        private const val KEY_LOCAL_DEVICES = "local_devices_json"
        private const val KEY_LOCAL_LOGS = "local_logs_json"
        private const val KEY_LOCAL_SETTINGS = "local_settings_json"
    }

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val gson = Gson()
    private val lanSync = LanSyncEngine(context, isAdminHost)
    private val cloudRestSync = CloudRestSyncEngine()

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

    fun getSavedCloudSyncUrl(): String = prefs.getString(KEY_CLOUD_SYNC_URL, "") ?: ""

    fun saveCloudSyncUrl(url: String) {
        prefs.edit().putString(KEY_CLOUD_SYNC_URL, cloudRestSync.normalizeBaseUrl(url)).apply()
    }

    fun isWifiOnlyMode(): Boolean {
        return prefs.getBoolean(KEY_WIFI_ONLY_MODE, getSavedCloudSyncUrl().isBlank())
    }

    fun setWifiOnlyMode(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_WIFI_ONLY_MODE, enabled).apply()
    }

    private fun activeCloudUrl(): String {
        return if (isWifiOnlyMode()) "" else getSavedCloudSyncUrl()
    }

    fun getLocalWifiIp(): String = lanSync.getLocalWifiIpAddress()

    fun getDiscoveredAdminIp(): String = lanSync.discoveredAdminHost ?: getSavedAdminHostIp()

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
                // Cloud REST Sync over 4G/5G Mobile Data & any Wi-Fi!
                cloudRestSync.startPolling(
                    baseUrlProvider = { getSavedCloudSyncUrl() },
                    familyCodeProvider = { getSavedFamilyCode() },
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
                            _children.value = c
                            saveLocalChildren()
                        }
                        if (d.isNotEmpty() || isAdminHost) {
                            _devices.value = d
                            saveLocalDevices()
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
                    snapshotProvider = {
                        LanSyncSnapshot(
                            settings = _settings.value.copy(familyCode = getSavedFamilyCode()),
                            children = _children.value,
                            devices = _devices.value,
                            logs = _logs.value
                        )
                    },
                    onDeviceHeartbeat = { incoming ->
                        mergeIncomingDeviceOnAdmin(incoming)
                    },
                    onTimeIncrement = { req ->
                        applyLocalTimeIncrement(req.childId, req.deltaSeconds, req.foregroundPackage)
                    },
                    onActivityLog = { log ->
                        _logs.value = (listOf(log) + _logs.value).distinctBy { it.id }.take(80)
                        saveLocalLogs()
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
                    onSnapshotReceived = { snap ->
                        _lanConnected.value = true
                        if (activeCloudUrl().isBlank()) {
                            _syncStatusMessage.value = "Wi-Fi Only Mode • Connected to CRayAdmin (${getDiscoveredAdminIp()})"
                        }
                        _settings.value = snap.settings
                        _children.value = snap.children.sortedBy { it.name.lowercase() }
                        _devices.value = snap.devices.sortedByDescending { it.lastSeenTimestamp }
                        _logs.value = snap.logs
                        prefs.edit().putString(KEY_LOCAL_SETTINGS, gson.toJson(snap.settings)).apply()
                        saveLocalChildren()
                        saveLocalDevices()
                        saveLocalLogs()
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
                        dailyLimitMinutes = (doc.getLong("dailyLimitMinutes") ?: 60L).toInt(),
                        usedSecondsToday = doc.getLong("usedSecondsToday") ?: 0L,
                        bonusMinutesToday = (doc.getLong("bonusMinutesToday") ?: 0L).toInt(),
                        bedtimeEnabled = doc.getBoolean("bedtimeEnabled") ?: true,
                        bedtimeStartHour = (doc.getLong("bedtimeStartHour") ?: 21L).toInt(),
                        bedtimeStartMinute = (doc.getLong("bedtimeStartMinute") ?: 0L).toInt(),
                        bedtimeEndHour = (doc.getLong("bedtimeEndHour") ?: 7L).toInt(),
                        bedtimeEndMinute = (doc.getLong("bedtimeEndMinute") ?: 0L).toInt(),
                        forceLocked = doc.getBoolean("forceLocked") ?: false,
                        mockingMessage = doc.getString("mockingMessage") ?: "Haha! Time's up! Go play outside!",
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
                                timestamp = (m["timestamp"] as? Number)?.toLong() ?: 0L
                            )
                        },
                        faceEmbeddings = embeddings,
                        blockedPackages = (doc.get("blockedPackages") as? List<*>)
                            ?.mapNotNull { it as? String }
                            ?: emptyList(),
                        allowedPackages = (doc.get("allowedPackages") as? List<*>)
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
                        currentForegroundApp = doc.getString("currentForegroundApp") ?: "",
                        activeRunningApps = (doc.get("activeRunningApps") as? List<*>)
                            ?.mapNotNull { it as? String } ?: emptyList(),
                        batteryPercent = (doc.getLong("batteryPercent") ?: 100L).toInt(),
                        cameraMonitoringActive = doc.getBoolean("cameraMonitoringActive") ?: false,
                        faceRecognitionRequired = doc.getBoolean("faceRecognitionRequired") ?: true,
                        assignedChildId = doc.getString("assignedChildId"),
                        assignedChildName = doc.getString("assignedChildName"),
                        iconHidden = doc.getBoolean("iconHidden") ?: false,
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
            _devices.value = list.sortedByDescending { it.lastSeenTimestamp }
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

        val db = firestore
        if (db == null) {
            val updated = _children.value.filterNot { it.id == child.id } + child
            _children.value = updated.sortedBy { it.name.lowercase() }
            saveLocalChildren()
            val cloudUrl = activeCloudUrl()
            if (cloudUrl.isNotBlank()) {
                withContext(Dispatchers.IO) {
                    val res = cloudRestSync.putChild(cloudUrl, code, child)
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
            "dailyLimitMinutes" to child.dailyLimitMinutes,
            "usedSecondsToday" to child.effectiveUsedSecondsToday(),
            "bonusMinutesToday" to child.effectiveBonusMinutesToday(),
            "bedtimeEnabled" to child.bedtimeEnabled,
            "bedtimeStartHour" to child.bedtimeStartHour,
            "bedtimeStartMinute" to child.bedtimeStartMinute,
            "bedtimeEndHour" to child.bedtimeEndHour,
            "bedtimeEndMinute" to child.bedtimeEndMinute,
            "forceLocked" to child.forceLocked,
            "mockingMessage" to child.mockingMessage,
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
                    "timestamp" to v.timestamp
                )
            },
            "faceEmbeddings" to embeddingsMap,
            "blockedPackages" to child.blockedPackages.distinct(),
            "allowedPackages" to child.allowedPackages.distinct(),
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
        foregroundPackage: String = ""
    ) {
        val code = getSavedFamilyCode()
        if (code.isBlank() || deltaSeconds <= 0L) return
        val today = LocalDate.now().toString()
        val current = _children.value.find { it.id == childId }
        val safePkgKey = foregroundPackage.replace('.', '_')

        val baseUsed = if (current != null && current.lastUpdatedDate == today) current.usedSecondsToday else 0L
        val newUsedSeconds = baseUsed + deltaSeconds
        val newUsedMinutes = (newUsedSeconds / 60L).toInt()

        val db = firestore
        if (db == null) {
            applyLocalTimeIncrement(childId, deltaSeconds, foregroundPackage)
            val cloudUrl = activeCloudUrl()
            if (cloudUrl.isNotBlank()) {
                val updatedChild = _children.value.find { it.id == childId }
                if (updatedChild != null) {
                    withContext(Dispatchers.IO) {
                        cloudRestSync.patchChildUsage(
                            baseUrl = cloudUrl,
                            familyCode = code,
                            childId = updatedChild.id,
                            usedSecondsToday = updatedChild.usedSecondsToday,
                            perAppUsedSecondsToday = updatedChild.perAppUsedSecondsToday,
                            topAppsSecondsToday = updatedChild.topAppsSecondsToday,
                            dailyHistoryMinutes = updatedChild.dailyHistoryMinutes,
                            lastUpdatedDate = updatedChild.lastUpdatedDate
                        )
                    }
                }
            }
            if (!isAdminHost) {
                withContext(Dispatchers.IO) {
                    lanSync.pushTimeIncrement(
                        code,
                        getSavedAdminHostIp(),
                        LanTimeIncrementRequest(childId, deltaSeconds, foregroundPackage)
                    )
                }
            }
            return
        }

        val docRef = db.collection("families").document(code)
            .collection("children").document(childId)

        if (current != null && current.lastUpdatedDate != today) {
            val newPerApp = if (foregroundPackage.isNotBlank() && current.perAppLimitsMinutes.containsKey(foregroundPackage)) {
                mapOf(foregroundPackage to deltaSeconds)
            } else emptyMap()
            val newTopApps = if (foregroundPackage.isNotBlank()) {
                mapOf(foregroundPackage to deltaSeconds)
            } else emptyMap()
            val history = current.dailyHistoryMinutes.toMutableMap().apply { put(today, (deltaSeconds / 60L).toInt()) }
            docRef.set(
                mapOf(
                    "usedSecondsToday" to deltaSeconds,
                    "bonusMinutesToday" to 0,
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
            if (foregroundPackage.isNotBlank()) {
                // Use FieldPath-safe map merge for package names containing dots
                val nextTop = (current?.effectiveTopAppsSecondsToday() ?: emptyMap()).toMutableMap()
                nextTop[foregroundPackage] = (nextTop[foregroundPackage] ?: 0L) + deltaSeconds
                updates["topAppsSecondsToday"] = nextTop

                if (current?.perAppLimitsMinutes?.containsKey(foregroundPackage) == true) {
                    val nextPerApp = current.effectivePerAppUsedSecondsToday().toMutableMap()
                    nextPerApp[foregroundPackage] = (nextPerApp[foregroundPackage] ?: 0L) + deltaSeconds
                    updates["perAppUsedSecondsToday"] = nextPerApp
                }
            }
            // Note: safePkgKey kept for reference; map merge handles dots cleanly
            val _ignore = safePkgKey
            docRef.set(updates, SetOptions.merge()).await()
        }
    }

    suspend fun claimMathReward(child: ChildProfile, solvedQuestion: String) {
        if (!child.canClaimMathRewardToday()) return
        val today = LocalDate.now().toString()
        val rewardMins = child.mathRewardMinutes.coerceIn(5, 30)
        val updated = child.copy(
            bonusMinutesToday = child.effectiveBonusMinutesToday() + rewardMins,
            mathRewardClaimedDate = today,
            forceLocked = false,
            lastUpdatedDate = today
        )
        saveChild(updated)
        logActivity(
            ActivityLog(
                childId = child.id,
                childName = child.name,
                deviceId = getOrCreateDeviceId(),
                deviceName = getSavedDeviceName(),
                eventType = ActivityEventType.MATH_REWARD_EARNED,
                message = "🎉 ${child.name} solved ($solvedQuestion) and earned +${rewardMins}m reward!"
            )
        )
    }

    suspend fun addBonusMinutes(child: ChildProfile, minutes: Int) {
        val updated = child.copy(
            bonusMinutesToday = child.effectiveBonusMinutesToday() + minutes,
            forceLocked = false,
            lastUpdatedDate = LocalDate.now().toString()
        )
        saveChild(updated)
        logActivity(
            ActivityLog(
                childId = child.id,
                childName = child.name,
                deviceId = getOrCreateDeviceId(),
                deviceName = "Parent Admin",
                eventType = ActivityEventType.BONUS_TIME_ADDED,
                message = "Added +$minutes min bonus time for ${child.name}"
            )
        )
    }

    suspend fun setChildForceLock(child: ChildProfile, locked: Boolean) {
        saveChild(child.copy(forceLocked = locked))
        if (!locked) {
            // Also clear remoteForceLock on devices belonging to this child so Unlock works instantly!
            _devices.value
                .filter { it.remoteForceLock && (it.assignedChildId == child.id || it.activeChildId == child.id || _children.value.size == 1) }
                .forEach { dev ->
                    updateDeviceStatus(dev.copy(remoteForceLock = false))
                }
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
                    iconHidden = existing.iconHidden,
                    faceRecognitionRequired = existing.faceRecognitionRequired,
                    assignedChildId = existing.assignedChildId,
                    assignedChildName = existing.assignedChildName
                )
            } else device
            val updated = _devices.value.filterNot { it.deviceId == toSave.deviceId } + toSave
            _devices.value = updated.sortedByDescending { it.lastSeenTimestamp }
            saveLocalDevices()
            val cloudUrl = activeCloudUrl()
            if (cloudUrl.isNotBlank()) {
                withContext(Dispatchers.IO) {
                    val res = if (isAdminHost) {
                        cloudRestSync.patchDeviceAdminFlags(
                            baseUrl = cloudUrl,
                            familyCode = code,
                            deviceId = toSave.deviceId,
                            remoteForceLock = toSave.remoteForceLock,
                            iconHidden = toSave.iconHidden,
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
            if (!isAdminHost) {
                withContext(Dispatchers.IO) {
                    val ok = lanSync.pushDeviceHeartbeat(code, getSavedAdminHostIp(), toSave)
                    if (ok) _lanConnected.value = true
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
            "currentForegroundApp" to device.currentForegroundApp,
            "activeRunningApps" to device.activeRunningApps,
            "batteryPercent" to device.batteryPercent,
            "cameraMonitoringActive" to device.cameraMonitoringActive,
            "faceRecognitionRequired" to device.faceRecognitionRequired,
            "assignedChildId" to device.assignedChildId,
            "assignedChildName" to device.assignedChildName,
            "iconHidden" to device.iconHidden,
            "installedApps" to device.installedApps.map {
                mapOf("packageName" to it.packageName, "appName" to it.appName)
            }
        )
        db.collection("families").document(code)
            .collection("devices").document(device.deviceId)
            .set(data, SetOptions.merge()).await()
    }

    suspend fun setDeviceRemoteForceLock(device: ManagedDevice, locked: Boolean) {
        updateDeviceStatus(device.copy(remoteForceLock = locked))
        if (!locked) {
            // Also clear forceLocked on the device's assigned/active child so Unlock works instantly!
            val linkedChild = _children.value.find {
                it.id == device.assignedChildId || it.id == device.activeChildId
            } ?: _children.value.firstOrNull()
            if (linkedChild != null && linkedChild.forceLocked) {
                saveChild(linkedChild.copy(forceLocked = false))
            }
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
            _devices.value = _devices.value.filterNot { it.deviceId == deviceId }
            saveLocalDevices()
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
        val existing = _devices.value.find { it.deviceId == incoming.deviceId }
        val merged = if (existing != null) {
            incoming.copy(
                remoteForceLock = existing.remoteForceLock,
                iconHidden = existing.iconHidden,
                faceRecognitionRequired = existing.faceRecognitionRequired,
                assignedChildId = existing.assignedChildId,
                assignedChildName = existing.assignedChildName
            )
        } else {
            incoming
        }
        val updated = _devices.value.filterNot { it.deviceId == merged.deviceId } + merged
        _devices.value = updated.sortedByDescending { it.lastSeenTimestamp }
        saveLocalDevices()
    }

    private fun applyLocalTimeIncrement(childId: String, deltaSeconds: Long, foregroundPackage: String) {
        val today = LocalDate.now().toString()
        val current = _children.value.find { it.id == childId } ?: return
        val baseUsed = if (current.lastUpdatedDate == today) current.usedSecondsToday else 0L
        val newUsedSeconds = baseUsed + deltaSeconds
        val newUsedMinutes = (newUsedSeconds / 60L).toInt()
        val baseBonus = if (current.lastUpdatedDate == today) current.bonusMinutesToday else 0
        val basePerApp = current.effectivePerAppUsedSecondsToday().toMutableMap()
        val baseTopApps = current.effectiveTopAppsSecondsToday().toMutableMap()
        if (foregroundPackage.isNotBlank()) {
            baseTopApps[foregroundPackage] = (baseTopApps[foregroundPackage] ?: 0L) + deltaSeconds
            if (current.perAppLimitsMinutes.containsKey(foregroundPackage)) {
                basePerApp[foregroundPackage] = (basePerApp[foregroundPackage] ?: 0L) + deltaSeconds
            }
        }
        val history = current.dailyHistoryMinutes.toMutableMap()
        history[today] = newUsedMinutes
        val trimmedHistory = history.entries.sortedByDescending { it.key }.take(14).associate { it.key to it.value }

        val updated = current.copy(
            usedSecondsToday = newUsedSeconds,
            bonusMinutesToday = baseBonus,
            perAppUsedSecondsToday = basePerApp,
            topAppsSecondsToday = baseTopApps,
            dailyHistoryMinutes = trimmedHistory,
            lastUpdatedDate = today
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

        val logsJson = prefs.getString(KEY_LOCAL_LOGS, null)
        if (logsJson != null) {
            val type = object : TypeToken<List<ActivityLog>>() {}.type
            _logs.value = runCatching<List<ActivityLog>> { gson.fromJson(logsJson, type) }
                .getOrDefault(emptyList())
        }
    }

    private fun saveLocalChildren() {
        prefs.edit().putString(KEY_LOCAL_CHILDREN, gson.toJson(_children.value)).apply()
    }

    private fun saveLocalDevices() {
        prefs.edit().putString(KEY_LOCAL_DEVICES, gson.toJson(_devices.value)).apply()
    }

    private fun saveLocalLogs() {
        prefs.edit().putString(KEY_LOCAL_LOGS, gson.toJson(_logs.value)).apply()
    }
}
