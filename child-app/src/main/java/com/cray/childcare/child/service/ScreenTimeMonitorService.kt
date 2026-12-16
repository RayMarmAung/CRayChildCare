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
import com.cray.childcare.shared.model.InstalledAppInfo
import com.cray.childcare.shared.model.LockReason
import com.cray.childcare.shared.model.LockWallpaper
import com.cray.childcare.shared.model.ManagedDevice
import com.cray.childcare.shared.model.MockingStyle
import com.cray.childcare.shared.model.RewardMode
import com.cray.childcare.shared.ui.VoiceAnnouncementPlayer
import kotlinx.coroutines.Dispatchers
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
        private const val NOTIFICATION_ID = 4201
        const val ACTION_TEST_LOCK = "com.cray.childcare.child.TEST_LOCK"
        const val ACTION_STOP_SERVICE = "com.cray.childcare.child.STOP_SERVICE"
        const val ACTION_RELOAD_CONFIG = "com.cray.childcare.child.RELOAD_CONFIG"

        private val _status = MutableStateFlow(MonitorStatus())
        val status: StateFlow<MonitorStatus> = _status.asStateFlow()
    }

    private lateinit var repository: FamilyRepository
    private lateinit var faceEngine: FaceRecognitionEngine
    private lateinit var overlayManager: LockdownOverlayManager
    private val cameraExecutor = Executors.newSingleThreadExecutor()

    private var isScreenInteractive = true
    private var currentActiveChildId: String? = null
    private var lastLoggedDetectionTime: Long = 0L
    private var parentOverrideUntilMs: Long = 0L
    private var cachedInstalledApps: List<InstalledAppInfo> = emptyList()
    private var consecutiveCameraCoveredCount: Int = 0
    private var lastTamperAlertMs: Long = 0L
    private var lastAccessibilityAlertMs: Long = 0L
    private var lastAdminIconHidden: Boolean? = null
    private var lastRemoteDeviceLocked: Boolean = false
    private var lastChildForceLocked: Boolean = false
    private var lastLockChild: ChildProfile? = null
    private var lastLockReason: LockReason = LockReason.REMOTE_LOCK
    private var continuousUseSeconds: Long = 0L
    private var lastScreenOffMs: Long = 0L
    private var lastUsageTickMs: Long = 0L
    private var lastFaceCameraCheckMs: Long = 0L
    private var breakEndsAtMs: Long = 0L
    private var lastPlayedVoiceId: String = ""
    private val serviceStartTimeMs: Long = System.currentTimeMillis()
    private val shownWarningsToday = mutableSetOf<String>()

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    isScreenInteractive = false
                    lastScreenOffMs = System.currentTimeMillis()
                    lastUsageTickMs = 0L
                }
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> {
                    isScreenInteractive = true
                    lastUsageTickMs = System.currentTimeMillis()
                    // If tablet rested longer than the break duration, reset continuous timer naturally!
                    if (lastScreenOffMs > 0L) {
                        val active = repository.children.value.find { it.id == currentActiveChildId }
                            ?: repository.children.value.firstOrNull()
                        val restNeededMs = (active?.breakDurationMinutes ?: 10) * 60_000L
                        if (System.currentTimeMillis() - lastScreenOffMs >= restNeededMs) {
                            continuousUseSeconds = 0L
                        }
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

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        registerReceiver(screenReceiver, filter)

        createNotificationChannel()
        startForegroundCompat(buildNotification("Monitoring screen time..."))

        val familyCode = repository.getSavedFamilyCode()
        if (familyCode.isNotBlank()) {
            repository.startListening(familyCode)
        }

        _status.value = MonitorStatus(running = true, statusNote = "Active")
        cachedInstalledApps = scanInstalledLauncherApps()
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
            if (!overlayManager.isShowing && System.currentTimeMillis() > parentOverrideUntilMs) {
                lifecycleScope.launch {
                    val activeChild = lastLockChild
                        ?: repository.children.value.find { it.id == currentActiveChildId }
                        ?: repository.children.value.firstOrNull()
                    triggerLockdown(child = activeChild, reason = lastLockReason)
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
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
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

                val targetChild = repository.children.value.find { it.id == currentActiveChildId }
                    ?: repository.children.value.find { it.id == me.assignedChildId }
                    ?: repository.children.value.firstOrNull()

                val unlockedByAdmin = lastRemoteDeviceLocked && !me.remoteForceLock
                lastRemoteDeviceLocked = me.remoteForceLock

                if (me.remoteForceLock) {
                    if (!overlayManager.isShowing) {
                        triggerLockdown(
                            child = targetChild,
                            reason = LockReason.REMOTE_LOCK
                        )
                    } else if (targetChild != null) {
                        overlayManager.updateMessage(targetChild.mockingMessage)
                    }
                } else if (unlockedByAdmin || (!me.remoteForceLock && overlayManager.isShowing && (targetChild == null || !targetChild.shouldLockNow()))) {
                    // Instant remote unlock from CRayAdmin — no PIN needed!
                    if (unlockedByAdmin) {
                        parentOverrideUntilMs = System.currentTimeMillis() + 5 * 60_000L
                    }
                    withContext(Dispatchers.Main) { overlayManager.dismiss() }
                    _status.value = _status.value.copy(isLocked = false, statusNote = "Unlocked remotely by Parent")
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

                val unlockedChildByAdmin = lastChildForceLocked && !active.forceLocked
                lastChildForceLocked = active.forceLocked

                // Play any new incoming Real Voice Call / Spoken Message from Mom or Dad!
                val voice = active.latestVoiceAnnouncement
                if (voice != null &&
                    voice.id.isNotBlank() &&
                    voice.id != lastPlayedVoiceId &&
                    voice.timestamp >= serviceStartTimeMs - 30_000L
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

                if (unlockedChildByAdmin && overlayManager.isShowing) {
                    parentOverrideUntilMs = System.currentTimeMillis() + 5 * 60_000L
                    withContext(Dispatchers.Main) { overlayManager.dismiss() }
                    _status.value = _status.value.copy(isLocked = false, statusNote = "Unlocked remotely by Parent")
                } else if (active.shouldLockNow() && System.currentTimeMillis() > parentOverrideUntilMs) {
                    if (!overlayManager.isShowing) {
                        triggerLockdown(active, active.currentLockReason())
                    } else {
                        overlayManager.updateMessage(active.mockingMessage)
                    }
                } else if (!active.shouldLockNow() && overlayManager.isShowing) {
                    if (myDevice?.remoteForceLock != true) {
                        withContext(Dispatchers.Main) { overlayManager.dismiss() }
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
                    } else if (screenOn) {
                        lastUsageTickMs = now
                        runSingleFaceCheck(tickSec, faceIntervalMs)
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
                breakEndsAtMs = 0L
                withContext(Dispatchers.Main) { overlayManager.dismiss() }
                _status.value = _status.value.copy(isLocked = false, statusNote = "Break finished — unlocked!")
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

        // 2. Only auto-unlock schedule/time locks (never bypass an active manual remote lock)
        if (lastLockReason != LockReason.BEDTIME && lastLockReason != LockReason.TIME_UP) return

        val deviceId = repository.getOrCreateDeviceId()
        val myDevice = repository.devices.value.find { it.deviceId == deviceId }
        if (myDevice?.remoteForceLock == true) return

        val active = repository.children.value.find { it.id == currentActiveChildId }
            ?: repository.children.value.find { it.id == myDevice?.assignedChildId }
            ?: lastLockChild
            ?: repository.children.value.firstOrNull()

        if (active == null || !active.shouldLockNow()) {
            withContext(Dispatchers.Main) { overlayManager.dismiss() }
            _status.value = _status.value.copy(
                isLocked = false,
                statusNote = "Auto-unlocked (schedule/time reset)"
            )
            repository.logActivity(
                ActivityLog(
                    childId = active?.id,
                    childName = active?.name,
                    deviceId = deviceId,
                    deviceName = repository.getSavedDeviceName(),
                    eventType = ActivityEventType.UNLOCKED_REMOTE,
                    message = "Auto-unlocked ${repository.getSavedDeviceName()} (bedtime ended / new day)"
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
        val fgPkg = activePkgs.firstOrNull() ?: queryCurrentForegroundAppPackage()

        // Exclusive / Free Study App Check (e.g., Microsoft Teams, WPS Office, Zoom):
        // Do NOT count usage time or break time when ONLY Free/Study apps are active!
        // (If a game or YouTube is open alongside in Split-Screen/PiP, time still counts.)
        val isPureStudyAppActive = fgPkg.isNotBlank() &&
            matchedChild.allowedPackages.contains(fgPkg) &&
            activePkgs.all { matchedChild.allowedPackages.contains(it) }

        if (isPureStudyAppActive) {
            val studyLabel = resolveFriendlyAppName(fgPkg).substringBefore(" (")
            _status.value = _status.value.copy(
                lastDetectedChildName = matchedChild.name,
                lastConfidence = confidence,
                lastCheckTimestamp = now,
                statusNote = "Free / Study app ($studyLabel) — time paused!"
            )
            return
        }

        _status.value = _status.value.copy(
            lastDetectedChildName = matchedChild.name,
            lastConfidence = confidence,
            lastCheckTimestamp = now,
            statusNote = note
        )

        // Increment child's shared time pool + 7-day history + top apps + per-app usage
        repository.incrementChildScreenTime(matchedChild.id, intervalSec.toLong(), fgPkg)

        // Log detection periodically (every 5 minutes) to keep activity feed clean
        if (now - lastLoggedDetectionTime > 5 * 60_000L) {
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

        // Check 1: Prohibited app
        if (fgPkg.isNotBlank() && matchedChild.blockedPackages.contains(fgPkg) && now > parentOverrideUntilMs) {
            val appLabel = cachedInstalledApps.find { it.packageName == fgPkg }?.appName
                ?: fgPkg.substringAfterLast('.')
            triggerLockdown(
                child = matchedChild,
                reason = LockReason.PROHIBITED_APP,
                extraNote = "Nice try! '$appLabel' is blocked by your parent!"
            )
            return
        }

        // Check 2: Per-app daily time limit reached
        val appLimitMin = matchedChild.perAppLimitsMinutes[fgPkg]
        if (fgPkg.isNotBlank() && appLimitMin != null && now > parentOverrideUntilMs) {
            val projectedAppSec = (matchedChild.effectivePerAppUsedSecondsToday()[fgPkg] ?: 0L) + intervalSec
            if (projectedAppSec >= appLimitMin * 60L) {
                val appLabel = cachedInstalledApps.find { it.packageName == fgPkg }?.appName
                    ?: fgPkg.substringAfterLast('.')
                triggerLockdown(
                    child = matchedChild,
                    reason = LockReason.APP_TIME_UP,
                    extraNote = "Your $appLimitMin min on '$appLabel' is up for today!"
                )
                return
            }
        }

        // Check 3: 15-minute (configured) + 5-minute + 1-minute countdown warning banners
        val projectedUsed = matchedChild.effectiveUsedSecondsToday() + intervalSec
        val updatedChild = matchedChild.copy(usedSecondsToday = projectedUsed)
        val remainingMin = (updatedChild.remainingSeconds() / 60L).toInt()
        val warnThresholds = listOf(matchedChild.warningMinutesBeforeLock, 5, 1).distinct()
        val todayKey = java.time.LocalDate.now().toString()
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
        if (matchedChild.breakEnabled && now > parentOverrideUntilMs) {
            continuousUseSeconds += intervalSec.toLong()
            val breakAfterSec = matchedChild.breakAfterMinutes.coerceIn(5, 240) * 60L
            if (continuousUseSeconds >= breakAfterSec) {
                continuousUseSeconds = 0L
                val breakMins = matchedChild.breakDurationMinutes.coerceIn(1, 60)
                breakEndsAtMs = now + breakMins * 60_000L
                triggerLockdown(
                    child = matchedChild,
                    reason = LockReason.SHORT_BREAK,
                    extraNote = matchedChild.breakMessage.ifBlank {
                        "Break time! Drink a glass of water & exercise 5 min before continuing! 💧🤸"
                    },
                    countdownUntilMs = breakEndsAtMs
                )
            }
        }
    }

    private suspend fun captureSingleFrontCameraFrame(): Bitmap? = withTimeoutOrNull(5000L) {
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

        withContext(Dispatchers.Main) {
            overlayManager.show(
                childName = child?.name ?: "",
                reasonTitle = reasonTitle,
                message = extraNote ?: child?.mockingMessage ?: "Haha! Time's up! Go play outside!",
                style = style,
                wallpaper = child?.lockWallpaper ?: LockWallpaper.PINK_CHICKS,
                playSound = child?.soundEnabled ?: true,
                expectedPin = pin,
                countdownUntilMs = countdownUntilMs,
                mathRewardMinutes = if (reason == LockReason.TIME_UP && child != null && child.canClaimMathRewardToday()) {
                    child.mathRewardMinutes.coerceIn(5, 30)
                } else 0,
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
                    breakEndsAtMs = 0L
                    _status.value = _status.value.copy(isLocked = false, statusNote = "Break finished — unlocked!")
                    lifecycleScope.launch {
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
                        sendDeviceHeartbeat()
                    }
                },
                allowedPackages = child?.allowedPackages ?: emptyList(),
                onLaunchAllowedApp = { _ ->
                    _status.value = _status.value.copy(isLocked = false, statusNote = "In emergency/allowed app")
                },
                onParentUnlocked = {
                    // Grant 10-minute parent grace period so parent can use the phone immediately
                    val until = System.currentTimeMillis() + 10 * 60_000L
                    parentOverrideUntilMs = until
                    ChildLockAccessibilityService.parentAuthorizedUntilMs = until
                    _status.value = _status.value.copy(isLocked = false, statusNote = "Unlocked by parent PIN")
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

    private suspend fun sendDeviceHeartbeat() {
        val deviceId = repository.getOrCreateDeviceId()
        val existing = repository.devices.value.find { it.deviceId == deviceId }
        val existingRemoteLock = existing?.remoteForceLock ?: false
        val faceRecogReq = existing?.faceRecognitionRequired ?: repository.getLocalFaceRecognitionRequired()
        val activeChild = repository.children.value.find { it.id == currentActiveChildId }
        val activePkgs = queryAllActiveRunningPackages()
        val activeFriendlyNames = activePkgs.map { resolveFriendlyAppName(it) }
        val primaryApp = activeFriendlyNames.firstOrNull() ?: ""
        val device = ManagedDevice(
            deviceId = deviceId,
            deviceName = repository.getSavedDeviceName(),
            manufacturer = Build.MANUFACTURER,
            model = Build.MODEL,
            lastSeenTimestamp = System.currentTimeMillis(),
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
            installedApps = cachedInstalledApps,
            dailyUsageDate = java.time.LocalDate.now().toString(),
            dailyUsedSecondsByChild = repository.getLocalDeviceUsageByChildToday(),
            dailySlotBitsByChild = repository.getLocalDeviceSlotBitsByChildToday()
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

    /**
     * Returns ALL currently active / running user app packages:
     * 1. Every visible window on screen (Split-Screen + Floating/PiP YouTube + Game simultaneously!)
     * 2. Primary foreground app from Accessibility Service
     * 3. Apps active in UsageEvents over the last 2 minutes (e.g., background YouTube/music + game)
     */
    private fun queryAllActiveRunningPackages(): List<String> {
        val pkgs = linkedSetOf<String>()
        // 1. All visible split-screen / floating / PiP windows
        ChildLockAccessibilityService.visibleWindowPackages.forEach { pkg ->
            if (isReportableUserApp(pkg)) pkgs.add(pkg)
        }
        // 2. Primary foreground app
        val fg = ChildLockAccessibilityService.currentForegroundPackage
        if (isReportableUserApp(fg)) pkgs.add(fg)

        // 3. Recently active foreground & foreground-service apps (catches background YouTube + game!)
        try {
            val usm = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val now = System.currentTimeMillis()
            val events = usm.queryEvents(now - 2 * 60_000L, now)
            val event = android.app.usage.UsageEvents.Event()
            val activeFromEvents = linkedMapOf<String, Long>()
            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val pkg = event.packageName ?: continue
                if (!isReportableUserApp(pkg)) continue
                @Suppress("DEPRECATION")
                when (event.eventType) {
                    android.app.usage.UsageEvents.Event.ACTIVITY_RESUMED,
                    android.app.usage.UsageEvents.Event.MOVE_TO_FOREGROUND,
                    android.app.usage.UsageEvents.Event.FOREGROUND_SERVICE_START -> {
                        activeFromEvents[pkg] = event.timeStamp
                    }
                    android.app.usage.UsageEvents.Event.FOREGROUND_SERVICE_STOP -> {
                        activeFromEvents.remove(pkg)
                    }
                }
            }
            activeFromEvents.entries
                .sortedByDescending { it.value }
                .forEach { pkgs.add(it.key) }
        } catch (_: Exception) {
        }

        if (pkgs.isEmpty()) {
            val fallback = queryCurrentForegroundAppPackage()
            if (isReportableUserApp(fallback)) pkgs.add(fallback)
        }
        return pkgs.take(6).toList()
    }

    private fun isReportableUserApp(pkg: String): Boolean {
        if (pkg.isBlank() || pkg == packageName) return false
        if (pkg == "com.android.systemui") return false
        if (pkg.contains("inputmethod") || pkg.contains("keyboard")) return false
        if (pkg.contains("launcher") || pkg.endsWith(".home")) return false
        return true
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
            var fgsType = ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            val hasMic = ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (hasMic) {
                fgsType = fgsType or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            }
            startForeground(
                NOTIFICATION_ID,
                notification,
                fgsType
            )
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            )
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

    override fun onDestroy() {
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
