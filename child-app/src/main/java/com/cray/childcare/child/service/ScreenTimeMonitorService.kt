package com.cray.childcare.child.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.util.Log
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.cray.childcare.child.MainActivity
import com.cray.childcare.shared.data.FamilyRepository
import com.cray.childcare.shared.face.FaceRecognitionEngine
import com.cray.childcare.shared.model.ActivityEventType
import com.cray.childcare.shared.model.ActivityLog
import com.cray.childcare.shared.model.ChildProfile
import com.cray.childcare.shared.model.DeviceCommandType
import com.cray.childcare.shared.model.ForegroundAppResolver
import com.cray.childcare.shared.model.InstalledAppInfo
import com.cray.childcare.shared.model.LockPolicyHelper
import com.cray.childcare.shared.model.LockReason
import com.cray.childcare.shared.model.LockWallpaper
import com.cray.childcare.shared.model.ManagedDevice
import com.cray.childcare.shared.model.MathDifficulty
import com.cray.childcare.shared.model.MockingStyle
import com.cray.childcare.shared.model.ResolvedUsageState
import com.cray.childcare.shared.model.RewardMode
import com.cray.childcare.shared.model.SystemAppFilter
import com.cray.childcare.shared.model.UsageEventKind
import com.cray.childcare.shared.model.UsageEventRecord
import com.cray.childcare.shared.ui.VoiceAnnouncementPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

data class MonitorStatus(
    val running: Boolean = false,
    val lastDetectedChildName: String? = null,
    val lastConfidence: Float = 0f,
    val lastCheckTimestamp: Long = 0L,
    val isLocked: Boolean = false,
    val statusNote: String = "Idle"
)

/**
 * Foreground service that periodically checks the front camera when the screen is active,
 * recognizes enrolled children on-device, updates their shared screen-time pool in Firebase,
 * and triggers the animated Mocking Face lockdown overlay when time is up or remotely locked.
 */
class ScreenTimeMonitorService : LifecycleService() {

    companion object {
        private const val TAG = "ScreenTimeMonitor"
        private const val CHANNEL_ID = "cray_monitor_channel"
        private const val CALL_CHANNEL_ID = "cray_incoming_video_call"
        private const val NOTIFICATION_ID = 4201
        private const val VIDEO_CALL_NOTIFICATION_ID = 4205
        const val ACTION_TEST_LOCK = "com.cray.childcare.child.TEST_LOCK"
        const val ACTION_STOP_SERVICE = "com.cray.childcare.child.STOP_SERVICE"
        const val ACTION_RELOAD_CONFIG = "com.cray.childcare.child.RELOAD_CONFIG"
        const val ACTION_DOZE_HEARTBEAT = "com.cray.childcare.child.DOZE_HEARTBEAT"
        private const val DOZE_ALARM_REQ_CODE = 4209

        private val _status = MutableStateFlow(MonitorStatus())
        val status: StateFlow<MonitorStatus> = _status.asStateFlow()
    }

    private lateinit var repository: FamilyRepository
    private lateinit var faceEngine: FaceRecognitionEngine
    private lateinit var overlayManager: LockdownOverlayManager
    private val cameraExecutor = Executors.newSingleThreadExecutor()
    private var wifiLock: android.net.wifi.WifiManager.WifiLock? = null

    private var isScreenInteractive = true
    private var currentActiveChildId: String? = null
    private var lastLoggedDetectionTime: Long = 0L
    private var parentOverrideUntilMs: Long = 0L
    private var cachedInstalledApps: List<InstalledAppInfo> = emptyList()
    private var lastAppScanMs: Long = 0L
    private var detectedNewApps: MutableList<InstalledAppInfo> = mutableListOf()
    private var activeRingtoneJob: Job? = null
    private var cachedHomeLauncherPackages: Set<String> = emptySet()
    private var consecutiveCameraCoveredCount: Int = 0
    private var lastTamperAlertMs: Long = 0L
    private var lastAccessibilityAlertMs: Long = 0L
    private var lastAdminIconHidden: Boolean? = null
    private var lastAdminUninstallProtected: Boolean? = null
    private var lastRemoteDeviceLocked: Boolean = false
    private var lastChildForceLocked: Boolean = false
    private var lastLockChild: ChildProfile? = null
    private var lastLockReason: LockReason = LockReason.REMOTE_LOCK
    private var continuousUseSeconds: Long = 0L
    private var continuousUseChildId: String? = null
    private var lastScreenOffMs: Long = 0L
    private var lastBreakTickMs: Long = 0L
    private var lastUsageTickMs: Long = 0L
    private var lastFaceCameraCheckMs: Long = 0L
    private var breakEndsAtMs: Long = 0L
    private var lastPlayedVoiceId: String = ""
    private var lastExecutedCommandId: String = ""
    private var hasInitializedCommandId: Boolean = false
    @Volatile
    private var instantLockDecision: Boolean? = null
    @Volatile
    private var instantLockDecisionUntilMs: Long = 0L
    private val serviceStartTimeMs: Long = System.currentTimeMillis()
    private val shownWarningsToday = mutableSetOf<String>()

    private fun loadBreakState() {
        val prefs = getSharedPreferences("cray_child_app_monitor", Context.MODE_PRIVATE)
        continuousUseSeconds = prefs.getLong("break_continuous_use_sec", 0L).coerceAtLeast(0L)
        continuousUseChildId = prefs.getString("break_continuous_child_id", null)
        lastScreenOffMs = prefs.getLong("break_last_screen_off_ms", 0L).coerceAtLeast(0L)
        lastBreakTickMs = prefs.getLong("break_last_tick_ms", 0L).coerceAtLeast(0L)
        breakEndsAtMs = prefs.getLong("break_ends_at_ms", 0L).coerceAtLeast(0L)
    }

    private fun saveBreakState() {
        getSharedPreferences("cray_child_app_monitor", Context.MODE_PRIVATE).edit()
            .putLong("break_continuous_use_sec", continuousUseSeconds)
            .putString("break_continuous_child_id", continuousUseChildId)
            .putLong("break_last_screen_off_ms", lastScreenOffMs)
            .putLong("break_last_tick_ms", lastBreakTickMs)
            .putLong("break_ends_at_ms", breakEndsAtMs)
            .apply()
    }

    private fun clearActiveShortBreak() {
        breakEndsAtMs = 0L
        if (lastLockReason == LockReason.SHORT_BREAK) {
            lastLockReason = LockReason.NONE
        }
        saveBreakState()
    }

    private fun resolveLockMessage(
        child: ChildProfile?,
        reason: LockReason,
        extraNote: String? = null
    ): String = LockPolicyHelper.resolveLockMessage(child, reason, extraNote)

    private fun isLocalEnforcedLockActive(child: ChildProfile?, nowMs: Long = System.currentTimeMillis()): Boolean =
        LockPolicyHelper.isLocalEnforcedLockActive(lastLockReason, child, breakEndsAtMs, nowMs)

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    isScreenInteractive = false
                    lastScreenOffMs = System.currentTimeMillis()
                    lastUsageTickMs = 0L
                    saveBreakState()
                    // Schedule a Doze-safe heartbeat so tablet stays Online in CRayAdmin while screen-off!
                    scheduleDozeHeartbeatAlarm(55_000L)
                }
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> {
                    isScreenInteractive = true
                    lastUsageTickMs = System.currentTimeMillis()
                    cancelDozeHeartbeatAlarm()
                    // If tablet rested longer than the break duration, reset continuous timer naturally!
                    if (lastScreenOffMs > 0L) {
                        val active = repository.children.value.find { it.id == currentActiveChildId }
                            ?: repository.children.value.firstOrNull()
                        val restNeededMs = (active?.effectiveBreakDurationMinutes() ?: 10) * 60_000L
                        if (System.currentTimeMillis() - lastScreenOffMs >= restNeededMs) {
                            continuousUseSeconds = 0L
                        }
                        lastScreenOffMs = 0L
                        saveBreakState()
                    }
                    if (overlayManager.isShowing) {
                        lifecycleScope.launch { checkAutoUnlockIfLockExpired() }
                    }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        repository = FamilyRepository(applicationContext)
        faceEngine = FaceRecognitionEngine(applicationContext)
        overlayManager = LockdownOverlayManager(applicationContext)

        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        isScreenInteractive = pm.isInteractive
        loadBreakState()
        val guardPrefs = getSharedPreferences("cray_child_app_monitor", Context.MODE_PRIVATE)
        val savedUninstallProtected = guardPrefs.getBoolean("uninstall_protected", true)
        ChildLockAccessibilityService.uninstallProtected = savedUninstallProtected
        if (savedUninstallProtected) {
            DeviceOwnerProtectionHelper.applyProtectionState(applicationContext, true)
        }

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        registerReceiver(screenReceiver, filter)

        createNotificationChannel()
        startForegroundCompat(buildNotification("Monitoring screen time..."))
        acquireWifiLock()

        val familyCode = repository.getSavedFamilyCode()
        if (familyCode.isNotBlank()) {
            repository.startListening(familyCode)
        }

        _status.value = MonitorStatus(running = true, statusNote = "Active")
        cachedInstalledApps = scanInstalledLauncherApps()
        cachedHomeLauncherPackages = queryHomeLauncherPackages()
        ChildLockAccessibilityService.onProhibitedAppDetected = { blockedPkg ->
            if (System.currentTimeMillis() > parentOverrideUntilMs && !overlayManager.isShowing) {
                lifecycleScope.launch {
                    val activeChild = repository.children.value.find { it.id == currentActiveChildId }
                    val appLabel = cachedInstalledApps.find { it.packageName == blockedPkg }?.appName
                        ?: blockedPkg.substringAfterLast('.')
                    triggerLockdown(
                        child = activeChild,
                        reason = LockReason.PROHIBITED_APP,
                        extraNote = "Nice try! '$appLabel' is blocked by your parent!"
                    )
                }
            }
        }
        ChildLockAccessibilityService.onNonWhitelistedAppWhileLocked = { _ ->
            if (!overlayManager.isShowing && !com.cray.childcare.shared.ui.VideoCallActivity.isCallActive && System.currentTimeMillis() > parentOverrideUntilMs) {
                if (lastLockReason == LockReason.SHORT_BREAK && System.currentTimeMillis() >= breakEndsAtMs) {
                    ChildLockAccessibilityService.isDeviceLocked = false
                    clearActiveShortBreak()
                    _status.value = _status.value.copy(isLocked = false, statusNote = "Break finished — unlocked!")
                } else {
                    lifecycleScope.launch {
                        val activeChild = lastLockChild
                            ?: repository.children.value.find { it.id == currentActiveChildId }
                            ?: repository.children.value.firstOrNull()
                        triggerLockdown(child = activeChild, reason = lastLockReason)
                    }
                }
            }
        }
        ChildLockAccessibilityService.onForegroundAppChanged = { _ ->
            // Immediately push updated foreground app to CRayAdmin when child switches apps!
            lifecycleScope.launch { sendDeviceHeartbeat() }
        }
        ChildLockAccessibilityService.onTamperAttemptDetected = { reason ->
            lifecycleScope.launch {
                val activeChild = repository.children.value.find { it.id == currentActiveChildId }
                repository.logActivity(
                    ActivityLog(
                        childId = activeChild?.id,
                        childName = activeChild?.name,
                        deviceId = repository.getOrCreateDeviceId(),
                        deviceName = repository.getSavedDeviceName(),
                        eventType = ActivityEventType.PERMISSION_TAMPER,
                        message = "$reason on ${repository.getSavedDeviceName()}"
                    )
                )
            }
        }
        observeRemoteChanges()
        startMonitoringLoop()
        if (!isScreenInteractive) {
            scheduleDozeHeartbeatAlarm(55_000L)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            ACTION_DOZE_HEARTBEAT -> {
                // Brief partial wake lock (released in finally as soon as heartbeat finishes)
                // so Wi-Fi/Cloud REST sync can complete reliably while screen is locked/off!
                val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
                val wl = try {
                    pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "CRayChildCare:DozeHeartbeat")?.apply {
                        acquire(12_000L)
                    }
                } catch (_: Exception) { null }
                lifecycleScope.launch {
                    try {
                        sendDeviceHeartbeat()
                        if (overlayManager.isShowing) {
                            checkAutoUnlockIfLockExpired()
                        }
                    } finally {
                        try {
                            if (wl?.isHeld == true) wl.release()
                        } catch (_: Exception) {}
                        if (!isDeviceScreenCurrentlyOn()) {
                            scheduleDozeHeartbeatAlarm(55_000L)
                        }
                    }
                }
            }
            ACTION_RELOAD_CONFIG -> {
                val familyCode = repository.getSavedFamilyCode()
                if (familyCode.isNotBlank()) {
                    repository.startListening(familyCode)
                    lifecycleScope.launch { sendDeviceHeartbeat() }
                }
            }
            ACTION_STOP_SERVICE -> {
                ChildLockAccessibilityService.onProhibitedAppDetected = null
        ChildLockAccessibilityService.onNonWhitelistedAppWhileLocked = null
        ChildLockAccessibilityService.onForegroundAppChanged = null
        ChildLockAccessibilityService.blockedPackages = emptySet()
        overlayManager.dismiss()
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TEST_LOCK -> {
                val sampleChild = repository.children.value.firstOrNull()
                val pin = repository.settings.value.parentPin
                lifecycleScope.launch(Dispatchers.Main) {
                    overlayManager.show(
                        childName = sampleChild?.name ?: "Kiddo",
                        reasonTitle = "Preview Lock Screen",
                        message = sampleChild?.mockingMessage ?: "Haha! Time's up! Go play outside!",
                        style = sampleChild?.mockingStyle ?: MockingStyle.TONGUE_OUT,
                        wallpaper = sampleChild?.lockWallpaper ?: LockWallpaper.PINK_CHICKS,
                        playSound = sampleChild?.soundEnabled ?: true,
                        expectedPin = pin,
                        isTestPreview = true,
                        mathRewardMinutes = sampleChild?.mathRewardMinutes ?: 10,
                        mathDifficulty = sampleChild?.mathDifficulty ?: MathDifficulty.MEDIUM,
                        showMathQuizOption = true,
                        reviewSheet = sampleChild?.reviewSheet,
                        onMathRewardSolved = {
                            _status.value = _status.value.copy(isLocked = false)
                        },
                        onParentUnlocked = {
                            _status.value = _status.value.copy(isLocked = false)
                        }
                    )
                    _status.value = _status.value.copy(isLocked = true)
                }
            }
        }
        return START_STICKY
    }

    private fun observeRemoteChanges() {
        val deviceId = repository.getOrCreateDeviceId()

        // ULTRA-FAST PATH (~10ms!): Direct UDP action from CRayAdmin (no HTTP/JSON wait!)
        lifecycleScope.launch {
            repository.instantAction.collect { ev ->
                val action = ev.action
                val targetId = ev.targetId
                val me = repository.devices.value.find { it.deviceId == deviceId }
                val targetChild = repository.children.value.find { it.id == currentActiveChildId }
                    ?: repository.children.value.find { it.id == me?.assignedChildId }
                    ?: repository.children.value.firstOrNull()

                when (action) {
                    "LOCK_DEV" -> if (targetId == "ALL" || targetId == deviceId) {
                        instantLockDecision = true
                        instantLockDecisionUntilMs = System.currentTimeMillis() + 4_500L
                        parentOverrideUntilMs = 0L
                        lastRemoteDeviceLocked = true
                        repository.applyInstantLockStateLocally(deviceId, null, true)
                        if (!overlayManager.isShowing) {
                            triggerLockdown(child = targetChild, reason = LockReason.REMOTE_LOCK)
                        } else {
                            repository.sendInstantLockAck(true)
                        }
                        sendDeviceHeartbeat()
                    }
                    "UNLOCK_DEV" -> if (targetId == "ALL" || targetId == deviceId) {
                        instantLockDecision = false
                        instantLockDecisionUntilMs = System.currentTimeMillis() + 4_500L
                        parentOverrideUntilMs = System.currentTimeMillis() + 15 * 60_000L
                        lastRemoteDeviceLocked = false
                        lastChildForceLocked = false
                        clearActiveShortBreak()
                        repository.applyInstantLockStateLocally(deviceId, targetChild?.id, false)
                        withContext(Dispatchers.Main) { overlayManager.dismiss() }
                        repository.sendInstantLockAck(false)
                        _status.value = _status.value.copy(isLocked = false, statusNote = "Unlocked instantly by Parent")
                        sendDeviceHeartbeat()
                    }
                    "LOCK_CHILD" -> if (targetId == "ALL" || targetChild == null || targetChild.id == targetId) {
                        instantLockDecision = true
                        instantLockDecisionUntilMs = System.currentTimeMillis() + 4_500L
                        parentOverrideUntilMs = 0L
                        lastChildForceLocked = true
                        repository.applyInstantLockStateLocally(deviceId, targetChild?.id, true)
                        if (!overlayManager.isShowing) {
                            triggerLockdown(child = targetChild, reason = LockReason.REMOTE_LOCK)
                        } else {
                            repository.sendInstantLockAck(true)
                        }
                        sendDeviceHeartbeat()
                    }
                    "UNLOCK_CHILD" -> if (targetId == "ALL" || targetChild == null || targetChild.id == targetId) {
                        instantLockDecision = false
                        instantLockDecisionUntilMs = System.currentTimeMillis() + 4_500L
                        parentOverrideUntilMs = System.currentTimeMillis() + 5 * 60_000L
                        lastChildForceLocked = false
                        lastRemoteDeviceLocked = false
                        clearActiveShortBreak()
                        repository.applyInstantLockStateLocally(deviceId, targetChild?.id, false)
                        withContext(Dispatchers.Main) { overlayManager.dismiss() }
                        repository.sendInstantLockAck(false)
                        _status.value = _status.value.copy(isLocked = false, statusNote = "Unlocked instantly by Parent")
                        sendDeviceHeartbeat()
                    }
                    "STOP_CURRENT_APP" -> if (targetId == "ALL" || targetId == deviceId) {
                        if (ev.commandId != lastExecutedCommandId) {
                            lastExecutedCommandId = ev.commandId
                            hasInitializedCommandId = true
                            executeRemoteDeviceCommand(DeviceCommandType.STOP_CURRENT_APP, "", targetChild)
                        }
                    }
                    "VOLUME_UP" -> if (targetId == "ALL" || targetId == deviceId) {
                        if (ev.commandId != lastExecutedCommandId) {
                            lastExecutedCommandId = ev.commandId
                            hasInitializedCommandId = true
                            executeRemoteDeviceCommand(DeviceCommandType.VOLUME_UP, "", targetChild)
                        }
                    }
                    "VOLUME_DOWN" -> if (targetId == "ALL" || targetId == deviceId) {
                        if (ev.commandId != lastExecutedCommandId) {
                            lastExecutedCommandId = ev.commandId
                            hasInitializedCommandId = true
                            executeRemoteDeviceCommand(DeviceCommandType.VOLUME_DOWN, "", targetChild)
                        }
                    }
                    "VOLUME_MUTE" -> if (targetId == "ALL" || targetId == deviceId) {
                        if (ev.commandId != lastExecutedCommandId) {
                            lastExecutedCommandId = ev.commandId
                            hasInitializedCommandId = true
                            executeRemoteDeviceCommand(DeviceCommandType.VOLUME_MUTE, "", targetChild)
                        }
                    }
                    "SHOW_MESSAGE" -> if (targetId == "ALL" || targetId == deviceId) {
                        if (ev.commandId != lastExecutedCommandId && ev.payload.isNotBlank()) {
                            lastExecutedCommandId = ev.commandId
                            hasInitializedCommandId = true
                            executeRemoteDeviceCommand(DeviceCommandType.SHOW_MESSAGE, ev.payload, targetChild)
                        }
                    }
                }
            }
        }

        // React immediately when parent locks/unlocks or hides/shows icon on this device remotely
        lifecycleScope.launch {
            repository.devices.collect { devices ->
                val me = devices.find { it.deviceId == deviceId } ?: return@collect
                // Also keep local faceRecognitionRequired synced if Admin changes it remotely
                repository.saveLocalFaceRecognitionRequired(me.faceRecognitionRequired)
                // Only apply Admin's iconHidden flag when Admin explicitly changes it,
                // so tapping "Start Daemon & Hide App Icon" locally isn't reverted to false!
                if (lastAdminIconHidden != null && lastAdminIconHidden != me.iconHidden) {
                    LauncherIconHelper.setIconHidden(applicationContext, me.iconHidden)
                }
                lastAdminIconHidden = me.iconHidden

                // Sync Uninstall Protection flag from CRayAdmin (works on every device!)
                if (lastAdminUninstallProtected != me.uninstallProtected) {
                    val prevProtected = lastAdminUninstallProtected
                    lastAdminUninstallProtected = me.uninstallProtected
                    ChildLockAccessibilityService.uninstallProtected = me.uninstallProtected
                    getSharedPreferences("cray_child_app_monitor", Context.MODE_PRIVATE)
                        .edit()
                        .putBoolean("uninstall_protected", me.uninstallProtected)
                        .apply()
                    try {
                        val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as? android.app.admin.DevicePolicyManager
                        val adminComp = android.content.ComponentName(applicationContext, ChildDeviceAdminReceiver::class.java)
                        val handledByDeviceOwner = DeviceOwnerProtectionHelper.applyProtectionState(
                            applicationContext,
                            me.uninstallProtected
                        )
                        if (!handledByDeviceOwner && me.uninstallProtected && prevProtected == false && dpm?.isAdminActive(adminComp) == false) {
                            // Parent re-enabled Protection: prompt OS-level Device Admin activation on child device!
                            val adminIntent = Intent(android.app.admin.DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                                putExtra(android.app.admin.DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComp)
                                putExtra(
                                    android.app.admin.DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                                    "Prevents children from uninstalling System Guard without parent permission."
                                )
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            startActivity(adminIntent)
                        }
                    } catch (_: Exception) {
                    }
                }

                val targetChild = repository.children.value.find { it.id == currentActiveChildId }
                    ?: repository.children.value.find { it.id == me.assignedChildId }
                    ?: repository.children.value.firstOrNull()

                // Execute remote parent commands (Stop Current App / Volume Up / Down / Mute / Message)
                // Deduplicated purely by command ID (immune to clock differences between Admin & Child!)
                val cmd = me.latestCommand
                if (!hasInitializedCommandId) {
                    hasInitializedCommandId = true
                    if (cmd != null && cmd.timestamp < serviceStartTimeMs - 120_000L) {
                        lastExecutedCommandId = cmd.id
                    }
                }
                if (cmd != null &&
                    cmd.type != DeviceCommandType.NONE &&
                    cmd.id != lastExecutedCommandId
                ) {
                    lastExecutedCommandId = cmd.id
                    executeRemoteDeviceCommand(cmd.type, cmd.message, targetChild)
                }

                val nowMs = System.currentTimeMillis()
                val guardActive = nowMs < instantLockDecisionUntilMs
                val guardWantLocked = if (guardActive) instantLockDecision else null

                // Ignore stale in-flight /sync snapshots that contradict a fresh instant UDP Lock/Unlock!
                // (Do NOT clear instantLockDecision early from our own local patch — let the 4.5s guard
                // protect against any in-flight /sync or peer Admin response; a new Lock/Unlock tap
                // immediately overwrites instantLockDecision.)
                val effectiveRemoteLock = me.effectiveRemoteForceLock(targetChild)

                if (guardWantLocked == true && !effectiveRemoteLock) {
                    return@collect
                }
                if (guardWantLocked == false && effectiveRemoteLock) {
                    return@collect
                }

                val unlockedByAdmin = lastRemoteDeviceLocked && !effectiveRemoteLock
                lastRemoteDeviceLocked = effectiveRemoteLock

                if (effectiveRemoteLock) {
                    // Explicit parent remote lock ALWAYS overrides any previous unlock grace window!
                    parentOverrideUntilMs = 0L
                    if (!overlayManager.isShowing) {
                        triggerLockdown(
                            child = targetChild,
                            reason = LockReason.REMOTE_LOCK
                        )
                    } else if (targetChild != null) {
                        overlayManager.updateMessage(resolveLockMessage(targetChild, lastLockReason))
                    }
                } else if (unlockedByAdmin || (!effectiveRemoteLock && overlayManager.isShowing && !isLocalEnforcedLockActive(targetChild, nowMs) && (targetChild == null || !targetChild.shouldLockNow()))) {
                    // Instant remote unlock from CRayAdmin — no PIN needed!
                    if (unlockedByAdmin) {
                        parentOverrideUntilMs = System.currentTimeMillis() + 5 * 60_000L
                        clearActiveShortBreak()
                    }
                    withContext(Dispatchers.Main) { overlayManager.dismiss() }
                    repository.sendInstantLockAck(false)
                    _status.value = _status.value.copy(isLocked = false, statusNote = "Unlocked remotely by Parent")
                    sendDeviceHeartbeat()
                }
            }
        }

        // React immediately when parent grants +Extend, updates blocked apps, sends Lock Text, or locks/unlocks child
        lifecycleScope.launch {
            repository.children.collect { children ->
                updateBlockedPackagesGuard(children)
                val myDevice = repository.devices.value.find { it.deviceId == deviceId }
                val active = children.find { it.id == currentActiveChildId }
                    ?: children.find { it.id == myDevice?.assignedChildId }
                    ?: children.firstOrNull()
                    ?: return@collect

                val activeForceLocked = active.effectiveForceLocked()
                val deviceForceLocked = myDevice?.effectiveRemoteForceLock(active) == true
                val unlockedChildByAdmin = lastChildForceLocked && !activeForceLocked
                lastChildForceLocked = activeForceLocked

                // Play any new incoming Real Voice Call / Spoken Message targeting THIS device (or all devices)
                val voice = active.latestVoiceAnnouncement
                if (voice != null &&
                    voice.id.isNotBlank() &&
                    voice.id != lastPlayedVoiceId &&
                    voice.timestamp >= serviceStartTimeMs - 30_000L &&
                    (voice.targetDeviceId.isBlank() || voice.targetDeviceId == deviceId)
                ) {
                    lastPlayedVoiceId = voice.id
                    val replyChildId = active.id
                    val replyChildName = active.name
                    withContext(Dispatchers.Main) {
                        overlayManager.showVoiceCallBanner(
                            senderName = voice.senderName.ifBlank { "Mom / Dad" },
                            caption = voice.textMessage.ifBlank { "🔊 Playing voice message..." },
                            onSendVoiceReply = { audioBase64 ->
                                lifecycleScope.launch {
                                    repository.sendChildVoiceReply(
                                        childId = replyChildId,
                                        childName = replyChildName,
                                        audioPcmGzipBase64 = audioBase64
                                    )
                                }
                            }
                        )
                    }
                    if (voice.audioPcmGzipBase64.isNotBlank()) {
                        VoiceAnnouncementPlayer.playRealVoice(
                            applicationContext,
                            voice.audioPcmGzipBase64,
                            voice.sampleRate
                        )
                    } else if (voice.textMessage.isNotBlank()) {
                        VoiceAnnouncementPlayer.speakText(applicationContext, voice.textMessage)
                    }
                }

                val nowChildMs = System.currentTimeMillis()
                val childGuardWantLocked = if (nowChildMs < instantLockDecisionUntilMs) instantLockDecision else null

                if (childGuardWantLocked == true && !activeForceLocked && !deviceForceLocked) {
                    // Stale snapshot right after instant UDP LOCK — never dismiss!
                    return@collect
                }
                if (childGuardWantLocked == false && activeForceLocked) {
                    // Stale snapshot right after instant UDP UNLOCK — never re-lock!
                    return@collect
                }

                if (unlockedChildByAdmin && overlayManager.isShowing) {
                    parentOverrideUntilMs = System.currentTimeMillis() + 5 * 60_000L
                    clearActiveShortBreak()
                    withContext(Dispatchers.Main) { overlayManager.dismiss() }
                    repository.sendInstantLockAck(false)
                    _status.value = _status.value.copy(isLocked = false, statusNote = "Unlocked remotely by Parent")
                } else if (activeForceLocked) {
                    // Explicit parent Lock button ALWAYS locks immediately (never blocked by prior unlock grace window!)
                    parentOverrideUntilMs = 0L
                    if (!overlayManager.isShowing) {
                        triggerLockdown(active, LockReason.REMOTE_LOCK)
                    } else {
                        overlayManager.updateMessage(resolveLockMessage(active, lastLockReason))
                    }
                } else if (active.shouldLockNow() && System.currentTimeMillis() > parentOverrideUntilMs) {
                    if (!overlayManager.isShowing) {
                        triggerLockdown(active, active.currentLockReason())
                    } else {
                        overlayManager.updateMessage(resolveLockMessage(active, lastLockReason))
                    }
                } else if (!active.shouldLockNow() && overlayManager.isShowing) {
                    if (!deviceForceLocked && childGuardWantLocked != true && !isLocalEnforcedLockActive(active, nowChildMs)) {
                        if (lastLockReason == LockReason.SHORT_BREAK) {
                            clearActiveShortBreak()
                        }
                        withContext(Dispatchers.Main) { overlayManager.dismiss() }
                        repository.sendInstantLockAck(false)
                        _status.value = _status.value.copy(isLocked = false)
                    }
                }
            }
        }
    }

    private fun isDeviceScreenCurrentlyOn(): Boolean {
        return try {
            val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager
            pm?.isInteractive ?: isScreenInteractive
        } catch (_: Exception) {
            isScreenInteractive
        }
    }

    /**
     * Computes exact screen-on seconds between [fromMs] and [toMs] even if Honor/Xiaomi
     * battery saver throttled the background coroutine for several minutes while YouTube/games played!
     */
    private fun computeExactInteractiveSeconds(fromMs: Long, toMs: Long): Int {
        val rawSec = ((toMs - fromMs) / 1000L).coerceIn(1L, 3600L)
        if (rawSec <= 15L) return rawSec.toInt()
        return try {
            val usm = getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return rawSec.toInt()
            val events = usm.queryEvents(fromMs, toMs)
            val ev = UsageEvents.Event()
            var interactive = true
            var segStart = fromMs
            var activeMs = 0L
            while (events.hasNextEvent()) {
                events.getNextEvent(ev)
                when (ev.eventType) {
                    UsageEvents.Event.SCREEN_NON_INTERACTIVE -> {
                        if (interactive) {
                            activeMs += (ev.timeStamp - segStart).coerceAtLeast(0L)
                            interactive = false
                        }
                    }
                    UsageEvents.Event.SCREEN_INTERACTIVE -> {
                        if (!interactive) {
                            segStart = ev.timeStamp
                            interactive = true
                        }
                    }
                }
            }
            if (interactive) {
                activeMs += (toMs - segStart).coerceAtLeast(0L)
            }
            (activeMs / 1000L).coerceIn(1L, rawSec).toInt()
        } catch (_: Exception) {
            rawSec.toInt()
        }
    }

    private fun startMonitoringLoop() {
        lifecycleScope.launch {
            while (isActive) {
                val now = System.currentTimeMillis()
                val screenOn = isDeviceScreenCurrentlyOn()
                isScreenInteractive = screenOn
                val faceIntervalMs = repository.settings.value.checkIntervalSeconds.coerceIn(5, 120) * 1000L
                val tickSec = if (lastUsageTickMs > 0L) {
                    computeExactInteractiveSeconds(lastUsageTickMs, now)
                } else {
                    5
                }
                try {
                    if (overlayManager.isShowing) {
                        lastUsageTickMs = 0L
                        // Re-check clock every tick so bedtime (e.g., 21:00 -> 07:00) and
                        // midnight daily-limit resets automatically unlock without manual action!
                        checkAutoUnlockIfLockExpired()
                    } else if (com.cray.childcare.shared.ui.VideoCallActivity.isCallActive) {
                        lastUsageTickMs = 0L
                    } else if (screenOn) {
                        // Re-enforce any persisted active Healthy Short Break even on Home screen or after restart
                        val breakChild = repository.children.value.find { it.id == currentActiveChildId }
                            ?: repository.children.value.find { it.id == continuousUseChildId }
                            ?: repository.children.value.firstOrNull()
                        if (breakEndsAtMs > now && breakChild?.breakEnabled == true && now > parentOverrideUntilMs) {
                            lastUsageTickMs = 0L
                            triggerLockdown(
                                child = breakChild,
                                reason = LockReason.SHORT_BREAK,
                                extraNote = breakChild.breakMessage.ifBlank {
                                    "Break time! Drink a glass of water & exercise 5 min before continuing! 💧🤸"
                                },
                                countdownUntilMs = breakEndsAtMs
                            )
                        } else {
                            lastUsageTickMs = now
                            runSingleFaceCheck(tickSec, faceIntervalMs)
                        }
                    } else {
                        lastUsageTickMs = 0L
                    }
                    sendDeviceHeartbeat()
                } catch (e: Exception) {
                    Log.e(TAG, "Monitoring tick error", e)
                }
                // 5-second real-time tick for live usage updates & instant running-apps reporting!
                delay(5000L)
            }
        }
    }

    private suspend fun checkAutoUnlockIfLockExpired() {
        if (!overlayManager.isShowing) return

        // 1. Healthy Short Break auto-unlock when countdown ends
        if (lastLockReason == LockReason.SHORT_BREAK) {
            if (System.currentTimeMillis() >= breakEndsAtMs) {
                clearActiveShortBreak()
                withContext(Dispatchers.Main) { overlayManager.dismiss() }
                repository.sendInstantLockAck(false)
                _status.value = _status.value.copy(isLocked = false, statusNote = "Break finished — unlocked!")
                sendDeviceHeartbeat()
                repository.logActivity(
                    ActivityLog(
                        childId = lastLockChild?.id,
                        childName = lastLockChild?.name,
                        deviceId = repository.getOrCreateDeviceId(),
                        deviceName = repository.getSavedDeviceName(),
                        eventType = ActivityEventType.SHORT_BREAK_ENDED,
                        message = "Short break finished on ${repository.getSavedDeviceName()} — auto-unlocked!"
                    )
                )
            }
            return
        }

        // 2. Auto-unlock schedule/time locks, Family Time, AND any earlier parent remote lock once tomorrow's bedtime finishes!
        if (lastLockReason != LockReason.BEDTIME &&
            lastLockReason != LockReason.TIME_UP &&
            lastLockReason != LockReason.REMOTE_LOCK &&
            lastLockReason != LockReason.FAMILY_TIME
        ) return

        val deviceId = repository.getOrCreateDeviceId()
        val myDevice = repository.devices.value.find { it.deviceId == deviceId }
        val active = repository.children.value.find { it.id == currentActiveChildId }
            ?: repository.children.value.find { it.id == myDevice?.assignedChildId }
            ?: lastLockChild
            ?: repository.children.value.firstOrNull()

        // Keep locked if a manual parent lock is still active (i.e. placed AFTER today's bedtime ended, or bedtime is off)
        if (myDevice?.effectiveRemoteForceLock(active) == true) return
        if (active?.effectiveForceLocked() == true) return

        if (active == null || !active.shouldLockNow()) {
            val wasParentLock = lastLockReason == LockReason.REMOTE_LOCK
            if (wasParentLock) {
                repository.applyInstantLockStateLocally(deviceId, active?.id, false)
            }
            withContext(Dispatchers.Main) { overlayManager.dismiss() }
            repository.sendInstantLockAck(false)
            _status.value = _status.value.copy(
                isLocked = false,
                statusNote = if (wasParentLock) "Auto-unlocked (bedtime finished)" else "Auto-unlocked (schedule/time reset)"
            )
            sendDeviceHeartbeat()
            repository.logActivity(
                ActivityLog(
                    childId = active?.id,
                    childName = active?.name,
                    deviceId = deviceId,
                    deviceName = repository.getSavedDeviceName(),
                    eventType = ActivityEventType.UNLOCKED_REMOTE,
                    message = if (wasParentLock) {
                        "Auto-unlocked ${repository.getSavedDeviceName()} after bedtime ended"
                    } else {
                        "Auto-unlocked ${repository.getSavedDeviceName()} (bedtime ended / new day)"
                    }
                )
            )
        }
    }

    private suspend fun runSingleFaceCheck(intervalSec: Int, faceIntervalMs: Long = 15_000L) {
        val deviceId = repository.getOrCreateDeviceId()
        val myDevice = repository.devices.value.find { it.deviceId == deviceId }
        val requireFaceRecog = myDevice?.faceRecognitionRequired ?: repository.getLocalFaceRecognitionRequired()
        val now = System.currentTimeMillis()

        // Anti-tamper check: Accessibility guard disabled alert
        if (!ChildLockAccessibilityService.isRunning && now - lastAccessibilityAlertMs > 15 * 60_000L) {
            lastAccessibilityAlertMs = now
            repository.logActivity(
                ActivityLog(
                    deviceId = deviceId,
                    deviceName = repository.getSavedDeviceName(),
                    eventType = ActivityEventType.PERMISSION_TAMPER,
                    message = "Accessibility Guard is OFF on ${repository.getSavedDeviceName()}"
                )
            )
        }

        // DEDICATED CHILD TABLET MODE (Face Recognition OFF — zero camera usage, saves battery!)
        if (!requireFaceRecog) {
            val allChildren = repository.children.value
            val assignedChild = allChildren.find { it.id == myDevice?.assignedChildId }
                ?: allChildren.firstOrNull()
            if (assignedChild == null) {
                _status.value = _status.value.copy(
                    lastCheckTimestamp = now,
                    statusNote = "Dedicated tablet mode — add a child in CRayAdmin"
                )
                return
            }
            handleActiveChildTick(
                matchedChild = assignedChild,
                intervalSec = intervalSec,
                now = now,
                confidence = 1.0f,
                note = "Dedicated tablet: ${assignedChild.name} (Face ID off)"
            )
            return
        }

        // SHARED PHONE MODE (Face Recognition ON — checks front camera to tell child vs adult)
        val profiles = repository.children.value.filter { it.faceEmbeddings.isNotEmpty() }
        if (profiles.isEmpty()) {
            _status.value = _status.value.copy(statusNote = "Waiting for enrolled child faces in CRayAdmin")
            return
        }

        val hasCamera = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasCamera) {
            _status.value = _status.value.copy(statusNote = "Camera permission needed (or disable Face ID in Admin)")
            return
        }

        // Between camera checks, keep counting real-time seconds for the currently recognized child!
        if (now - lastFaceCameraCheckMs < faceIntervalMs) {
            val activeChild = repository.children.value.find { it.id == currentActiveChildId }
            if (activeChild != null) {
                handleActiveChildTick(
                    matchedChild = activeChild,
                    intervalSec = intervalSec,
                    now = now,
                    confidence = _status.value.lastConfidence,
                    note = "Active: ${activeChild.name}"
                )
            }
            return
        }
        lastFaceCameraCheckMs = now

        val frame = captureSingleFrontCameraFrame() ?: return
        val threshold = repository.settings.value.faceMatchThreshold
        val match = withContext(Dispatchers.Default) {
            faceEngine.recognize(frame, profiles, threshold)
        }
        frame.recycle()

        // Anti-tamper check: Front camera covered (3 consecutive dark/uniform frames)
        if (match.isCameraCovered) {
            consecutiveCameraCoveredCount++
            _status.value = _status.value.copy(
                lastCheckTimestamp = now,
                statusNote = "Camera covered! ($consecutiveCameraCoveredCount/3)"
            )
            if (consecutiveCameraCoveredCount >= 3) {
                consecutiveCameraCoveredCount = 0
                val activeChild = repository.children.value.find { it.id == currentActiveChildId }
                if (now - lastTamperAlertMs > 60_000L) {
                    lastTamperAlertMs = now
                    repository.logActivity(
                        ActivityLog(
                            childId = activeChild?.id,
                            childName = activeChild?.name,
                            deviceId = deviceId,
                            deviceName = repository.getSavedDeviceName(),
                            eventType = ActivityEventType.CAMERA_COVERED_TAMPER,
                            message = "Camera covered/blocked on ${repository.getSavedDeviceName()}!"
                        )
                    )
                }
                if ((activeChild?.cameraCoverLockEnabled ?: true) && now > parentOverrideUntilMs) {
                    triggerLockdown(
                        child = activeChild,
                        reason = LockReason.CAMERA_TAMPER,
                        extraNote = "Hey! Don't cover the camera! Move your hand away!"
                    )
                }
            }
            return
        } else {
            consecutiveCameraCoveredCount = 0
        }

        val matchedChild = match.matchedChild
        if (matchedChild != null) {
            handleActiveChildTick(
                matchedChild = matchedChild,
                intervalSec = intervalSec,
                now = now,
                confidence = match.confidence,
                note = "Detected ${matchedChild.name} (${(match.confidence * 100).toInt()}%)"
            )
        } else {
            currentActiveChildId = null
            _status.value = _status.value.copy(
                lastCheckTimestamp = now,
                statusNote = if (match.faceDetected) "Adult / unrecognized face" else "No face in view"
            )
        }
    }

    private suspend fun handleActiveChildTick(
        matchedChild: ChildProfile,
        intervalSec: Int,
        now: Long,
        confidence: Float,
        note: String
    ) {
        currentActiveChildId = matchedChild.id
        updateBlockedPackagesGuard(repository.children.value)
        val activePkgs = queryAllActiveRunningPackages()
        val rawFgPkg = queryCurrentForegroundAppPackage()
        val fgPkg = activePkgs.firstOrNull() ?: ""

        // Check 1 (early): Prohibited app (catches blocked apps even if system/settings)
        val prohibitedCheckPkg = rawFgPkg.ifBlank { fgPkg }
        if (prohibitedCheckPkg.isNotBlank() &&
            matchedChild.blockedPackages.contains(prohibitedCheckPkg) &&
            now > parentOverrideUntilMs
        ) {
            val appLabel = cachedInstalledApps.find { it.packageName == prohibitedCheckPkg }?.appName
                ?: prohibitedCheckPkg.substringAfterLast('.')
            triggerLockdown(
                child = matchedChild,
                reason = LockReason.PROHIBITED_APP,
                extraNote = "Nice try! '$appLabel' is blocked by your parent!"
            )
            return
        }

        // No user app open (Home screen / Launcher / System UI / Gestures / Settings / Keyboard):
        // Do NOT add to the screen-time counter or break timer, but still enforce Bedtime / Time's Up / Remote Lock!
        if (activePkgs.isEmpty()) {
            _status.value = _status.value.copy(
                lastDetectedChildName = matchedChild.name,
                lastConfidence = confidence,
                lastCheckTimestamp = now,
                statusNote = "No app open (Home / System) — time paused"
            )
            val todayKey = java.time.LocalDate.now().toString()
            val freshChild = repository.children.value.find { it.id == matchedChild.id } ?: matchedChild
            val sharedPeersSec = repository.getSharedUsedSecondsForChildToday(matchedChild.id)
            val effectiveUsed = maxOf(freshChild.effectiveUsedSecondsToday(), sharedPeersSec)
            val updatedChild = freshChild.normalizedForDate(todayKey).copy(
                usedSecondsToday = effectiveUsed
            )
            if (updatedChild.shouldLockNow() && now > parentOverrideUntilMs) {
                triggerLockdown(updatedChild, updatedChild.currentLockReason())
            }
            return
        }

        // Exclusive / Free Study App OR Explicit Counted-Apps Whitelist Check:
        // - Free / Study apps (allowedPackages) never count.
        // - If the parent selected specific Counted Apps (countedPackages is non-empty),
        //   ONLY those selected APKs (plus any per-app time-limited APKs) count toward Shared Today!
        val isPureStudyAppActive = fgPkg.isNotBlank() &&
            matchedChild.allowedPackages.contains(fgPkg) &&
            activePkgs.all { matchedChild.allowedPackages.contains(it) }

        val countedPkgs = activePkgs.filter { matchedChild.shouldCountPackage(it) }

        if (countedPkgs.isEmpty()) {
            val appLabel = resolveFriendlyAppName(fgPkg).substringBefore(" (")
            val pauseNote = if (isPureStudyAppActive) {
                "Free / Study app ($appLabel) — time paused!"
            } else {
                "Not in Counted Apps ($appLabel) — time paused"
            }
            _status.value = _status.value.copy(
                lastDetectedChildName = matchedChild.name,
                lastConfidence = confidence,
                lastCheckTimestamp = now,
                statusNote = pauseNote
            )
            // Still enforce Bedtime / Time's Up / Remote Lock even when time is paused
            val todayKey = java.time.LocalDate.now().toString()
            val freshChild = repository.children.value.find { it.id == matchedChild.id } ?: matchedChild
            val sharedPeersSec = repository.getSharedUsedSecondsForChildToday(matchedChild.id)
            val effectiveUsed = maxOf(freshChild.effectiveUsedSecondsToday(), sharedPeersSec)
            val updatedChild = freshChild.normalizedForDate(todayKey).copy(
                usedSecondsToday = effectiveUsed
            )
            if (updatedChild.shouldLockNow() && now > parentOverrideUntilMs) {
                triggerLockdown(updatedChild, updatedChild.currentLockReason())
            }
            return
        }

        _status.value = _status.value.copy(
            lastDetectedChildName = matchedChild.name,
            lastConfidence = confidence,
            lastCheckTimestamp = now,
            statusNote = note
        )

        // Increment child's shared time pool + 7-day history + top apps + per-app usage
        // Credits ALL simultaneously visible counted apps (e.g. YouTube + Game in Split-Screen/PiP)
        // in the usage pie chart while incrementing total wall-clock screen time ONCE!
        repository.incrementChildScreenTime(
            childId = matchedChild.id,
            deltaSeconds = intervalSec.toLong(),
            foregroundPackage = countedPkgs.firstOrNull() ?: fgPkg,
            activePackages = countedPkgs
        )

        // Log face detection periodically (every 5 minutes) only when Face Recognition is enabled
        val faceRecogEnabled = repository.devices.value
            .find { it.deviceId == repository.getOrCreateDeviceId() }
            ?.faceRecognitionRequired
            ?: repository.getLocalFaceRecognitionRequired()
        if (faceRecogEnabled && now - lastLoggedDetectionTime > 5 * 60_000L) {
            lastLoggedDetectionTime = now
            repository.logActivity(
                ActivityLog(
                    childId = matchedChild.id,
                    childName = matchedChild.name,
                    deviceId = repository.getOrCreateDeviceId(),
                    deviceName = repository.getSavedDeviceName(),
                    eventType = ActivityEventType.FACE_DETECTED,
                    message = "${matchedChild.name} active on ${repository.getSavedDeviceName()}"
                )
            )
        }

        // Check 1: Prohibited app (or Study Mode non-study app, or Auto-Block newly installed app)
        if (fgPkg.isNotBlank() && now > parentOverrideUntilMs) {
            val isManuallyBlocked = matchedChild.blockedPackages.contains(fgPkg)
            val isStudyBlocked = matchedChild.isStudyModeActive(now) &&
                !matchedChild.allowedPackages.contains(fgPkg) &&
                !SystemAppFilter.isSystemOrNonUserPackage(fgPkg) &&
                fgPkg != packageName
            val isAutoBlockedNew = matchedChild.autoBlockNewApps &&
                detectedNewApps.any { it.packageName == fgPkg } &&
                !matchedChild.allowedPackages.contains(fgPkg)

            if (isManuallyBlocked || isStudyBlocked || isAutoBlockedNew) {
                val appLabel = cachedInstalledApps.find { it.packageName == fgPkg }?.appName
                    ?: fgPkg.substringAfterLast('.')
                val blockMsg = when {
                    isStudyBlocked -> "📚 Study Mode active! Only Free/Study apps are allowed right now."
                    isAutoBlockedNew -> "🆕 '$appLabel' is a new app waiting for Mom/Dad's approval!"
                    else -> "Nice try! '$appLabel' is blocked by your parent!"
                }
                triggerLockdown(
                    child = matchedChild,
                    reason = LockReason.PROHIBITED_APP,
                    extraNote = blockMsg
                )
                return
            }
        }

        // Check 2: Per-app daily time limit reached (checks primary AND secondary split-screen/PiP apps!)
        if (now > parentOverrideUntilMs) {
            for (runningPkg in countedPkgs) {
                val appLimitMin = matchedChild.perAppLimitsMinutes[runningPkg] ?: continue
                val projectedAppSec = (matchedChild.effectivePerAppUsedSecondsToday()[runningPkg] ?: 0L) + intervalSec
                if (projectedAppSec >= appLimitMin * 60L) {
                    val appLabel = cachedInstalledApps.find { it.packageName == runningPkg }?.appName
                        ?: runningPkg.substringAfterLast('.')
                    triggerLockdown(
                        child = matchedChild,
                        reason = LockReason.APP_TIME_UP,
                        extraNote = "Your $appLimitMin min on '$appLabel' is up for today!"
                    )
                    return
                }
            }
        }

        // Check 3: 15-minute (configured) + 5-minute + 1-minute countdown warning banners
        // Always read the freshly incremented child + this tablet's disk-persisted seconds
        // with today's date set explicitly so Time's Up locks 100% reliably even when all Admin phones are locked!
        val todayKey = java.time.LocalDate.now().toString()
        val freshChild = repository.children.value.find { it.id == matchedChild.id } ?: matchedChild
        val sharedPeersSec = repository.getSharedUsedSecondsForChildToday(matchedChild.id)
        val effectiveUsed = maxOf(freshChild.effectiveUsedSecondsToday(), sharedPeersSec)
        val updatedChild = freshChild.normalizedForDate(todayKey).copy(
            usedSecondsToday = effectiveUsed
        )
        val remainingMin = (updatedChild.remainingSeconds() / 60L).toInt()
        val warnThresholds = listOf(updatedChild.warningMinutesBeforeLock, 5, 1).distinct()
        for (mark in warnThresholds) {
            if (remainingMin in 1..mark && remainingMin == mark) {
                val key = "${matchedChild.id}_${todayKey}_$mark"
                if (shownWarningsToday.add(key)) {
                    withContext(Dispatchers.Main) {
                        overlayManager.showWarningBanner(matchedChild.name, mark)
                    }
                    repository.logActivity(
                        ActivityLog(
                            childId = matchedChild.id,
                            childName = matchedChild.name,
                            deviceId = repository.getOrCreateDeviceId(),
                            deviceName = repository.getSavedDeviceName(),
                            eventType = ActivityEventType.WARNING_SHOWN,
                            message = "$mark-min warning shown to ${matchedChild.name}"
                        )
                    )
                }
            }
        }

        // Check 4: Total daily screen time / bedtime / remote lock
        if (updatedChild.shouldLockNow() && now > parentOverrideUntilMs) {
            triggerLockdown(updatedChild, updatedChild.currentLockReason())
            return
        }

        // Check 5: Healthy Short Break Time (e.g., 5–30 min break after 60 min use!)
        if (freshChild.breakEnabled && now > parentOverrideUntilMs) {
            // If an active break was persisted across a service restart, re-enforce it immediately!
            if (breakEndsAtMs > now) {
                triggerLockdown(
                    child = freshChild,
                    reason = LockReason.SHORT_BREAK,
                    extraNote = freshChild.breakMessage.ifBlank {
                        "Break time! Drink a glass of water & exercise 5 min before continuing! 💧🤸"
                    },
                    countdownUntilMs = breakEndsAtMs
                )
                return
            }
            val restNeededMs = freshChild.effectiveBreakDurationMinutes() * 60_000L
            if (continuousUseChildId != null && continuousUseChildId != freshChild.id) {
                continuousUseSeconds = 0L
            } else if (lastBreakTickMs > 0L && (now - lastBreakTickMs) >= restNeededMs) {
                // Child rested at least one full break duration (including across reboots/idle)
                continuousUseSeconds = 0L
            }
            continuousUseChildId = freshChild.id
            lastBreakTickMs = now
            continuousUseSeconds += intervalSec.toLong()
            val breakAfterSec = freshChild.effectiveBreakAfterMinutes() * 60L
            if (continuousUseSeconds >= breakAfterSec) {
                continuousUseSeconds = 0L
                val breakMins = freshChild.effectiveBreakDurationMinutes()
                breakEndsAtMs = now + breakMins * 60_000L
                saveBreakState()
                triggerLockdown(
                    child = freshChild,
                    reason = LockReason.SHORT_BREAK,
                    extraNote = freshChild.breakMessage.ifBlank {
                        "Break time! Drink a glass of water & exercise 5 min before continuing! 💧🤸"
                    },
                    countdownUntilMs = breakEndsAtMs
                )
            } else {
                saveBreakState()
            }
        } else if (!freshChild.breakEnabled && (continuousUseSeconds > 0L || breakEndsAtMs > 0L)) {
            continuousUseSeconds = 0L
            breakEndsAtMs = 0L
            saveBreakState()
        }
    }

    private suspend fun captureSingleFrontCameraFrame(): Bitmap? = withTimeoutOrNull(5000L) {
        if (com.cray.childcare.shared.ui.VideoCallActivity.isCallActive) return@withTimeoutOrNull null
        withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                val providerFuture = ProcessCameraProvider.getInstance(this@ScreenTimeMonitorService)
                providerFuture.addListener({
                    try {
                        val cameraProvider = providerFuture.get()
                        val captured = AtomicBoolean(false)
                        val analysis = ImageAnalysis.Builder()
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                            .build()

                        analysis.setAnalyzer(cameraExecutor) { imageProxy ->
                            if (captured.compareAndSet(false, true)) {
                                var resultBitmap: Bitmap? = null
                                try {
                                    val bmp = imageProxy.toBitmap()
                                    val rot = imageProxy.imageInfo.rotationDegrees
                                    resultBitmap = if (rot != 0) {
                                        val m = Matrix().apply { postRotate(rot.toFloat()) }
                                        Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
                                    } else bmp
                                } catch (_: Exception) {
                                } finally {
                                    imageProxy.close()
                                }
                                ContextCompat.getMainExecutor(this@ScreenTimeMonitorService).execute {
                                    try {
                                        cameraProvider.unbindAll()
                                    } catch (_: Exception) {
                                    }
                                    if (cont.isActive) cont.resume(resultBitmap)
                                }
                            } else {
                                imageProxy.close()
                            }
                        }

                        cameraProvider.unbindAll()
                        cameraProvider.bindToLifecycle(
                            this@ScreenTimeMonitorService,
                            CameraSelector.DEFAULT_FRONT_CAMERA,
                            analysis
                        )

                        cont.invokeOnCancellation {
                            ContextCompat.getMainExecutor(this@ScreenTimeMonitorService).execute {
                                try {
                                    cameraProvider.unbindAll()
                                } catch (_: Exception) {
                                }
                            }
                        }
                    } catch (e: Exception) {
                        Log.w(TAG, "Camera capture skipped (may be in use): ${e.message}")
                        if (cont.isActive) cont.resume(null)
                    }
                }, ContextCompat.getMainExecutor(this@ScreenTimeMonitorService))
            }
        }
    }

    private suspend fun triggerLockdown(
        child: ChildProfile?,
        reason: LockReason,
        extraNote: String? = null,
        countdownUntilMs: Long = 0L
    ) {
        val reasonTitle = when (reason) {
            LockReason.TIME_UP -> "Screen Time Over!"
            LockReason.BEDTIME -> "Bedtime Lockdown"
            LockReason.REMOTE_LOCK -> "Locked by Parent"
            LockReason.PROHIBITED_APP -> "App Blocked!"
            LockReason.APP_TIME_UP -> "App Time Limit Reached!"
            LockReason.CAMERA_TAMPER -> "Camera Covered!"
            LockReason.SHORT_BREAK -> "Healthy Break Time!"
            LockReason.FAMILY_TIME -> "Family Time! 🍽️"
            LockReason.NONE -> "Device Locked"
        }
        val eventType = when (reason) {
            LockReason.TIME_UP -> ActivityEventType.LOCKED_TIME_UP
            LockReason.BEDTIME -> ActivityEventType.LOCKED_BEDTIME
            LockReason.PROHIBITED_APP -> ActivityEventType.BLOCKED_APP_OPENED
            LockReason.APP_TIME_UP -> ActivityEventType.APP_LIMIT_REACHED
            LockReason.CAMERA_TAMPER -> ActivityEventType.CAMERA_COVERED_TAMPER
            LockReason.SHORT_BREAK -> ActivityEventType.SHORT_BREAK_STARTED
            else -> ActivityEventType.LOCKED_REMOTE
        }

        val pin = repository.settings.value.parentPin
        val style = if (reason == LockReason.BEDTIME) {
            MockingStyle.SLEEPY_OWL
        } else {
            child?.mockingStyle ?: MockingStyle.TONGUE_OUT
        }
        lastLockChild = child
        lastLockReason = reason

        val effectiveCountdownMs = when {
            countdownUntilMs > 0L -> countdownUntilMs
            reason == LockReason.SHORT_BREAK && breakEndsAtMs > System.currentTimeMillis() -> breakEndsAtMs
            reason == LockReason.FAMILY_TIME && child != null && child.familyModeUntilMs > System.currentTimeMillis() -> child.familyModeUntilMs
            else -> 0L
        }
        val effectiveMessage = resolveLockMessage(child, reason, extraNote)
        val canAskMoreTime = child != null &&
            (reason == LockReason.TIME_UP || reason == LockReason.APP_TIME_UP || reason == LockReason.REMOTE_LOCK)

        withContext(Dispatchers.Main) {
            overlayManager.show(
                childName = child?.name ?: "",
                reasonTitle = reasonTitle,
                message = effectiveMessage,
                style = style,
                wallpaper = child?.lockWallpaper ?: LockWallpaper.PINK_CHICKS,
                playSound = child?.soundEnabled ?: true,
                expectedPin = pin,
                countdownUntilMs = effectiveCountdownMs,
                mathRewardMinutes = if (reason == LockReason.TIME_UP &&
                    child != null &&
                    child.canClaimMathRewardToday() &&
                    !repository.isMathRewardClaimedLocallyToday(child.id)
                ) {
                    child.mathRewardMinutes.coerceIn(5, 30)
                } else 0,
                mathDifficulty = child?.mathDifficulty ?: MathDifficulty.MEDIUM,
                showMathQuizOption = child == null ||
                    child.rewardMode == RewardMode.MATH_QUIZ ||
                    child.rewardMode == RewardMode.BOTH ||
                    child.reviewSheet?.isReady() != true,
                reviewSheet = if (child != null &&
                    (child.rewardMode == RewardMode.REVIEW_SHEET || child.rewardMode == RewardMode.BOTH)
                ) child.reviewSheet else null,
                onMathRewardSolved = { solvedEquation ->
                    _status.value = _status.value.copy(
                        isLocked = false,
                        statusNote = "Math quiz solved! Bonus time added!"
                    )
                    lifecycleScope.launch {
                        if (child != null) {
                            repository.claimMathReward(child, solvedEquation)
                        }
                        sendDeviceHeartbeat()
                    }
                },
                onCountdownFinished = {
                    val wasShortBreak = reason == LockReason.SHORT_BREAK
                    if (wasShortBreak) {
                        clearActiveShortBreak()
                    } else if (lastLockReason == reason) {
                        lastLockReason = LockReason.NONE
                    }
                    repository.sendInstantLockAck(false)
                    _status.value = _status.value.copy(
                        isLocked = false,
                        statusNote = if (wasShortBreak) "Break finished — unlocked!" else "Countdown finished — unlocked!"
                    )
                    lifecycleScope.launch {
                        if (wasShortBreak) {
                            repository.logActivity(
                                ActivityLog(
                                    childId = child?.id,
                                    childName = child?.name,
                                    deviceId = repository.getOrCreateDeviceId(),
                                    deviceName = repository.getSavedDeviceName(),
                                    eventType = ActivityEventType.SHORT_BREAK_ENDED,
                                    message = "Short break finished on ${repository.getSavedDeviceName()} — auto-unlocked!"
                                )
                            )
                        }
                        sendDeviceHeartbeat()
                    }
                },
                allowedPackages = child?.allowedPackages ?: repository.children.value.flatMap { it.allowedPackages }.distinct(),
                onLaunchAllowedApp = { launchedPkg ->
                    ChildLockAccessibilityService.allowedAppLaunchGraceUntilMs =
                        System.currentTimeMillis() + 5_000L
                    if (launchedPkg.isNotBlank() && launchedPkg != "emergency_dialer") {
                        ChildLockAccessibilityService.allowedPackages =
                            ChildLockAccessibilityService.allowedPackages + launchedPkg
                    }
                    _status.value = _status.value.copy(isLocked = false, statusNote = "In emergency/allowed app")
                },
                onRequestMoreTime = if (canAskMoreTime && child != null) {
                    { reqMins, reqReason ->
                        lifecycleScope.launch {
                            repository.sendTimeExtensionRequest(
                                childId = child.id,
                                childName = child.name,
                                requestedMinutes = reqMins,
                                reason = reqReason
                            )
                        }
                    }
                } else null,
                onParentUnlocked = {
                    // Grant 10-minute screen-time grace period without disabling uninstall protection
                    val until = System.currentTimeMillis() + 10 * 60_000L
                    parentOverrideUntilMs = until
                    clearActiveShortBreak()
                    _status.value = _status.value.copy(isLocked = false, statusNote = "Unlocked by parent PIN")
                    repository.sendInstantLockAck(false)
                    lifecycleScope.launch {
                        repository.logActivity(
                            ActivityLog(
                                childId = child?.id,
                                childName = child?.name,
                                deviceId = repository.getOrCreateDeviceId(),
                                deviceName = repository.getSavedDeviceName(),
                                eventType = ActivityEventType.UNLOCKED_PIN,
                                message = "Parent unlocked ${repository.getSavedDeviceName()} with PIN"
                            )
                        )
                        sendDeviceHeartbeat()
                    }
                }
            )
            _status.value = _status.value.copy(isLocked = overlayManager.isShowing)
            repository.sendInstantLockAck(overlayManager.isShowing)
        }

        repository.logActivity(
            ActivityLog(
                childId = child?.id,
                childName = child?.name,
                deviceId = repository.getOrCreateDeviceId(),
                deviceName = repository.getSavedDeviceName(),
                eventType = eventType,
                message = "$reasonTitle for ${child?.name ?: "device"} on ${repository.getSavedDeviceName()}"
            )
        )
        sendDeviceHeartbeat()
    }

    private fun executeRemoteDeviceCommand(
        type: DeviceCommandType,
        message: String = "",
        targetChild: ChildProfile? = null
    ) {
        val am = getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
        when (type) {
            DeviceCommandType.STOP_CURRENT_APP -> {
                // 1. Immediately pause YouTube / TikTok / games via transient audio focus
                try {
                    val attrs = android.media.AudioAttributes.Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                    val req = android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                        .setAudioAttributes(attrs)
                        .setOnAudioFocusChangeListener { }
                        .build()
                    am?.requestAudioFocus(req)
                } catch (_: Exception) {
                }
                // 2. Exit current foreground app straight to Home screen (via Accessibility + Home Intent)
                try {
                    ChildLockAccessibilityService.instance?.performGlobalAction(
                        android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME
                    )
                } catch (_: Exception) {
                }
                try {
                    val home = Intent(Intent.ACTION_MAIN).apply {
                        addCategory(Intent.CATEGORY_HOME)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    startActivity(home)
                } catch (_: Exception) {
                }
                // 3. Show a gentle notice on screen
                lifecycleScope.launch(Dispatchers.Main) {
                    overlayManager.showVoiceCallBanner(
                        senderName = "Parent",
                        caption = "⏹️ Parent stopped the current app"
                    )
                }
                // 4. Send immediate ACK heartbeat so CRayAdmin confirms app stopped right away
                lifecycleScope.launch {
                    delay(400L)
                    sendDeviceHeartbeat()
                }
            }
            DeviceCommandType.VOLUME_UP -> {
                try {
                    if (am != null) {
                        val maxVol = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                        val curVol = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
                        val step = (maxVol / 7).coerceAtLeast(1)
                        val nextVol = (curVol + step).coerceAtMost(maxVol)
                        am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, nextVol, 0)
                    }
                } catch (_: Exception) {
                }
                lifecycleScope.launch { sendDeviceHeartbeat() }
            }
            DeviceCommandType.VOLUME_DOWN -> {
                try {
                    if (am != null) {
                        val maxVol = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                        val curVol = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
                        val step = (maxVol / 7).coerceAtLeast(1)
                        val nextVol = (curVol - step).coerceAtLeast(0)
                        am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, nextVol, 0)
                    }
                } catch (_: Exception) {
                }
                lifecycleScope.launch { sendDeviceHeartbeat() }
            }
            DeviceCommandType.VOLUME_MUTE -> {
                try {
                    am?.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, 0, 0)
                } catch (_: Exception) {
                }
                lifecycleScope.launch { sendDeviceHeartbeat() }
            }
            DeviceCommandType.SHOW_MESSAGE -> {
                if (message.isNotBlank()) {
                    val replyChildId = targetChild?.id.orEmpty()
                    val replyChildName = targetChild?.name ?: repository.getSavedDeviceName()
                    lifecycleScope.launch(Dispatchers.Main) {
                        overlayManager.showVoiceCallBanner(
                            senderName = "💬 Mom / Dad",
                            caption = message,
                            onSendVoiceReply = if (replyChildId.isNotBlank()) {
                                { audioBase64 ->
                                    lifecycleScope.launch {
                                        repository.sendChildVoiceReply(
                                            childId = replyChildId,
                                            childName = replyChildName,
                                            audioPcmGzipBase64 = audioBase64
                                        )
                                    }
                                }
                            } else null
                        )
                    }
                }
            }
            DeviceCommandType.RING_DEVICE -> {
                activeRingtoneJob?.cancel()
                activeRingtoneJob = lifecycleScope.launch(Dispatchers.IO) {
                    val am = getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
                    val prevAlarmVol = am?.getStreamVolume(android.media.AudioManager.STREAM_ALARM) ?: -1
                    var ringtone: android.media.Ringtone? = null
                    try {
                        if (am != null) {
                            val maxVol = am.getStreamMaxVolume(android.media.AudioManager.STREAM_ALARM)
                            am.setStreamVolume(android.media.AudioManager.STREAM_ALARM, maxVol, 0)
                        }
                        val uri = android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_ALARM)
                            ?: android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_RINGTONE)
                        ringtone = android.media.RingtoneManager.getRingtone(applicationContext, uri)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                            ringtone?.isLooping = true
                        }
                        ringtone?.audioAttributes = android.media.AudioAttributes.Builder()
                            .setUsage(android.media.AudioAttributes.USAGE_ALARM)
                            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                        ringtone?.play()
                        withContext(Dispatchers.Main) {
                            overlayManager.showVoiceCallBanner(
                                senderName = "🔔 Find My Tablet!",
                                caption = "Mom / Dad is ringing this device! Tap Dismiss to stop.",
                                onSendVoiceReply = null
                            )
                        }
                        delay(12_000L)
                    } catch (_: Exception) {
                    } finally {
                        runCatching { ringtone?.stop() }
                        if (am != null && prevAlarmVol >= 0) {
                            runCatching {
                                am.setStreamVolume(android.media.AudioManager.STREAM_ALARM, prevAlarmVol, 0)
                            }
                        }
                    }
                }
            }
            DeviceCommandType.UNLOCK_NOW -> {
                val nowMs = System.currentTimeMillis()
                instantLockDecision = false
                instantLockDecisionUntilMs = nowMs + 4_500L
                parentOverrideUntilMs = nowMs + 15 * 60_000L
                lastRemoteDeviceLocked = false
                lastChildForceLocked = false
                clearActiveShortBreak()
                repository.applyInstantLockStateLocally(repository.getOrCreateDeviceId(), null, false)
                lifecycleScope.launch {
                    withContext(Dispatchers.Main) { overlayManager.dismiss() }
                    repository.sendInstantLockAck(false)
                    _status.value = _status.value.copy(
                        isLocked = false,
                        statusNote = "Unlocked remotely by Parent (15m override)"
                    )
                    sendDeviceHeartbeat()
                }
            }
            DeviceCommandType.START_VIDEO_CALL -> {
                val callId = message.trim()
                val familyCode = repository.getSavedFamilyCode()
                val cloudUrl = repository.getSavedCloudSyncUrl()
                if (callId.isNotBlank() && familyCode.isNotBlank() && cloudUrl.isNotBlank()) {
                    lifecycleScope.launch {
                        withContext(Dispatchers.Main) {
                            ChildLockAccessibilityService.allowedAppLaunchGraceUntilMs =
                                System.currentTimeMillis() + 6_000L
                            if (overlayManager.isShowing) {
                                overlayManager.dismissForTemporaryAllowedApp()
                            }
                            try {
                                val intent = com.cray.childcare.shared.ui.VideoCallActivity.createIntent(
                                    context = applicationContext,
                                    callId = callId,
                                    familyCode = familyCode,
                                    cloudUrl = cloudUrl,
                                    isCaller = false,
                                    peerName = "Mom / Dad"
                                ).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                                }
                                val fullScreenPi = PendingIntent.getActivity(
                                    applicationContext,
                                    callId.hashCode(),
                                    intent,
                                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                                )
                                // Post a high-priority CATEGORY_CALL full-screen intent notification so Xiaomi HyperOS
                                // pops up VideoCallActivity immediately without needing the user to tap System Guard!
                                postIncomingVideoCallNotification(fullScreenPi)
                                try {
                                    startActivity(intent)
                                } catch (_: Exception) {
                                    try {
                                        fullScreenPi.send()
                                    } catch (_: Exception) {
                                    }
                                }
                                // Auto-dismiss the incoming call banner once VideoCallActivity is active (or after 12s)
                                lifecycleScope.launch {
                                    for (i in 0 until 24) {
                                        delay(500L)
                                        if (com.cray.childcare.shared.ui.VideoCallActivity.isCallActive) break
                                    }
                                    try {
                                        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                                        nm?.cancel(VIDEO_CALL_NOTIFICATION_ID)
                                    } catch (_: Exception) {
                                    }
                                }
                            } catch (e: Exception) {
                                Log.e(TAG, "Failed launching VideoCallActivity", e)
                            }
                        }
                    }
                }
            }
            DeviceCommandType.NONE -> {}
        }
    }

    private fun getMediaVolumePercent(): Int {
        return try {
            val am = getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager ?: return -1
            val maxVol = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
            if (maxVol <= 0) return 0
            val curVol = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
            ((curVol * 100f) / maxVol.toFloat()).toInt().coerceIn(0, 100)
        } catch (_: Exception) {
            -1
        }
    }

    private suspend fun sendDeviceHeartbeat() {
        val deviceId = repository.getOrCreateDeviceId()
        val existing = repository.devices.value.find { it.deviceId == deviceId }
        val existingRemoteLock = existing?.remoteForceLock ?: false
        val faceRecogReq = existing?.faceRecognitionRequired ?: repository.getLocalFaceRecognitionRequired()
        val activeChild = repository.children.value.find { it.id == currentActiveChildId }
        val activePkgs = if (isDeviceScreenCurrentlyOn() && !overlayManager.isShowing) {
            queryAllActiveRunningPackages()
        } else {
            emptyList()
        }
        val activeFriendlyNames = activePkgs.map { resolveFriendlyAppName(it) }
        val primaryApp = activeFriendlyNames.firstOrNull() ?: ""
        // Periodically rescan installed apps every 60s to detect newly installed apps/games
        val nowMs = System.currentTimeMillis()
        if (nowMs - lastAppScanMs > 60_000L) {
            lastAppScanMs = nowMs
            val scanned = scanInstalledLauncherApps()
            val prefs = getSharedPreferences("cray_child_app_monitor", Context.MODE_PRIVATE)
            val savedKnown = prefs.getStringSet("known_installed_pkgs", null)
            if (savedKnown == null) {
                prefs.edit().putStringSet("known_installed_pkgs", scanned.map { it.packageName }.toSet()).apply()
            } else {
                val newlyFound = scanned.filter { it.packageName !in savedKnown }
                if (newlyFound.isNotEmpty()) {
                    val mergedKnown = savedKnown + newlyFound.map { it.packageName }
                    prefs.edit().putStringSet("known_installed_pkgs", mergedKnown).apply()
                    newlyFound.forEach { app ->
                        if (detectedNewApps.none { it.packageName == app.packageName }) {
                            detectedNewApps.add(app)
                            repository.logActivity(
                                ActivityLog(
                                    childId = activeChild?.id,
                                    childName = activeChild?.name,
                                    deviceId = deviceId,
                                    deviceName = repository.getSavedDeviceName(),
                                    eventType = ActivityEventType.NEW_APP_INSTALLED,
                                    message = "New app installed on ${repository.getSavedDeviceName()}: ${app.appName}"
                                )
                            )
                        }
                    }
                }
            }
            cachedInstalledApps = scanned
        }
        // If Admin already cleared an app from existing.newlyInstalledApps, drop it locally too
        val remoteNewPkgs = existing?.newlyInstalledApps?.map { it.packageName }?.toSet()
        if (remoteNewPkgs != null && detectedNewApps.isNotEmpty()) {
            // Keep locally detected new apps that are still pending until synced
            if (existing.newlyInstalledApps.isEmpty() && (nowMs - lastAppScanMs) > 10_000L) {
                detectedNewApps.clear()
            }
        }
        val activeNewApps = (detectedNewApps + (existing?.newlyInstalledApps ?: emptyList()))
            .distinctBy { it.packageName }
            .take(5)

        val device = ManagedDevice(
            deviceId = deviceId,
            deviceName = repository.getSavedDeviceName(),
            manufacturer = Build.MANUFACTURER,
            model = Build.MODEL,
            lastSeenTimestamp = nowMs,
            activeChildId = activeChild?.id,
            activeChildName = activeChild?.name,
            isLocked = overlayManager.isShowing,
            remoteForceLock = existingRemoteLock,
            currentForegroundApp = primaryApp,
            activeRunningApps = activeFriendlyNames,
            batteryPercent = getBatteryPercent(),
            cameraMonitoringActive = faceRecogReq,
            faceRecognitionRequired = faceRecogReq,
            assignedChildId = existing?.assignedChildId,
            assignedChildName = existing?.assignedChildName,
            iconHidden = LauncherIconHelper.isIconHidden(applicationContext),
            uninstallProtected = ChildLockAccessibilityService.uninstallProtected,
            installedApps = cachedInstalledApps,
            newlyInstalledApps = activeNewApps,
            mediaVolumePercent = getMediaVolumePercent(),
            dailyUsageDate = java.time.LocalDate.now().toString(),
            dailyUsedSecondsByChild = repository.getCombinedSharedUsageByChildToday(),
            dailySlotBitsByChild = repository.getCombinedSharedSlotBitsByChildToday()
        )
        repository.updateDeviceStatus(device)
    }

    private fun updateBlockedPackagesGuard(children: List<ChildProfile>) {
        val active = children.find { it.id == currentActiveChildId }
        val overLimitApps = if (active != null) {
            active.perAppLimitsMinutes.keys.filter { active.isAppOverLimit(it) }
        } else {
            children.flatMap { c -> c.perAppLimitsMinutes.keys.filter { c.isAppOverLimit(it) } }
        }
        ChildLockAccessibilityService.blockedPackages = (
            (active?.blockedPackages ?: children.flatMap { it.blockedPackages }) + overLimitApps
        ).toSet()
        ChildLockAccessibilityService.allowedPackages = (
            active?.allowedPackages ?: children.flatMap { it.allowedPackages }
        ).toSet()
    }

    private fun scanInstalledLauncherApps(): List<InstalledAppInfo> {
        return try {
            val pm = packageManager
            val mainIntent = Intent(Intent.ACTION_MAIN, null).apply {
                addCategory(Intent.CATEGORY_LAUNCHER)
            }
            val resolved = pm.queryIntentActivities(mainIntent, 0)
            resolved
                .mapNotNull { info ->
                    val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                    if (pkg == packageName) return@mapNotNull null
                    val label = info.loadLabel(pm)?.toString()?.trim().orEmpty().ifBlank { pkg }
                    InstalledAppInfo(packageName = pkg, appName = label)
                }
                .distinctBy { it.packageName }
                .sortedBy { it.appName.lowercase() }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun getBatteryPercent(): Int {
        val bm = getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        return bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).coerceIn(0, 100)
    }

    private fun queryHomeLauncherPackages(): Set<String> {
        return try {
            val intent = Intent(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_HOME) }
            packageManager.queryIntentActivities(intent, 0)
                .mapNotNull { it.activityInfo?.packageName }
                .toSet()
        } catch (_: Exception) {
            emptySet()
        }
    }

    private fun isHomeOrSettingsPackage(pkg: String): Boolean {
        if (pkg.isBlank()) return false
        if (cachedHomeLauncherPackages.contains(pkg)) return true
        val lower = pkg.lowercase()
        return lower == "com.android.settings" ||
            lower == "com.miui.home" ||
            lower.contains("launcher") ||
            lower.contains(".home") ||
            lower.contains("trebuchet")
    }

    private fun queryUsageEventsState(lookbackMs: Long): ResolvedUsageState? {
        return try {
            val usm = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val now = System.currentTimeMillis()
            val events = usm.queryEvents(now - lookbackMs, now)
            val event = UsageEvents.Event()
            val records = ArrayList<UsageEventRecord>()
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val pkg = event.packageName ?: continue
                @Suppress("DEPRECATION")
                val kind = when (event.eventType) {
                    UsageEvents.Event.ACTIVITY_RESUMED,
                    UsageEvents.Event.MOVE_TO_FOREGROUND -> UsageEventKind.RESUMED
                    UsageEvents.Event.ACTIVITY_PAUSED,
                    UsageEvents.Event.ACTIVITY_STOPPED,
                    UsageEvents.Event.MOVE_TO_BACKGROUND -> UsageEventKind.PAUSED_OR_STOPPED
                    UsageEvents.Event.SCREEN_NON_INTERACTIVE,
                    UsageEvents.Event.KEYGUARD_SHOWN -> UsageEventKind.SCREEN_OFF_OR_LOCKED
                    else -> UsageEventKind.OTHER
                }
                if (kind != UsageEventKind.OTHER) {
                    records.add(
                        UsageEventRecord(
                            kind = kind,
                            packageName = pkg,
                            className = event.className.orEmpty(),
                            timestampMs = event.timeStamp
                        )
                    )
                }
            }
            ForegroundAppResolver.resolveFromUsageEvents(
                events = records,
                isHomeOrSettings = ::isHomeOrSettingsPackage,
                isReportableUserApp = ::isReportableUserApp
            )
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Returns ALL currently active / running user app packages on screen:
     * 1. Every visible window on screen (Split-Screen + Floating/PiP YouTube + Game simultaneously!)
     * 2. Primary foreground app from Accessibility Service
     * 3. Component-level UsageEvents fallback whenever Accessibility has no active user app
     *    (handles disconnected/throttled Accessibility, freshly connected service, multi-activity
     *    transitions inside the same app, and long uninterrupted video/game sessions up to 4 hours).
     * Excludes Home/Launcher, System UI, Gesture navigation, Keyboards, Settings, and non-user services.
     */
    private fun queryAllActiveRunningPackages(): List<String> {
        val a11yVisible = ChildLockAccessibilityService.visibleWindowPackages
        val a11yFg = ChildLockAccessibilityService.currentForegroundPackage
        val a11yRunning = ChildLockAccessibilityService.isRunning &&
            ChildLockAccessibilityService.instance != null

        // Fast path: Accessibility already sees at least one reportable user app
        val directA11y = ForegroundAppResolver.mergeActivePackages(
            a11yVisibleWindows = a11yVisible,
            a11yForegroundPackage = a11yFg,
            a11yRunning = a11yRunning,
            a11yLastEventTimestampMs = ChildLockAccessibilityService.lastEventTimestampMs,
            usageState = null,
            isHomeOrSettings = ::isHomeOrSettingsPackage,
            isReportableUserApp = ::isReportableUserApp
        )
        if (directA11y.isNotEmpty()) {
            return directA11y
        }

        // Fallback / cross-check via UsageEvents (30-min window first; widen to 4 hours if user
        // stayed continuously inside one video/game with no recent lifecycle transitions).
        val shortUsage = queryUsageEventsState(30 * 60_000L)
        val usageState = if (shortUsage != null && !shortUsage.sawAnyLifecycleEvent) {
            queryUsageEventsState(4 * 60 * 60_000L) ?: shortUsage
        } else {
            shortUsage
        }

        return ForegroundAppResolver.mergeActivePackages(
            a11yVisibleWindows = a11yVisible,
            a11yForegroundPackage = a11yFg,
            a11yRunning = a11yRunning,
            a11yLastEventTimestampMs = ChildLockAccessibilityService.lastEventTimestampMs,
            usageState = usageState,
            isHomeOrSettings = ::isHomeOrSettingsPackage,
            isReportableUserApp = ::isReportableUserApp
        )
    }

    private fun isReportableUserApp(pkg: String): Boolean {
        if (pkg.isBlank() || pkg == packageName) return false
        // Always recognize apps the parent explicitly selected in Counted Apps!
        if (repository.children.value.any { it.effectiveCountedPackages().contains(pkg) }) return true
        if (cachedHomeLauncherPackages.contains(pkg)) return false
        if (com.cray.childcare.shared.model.SystemAppFilter.isSystemOrNonUserPackage(pkg)) return false

        // Only count real user-launchable apps (excludes hidden system overlays & gesture services)
        return cachedInstalledApps.any { it.packageName == pkg } ||
            try {
                packageManager.getLaunchIntentForPackage(pkg) != null
            } catch (_: Exception) {
                false
            }
    }

    private fun resolveFriendlyAppName(pkg: String): String {
        if (pkg.isBlank()) return ""
        val cached = cachedInstalledApps.find { it.packageName == pkg }?.appName
        if (!cached.isNullOrBlank()) return "$cached ($pkg)"
        return try {
            val ai = packageManager.getApplicationInfo(pkg, 0)
            val label = packageManager.getApplicationLabel(ai)?.toString()?.trim().orEmpty()
            if (label.isNotBlank()) "$label ($pkg)" else pkg
        } catch (_: Exception) {
            pkg
        }
    }

    private fun queryCurrentForegroundAppPackage(): String {
        // 1. Prefer real-time package from Accessibility Service (instant!)
        val livePkg = ChildLockAccessibilityService.currentForegroundPackage
        if (livePkg.isNotBlank() && livePkg != packageName) {
            return livePkg
        }
        // 2. Fallback: UsageStatsManager.queryEvents (much fresher than queryUsageStats!)
        return try {
            val usm = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val now = System.currentTimeMillis()
            val events = usm.queryEvents(now - 5 * 60_000L, now)
            val event = android.app.usage.UsageEvents.Event()
            var latestPkg = ""
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                @Suppress("DEPRECATION")
                if (event.eventType == android.app.usage.UsageEvents.Event.ACTIVITY_RESUMED ||
                    event.eventType == android.app.usage.UsageEvents.Event.MOVE_TO_FOREGROUND
                ) {
                    if (!event.packageName.isNullOrBlank() && event.packageName != packageName) {
                        latestPkg = event.packageName
                    }
                }
            }
            if (latestPkg.isNotBlank()) return latestPkg
            val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - 60_000L, now)
            stats?.maxByOrNull { it.lastTimeUsed }?.packageName ?: ""
        } catch (_: Exception) {
            ""
        }
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            var fgsType = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            val hasCam = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED
            val hasMic = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (hasCam) {
                fgsType = fgsType or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            }
            if (hasMic) {
                fgsType = fgsType or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            }
            try {
                startForeground(NOTIFICATION_ID, notification, fgsType)
            } catch (_: SecurityException) {
                // Android 15/16 forbids camera/microphone FGS types from BOOT_COMPLETED/background;
                // fall back cleanly to SPECIAL_USE so autostart always succeeds!
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
                )
            } catch (_: SecurityException) {
                startForeground(NOTIFICATION_ID, notification)
            }
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun createNotificationChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            CHANNEL_ID,
            "System Service",
            NotificationManager.IMPORTANCE_MIN
        ).apply {
            description = "Background system health service"
            setShowBadge(false)
            enableLights(false)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_SECRET
        }
        nm.createNotificationChannel(channel)

        val callChannel = NotificationChannel(
            CALL_CHANNEL_ID,
            "Incoming Parent Video Call",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Pops up live video calls from Mom / Dad immediately"
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            setBypassDnd(true)
        }
        nm.createNotificationChannel(callChannel)
    }

    private fun postIncomingVideoCallNotification(fullScreenPi: PendingIntent) {
        try {
            val notif = NotificationCompat.Builder(this, CALL_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.presence_video_online)
                .setContentTitle("📹 Mom / Dad is Video Calling!")
                .setContentText("Tap to open live video call")
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setAutoCancel(true)
                .setContentIntent(fullScreenPi)
                .setFullScreenIntent(fullScreenPi, true)
                .build()
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(VIDEO_CALL_NOTIFICATION_ID, notif)
        } catch (_: Exception) {
        }
    }

    private fun buildNotification(text: String): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_info_details)
            .setContentTitle("System Service")
            .setContentText("Running")
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setSilent(true)
            .setOngoing(true)
            .build()
    }

    private fun acquireWifiLock() {
        try {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? android.net.wifi.WifiManager
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                android.net.wifi.WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                @Suppress("DEPRECATION")
                android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            wifiLock = wm?.createWifiLock(mode, "CRayChildCare:WifiKeepAlive")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (_: Exception) {
        }
    }

    private fun buildDozeHeartbeatPendingIntent(flags: Int): PendingIntent? {
        val intent = Intent(this, ScreenTimeMonitorService::class.java).apply {
            action = ACTION_DOZE_HEARTBEAT
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            PendingIntent.getForegroundService(this, DOZE_ALARM_REQ_CODE, intent, flags)
        } else {
            PendingIntent.getService(this, DOZE_ALARM_REQ_CODE, intent, flags)
        }
    }

    private fun scheduleDozeHeartbeatAlarm(delayMs: Long) {
        try {
            val am = getSystemService(Context.ALARM_SERVICE) as? android.app.AlarmManager ?: return
            val pi = buildDozeHeartbeatPendingIntent(
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            ) ?: return
            val triggerAt = System.currentTimeMillis() + delayMs
            val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
            if (canExact) {
                am.setExactAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, triggerAt, pi)
            } else {
                am.setAndAllowWhileIdle(android.app.AlarmManager.RTC_WAKEUP, triggerAt, pi)
            }
        } catch (_: Exception) {
        }
    }

    private fun cancelDozeHeartbeatAlarm() {
        try {
            val am = getSystemService(Context.ALARM_SERVICE) as? android.app.AlarmManager ?: return
            val pi = buildDozeHeartbeatPendingIntent(
                PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
            )
            if (pi != null) am.cancel(pi)
        } catch (_: Exception) {
        }
    }

    override fun onDestroy() {
        cancelDozeHeartbeatAlarm()
        try {
            if (wifiLock?.isHeld == true) wifiLock?.release()
        } catch (_: Exception) {
        }
        wifiLock = null
        super.onDestroy()
        try {
            unregisterReceiver(screenReceiver)
        } catch (_: Exception) {
        }
        ChildLockAccessibilityService.onProhibitedAppDetected = null
        ChildLockAccessibilityService.onNonWhitelistedAppWhileLocked = null
        ChildLockAccessibilityService.onForegroundAppChanged = null
        ChildLockAccessibilityService.blockedPackages = emptySet()
        overlayManager.dismiss()
        repository.stopListening()
        faceEngine.close()
        cameraExecutor.shutdown()
        _status.value = MonitorStatus(running = false, statusNote = "Stopped")
    }
}
