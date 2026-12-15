package com.cray.childcare.child.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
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
    private val shownWarningsToday = mutableSetOf<String>()

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> isScreenInteractive = false
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> isScreenInteractive = true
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
            ACTION_STOP_SERVICE -> {
                ChildLockAccessibilityService.onProhibitedAppDetected = null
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
            repository.devices.collectLatest { devices ->
                val me = devices.find { it.deviceId == deviceId } ?: return@collectLatest
                // Also keep local faceRecognitionRequired synced if Admin changes it remotely
                repository.saveLocalFaceRecognitionRequired(me.faceRecognitionRequired)
                LauncherIconHelper.setIconHidden(applicationContext, me.iconHidden)
                if (me.remoteForceLock && !overlayManager.isShowing) {
                    val activeChild = repository.children.value.find { it.id == currentActiveChildId }
                    triggerLockdown(
                        child = activeChild,
                        reason = LockReason.REMOTE_LOCK
                    )
                } else if (!me.remoteForceLock && overlayManager.isShowing) {
                    val activeChild = repository.children.value.find { it.id == currentActiveChildId }
                    if (activeChild == null || !activeChild.shouldLockNow()) {
                        withContext(Dispatchers.Main) { overlayManager.dismiss() }
                        _status.value = _status.value.copy(isLocked = false)
                    }
                }
            }
        }

        // React immediately when parent grants +15 min, updates blocked apps, or unlocks/locks the active child
        lifecycleScope.launch {
            repository.children.collectLatest { children ->
                updateBlockedPackagesGuard(children)
                val active = children.find { it.id == currentActiveChildId } ?: return@collectLatest
                if (active.shouldLockNow() && System.currentTimeMillis() > parentOverrideUntilMs) {
                    if (!overlayManager.isShowing) {
                        triggerLockdown(active, active.currentLockReason())
                    } else {
                        // Live-update lock screen text whenever parent edits it in CRayAdmin!
                        overlayManager.updateMessage(active.mockingMessage)
                    }
                } else if (!active.shouldLockNow() && overlayManager.isShowing) {
                    val myDevice = repository.devices.value.find { it.deviceId == deviceId }
                    if (myDevice?.remoteForceLock != true) {
                        withContext(Dispatchers.Main) { overlayManager.dismiss() }
                        _status.value = _status.value.copy(isLocked = false)
                    }
                }
            }
        }
    }

    private fun startMonitoringLoop() {
        lifecycleScope.launch {
            while (isActive) {
                val intervalSec = repository.settings.value.checkIntervalSeconds.coerceIn(5, 120)
                try {
                    if (isScreenInteractive && !overlayManager.isShowing) {
                        runSingleFaceCheck(intervalSec)
                    }
                    sendDeviceHeartbeat()
                } catch (e: Exception) {
                    Log.e(TAG, "Monitoring tick error", e)
                }
                delay(intervalSec * 1000L)
            }
        }
    }

    private suspend fun runSingleFaceCheck(intervalSec: Int) {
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
        val fgPkg = queryCurrentForegroundAppPackage()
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

        // Skip blocking if child is in an Always-Allowed / Emergency app
        val isWhitelisted = fgPkg.isNotBlank() && matchedChild.allowedPackages.contains(fgPkg)
        if (isWhitelisted) return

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
        extraNote: String? = null
    ) {
        val reasonTitle = when (reason) {
            LockReason.TIME_UP -> "Screen Time Over!"
            LockReason.BEDTIME -> "Bedtime Lockdown"
            LockReason.REMOTE_LOCK -> "Locked by Parent"
            LockReason.PROHIBITED_APP -> "App Blocked!"
            LockReason.APP_TIME_UP -> "App Time Limit Reached!"
            LockReason.CAMERA_TAMPER -> "Camera Covered!"
            LockReason.NONE -> "Device Locked"
        }
        val eventType = when (reason) {
            LockReason.TIME_UP -> ActivityEventType.LOCKED_TIME_UP
            LockReason.BEDTIME -> ActivityEventType.LOCKED_BEDTIME
            LockReason.PROHIBITED_APP -> ActivityEventType.BLOCKED_APP_OPENED
            LockReason.APP_TIME_UP -> ActivityEventType.APP_LIMIT_REACHED
            LockReason.CAMERA_TAMPER -> ActivityEventType.CAMERA_COVERED_TAMPER
            else -> ActivityEventType.LOCKED_REMOTE
        }

        val pin = repository.settings.value.parentPin
        val style = if (reason == LockReason.BEDTIME) {
            MockingStyle.SLEEPY_OWL
        } else {
            child?.mockingStyle ?: MockingStyle.TONGUE_OUT
        }

        withContext(Dispatchers.Main) {
            overlayManager.show(
                childName = child?.name ?: "",
                reasonTitle = reasonTitle,
                message = extraNote ?: child?.mockingMessage ?: "Haha! Time's up! Go play outside!",
                style = style,
                wallpaper = child?.lockWallpaper ?: LockWallpaper.PINK_CHICKS,
                playSound = child?.soundEnabled ?: true,
                expectedPin = pin,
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
            currentForegroundApp = queryCurrentForegroundAppPackage().substringAfterLast('.'),
            batteryPercent = getBatteryPercent(),
            cameraMonitoringActive = faceRecogReq,
            faceRecognitionRequired = faceRecogReq,
            assignedChildId = existing?.assignedChildId,
            assignedChildName = existing?.assignedChildName,
            iconHidden = LauncherIconHelper.isIconHidden(applicationContext),
            installedApps = cachedInstalledApps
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

    private fun queryCurrentForegroundAppPackage(): String {
        return try {
            val usm = getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val now = System.currentTimeMillis()
            val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - 60_000L, now)
            stats?.maxByOrNull { it.lastTimeUsed }?.packageName ?: ""
        } catch (_: Exception) {
            ""
        }
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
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
        ChildLockAccessibilityService.blockedPackages = emptySet()
        overlayManager.dismiss()
        repository.stopListening()
        faceEngine.close()
        cameraExecutor.shutdown()
        _status.value = MonitorStatus(running = false, statusNote = "Stopped")
    }
}
