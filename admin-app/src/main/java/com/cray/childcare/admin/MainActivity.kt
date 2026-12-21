package com.cray.childcare.admin

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.fragment.app.FragmentActivity
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MoreTime
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Message
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.cray.childcare.shared.data.FamilyRepository
import com.cray.childcare.shared.face.FaceEnrollmentScreen
import com.cray.childcare.shared.model.ActivityEventType
import com.cray.childcare.shared.model.ActivityLog
import com.cray.childcare.shared.model.AllowedTimeWindow
import com.cray.childcare.shared.model.ChildProfile
import com.cray.childcare.shared.model.DeviceCommandType
import com.cray.childcare.shared.model.FamilySettings
import com.cray.childcare.shared.model.InstalledAppInfo
import com.cray.childcare.shared.model.LockWallpaper
import com.cray.childcare.shared.model.ManagedDevice
import com.cray.childcare.shared.model.MathDifficulty
import com.cray.childcare.shared.model.MockingStyle
import com.cray.childcare.shared.model.ReviewSheet
import com.cray.childcare.shared.model.RewardMode
import com.cray.childcare.shared.model.TimeRequestStatus
import com.cray.childcare.shared.model.VoiceAnnouncement
import com.cray.childcare.shared.ui.AdviceTone
import com.cray.childcare.shared.ui.AppUsageSlice
import com.cray.childcare.shared.ui.CRayTheme
import com.cray.childcare.shared.ui.MockingFaceCanvas
import com.cray.childcare.shared.ui.MockingSoundPlayer
import com.cray.childcare.shared.ui.PdfSheetHelper
import com.cray.childcare.shared.ui.ProfilePhotoHelper
import com.cray.childcare.shared.ui.UsagePeriod
import com.cray.childcare.shared.ui.UsageReportData
import com.cray.childcare.shared.ui.UsageReportPdfExporter
import com.cray.childcare.shared.ui.VoiceAnnouncementPlayer
import com.cray.childcare.shared.ui.VoiceRecorderHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            CRayTheme {
                AdminAppRoot()
            }
        }
    }
}

private enum class AdminTab(val label: String) {
    CHILDREN("Children"),
    DEVICES("Devices"),
    ACTIVITY("Activity"),
    SETTINGS("Settings")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AdminAppRoot() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repository = remember { FamilyRepository(context, isAdminHost = true) }
    val wifiIp = remember { repository.getLocalWifiIp() }

    val children by repository.children.collectAsState()
    val devices by repository.devices.collectAsState()
    val cachedInstalledApps by repository.cachedInstalledApps.collectAsState()
    val logs by repository.logs.collectAsState()
    val settings by repository.settings.collectAsState()
    val cloudRestConnected by repository.cloudRestConnected.collectAsState()
    val syncStatusMessage by repository.syncStatusMessage.collectAsState()

    var familyCode by remember { mutableStateOf(repository.getSavedFamilyCode()) }
    var wifiOnlyMode by remember { mutableStateOf(repository.isWifiOnlyMode()) }
    var adminAppLockEnabled by remember { mutableStateOf(repository.isAdminAppLockEnabled()) }
    var adminUnlocked by remember { mutableStateOf(!repository.isAdminAppLockEnabled()) }
    var dismissedLowBatteryIds by remember { mutableStateOf(setOf<String>()) }
    var currentTab by remember { mutableStateOf(AdminTab.CHILDREN) }
    var editingChild by remember { mutableStateOf<ChildProfile?>(null) }
    var enrollingChild by remember { mutableStateOf<ChildProfile?>(null) }
    var managingAppsChild by remember { mutableStateOf<ChildProfile?>(null) }
    var messagingChild by remember { mutableStateOf<ChildProfile?>(null) }
    var extendingChild by remember { mutableStateOf<ChildProfile?>(null) }
    var callingTarget by remember { mutableStateOf<Pair<ChildProfile, ManagedDevice?>?>(null) }
    var broadcastMsgChild by remember { mutableStateOf<ChildProfile?>(null) }
    var starsChild by remember { mutableStateOf<ChildProfile?>(null) }
    var resettingChild by remember { mutableStateOf<ChildProfile?>(null) }
    var deletingChild by remember { mutableStateOf<ChildProfile?>(null) }
    var photoPickingChild by remember { mutableStateOf<ChildProfile?>(null) }
    val adminOpenedAtMs = remember { System.currentTimeMillis() }
    var lastPlayedChildReplyId by remember { mutableStateOf("") }
    var incomingChildReply by remember { mutableStateOf<Pair<ChildProfile, VoiceAnnouncement>?>(null) }

    // Automatically play child's real voice talk-back reply on Mom & Dad's phones!
    LaunchedEffect(children) {
        val newest = children
            .mapNotNull { c -> c.latestChildVoiceReply?.let { c to it } }
            .maxByOrNull { it.second.timestamp }
        if (newest != null) {
            val (child, reply) = newest
            if (reply.id != lastPlayedChildReplyId &&
                reply.timestamp >= adminOpenedAtMs - 15_000L &&
                reply.audioPcmGzipBase64.isNotBlank()
            ) {
                lastPlayedChildReplyId = reply.id
                incomingChildReply = child to reply
                VoiceAnnouncementPlayer.playRealVoice(
                    context = context,
                    audioPcmGzipBase64 = reply.audioPcmGzipBase64,
                    sampleRate = reply.sampleRate
                )
            }
        }
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            Toast.makeText(context, "Camera permission needed to enroll face", Toast.LENGTH_SHORT).show()
        }
    }

    val childPhotoPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        val target = photoPickingChild
        photoPickingChild = null
        if (uri != null && target != null) {
            scope.launch {
                val encoded = withContext(Dispatchers.IO) {
                    ProfilePhotoHelper.encodeUriToBase64(context, uri)
                }
                if (encoded != null) {
                    val latest = children.find { it.id == target.id } ?: target
                    repository.saveChild(
                        latest.copy(
                            profilePhotoBase64 = encoded,
                            profilePhotoUpdatedAtMs = System.currentTimeMillis()
                        )
                    )
                    Toast.makeText(context, "Updated ${latest.name}'s profile photo!", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, "Could not load selected photo", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    LaunchedEffect(Unit) {
        AdminAlertNotifier.ensureChannel(context)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    LaunchedEffect(logs) {
        AdminAlertNotifier.processIncomingLogs(context, logs)
    }

    LaunchedEffect(familyCode) {
        if (familyCode.isNotBlank()) {
            repository.startListening(familyCode)
        }
    }

    // Optional Parent App Lock (Fingerprint / Face Unlock / Device PIN-Password / Parent PIN)
    if (adminAppLockEnabled && !adminUnlocked && familyCode.isNotBlank()) {
        AdminAppLockGate(
            expectedParentPin = settings.parentPin,
            onUnlocked = { adminUnlocked = true }
        )
        return
    }

    // Onboarding screen if no Family Code is set up yet
    if (familyCode.isBlank()) {
        OnboardingScreen(
            repository = repository,
            onFamilyReady = { code ->
                familyCode = code
            }
        )
        return
    }

    // Full-screen CameraX face enrollment
    enrollingChild?.let { child ->
        FaceEnrollmentScreen(
            childName = child.name,
            onCompleted = { embeddings ->
                scope.launch {
                    repository.saveChild(child.copy(faceEmbeddings = embeddings))
                    Toast.makeText(
                        context,
                        "${child.name}'s face saved & synced to all devices!",
                        Toast.LENGTH_SHORT
                    ).show()
                    enrollingChild = null
                }
            },
            onCancel = { enrollingChild = null }
        )
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Image(
                            painter = painterResource(com.cray.childcare.shared.R.drawable.cray_logo),
                            contentDescription = "CRay Logo",
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(8.dp))
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text("CRayAdmin", color = Color.White, fontWeight = FontWeight.Bold)
                            Text(
                                text = when {
                                    wifiOnlyMode ->
                                        "Family: $familyCode • Wi-Fi Only (${wifiIp.ifBlank { "Ready" }})"
                                    repository.isCloudAvailable || cloudRestConnected ->
                                        "Family: $familyCode • Cloud Sync (4G/5G & Wi-Fi)"
                                    else ->
                                        "Family: $familyCode • Wi-Fi: ${wifiIp.ifBlank { "Ready" }}"
                                },
                                color = Color.White.copy(alpha = 0.85f),
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                },
                actions = {
                    IconButton(
                        onClick = {
                            scope.launch {
                                repository.refreshNow()
                                Toast.makeText(context, "Refreshing devices & usage...", Toast.LENGTH_SHORT).show()
                            }
                        }
                    ) {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = "Refresh",
                            tint = Color.White
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary
                )
            )
        },
        floatingActionButton = {
            if (currentTab == AdminTab.CHILDREN) {
                FloatingActionButton(
                    onClick = {
                        val palette = listOf(0xFF5B4FE8, 0xFFFF7043, 0xFF00A896, 0xFFE91E63, 0xFF3F51B5)
                        editingChild = ChildProfile(
                            name = "",
                            avatarColorHex = palette[children.size % palette.size]
                        )
                    }
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Add Child")
                }
            }
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = currentTab == AdminTab.CHILDREN,
                    onClick = { currentTab = AdminTab.CHILDREN },
                    icon = { Icon(Icons.Default.People, contentDescription = null) },
                    label = { Text("Children") }
                )
                NavigationBarItem(
                    selected = currentTab == AdminTab.DEVICES,
                    onClick = { currentTab = AdminTab.DEVICES },
                    icon = { Icon(Icons.Default.Devices, contentDescription = null) },
                    label = { Text("Devices") }
                )
                NavigationBarItem(
                    selected = currentTab == AdminTab.ACTIVITY,
                    onClick = { currentTab = AdminTab.ACTIVITY },
                    icon = { Icon(Icons.Default.History, contentDescription = null) },
                    label = { Text("Activity") }
                )
                NavigationBarItem(
                    selected = currentTab == AdminTab.SETTINGS,
                    onClick = { currentTab = AdminTab.SETTINGS },
                    icon = { Icon(Icons.Default.Settings, contentDescription = null) },
                    label = { Text("Settings") }
                )
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            // Global Lock / Unlock Bar with confirmation (visible on Children & Devices tabs)
            if (currentTab == AdminTab.CHILDREN || currentTab == AdminTab.DEVICES) {
                var pendingGlobalLock by remember { mutableStateOf<Pair<Boolean, Long>?>(null) }
                var confirmGlobalLock by remember { mutableStateOf<Boolean?>(null) }
                var confirmStudyMode by remember { mutableStateOf<Boolean?>(null) }
                var selectedStudyMinutes by remember { mutableIntStateOf(45) }
                var confirmFamilyMode by remember { mutableStateOf<Boolean?>(null) }
                var selectedFamilyMinutes by remember { mutableIntStateOf(30) }
                val onlineDevices = devices.filter { it.isOnline() }
                LaunchedEffect(devices, pendingGlobalLock) {
                    val p = pendingGlobalLock ?: return@LaunchedEffect
                    val now = System.currentTimeMillis()
                    if (now - p.second > 8_000L || onlineDevices.isEmpty()) {
                        pendingGlobalLock = null
                        return@LaunchedEffect
                    }
                    val confirmed = if (p.first) onlineDevices.all { it.isLocked } else onlineDevices.none { it.isLocked }
                    if (confirmed) {
                        pendingGlobalLock = null
                    } else {
                        kotlinx.coroutines.delay(1000L)
                        if (System.currentTimeMillis() - p.second > 8_000L) pendingGlobalLock = null
                    }
                }
                val anyLocked = devices.any { it.isLocked } ||
                    children.any { it.effectiveForceLocked() } ||
                    devices.any { d ->
                        val linked = children.find { it.id == d.activeChildId || it.id == d.assignedChildId } ?: children.firstOrNull()
                        d.effectiveRemoteForceLock(linked)
                    }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val lockingAll = pendingGlobalLock?.first == true
                    val unlockingAll = pendingGlobalLock?.first == false
                    Button(
                        onClick = { confirmGlobalLock = true },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (lockingAll) Color(0xFFF57C00) else Color(0xFFD32F2F)
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                    ) {
                        Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (lockingAll) "LOCKING ALL..." else "LOCK ALL NOW", fontWeight = FontWeight.Bold)
                    }
                    Button(
                        onClick = { confirmGlobalLock = false },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = when {
                                unlockingAll -> Color(0xFFF57C00)
                                anyLocked -> Color(0xFF2E7D32)
                                else -> Color(0xFF546E7A)
                            }
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                    ) {
                        Icon(Icons.Default.LockOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (unlockingAll) "UNLOCKING..." else "UNLOCK ALL", fontWeight = FontWeight.Bold)
                    }
                }

                confirmGlobalLock?.let { targetLocked ->
                    AlertDialog(
                        onDismissRequest = { confirmGlobalLock = null },
                        title = {
                            Text(
                                if (targetLocked) "🔒 Lock All Devices?" else "🔓 Unlock All Devices?",
                                fontWeight = FontWeight.Bold
                            )
                        },
                        text = {
                            Text(
                                if (targetLocked) "Lock all children's devices right now?"
                                else "Unlock all children's devices right now?"
                            )
                        },
                        confirmButton = {
                            Button(
                                onClick = {
                                    confirmGlobalLock = null
                                    scope.launch {
                                        if (onlineDevices.isNotEmpty()) {
                                            pendingGlobalLock = targetLocked to System.currentTimeMillis()
                                        }
                                        repository.setAllDevicesLocked(targetLocked)
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = if (targetLocked) Color(0xFFD32F2F) else Color(0xFF2E7D32)
                                )
                            ) {
                                Text(if (targetLocked) "Lock All" else "Unlock All", fontWeight = FontWeight.Bold)
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { confirmGlobalLock = null }) { Text("Cancel") }
                        }
                    )
                }

                // Compact One-Tap Routine Strip on Children tab: Study Mode (45m) & Family/Dinner Mode (30m)
                if (currentTab == AdminTab.CHILDREN && children.isNotEmpty()) {
                    val nowMs = System.currentTimeMillis()
                    val activeStudyUntil = children.maxOfOrNull { it.studyModeUntilMs } ?: 0L
                    val activeFamilyUntil = children.maxOfOrNull { it.familyModeUntilMs } ?: 0L
                    val studyActive = activeStudyUntil > nowMs
                    val familyActive = activeFamilyUntil > nowMs
                    val studyRemMin = (((activeStudyUntil - nowMs) / 60_000L) + 1L).coerceAtLeast(1L)
                    val familyRemMin = (((activeFamilyUntil - nowMs) / 60_000L) + 1L).coerceAtLeast(1L)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                            .padding(horizontal = 16.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { confirmStudyMode = !studyActive },
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (studyActive) Color(0xFFE0F2F1) else Color.Transparent
                            ),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.weight(1f).height(32.dp)
                        ) {
                            Text(
                                text = if (studyActive) "📚 Study ON (${studyRemMin}m) ✕" else "📚 Study Mode",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (studyActive) Color(0xFF00695C) else MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = { confirmFamilyMode = !familyActive },
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (familyActive) Color(0xFFFFF3E0) else Color.Transparent
                            ),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.weight(1f).height(32.dp)
                        ) {
                            Text(
                                text = if (familyActive) "🍽️ Family ON (${familyRemMin}m) ✕" else "🍽️ Family Time",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (familyActive) Color(0xFFE65100) else MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    confirmStudyMode?.let { enableStudy ->
                        AlertDialog(
                            onDismissRequest = { confirmStudyMode = null },
                            title = {
                                Text(
                                    if (enableStudy) "📚 Start Study Mode" else "📚 End Study Mode?",
                                    fontWeight = FontWeight.Bold
                                )
                            },
                            text = {
                                if (enableStudy) {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(
                                            "Only Free/Study apps will be allowed for all children.",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                        Text(
                                            "Duration: $selectedStudyMinutes min",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = Color(0xFF00695C)
                                        )
                                        Slider(
                                            value = selectedStudyMinutes.toFloat(),
                                            onValueChange = { selectedStudyMinutes = ((it.toInt() / 5) * 5).coerceIn(10, 180) },
                                            valueRange = 10f..180f
                                        )
                                        val presets = listOf(listOf(15, 30, 45), listOf(60, 90, 120))
                                        presets.forEach { rowMins ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                rowMins.forEach { m ->
                                                    val sel = selectedStudyMinutes == m
                                                    OutlinedButton(
                                                        onClick = { selectedStudyMinutes = m },
                                                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                                                        modifier = Modifier.weight(1f).height(32.dp)
                                                    ) {
                                                        Text(
                                                            "${if (sel) "✓ " else ""}${m}m",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                } else {
                                    Text("Turn off Study Mode for all children now?")
                                }
                            },
                            confirmButton = {
                                Button(
                                    onClick = {
                                        confirmStudyMode = null
                                        val mins = selectedStudyMinutes.coerceIn(10, 180)
                                        scope.launch {
                                            if (enableStudy) {
                                                repository.setStudyModeForAll(mins)
                                                Toast.makeText(context, "📚 Study Mode ON (${mins}m) — Only Free/Study apps allowed!", Toast.LENGTH_SHORT).show()
                                            } else {
                                                repository.setStudyModeForAll(0)
                                                Toast.makeText(context, "📚 Study Mode turned OFF", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (enableStudy) Color(0xFF00695C) else Color(0xFF546E7A)
                                    )
                                ) {
                                    Text(
                                        if (enableStudy) "Start (${selectedStudyMinutes}m)" else "Turn OFF",
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            },
                            dismissButton = {
                                TextButton(onClick = { confirmStudyMode = null }) { Text("Cancel") }
                            }
                        )
                    }

                    confirmFamilyMode?.let { enableFamily ->
                        AlertDialog(
                            onDismissRequest = { confirmFamilyMode = null },
                            title = {
                                Text(
                                    if (enableFamily) "🍽️ Start Family Time" else "🔓 End Family Time?",
                                    fontWeight = FontWeight.Bold
                                )
                            },
                            text = {
                                if (enableFamily) {
                                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(
                                            "Lock all children's devices for Family / Dinner Time (auto-unlocks when finished).",
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                        Text(
                                            "Duration: $selectedFamilyMinutes min",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = Color(0xFFE65100)
                                        )
                                        Slider(
                                            value = selectedFamilyMinutes.toFloat(),
                                            onValueChange = { selectedFamilyMinutes = ((it.toInt() / 5) * 5).coerceIn(10, 180) },
                                            valueRange = 10f..180f
                                        )
                                        val presets = listOf(listOf(15, 30, 45), listOf(60, 90, 120))
                                        presets.forEach { rowMins ->
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                rowMins.forEach { m ->
                                                    val sel = selectedFamilyMinutes == m
                                                    OutlinedButton(
                                                        onClick = { selectedFamilyMinutes = m },
                                                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                                                        modifier = Modifier.weight(1f).height(32.dp)
                                                    ) {
                                                        Text(
                                                            "${if (sel) "✓ " else ""}${m}m",
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                } else {
                                    Text("End Family Time and unlock all devices now?")
                                }
                            },
                            confirmButton = {
                                Button(
                                    onClick = {
                                        confirmFamilyMode = null
                                        val mins = selectedFamilyMinutes.coerceIn(10, 180)
                                        scope.launch {
                                            if (enableFamily) {
                                                repository.setFamilyModeForAll(mins)
                                                Toast.makeText(context, "🍽️ Family / Dinner Mode ON (${mins}m — auto-unlocks!)", Toast.LENGTH_SHORT).show()
                                            } else {
                                                repository.setFamilyModeForAll(0)
                                                Toast.makeText(context, "🍽️ Family Mode ended — unlocked!", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (enableFamily) Color(0xFFE65100) else Color(0xFF2E7D32)
                                    )
                                ) {
                                    Text(
                                        if (enableFamily) "Start (${selectedFamilyMinutes}m)" else "End & Unlock",
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            },
                            dismissButton = {
                                TextButton(onClick = { confirmFamilyMode = null }) { Text("Cancel") }
                            }
                        )
                    }
                }
            }

            // Live incoming child "Ask for More Time" request banner (1-tap Approve / Deny)
            val pendingTimeReq = children.firstNotNullOfOrNull { c ->
                val r = c.latestTimeRequest
                if (r != null &&
                    r.status == TimeRequestStatus.PENDING &&
                    (System.currentTimeMillis() - r.timestamp) < 12 * 3600_000L
                ) c to r else null
            }
            pendingTimeReq?.let { (reqChild, req) ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFE3F2FD)),
                    elevation = CardDefaults.cardElevation(4.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "🙋 ${reqChild.name} asks for +${req.requestedMinutes}m",
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF0D47A1),
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                "\"${req.reason}\" (${req.deviceName})",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF1565C0),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Button(
                                onClick = {
                                    scope.launch {
                                        repository.respondToTimeRequest(reqChild, approve = true)
                                        Toast.makeText(context, "Approved +${req.requestedMinutes}m for ${reqChild.name}!", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32)),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.height(32.dp)
                            ) { Text("✓ Allow", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        repository.respondToTimeRequest(reqChild, approve = false)
                                        Toast.makeText(context, "Declined ${reqChild.name}'s request", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.height(32.dp)
                            ) { Text("✕", fontSize = 11.sp, color = Color(0xFFC62828), fontWeight = FontWeight.Bold) }
                        }
                    }
                }
            }

            // Live "New App Installed" Alert Banner (1-tap Block / Allow)
            val newAppAlert = devices.firstNotNullOfOrNull { dev ->
                dev.newlyInstalledApps.firstOrNull()?.let { app -> dev to app }
            }
            newAppAlert?.let { (alertDev, newApp) ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF8E1)),
                    elevation = CardDefaults.cardElevation(4.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "🆕 New App on ${alertDev.deviceName}",
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFFE65100),
                                style = MaterialTheme.typography.labelLarge
                            )
                            Text(
                                "${newApp.appName} (${newApp.packageName})",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF795548),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Button(
                                onClick = {
                                    scope.launch {
                                        repository.resolveNewAppAlert(alertDev, newApp, blockApp = true)
                                        Toast.makeText(context, "Blocked ${newApp.appName}!", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFC62828)),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.height(32.dp)
                            ) { Text("Block", fontSize = 11.sp, fontWeight = FontWeight.Bold) }
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        repository.resolveNewAppAlert(alertDev, newApp, blockApp = false)
                                        Toast.makeText(context, "Allowed ${newApp.appName}", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                modifier = Modifier.height(32.dp)
                            ) { Text("Allow", fontSize = 11.sp) }
                        }
                    }
                }
            }

            // Live incoming child talk-back voice reply banner!
            incomingChildReply?.let { (replyChild, replyVoice) ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFE0F2F1)),
                    elevation = CardDefaults.cardElevation(4.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "👧 ${replyChild.name} talked back!",
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF00695C),
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                "Tap Replay to listen again or Reply to talk back",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF004D40)
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            OutlinedButton(
                                onClick = {
                                    VoiceAnnouncementPlayer.playRealVoice(
                                        context = context,
                                        audioPcmGzipBase64 = replyVoice.audioPcmGzipBase64,
                                        sampleRate = replyVoice.sampleRate
                                    )
                                },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text("🔊 Replay", style = MaterialTheme.typography.labelSmall)
                            }
                            Button(
                                onClick = {
                                    val replyDev = devices.find {
                                        it.isOnline() && (it.activeChildId == replyChild.id || it.assignedChildId == replyChild.id)
                                    }
                                    callingTarget = replyChild to replyDev
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00897B)),
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Text("🎤 Reply", style = MaterialTheme.typography.labelSmall)
                            }
                            IconButton(
                                onClick = { incomingChildReply = null },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Text("✕", fontWeight = FontWeight.Bold, color = Color(0xFF00695C))
                            }
                        }
                    }
                }
            }

            // Low Battery Alert Banner (< 15%) for any online child device
            val lowBatteryDevices = devices.filter {
                it.isOnline() && it.batteryPercent in 1..15 && it.deviceId !in dismissedLowBatteryIds
            }
            if (lowBatteryDevices.isNotEmpty()) {
                val names = lowBatteryDevices.joinToString(", ") { "${it.deviceName} (${it.batteryPercent}%)" }
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFFFEBEE)),
                    elevation = CardDefaults.cardElevation(3.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "🔋 Low Battery Alert!",
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFFC62828),
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                "$names — plug in charger soon!",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFB71C1C)
                            )
                        }
                        IconButton(
                            onClick = {
                                dismissedLowBatteryIds = dismissedLowBatteryIds + lowBatteryDevices.map { it.deviceId }
                            },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Text("✕", fontWeight = FontWeight.Bold, color = Color(0xFFC62828))
                        }
                    }
                }
            }

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (currentTab) {
                AdminTab.CHILDREN -> ChildrenTab(
                    children = children,
                    devices = devices,
                    onExtendTime = { extendingChild = it },
                    onToggleLock = { child, targetLocked, lockReasonMsg ->
                        scope.launch {
                            repository.setChildForceLock(child, targetLocked, lockReasonMsg)
                        }
                    },
                    onEdit = { editingChild = it },
                    onDelete = { deletingChild = it },
                    onManageBlockedApps = { managingAppsChild = it },
                    onSendLockMessage = { messagingChild = it },
                    onCallAllChildDevices = { callingTarget = it to null },
                    onMsgAllChildDevices = { broadcastMsgChild = it },
                    onOpenStars = { starsChild = it },
                    onResetToday = { resettingChild = it },
                    onPickPhoto = { child ->
                        photoPickingChild = child
                        childPhotoPickerLauncher.launch("image/*")
                    },
                    onEnrollFace = { child ->
                        val granted = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.CAMERA
                        ) == PackageManager.PERMISSION_GRANTED
                        if (granted) {
                            enrollingChild = child
                        } else {
                            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                        }
                    }
                )

                AdminTab.DEVICES -> DevicesTab(
                    devices = devices,
                    children = children,
                    familyCode = familyCode,
                    syncStatus = syncStatusMessage,
                    onToggleRemoteLock = { device, targetLocked ->
                        scope.launch {
                            repository.setDeviceRemoteForceLock(device, targetLocked)
                        }
                    },
                    onToggleIconHidden = { device ->
                        scope.launch {
                            val nextHidden = !device.iconHidden
                            repository.updateDeviceStatus(device.copy(iconHidden = nextHidden))
                            Toast.makeText(
                                context,
                                if (nextHidden) "Hiding CRayChild icon on ${device.deviceName}"
                                else "Showing CRayChild icon on ${device.deviceName}",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    },
                    onToggleUninstallProtected = { device, nextProtected ->
                        scope.launch {
                            repository.updateDeviceStatus(device.copy(uninstallProtected = nextProtected))
                            Toast.makeText(
                                context,
                                if (nextProtected) "🛡️ Uninstall protection ENABLED on ${device.deviceName}"
                                else "⚠️ Uninstall protection DISABLED on ${device.deviceName} — ready to uninstall",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    },
                    onUpdateDeviceMode = { device, requireFace, assignedChild ->
                        scope.launch {
                            repository.updateDeviceStatus(
                                device.copy(
                                    faceRecognitionRequired = requireFace,
                                    assignedChildId = assignedChild?.id,
                                    assignedChildName = assignedChild?.name
                                )
                            )
                            Toast.makeText(
                                context,
                                if (requireFace) "${device.deviceName}: Face Recognition ON (Shared Phone)"
                                else "${device.deviceName}: Dedicated Tablet (${assignedChild?.name ?: "Auto"})",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    },
                    onDeleteDevice = { device ->
                        scope.launch {
                            repository.deleteDevice(device.deviceId)
                            Toast.makeText(context, "Removed ${device.deviceName}", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onVoiceCall = { child, device -> callingTarget = child to device },
                    onVideoCall = { device ->
                        if (repository.isWifiOnlyMode()) {
                            Toast.makeText(
                                context,
                                "Turn off Wi-Fi Only Mode in Settings to use Live Video Call",
                                Toast.LENGTH_LONG
                            ).show()
                        } else {
                            val callId = java.util.UUID.randomUUID().toString()
                            scope.launch {
                                repository.sendDeviceCommand(device, DeviceCommandType.START_VIDEO_CALL, callId)
                            }
                            context.startActivity(
                                com.cray.childcare.shared.ui.VideoCallActivity.createIntent(
                                    context = context,
                                    callId = callId,
                                    familyCode = familyCode,
                                    cloudUrl = repository.getSavedCloudSyncUrl(),
                                    isCaller = true,
                                    peerName = device.deviceName
                                )
                            )
                        }
                    },
                    onSendCommand = { device, cmdType, msg ->
                        scope.launch {
                            repository.sendDeviceCommand(device, cmdType, msg)
                            val label = when (cmdType) {
                                DeviceCommandType.STOP_CURRENT_APP -> "Stopping current app on ${device.deviceName}..."
                                DeviceCommandType.VOLUME_UP -> "Volume + sent to ${device.deviceName}"
                                DeviceCommandType.VOLUME_DOWN -> "Volume - sent to ${device.deviceName}"
                                DeviceCommandType.VOLUME_MUTE -> "Muted ${device.deviceName}"
                                DeviceCommandType.SHOW_MESSAGE -> "Message sent to ${device.deviceName}!"
                                DeviceCommandType.RING_DEVICE -> "🔔 Ringing ${device.deviceName} (even if muted)!"
                                DeviceCommandType.UNLOCK_NOW -> "Unlocked ${device.deviceName} (15m override)"
                                DeviceCommandType.START_VIDEO_CALL -> "📹 Starting Video Call with ${device.deviceName}..."
                                DeviceCommandType.NONE -> ""
                            }
                            if (label.isNotBlank()) {
                                Toast.makeText(context, label, Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                )

                AdminTab.ACTIVITY -> ActivityAndReportsTab(
                    children = children,
                    devices = devices,
                    cachedInstalledApps = cachedInstalledApps,
                    logs = logs,
                    onLowerLimit = { child, deltaMins ->
                        scope.launch {
                            val todayKey = ChildProfile.dayOfWeekKey()
                            val perDay = child.effectivePerDayLimitMinutes()
                            val currentTodayLimit = child.effectiveDailyLimitMinutes()
                            val nextLimit = (currentTodayLimit - deltaMins).coerceAtLeast(15)
                            val updatedChild = if (perDay.isNotEmpty()) {
                                child.copy(perDayLimitMinutes = perDay + (todayKey to nextLimit))
                            } else {
                                child.copy(dailyLimitMinutes = nextLimit)
                            }
                            repository.saveChild(updatedChild)
                            Toast.makeText(
                                context,
                                "Lowered ${child.name}'s daily limit to ${nextLimit}m!",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    },
                    onAwardAdviceStar = { child ->
                        scope.launch {
                            repository.awardStar(child, "Great healthy screen-time habits! 🌟")
                            Toast.makeText(
                                context,
                                "⭐ Awarded +1 star to ${child.name}!",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                )

                AdminTab.SETTINGS -> SettingsTab(
                    settings = settings.copy(familyCode = familyCode),
                    isCloudAvailable = repository.isCloudAvailable || cloudRestConnected,
                    wifiOnlyMode = wifiOnlyMode,
                    wifiIp = wifiIp,
                    adminAppLockEnabled = adminAppLockEnabled,
                    onToggleAdminAppLock = { enabled ->
                        adminAppLockEnabled = enabled
                        repository.setAdminAppLockEnabled(enabled)
                        Toast.makeText(
                            context,
                            if (enabled) "CRayAdmin App Lock ON (Biometric / PIN / Password)"
                            else "CRayAdmin App Lock OFF",
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    onToggleWifiOnlyMode = { enabled ->
                        wifiOnlyMode = enabled
                        repository.setWifiOnlyMode(enabled)
                        repository.startListening(familyCode)
                        if (!enabled) {
                            scope.launch {
                                repository.saveSettings(settings.copy(familyCode = familyCode))
                                children.forEach { repository.saveChild(it) }
                            }
                        }
                        Toast.makeText(
                            context,
                            if (enabled) "Wi-Fi Only Mode enabled (no cloud needed!)"
                            else "Auto Mode enabled (Home Wi-Fi first, Cloud on 4G/5G)",
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    onSaveSettings = { updated ->
                        scope.launch {
                            repository.saveSettings(updated)
                            Toast.makeText(context, "Settings saved & synced", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onCopyCode = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("Family Code", familyCode))
                        Toast.makeText(context, "Copied Family Code: $familyCode", Toast.LENGTH_SHORT).show()
                    }
                )
            }
            }
        }
    }

    editingChild?.let { child ->
        val isExisting = children.any { it.id == child.id }
        EditChildDialog(
            initial = child,
            isExisting = isExisting,
            onDismiss = { editingChild = null },
            onSave = { updated ->
                scope.launch {
                    val live = children.find { it.id == updated.id }
                    val merged = if (live != null) {
                        live.copy(
                            name = updated.name,
                            profilePhotoBase64 = updated.profilePhotoBase64,
                            profilePhotoUpdatedAtMs = updated.profilePhotoUpdatedAtMs,
                            dailyLimitMinutes = updated.dailyLimitMinutes,
                            perDayLimitMinutes = updated.perDayLimitMinutes,
                            bedtimeEnabled = updated.bedtimeEnabled,
                            bedtimeStartHour = updated.bedtimeStartHour,
                            bedtimeEndHour = updated.bedtimeEndHour,
                            weekendBedtimeEnabled = updated.weekendBedtimeEnabled,
                            weekendBedtimeStartHour = updated.weekendBedtimeStartHour,
                            weekendBedtimeEndHour = updated.weekendBedtimeEndHour,
                            minutesPerStar = updated.minutesPerStar,
                            allowedTimeWindowsEnabled = updated.allowedTimeWindowsEnabled,
                            allowedTimeWindows = updated.allowedTimeWindows,
                            mockingStyle = updated.mockingStyle,
                            lockWallpaper = updated.lockWallpaper,
                            mockingMessage = updated.mockingMessage,
                            bedtimeMessage = updated.bedtimeMessage,
                            parentLockMessage = updated.parentLockMessage,
                            soundEnabled = updated.soundEnabled,
                            warningMinutesBeforeLock = updated.warningMinutesBeforeLock,
                            cameraCoverLockEnabled = updated.cameraCoverLockEnabled,
                            autoBlockNewApps = updated.autoBlockNewApps,
                            breakEnabled = updated.breakEnabled,
                            breakAfterMinutes = updated.breakAfterMinutes,
                            breakDurationMinutes = updated.breakDurationMinutes,
                            breakMessage = updated.breakMessage,
                            mathRewardEnabled = updated.mathRewardEnabled,
                            mathRewardMinutes = updated.mathRewardMinutes,
                            mathDifficulty = updated.mathDifficulty,
                            rewardMode = updated.rewardMode,
                            reviewSheet = updated.reviewSheet
                        )
                    } else updated
                    repository.saveChild(merged)
                    editingChild = null
                }
            }
        )
    }

    deletingChild?.let { child ->
        AlertDialog(
            onDismissRequest = { deletingChild = null },
            title = { Text("Delete Child Profile?") },
            text = {
                Text("Remove ${child.name}'s profile, limits, and enrolled face data from this family?")
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            repository.deleteChild(child.id)
                            Toast.makeText(context, "Deleted ${child.name}'s profile", Toast.LENGTH_SHORT).show()
                            deletingChild = null
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { deletingChild = null }) { Text("Cancel") }
            }
        )
    }

    managingAppsChild?.let { child ->
        val allDeviceApps = remember(devices, cachedInstalledApps) {
            (devices.flatMap { it.installedApps } + cachedInstalledApps)
                .filter { it.packageName.isNotBlank() }
                .distinctBy { it.packageName }
                .sortedBy { it.appName.lowercase() }
        }
        BlockedAppsDialog(
            child = child,
            installedAppsFromDevices = allDeviceApps,
            onDismiss = { managingAppsChild = null },
            onSave = { blocked, allowed, counted, limits ->
                scope.launch {
                    val live = children.find { it.id == child.id } ?: child
                    repository.saveChild(
                        live.copy(
                            blockedPackages = blocked,
                            allowedPackages = allowed,
                            countedPackages = counted,
                            perAppLimitsMinutes = limits
                        )
                    )
                    Toast.makeText(
                        context,
                        "App rules synced for ${child.name}!",
                        Toast.LENGTH_SHORT
                    ).show()
                    managingAppsChild = null
                }
            }
        )
    }

    messagingChild?.let { child ->
        QuickLockMessageDialog(
            child = child,
            onDismiss = { messagingChild = null },
            onSend = { newText, msgType, lockNow ->
                scope.launch {
                    val live = children.find { it.id == child.id } ?: child
                    val updatedMsg = when (msgType) {
                        1 -> live.copy(bedtimeMessage = newText)
                        2 -> live.copy(parentLockMessage = newText)
                        else -> live.copy(mockingMessage = newText)
                    }
                    repository.saveChild(updatedMsg)
                    if (lockNow) {
                        repository.setChildForceLock(updatedMsg, true, if (msgType == 2) newText else null)
                    }
                    Toast.makeText(
                        context,
                        when {
                            lockNow -> "Locked & sent message to ${child.name}!"
                            msgType == 1 -> "Bedtime lock message updated for ${child.name}!"
                            msgType == 2 -> "Parent lock message updated for ${child.name}!"
                            else -> "Daily limit lock message updated for ${child.name}!"
                        },
                        Toast.LENGTH_SHORT
                    ).show()
                    messagingChild = null
                }
            }
        )
    }

    extendingChild?.let { child ->
        ExtendTimeDialog(
            child = child,
            onDismiss = { extendingChild = null },
            onExtend = { minutes ->
                scope.launch {
                    repository.addBonusMinutes(child, minutes)
                    Toast.makeText(
                        context,
                        "Extended +$minutes min for ${child.name}!",
                        Toast.LENGTH_SHORT
                    ).show()
                    extendingChild = null
                }
            }
        )
    }

    starsChild?.let { child ->
        val freshChild = children.find { it.id == child.id } ?: child
        StarRewardsDialog(
            child = freshChild,
            onDismiss = { starsChild = null },
            onAwardStar = { reason ->
                scope.launch {
                    repository.awardStar(freshChild, reason)
                    Toast.makeText(context, "⭐ +1 star given to ${freshChild.name}!", Toast.LENGTH_SHORT).show()
                }
            },
            onRedeemStar = {
                scope.launch {
                    val ok = repository.redeemStarForBonusTime(freshChild)
                    if (ok) {
                        Toast.makeText(
                            context,
                            "⭐ Redeemed 1 star for +${freshChild.minutesPerStar}m bonus time!",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
        )
    }

    resettingChild?.let { child ->
        AlertDialog(
            onDismissRequest = { resettingChild = null },
            title = { Text("🔄 Reset Today's Usage?") },
            text = {
                Text("Reset ${child.name}'s Shared Today usage (${child.formattedUsedTime()}) back to 0m across all tablets?")
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            repository.resetChildUsageToday(child)
                            Toast.makeText(context, "Reset ${child.name}'s usage to 0m!", Toast.LENGTH_SHORT).show()
                            resettingChild = null
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00897B))
                ) { Text("Reset to 0m") }
            },
            dismissButton = {
                TextButton(onClick = { resettingChild = null }) { Text("Cancel") }
            }
        )
    }

    broadcastMsgChild?.let { child ->
        SendDeviceMessageDialog(
            targetLabel = "${child.name}'s devices",
            onDismiss = { broadcastMsgChild = null },
            onSend = { msg ->
                scope.launch {
                    val targetDevices = devices.filter {
                        it.assignedChildId == child.id || it.activeChildId == child.id || children.size == 1
                    }
                    if (targetDevices.isEmpty()) {
                        Toast.makeText(context, "No linked devices for ${child.name}", Toast.LENGTH_SHORT).show()
                    } else {
                        targetDevices.forEach { dev ->
                            repository.sendDeviceCommand(dev, DeviceCommandType.SHOW_MESSAGE, msg)
                        }
                        Toast.makeText(
                            context,
                            "Message sent to ${targetDevices.size} device(s) for ${child.name}!",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    broadcastMsgChild = null
                }
            }
        )
    }

    callingTarget?.let { (child, targetDevice) ->
        VoiceCallDialog(
            child = child,
            targetDeviceName = targetDevice?.deviceName,
            onDismiss = { callingTarget = null },
            onSendVoice = { announcement ->
                scope.launch {
                    val targeted = announcement.copy(targetDeviceId = targetDevice?.deviceId.orEmpty())
                    repository.saveChild(child.copy(latestVoiceAnnouncement = targeted))
                    val destLabel = targetDevice?.deviceName ?: child.name
                    repository.logActivity(
                        ActivityLog(
                            childId = child.id,
                            childName = child.name,
                            deviceId = targetDevice?.deviceId ?: repository.getOrCreateDeviceId(),
                            deviceName = targetDevice?.deviceName ?: "Parent Admin",
                            eventType = ActivityEventType.VOICE_CALL_SENT,
                            message = if (targeted.audioPcmGzipBase64.isNotBlank()) {
                                "Sent real voice call to $destLabel"
                            } else {
                                "Spoke to $destLabel: \"${targeted.textMessage}\""
                            }
                        )
                    )
                    Toast.makeText(
                        context,
                        "Voice sent to $destLabel!",
                        Toast.LENGTH_SHORT
                    ).show()
                    callingTarget = null
                }
            }
        )
    }
}

@Composable
private fun OnboardingScreen(
    repository: FamilyRepository,
    onFamilyReady: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var existingCode by remember { mutableStateOf("") }
    var pinInput by remember { mutableStateOf("1234") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        MockingFaceCanvas(style = MockingStyle.TONGUE_OUT, size = 150.dp)
        Spacer(Modifier.height(16.dp))
        Text(
            text = "Welcome to CRayAdmin",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Control your children's screen time across all phones & tablets with face recognition and playful mocking-face lock screens.",
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(24.dp))

        OutlinedTextField(
            value = pinInput,
            onValueChange = { pinInput = it.filter { c -> c.isDigit() }.take(6) },
            label = { Text("Parent Unlock PIN (4-6 digits)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(12.dp))

        Button(
            onClick = {
                val newCode = repository.generateFamilyCode()
                val pin = pinInput.ifBlank { "1234" }
                scope.launch {
                    repository.saveSettings(FamilySettings(familyCode = newCode, parentPin = pin))
                    onFamilyReady(newCode)
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
        ) {
            Text("Create New Family Space")
        }

        Spacer(Modifier.height(20.dp))
        Text("— OR JOIN EXISTING FAMILY —", style = MaterialTheme.typography.labelSmall)
        Spacer(Modifier.height(12.dp))

        OutlinedTextField(
            value = existingCode,
            onValueChange = { existingCode = it.uppercase().take(8) },
            label = { Text("Enter Existing Family Code") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = {
                if (existingCode.isNotBlank()) {
                    repository.saveFamilyCode(existingCode)
                    onFamilyReady(existingCode.trim().uppercase())
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Join Family")
        }
    }
}

@Composable
private fun ChildProfileAvatar(
    name: String,
    avatarColorHex: Long,
    profilePhotoBase64: String?,
    size: Dp = 50.dp,
    showCameraBadge: Boolean = false,
    onClick: (() -> Unit)? = null
) {
    val photoBitmap = remember(profilePhotoBase64) {
        ProfilePhotoHelper.decodeBase64ToBitmap(profilePhotoBase64)
    }
    Box(
        modifier = Modifier
            .size(size)
            .let { if (onClick != null) it.clickable(onClick = onClick) else it },
        contentAlignment = Alignment.Center
    ) {
        if (photoBitmap != null) {
            Image(
                bitmap = photoBitmap.asImageBitmap(),
                contentDescription = "$name profile photo",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
                    .border(2.dp, Color(avatarColorHex), CircleShape)
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
                    .background(Color(avatarColorHex)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = name.take(1).uppercase().ifBlank { "?" },
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleMedium
                )
            }
        }
        if (showCameraBadge) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface)
                    .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.PhotoCamera,
                    contentDescription = "Change photo",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(11.dp)
                )
            }
        }
    }
}

@Composable
private fun CompactChildActionTile(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = Color.Transparent,
    borderColor: Color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
    contentColor: Color = MaterialTheme.colorScheme.primary,
    iconContent: @Composable () -> Unit
) {
    Column(
        modifier = modifier
            .height(54.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(containerColor)
            .border(1.dp, borderColor, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 2.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        iconContent()
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            fontSize = 9.5.sp,
            lineHeight = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = contentColor,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun ChildrenTab(
    children: List<ChildProfile>,
    devices: List<ManagedDevice>,
    onExtendTime: (ChildProfile) -> Unit,
    onToggleLock: (ChildProfile, Boolean, String?) -> Unit,
    onEdit: (ChildProfile) -> Unit,
    onDelete: (ChildProfile) -> Unit,
    onManageBlockedApps: (ChildProfile) -> Unit,
    onSendLockMessage: (ChildProfile) -> Unit,
    onCallAllChildDevices: (ChildProfile) -> Unit,
    onMsgAllChildDevices: (ChildProfile) -> Unit,
    onOpenStars: (ChildProfile) -> Unit,
    onResetToday: (ChildProfile) -> Unit,
    onPickPhoto: (ChildProfile) -> Unit,
    onEnrollFace: (ChildProfile) -> Unit
) {
    var pendingChildLock by remember { mutableStateOf<Map<String, Pair<Boolean, Long>>>(emptyMap()) }
    var confirmChildLock by remember { mutableStateOf<Triple<ChildProfile, Boolean, Boolean>?>(null) }

    // Clear pending spinner the instant child device confirms the new lock state (or after 10s timeout)
    LaunchedEffect(devices, children, pendingChildLock) {
        if (pendingChildLock.isEmpty()) return@LaunchedEffect
        val now = System.currentTimeMillis()
        val remaining = pendingChildLock.filter { (childId, pair) ->
            val (wantLocked, sentAt) = pair
            if (now - sentAt > 10_000L) return@filter false
            val linkedOnline = devices.filter {
                it.isOnline() && (it.assignedChildId == childId || it.activeChildId == childId || children.size == 1)
            }
            if (linkedOnline.isEmpty()) return@filter false
            val confirmed = if (wantLocked) linkedOnline.any { it.isLocked } else linkedOnline.none { it.isLocked }
            !confirmed
        }
        if (remaining.size != pendingChildLock.size) {
            pendingChildLock = remaining
        } else {
            kotlinx.coroutines.delay(1000L)
            val now2 = System.currentTimeMillis()
            val afterTimeout = pendingChildLock.filter { now2 - it.value.second <= 10_000L }
            if (afterTimeout.size != pendingChildLock.size) pendingChildLock = afterTimeout
        }
    }
    if (children.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                MockingFaceCanvas(style = MockingStyle.SILLY_WINK, size = 140.dp)
                Spacer(Modifier.height(12.dp))
                Text("No Children Added Yet", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Tap the + button to add your child, set their daily shared screen-time limit, and enroll their face.",
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        return
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(children, key = { it.id }) { child ->
            val locked = child.shouldLockNow()
            Card(elevation = CardDefaults.cardElevation(2.dp)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ChildProfileAvatar(
                                name = child.name,
                                avatarColorHex = child.avatarColorHex,
                                profilePhotoBase64 = child.profilePhotoBase64,
                                size = 50.dp,
                                showCameraBadge = true,
                                onClick = { onPickPhoto(child) }
                            )
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(
                                    "${child.name} ${child.mockingStyle.emoji}",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val daySuffix = if (child.effectivePerDayLimitMinutes().isNotEmpty()) {
                                    " (${ChildProfile.dayOfWeekKey().lowercase().replaceFirstChar { it.uppercase() }})"
                                } else ""
                                Text(
                                    "Shared today: ${child.formattedUsedTime()} / ${child.formattedAllowedTime()}$daySuffix",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (locked) Color(0xFFD32F2F) else Color(0xFF2E7D32))
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = if (locked) "LOCKED" else "ACTIVE",
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            IconButton(
                                onClick = { onEdit(child) },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(Icons.Default.Edit, contentDescription = "Edit")
                            }
                            IconButton(
                                onClick = { onDelete(child) },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = "Delete Child Profile",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }

                    LinearProgressIndicator(
                        progress = { child.progressFraction() },
                        modifier = Modifier.fillMaxWidth().height(8.dp),
                        color = if (locked) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                    )

                    // Live "Active Apps" Badge for this child (shows ALL running apps: split-screen, PiP, game + YouTube!)
                    val activeDevice = devices.firstOrNull {
                        it.isOnline() &&
                            (it.activeRunningApps.isNotEmpty() || it.currentForegroundApp.isNotBlank()) &&
                            (it.activeChildId == child.id || it.assignedChildId == child.id || children.size == 1)
                    }
                    if (activeDevice != null) {
                        val appList = activeDevice.activeRunningApps
                            .ifEmpty { listOfNotNull(activeDevice.currentForegroundApp.ifBlank { null }) }
                        val shortNames = appList.map { it.substringBefore(" (") }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(0xFFE8F5E9))
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "📱 Active Apps (${shortNames.size}) on ${activeDevice.deviceName}:",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF1B5E20)
                            )
                            Text(
                                text = shortNames.joinToString("  •  "),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = Color(0xFF2E7D32)
                            )
                        }
                    }

                    Text(
                        text = if (child.faceEmbeddings.isEmpty()) {
                            "Face not enrolled yet — tap Face to enroll"
                        } else {
                            "Face enrolled (${child.faceEmbeddings.size} samples) • Bedtime: ${
                                if (child.bedtimeEnabled) {
                                    val base = "%02d:%02d–%02d:%02d".format(
                                        child.bedtimeStartHour, child.bedtimeStartMinute,
                                        child.bedtimeEndHour, child.bedtimeEndMinute
                                    )
                                    if (child.weekendBedtimeEnabled) {
                                        "$base (Wknd %02d:00–%02d:00)".format(
                                            child.effectiveWeekendBedtimeStartHour(),
                                            child.effectiveWeekendBedtimeEndHour()
                                        )
                                    } else base
                                } else "Off"
                            }"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    // Row 1: Extend, Face, Apps, Lock Text, Stars, Reset Today
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        CompactChildActionTile(
                            label = "Extend",
                            onClick = { onExtendTime(child) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                Icons.Default.MoreTime,
                                contentDescription = "Extend Time",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                        CompactChildActionTile(
                            label = "Face",
                            onClick = { onEnrollFace(child) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                Icons.Default.Face,
                                contentDescription = "Enroll Face",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                        CompactChildActionTile(
                            label = "Apps",
                            onClick = { onManageBlockedApps(child) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                Icons.Default.Block,
                                contentDescription = "Manage Apps",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                        CompactChildActionTile(
                            label = "Lock Text",
                            onClick = { onSendLockMessage(child) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                Icons.Default.Message,
                                contentDescription = "Lock Text",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                        CompactChildActionTile(
                            label = "Stars",
                            onClick = { onOpenStars(child) },
                            containerColor = Color(0xFFFFF8E1),
                            borderColor = Color(0xFFFFB300),
                            contentColor = Color(0xFFE65100),
                            modifier = Modifier.weight(1f)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    Icons.Default.Star,
                                    contentDescription = "Stars",
                                    tint = Color(0xFFFF8F00),
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "${child.starsBalance}",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFFE65100)
                                )
                            }
                        }
                        CompactChildActionTile(
                            label = "Reset Today",
                            onClick = { onResetToday(child) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                Icons.Default.Refresh,
                                contentDescription = "Reset Today",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                    }

                    // Row 2: Msg All, Call All, Lock / Unlock
                    val linkedOnline = devices.filter {
                        it.isOnline() && (it.assignedChildId == child.id || it.activeChildId == child.id || children.size == 1)
                    }
                    val confirmedLocked = if (linkedOnline.isNotEmpty()) {
                        linkedOnline.any { it.isLocked }
                    } else {
                        child.effectiveForceLocked()
                    }
                    val pendingPair = pendingChildLock[child.id]
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Button(
                            onClick = { onMsgAllChildDevices(child) },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1976D2)),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            modifier = Modifier.weight(1f).height(40.dp)
                        ) {
                            Text(
                                "💬 Msg All",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Button(
                            onClick = { onCallAllChildDevices(child) },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE91E63)),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            modifier = Modifier.weight(1f).height(40.dp)
                        ) {
                            Icon(Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(3.dp))
                            Text(
                                "Call All",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Button(
                            onClick = {
                                val nextLocked = !confirmedLocked
                                confirmChildLock = Triple(child, nextLocked, linkedOnline.isNotEmpty())
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = when {
                                    pendingPair != null -> Color(0xFFF57C00)
                                    confirmedLocked -> Color(0xFF2E7D32)
                                    else -> MaterialTheme.colorScheme.error
                                }
                            ),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                            modifier = Modifier.weight(1f).height(40.dp)
                        ) {
                            Icon(
                                if (confirmedLocked) Icons.Default.LockOpen else Icons.Default.Lock,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(3.dp))
                            Text(
                                when {
                                    pendingPair != null -> if (pendingPair.first) "Locking..." else "Unlocking..."
                                    confirmedLocked -> "Unlock"
                                    else -> "Lock"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }

    confirmChildLock?.let { (targetChild, targetLocked, hasOnline) ->
        var lockMsg by remember(targetChild.id, targetLocked) {
            mutableStateOf(targetChild.effectiveParentLockMessage())
        }
        AlertDialog(
            onDismissRequest = { confirmChildLock = null },
            title = {
                Text(
                    if (targetLocked) "🔒 Lock ${targetChild.name}?" else "🔓 Unlock ${targetChild.name}?",
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                if (targetLocked) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Lock ${targetChild.name}'s devices right now with this message:")
                        OutlinedTextField(
                            value = lockMsg,
                            onValueChange = { lockMsg = it },
                            label = { Text("🔒 Parent Lock Message", style = MaterialTheme.typography.labelSmall) },
                            minLines = 2,
                            maxLines = 3,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                } else {
                    Text("Unlock ${targetChild.name}'s devices right now?")
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmChildLock = null
                        if (hasOnline) {
                            pendingChildLock = pendingChildLock + (targetChild.id to (targetLocked to System.currentTimeMillis()))
                        }
                        onToggleLock(targetChild, targetLocked, if (targetLocked) lockMsg.trim().ifBlank { null } else null)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (targetLocked) MaterialTheme.colorScheme.error else Color(0xFF2E7D32)
                    )
                ) {
                    Text(if (targetLocked) "Lock" else "Unlock", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmChildLock = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun DevicesTab(
    devices: List<ManagedDevice>,
    children: List<ChildProfile>,
    familyCode: String,
    syncStatus: String,
    onToggleRemoteLock: (ManagedDevice, Boolean) -> Unit,
    onToggleIconHidden: (ManagedDevice) -> Unit,
    onToggleUninstallProtected: (ManagedDevice, Boolean) -> Unit,
    onUpdateDeviceMode: (ManagedDevice, Boolean, ChildProfile?) -> Unit,
    onDeleteDevice: (ManagedDevice) -> Unit,
    onVoiceCall: (ChildProfile, ManagedDevice) -> Unit,
    onVideoCall: (ManagedDevice) -> Unit,
    onSendCommand: (ManagedDevice, DeviceCommandType, String) -> Unit
) {
    val context = LocalContext.current
    var deviceToDelete by remember { mutableStateOf<ManagedDevice?>(null) }
    var deviceToMessage by remember { mutableStateOf<ManagedDevice?>(null) }
    var deviceToStop by remember { mutableStateOf<ManagedDevice?>(null) }
    var pendingDeviceLock by remember { mutableStateOf<Map<String, Pair<Boolean, Long>>>(emptyMap()) }
    var confirmDeviceLock by remember { mutableStateOf<Pair<ManagedDevice, Boolean>?>(null) }
    var confirmUninstallToggle by remember { mutableStateOf<Pair<ManagedDevice, Boolean>?>(null) }
    var pendingDeviceStop by remember { mutableStateOf<Map<String, Long>>(emptyMap()) }

    // Clear "Stopping..." once child device confirms no user app is running (or after 8s)
    LaunchedEffect(devices, pendingDeviceStop) {
        if (pendingDeviceStop.isEmpty()) return@LaunchedEffect
        val now = System.currentTimeMillis()
        val remaining = pendingDeviceStop.filter { (devId, sentAt) ->
            if (now - sentAt > 8_000L) return@filter false
            val dev = devices.find { it.deviceId == devId } ?: return@filter false
            dev.activeRunningApps.isNotEmpty()
        }
        if (remaining.size != pendingDeviceStop.size) {
            pendingDeviceStop = remaining
        } else {
            kotlinx.coroutines.delay(1000L)
            val now2 = System.currentTimeMillis()
            val afterTimeout = pendingDeviceStop.filter { now2 - it.value <= 8_000L }
            if (afterTimeout.size != pendingDeviceStop.size) pendingDeviceStop = afterTimeout
        }
    }

    // Only flip Lock <-> Unlock once the child device actually confirms device.isLocked == target!
    LaunchedEffect(devices, pendingDeviceLock) {
        if (pendingDeviceLock.isEmpty()) return@LaunchedEffect
        val now = System.currentTimeMillis()
        val remaining = pendingDeviceLock.filter { (devId, pair) ->
            val (wantLocked, sentAt) = pair
            if (now - sentAt > 10_000L) return@filter false
            val dev = devices.find { it.deviceId == devId } ?: return@filter false
            dev.isLocked != wantLocked
        }
        if (remaining.size != pendingDeviceLock.size) {
            pendingDeviceLock = remaining
        } else {
            kotlinx.coroutines.delay(1000L)
            val now2 = System.currentTimeMillis()
            val afterTimeout = pendingDeviceLock.filter { now2 - it.value.second <= 10_000L }
            if (afterTimeout.size != pendingDeviceLock.size) pendingDeviceLock = afterTimeout
        }
    }
    if (devices.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Default.Devices, contentDescription = null, modifier = Modifier.size(64.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(12.dp))
                Text("No Child Devices Linked Yet", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Install System Guard (CRayChild) on her tablets/phones, enter Family Code: $familyCode, and tap Link Device.",
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(12.dp))
                Text(
                    "Sync Status: $syncStatus",
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
        return
    }

    val sortedDevices = remember(devices) {
        devices.sortedWith(compareBy<ManagedDevice>({ it.deviceName.lowercase() }, { it.deviceId }))
    }
    var expandedDeviceControls by remember { mutableStateOf<Set<String>>(emptySet()) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        items(sortedDevices, key = { it.deviceId }) { device ->
            val online = device.isOnline()
            val controlsExpanded = device.deviceId in expandedDeviceControls
            val runningApps = device.activeRunningApps
                .ifEmpty { listOfNotNull(device.currentForegroundApp.ifBlank { null }) }
            val activeChildLabel = device.activeChildName ?: device.assignedChildName ?: "None"
            val volLabel = if (device.mediaVolumePercent >= 0) "Vol ${device.mediaVolumePercent}%" else "Vol --"

            Card(elevation = CardDefaults.cardElevation(2.dp)) {
                Column(
                    modifier = Modifier
                        .padding(12.dp)
                        .animateContentSize(),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    // Compact Header Row: Device Name + Metadata + Online Pill + Delete
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                device.deviceName,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "${device.manufacturer} ${device.model} • 🔋${device.batteryPercent}% • $activeChildLabel",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (online) Color(0xFF2E7D32) else Color(0xFF757575))
                                    .padding(horizontal = 7.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    if (online) "ONLINE" else "OFFLINE",
                                    color = Color.White,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            IconButton(
                                onClick = { deviceToDelete = device },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = "Remove Device",
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    // Compact Running Apps Strip
                    val shortApps = runningApps.map { it.substringBefore(" (") }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (online && shortApps.isNotEmpty()) Color(0xFFE3F2FD)
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                            )
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (shortApps.isNotEmpty()) {
                                "📱 (${shortApps.size}) ${shortApps.joinToString(" • ")}"
                            } else {
                                "📱 Idle / Home Screen"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (shortApps.isNotEmpty()) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (online && shortApps.isNotEmpty()) Color(0xFF0D47A1) else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    // Foldable Remote Controls GroupBox
                    val isStopping = pendingDeviceStop.containsKey(device.deviceId)
                    val linkedChildForCall = children.find {
                        it.id == device.activeChildId || it.id == device.assignedChildId
                    } ?: children.firstOrNull()

                    EditSectionGroupBox(
                        title = "🎛️ Controls",
                        subtitle = "$volLabel • ${if (device.faceRecognitionRequired) "Face ON" else "Dedicated"} • ${if (device.uninstallProtected) "🛡️ Protected" else "⚠️ Unprotected"}",
                        expanded = controlsExpanded,
                        onToggleExpand = {
                            expandedDeviceControls = if (controlsExpanded) {
                                expandedDeviceControls - device.deviceId
                            } else {
                                expandedDeviceControls + device.deviceId
                            }
                        }
                    ) {
                        // Row 1: Stop, Vol-, Vol+, Mute
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Button(
                                onClick = { if (!isStopping) deviceToStop = device },
                                enabled = !isStopping,
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE65100)),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                                modifier = Modifier.weight(1f).height(34.dp)
                            ) {
                                if (isStopping) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(12.dp),
                                        strokeWidth = 2.dp,
                                        color = Color.White
                                    )
                                } else {
                                    Text("⏹ Stop", fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                }
                            }
                            OutlinedButton(
                                onClick = { onSendCommand(device, DeviceCommandType.VOLUME_DOWN, "") },
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                                modifier = Modifier.weight(1f).height(34.dp)
                            ) {
                                Text("🔉 Vol-", fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = { onSendCommand(device, DeviceCommandType.VOLUME_UP, "") },
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                                modifier = Modifier.weight(1f).height(34.dp)
                            ) {
                                Text("🔊 Vol+", fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = { onSendCommand(device, DeviceCommandType.VOLUME_MUTE, "") },
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                                modifier = Modifier.weight(1f).height(34.dp)
                            ) {
                                Text("🔇 Mute", fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                        }

                        // Row 2: Msg, Audio Call, Video Call, Find Tablet Ring
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Button(
                                onClick = { deviceToMessage = device },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1976D2)),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                                modifier = Modifier.weight(1f).height(36.dp)
                            ) {
                                Text("💬 Msg", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                            Button(
                                onClick = {
                                    if (linkedChildForCall != null) {
                                        onVoiceCall(linkedChildForCall, device)
                                    } else {
                                        Toast.makeText(context, "Add a child profile first", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE91E63)),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                                modifier = Modifier.weight(1f).height(36.dp)
                            ) {
                                Icon(Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(13.dp))
                                Spacer(Modifier.width(2.dp))
                                Text("Call", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                            Button(
                                onClick = { onVideoCall(device) },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF7B1FA2)),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                                modifier = Modifier.weight(1f).height(36.dp)
                            ) {
                                Text("📹 Video", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                            Button(
                                onClick = { onSendCommand(device, DeviceCommandType.RING_DEVICE, "") },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF00897B)),
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                                modifier = Modifier.weight(1f).height(36.dp)
                            ) {
                                Text("🔔 Ring", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                        }

                        // Row 3: Show/Hide Icon + Face Recognition ON/OFF
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OutlinedButton(
                                onClick = { onToggleIconHidden(device) },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                modifier = Modifier.weight(1f).height(36.dp)
                            ) {
                                Icon(
                                    if (device.iconHidden) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    if (device.iconHidden) "Show Icon" else "Hide Icon",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    val requireFace = !device.faceRecognitionRequired
                                    val defaultChild = children.find { it.id == device.assignedChildId }
                                        ?: children.firstOrNull()
                                    onUpdateDeviceMode(device, requireFace, if (requireFace) null else defaultChild)
                                },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = if (device.faceRecognitionRequired)
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                                    else Color.Transparent
                                ),
                                modifier = Modifier.weight(1f).height(36.dp)
                            ) {
                                Icon(
                                    Icons.Default.Face,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    if (device.faceRecognitionRequired) "Face: ON" else "Face: OFF",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        // Row 4: Uninstall Protection (works on every device!)
                        OutlinedButton(
                            onClick = { confirmUninstallToggle = device to !device.uninstallProtected },
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (device.uninstallProtected)
                                    Color(0xFF2E7D32).copy(alpha = 0.12f)
                                else Color(0xFFE65100).copy(alpha = 0.14f)
                            ),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.fillMaxWidth().height(36.dp)
                        ) {
                            Text(
                                text = if (device.uninstallProtected)
                                    "🛡️ Uninstall: Protected (Tap to Unprotect)"
                                else
                                    "⚠️ Uninstall: Unprotected (Tap to Protect)",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (device.uninstallProtected) Color(0xFF2E7D32) else Color(0xFFE65100),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        // If Dedicated Tablet Mode (Face OFF) & multiple children exist, allow picking assigned child
                        if (!device.faceRecognitionRequired && children.size > 1) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                children.forEach { child ->
                                    val selected = device.assignedChildId == child.id
                                    OutlinedButton(
                                        onClick = { onUpdateDeviceMode(device, false, child) },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                        modifier = Modifier.height(30.dp)
                                    ) {
                                        Text(
                                            if (selected) "✓ ${child.name}" else child.name,
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Bottom Row (always visible): Lock / Unlock (with confirmation)
                    val devPending = pendingDeviceLock[device.deviceId]
                    Button(
                        onClick = {
                            confirmDeviceLock = device to !device.isLocked
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = when {
                                devPending != null -> Color(0xFFF57C00)
                                device.isLocked -> Color(0xFF2E7D32)
                                else -> MaterialTheme.colorScheme.error
                            }
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        modifier = Modifier.fillMaxWidth().height(38.dp)
                    ) {
                        Icon(
                            if (device.isLocked) Icons.Default.LockOpen else Icons.Default.Lock,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            when {
                                devPending != null -> if (devPending.first) "Locking..." else "Unlocking..."
                                device.isLocked -> "Unlock"
                                else -> "Lock Now"
                            },
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }

    confirmUninstallToggle?.let { (targetDev, nextProtected) ->
        AlertDialog(
            onDismissRequest = { confirmUninstallToggle = null },
            title = {
                Text(
                    if (nextProtected) "🛡️ Protect CRayChild?" else "⚠️ Unprotect CRayChild?",
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    if (nextProtected)
                        "Enable uninstall protection on '${targetDev.deviceName}'? CRayChild will block uninstall, force-stop, and disable attempts."
                    else
                        "Disable uninstall protection on '${targetDev.deviceName}'? This turns off the uninstall blocker and removes Device Admin so you can uninstall or reinstall CRayChild."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmUninstallToggle = null
                        onToggleUninstallProtected(targetDev, nextProtected)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (nextProtected) Color(0xFF2E7D32) else Color(0xFFE65100)
                    )
                ) {
                    Text(if (nextProtected) "Enable Protection" else "Unprotect", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmUninstallToggle = null }) { Text("Cancel") }
            }
        )
    }

    confirmDeviceLock?.let { (targetDev, targetLocked) ->
        AlertDialog(
            onDismissRequest = { confirmDeviceLock = null },
            title = {
                Text(
                    if (targetLocked) "🔒 Lock ${targetDev.deviceName}?" else "🔓 Unlock ${targetDev.deviceName}?",
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    if (targetLocked) "Lock '${targetDev.deviceName}' right now?"
                    else "Unlock '${targetDev.deviceName}' right now?"
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDeviceLock = null
                        pendingDeviceLock = pendingDeviceLock + (targetDev.deviceId to (targetLocked to System.currentTimeMillis()))
                        onToggleRemoteLock(targetDev, targetLocked)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (targetLocked) MaterialTheme.colorScheme.error else Color(0xFF2E7D32)
                    )
                ) {
                    Text(if (targetLocked) "Lock Now" else "Unlock", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeviceLock = null }) { Text("Cancel") }
            }
        )
    }

    deviceToStop?.let { target ->
        val runningLabel = target.activeRunningApps
            .ifEmpty { listOfNotNull(target.currentForegroundApp.ifBlank { null }) }
            .joinToString(", ")
            .ifBlank { "current foreground app" }
        AlertDialog(
            onDismissRequest = { deviceToStop = null },
            title = { Text("⏹️ Stop Current App?", fontWeight = FontWeight.Bold) },
            text = {
                Text("Stop $runningLabel and return '${target.deviceName}' to the Home screen?")
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDeviceStop = pendingDeviceStop + (target.deviceId to System.currentTimeMillis())
                        onSendCommand(target, DeviceCommandType.STOP_CURRENT_APP, "")
                        deviceToStop = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE65100))
                ) {
                    Text("⏹️ Stop App")
                }
            },
            dismissButton = {
                TextButton(onClick = { deviceToStop = null }) { Text("Cancel") }
            }
        )
    }

    deviceToMessage?.let { target ->
        SendDeviceMessageDialog(
            targetLabel = target.deviceName,
            onDismiss = { deviceToMessage = null },
            onSend = { msg ->
                onSendCommand(target, DeviceCommandType.SHOW_MESSAGE, msg)
                deviceToMessage = null
            }
        )
    }

    deviceToDelete?.let { dev ->
        AlertDialog(
            onDismissRequest = { deviceToDelete = null },
            title = { Text("Remove Device?") },
            text = { Text("Remove '${dev.deviceName}' from your linked devices list?") },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteDevice(dev)
                        deviceToDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Remove")
                }
            },
            dismissButton = {
                TextButton(onClick = { deviceToDelete = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun AppUsagePieChart(
    slices: List<AppUsageSlice>,
    centerLabel: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier.size(112.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokeW = 24.dp.toPx()
                val arcSize = Size(size.width - strokeW, size.height - strokeW)
                val topLeft = Offset(strokeW / 2f, strokeW / 2f)
                var startAngle = -90f
                slices.forEach { slice ->
                    val sweep = ((slice.percent / 100f) * 360f).coerceAtLeast(2f)
                    drawArc(
                        color = Color(slice.colorHex),
                        startAngle = startAngle,
                        sweepAngle = sweep,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = strokeW)
                    )
                    startAngle += sweep
                }
            }
            Text(
                text = centerLabel,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.ExtraBold,
                textAlign = TextAlign.Center
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            slices.forEach { slice ->
                val mins = (slice.seconds / 60L).coerceAtLeast(1L)
                val pctInt = slice.percent.toInt().coerceAtLeast(1)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(Color(slice.colorHex))
                        )
                        Text(
                            text = slice.appName,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = "${mins}m ($pctInt%)",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun ActivityAndReportsTab(
    children: List<ChildProfile>,
    devices: List<ManagedDevice>,
    cachedInstalledApps: List<InstalledAppInfo>,
    logs: List<ActivityLog>,
    onLowerLimit: (ChildProfile, Int) -> Unit,
    onAwardAdviceStar: (ChildProfile) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showReports by remember { mutableStateOf(true) }
    var selectedPeriod by remember { mutableStateOf(UsagePeriod.WEEKLY) }
    var pendingPdfReport by remember { mutableStateOf<UsageReportData?>(null) }
    var expandedPieByChild by remember { mutableStateOf<Map<String, Boolean>>(emptyMap()) }
    val fmt = remember { SimpleDateFormat("MMM d, HH:mm:ss", Locale.getDefault()) }
    val allDeviceApps = remember(devices, cachedInstalledApps) {
        (cachedInstalledApps + devices.flatMap { it.installedApps }).associateBy { it.packageName }
    }

    val pdfExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        val report = pendingPdfReport
        pendingPdfReport = null
        if (uri != null && report != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    UsageReportPdfExporter.exportReportToPdf(context, uri, report, logs)
                }
                Toast.makeText(
                    context,
                    if (ok) "PDF report exported for ${report.child.name}!" else "Failed to export PDF report",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    val resolveAppName: (String) -> String = remember(allDeviceApps) {
        { pkg ->
            allDeviceApps[pkg]?.appName
                ?: POPULAR_APP_PRESETS.find { it.packageName == pkg }?.appName
                ?: pkg.substringAfterLast('.')
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Compact top mode switcher: Reports vs Live Log
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (showReports) {
                Button(
                    onClick = { showReports = true },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier.weight(1f).height(36.dp)
                ) { Text("📊 Usage Reports", style = MaterialTheme.typography.labelMedium) }
                OutlinedButton(
                    onClick = { showReports = false },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier.weight(1f).height(36.dp)
                ) { Text("📜 Live Log (${logs.size})", style = MaterialTheme.typography.labelMedium) }
            } else {
                OutlinedButton(
                    onClick = { showReports = true },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier.weight(1f).height(36.dp)
                ) { Text("📊 Usage Reports", style = MaterialTheme.typography.labelMedium) }
                Button(
                    onClick = { showReports = false },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier.weight(1f).height(36.dp)
                ) { Text("📜 Live Log (${logs.size})", style = MaterialTheme.typography.labelMedium) }
            }
        }

        if (showReports) {
            // Compact 4-way Period Selector: Daily | Weekly | Monthly | Yearly
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                UsagePeriod.entries.forEach { period ->
                    val selected = selectedPeriod == period
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(32.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                            )
                            .clickable { selectedPeriod = period },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = period.label,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (selected) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
            }

            if (children.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                    Text("Add a child to see daily, weekly, monthly & yearly reports.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(children, key = { it.id }) { child ->
                        val report = remember(child, selectedPeriod, allDeviceApps) {
                            UsageReportPdfExporter.buildUsageReportData(
                                child = child,
                                period = selectedPeriod,
                                appNameResolver = resolveAppName
                            )
                        }
                        val pieExpanded = expandedPieByChild[child.id] ?: true

                        Card(elevation = CardDefaults.cardElevation(2.dp)) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                // Compact Child Header + KPI summary + Export PDF button
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        ChildProfileAvatar(
                                            name = child.name,
                                            avatarColorHex = child.avatarColorHex,
                                            profilePhotoBase64 = child.profilePhotoBase64,
                                            size = 38.dp
                                        )
                                        Column {
                                            Text(
                                                "${child.name} • ${selectedPeriod.label}",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                "Total ${UsageReportPdfExporter.formatMinutes(report.totalMinutes)} • Avg ${UsageReportPdfExporter.formatMinutes(report.averageDailyMinutes)}/d • Limit ${UsageReportPdfExporter.formatMinutes(report.dailyLimitMinutes)}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            pendingPdfReport = report
                                            val safeName = child.name.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "Child" }
                                            val fileName = "CRayReport_${safeName}_${selectedPeriod.label}_${java.time.LocalDate.now()}.pdf"
                                            pdfExportLauncher.launch(fileName)
                                        },
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                        modifier = Modifier.height(32.dp)
                                    ) {
                                        Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(14.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("PDF", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    }
                                }

                                // Smart Advice Banner (Reduce / Keep / Increase)
                                val (advBg, advFg, advEmoji) = when (report.advice.tone) {
                                    AdviceTone.REDUCE -> Triple(Color(0xFFFFEBEE), Color(0xFFB71C1C), "📉")
                                    AdviceTone.INCREASE -> Triple(Color(0xFFE3F2FD), Color(0xFF0D47A1), "📈")
                                    AdviceTone.KEEP -> Triple(Color(0xFFE8F5E9), Color(0xFF1B5E20), "✅")
                                    AdviceTone.NEUTRAL -> Triple(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f), MaterialTheme.colorScheme.onSurfaceVariant, "📊")
                                }
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(advBg)
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        "$advEmoji ${report.advice.headline}",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = advFg
                                    )
                                    Text(
                                        report.advice.detail,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = advFg
                                    )
                                    if (report.advice.tone == AdviceTone.REDUCE && child.effectiveDailyLimitMinutes() > 15) {
                                        OutlinedButton(
                                            onClick = { onLowerLimit(child, 15) },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                            modifier = Modifier.padding(top = 4.dp).height(30.dp)
                                        ) {
                                            Text("⚡ Lower Daily Limit -15m", fontSize = 11.sp, color = advFg, fontWeight = FontWeight.Bold)
                                        }
                                    } else if (report.advice.tone == AdviceTone.INCREASE) {
                                        OutlinedButton(
                                            onClick = { onAwardAdviceStar(child) },
                                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                            modifier = Modifier.padding(top = 4.dp).height(30.dp)
                                        ) {
                                            Text("⭐ Award +1 Star Reward", fontSize = 11.sp, color = advFg, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }

                                // Usage Visualization: Daily Progress vs Bar Chart (Weekly / Monthly / Yearly)
                                if (selectedPeriod == UsagePeriod.DAILY) {
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                "Today: ${child.formattedUsedTime()}",
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                "Limit: ${child.formattedAllowedTime()}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        LinearProgressIndicator(
                                            progress = { child.progressFraction() },
                                            modifier = Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)),
                                            color = if (child.isTimeUp()) Color(0xFFE53935) else Color(child.avatarColorHex)
                                        )
                                    }
                                } else {
                                    val maxVal = (report.buckets.maxOfOrNull { it.minutes } ?: 60)
                                        .coerceAtLeast(if (selectedPeriod == UsagePeriod.WEEKLY) report.dailyLimitMinutes else 60)
                                        .coerceAtLeast(30)
                                    val isCompactYearly = selectedPeriod == UsagePeriod.YEARLY
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(112.dp),
                                        horizontalArrangement = Arrangement.SpaceEvenly,
                                        verticalAlignment = Alignment.Bottom
                                    ) {
                                        report.buckets.forEach { bucket ->
                                            val frac = (bucket.minutes.toFloat() / maxVal.toFloat()).coerceIn(0.04f, 1f)
                                            val overLimit = bucket.targetMinutes > 0 && bucket.minutes >= bucket.targetMinutes
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.Bottom,
                                                modifier = Modifier.weight(1f)
                                            ) {
                                                Text(
                                                    text = if (bucket.minutes >= 60) "${bucket.minutes / 60}h" else "${bucket.minutes}m",
                                                    fontSize = if (isCompactYearly) 8.5.sp else 10.sp,
                                                    color = if (overLimit) Color(0xFFD32F2F) else MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1
                                                )
                                                Spacer(Modifier.height(2.dp))
                                                Box(
                                                    modifier = Modifier
                                                        .width(if (isCompactYearly) 12.dp else 22.dp)
                                                        .height((72 * frac).dp)
                                                        .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                                        .background(
                                                            if (overLimit) Color(0xFFE53935)
                                                            else Color(child.avatarColorHex)
                                                        )
                                                )
                                                Spacer(Modifier.height(2.dp))
                                                Text(
                                                    text = if (isCompactYearly) bucket.label.take(1) else bucket.label,
                                                    fontSize = if (isCompactYearly) 9.sp else 10.sp,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    }
                                }

                                // Foldable APK Usage Pie Chart
                                EditSectionGroupBox(
                                    title = "🥧 App Usage Pie Chart (${report.appSlices.size})",
                                    subtitle = if (report.appSlices.isEmpty()) "No app usage recorded today"
                                    else report.appSlices.take(3).joinToString(" • ") { "${it.appName} ${it.percent.toInt()}%" },
                                    expanded = pieExpanded,
                                    onToggleExpand = {
                                        expandedPieByChild = expandedPieByChild + (child.id to !pieExpanded)
                                    }
                                ) {
                                    if (report.appSlices.isEmpty()) {
                                        Text(
                                            "No user app usage recorded today yet.",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    } else {
                                        AppUsagePieChart(
                                            slices = report.appSlices,
                                            centerLabel = child.formattedUsedTime()
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } else {
            if (logs.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                    Text("No activity logged yet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(logs, key = { it.id }) { log ->
                        Card(elevation = CardDefaults.cardElevation(1.dp)) {
                            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        log.eventType.name.replace('_', ' '),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (log.eventType.name.contains("TAMPER") || log.eventType.name.contains("BLOCKED")) {
                                            Color(0xFFD32F2F)
                                        } else {
                                            MaterialTheme.colorScheme.primary
                                        }
                                    )
                                    Text(
                                        fmt.format(Date(log.timestamp)),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Spacer(Modifier.height(2.dp))
                                Text(log.message, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsTab(
    settings: FamilySettings,
    isCloudAvailable: Boolean,
    wifiOnlyMode: Boolean,
    wifiIp: String,
    adminAppLockEnabled: Boolean,
    onToggleAdminAppLock: (Boolean) -> Unit,
    onToggleWifiOnlyMode: (Boolean) -> Unit,
    onSaveSettings: (FamilySettings) -> Unit,
    onCopyCode: () -> Unit
) {
    var pin by remember(settings.parentPin) { mutableStateOf(settings.parentPin) }
    var interval by remember(settings.checkIntervalSeconds) { mutableIntStateOf(settings.checkIntervalSeconds) }
    var threshold by remember(settings.faceMatchThreshold) { mutableFloatStateOf(settings.faceMatchThreshold) }
    var expandedSection by remember { mutableStateOf<String?>(null) }
    val toggleSection: (String) -> Unit = { key ->
        expandedSection = if (expandedSection == key) null else key
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Compact Top Card: Family Pairing Code + App Lock toggle
        Card(elevation = CardDefaults.cardElevation(2.dp)) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Family Pairing Code",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = settings.familyCode,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(
                                        if (!wifiOnlyMode && isCloudAvailable) Color(0xFFE8F5E9)
                                        else MaterialTheme.colorScheme.surfaceVariant
                                    )
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = if (wifiOnlyMode) "Wi-Fi Only" else if (isCloudAvailable) "Cloud Active" else "Wi-Fi Sync",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (!wifiOnlyMode && isCloudAvailable) Color(0xFF2E7D32) else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    OutlinedButton(
                        onClick = onCopyCode,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier.height(34.dp)
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Copy", style = MaterialTheme.typography.labelSmall)
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "🔒 Protect CRayAdmin App",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            "Biometric, Device PIN/Password, or Parent PIN",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = adminAppLockEnabled, onCheckedChange = onToggleAdminAppLock)
                }
            }
        }

        // Foldable GroupBox 1: Sync Mode (Auto Wi-Fi/Cloud vs Wi-Fi Only)
        EditSectionGroupBox(
            title = "🌐 Sync Mode",
            subtitle = if (wifiOnlyMode) {
                "Wi-Fi Only • Host IP: ${wifiIp.ifBlank { "Connect to Wi-Fi" }}"
            } else if (isCloudAvailable) {
                "Auto • Home Wi-Fi + Cloud Sync (4G/5G)"
            } else {
                "Auto • Connecting Cloud • Wi-Fi: ${wifiIp.ifBlank { "Ready" }}"
            },
            expanded = expandedSection == "sync",
            onToggleExpand = { toggleSection("sync") }
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Wi-Fi Only Mode", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        if (wifiOnlyMode) "Fast local Wi-Fi only (IP: ${wifiIp.ifBlank { "Not connected" }})"
                        else "Auto: Fast Home Wi-Fi when together, Cloud Sync on 4G/5G",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = wifiOnlyMode, onCheckedChange = onToggleWifiOnlyMode)
            }
        }

        // Foldable GroupBox 2: Parent Controls (PIN, Face Check Interval, Strictness)
        EditSectionGroupBox(
            title = "🛡️ Parent Controls",
            subtitle = "PIN: ${"•".repeat(pin.length.coerceAtLeast(4))} • Check: ${interval}s • Strictness: ${(threshold * 100).toInt()}%",
            expanded = expandedSection == "controls",
            onToggleExpand = { toggleSection("controls") }
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = pin,
                    onValueChange = { pin = it.filter { c -> c.isDigit() }.take(6) },
                    label = { Text("Parent Unlock PIN", style = MaterialTheme.typography.labelSmall) },
                    singleLine = true,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    onClick = {
                        onSaveSettings(
                            settings.copy(
                                parentPin = pin.ifBlank { "1234" },
                                checkIntervalSeconds = interval,
                                faceMatchThreshold = threshold
                            )
                        )
                    },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    modifier = Modifier.height(40.dp)
                ) {
                    Text("Save", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Face Check: ${interval}s", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                    Slider(
                        value = interval.toFloat(),
                        onValueChange = { interval = it.toInt() },
                        valueRange = 5f..60f,
                        modifier = Modifier.height(28.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("Strictness: ${(threshold * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                    Slider(
                        value = threshold,
                        onValueChange = { threshold = it },
                        valueRange = 0.60f..0.90f,
                        modifier = Modifier.height(28.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun EditSectionGroupBox(
    title: String,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize()
            .clip(RoundedCornerShape(12.dp))
            .border(
                width = 1.dp,
                color = if (expanded) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                shape = RoundedCornerShape(12.dp)
            )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    if (expanded) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.50f)
                )
                .clickable(onClick = onToggleExpand)
                .padding(horizontal = 10.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!expanded && !subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (trailing != null) {
                trailing()
                Spacer(Modifier.width(4.dp))
            }
            Icon(
                imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                contentDescription = if (expanded) "Collapse" else "Expand",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
        }
        if (expanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                content()
            }
        }
    }
}

@Composable
private fun EditChildDialog(
    initial: ChildProfile,
    isExisting: Boolean,
    onDismiss: () -> Unit,
    onSave: (ChildProfile) -> Unit
) {
    val context = LocalContext.current
    val dialogScope = rememberCoroutineScope()
    var name by remember { mutableStateOf(initial.name) }
    var profilePhotoBase64 by remember { mutableStateOf(initial.profilePhotoBase64.orEmpty()) }
    var profilePhotoChanged by remember { mutableStateOf(false) }
    var dailyLimit by remember { mutableIntStateOf(initial.dailyLimitMinutes) }
    var customScheduleEnabled by remember { mutableStateOf(initial.effectivePerDayLimitMinutes().isNotEmpty()) }
    var perDayLimits by remember { mutableStateOf(initial.effectivePerDayLimitMinutes()) }
    var selectedDayKey by remember { mutableStateOf(ChildProfile.dayOfWeekKey()) }
    var bedtimeEnabled by remember { mutableStateOf(initial.bedtimeEnabled) }
    var bedtimeStart by remember { mutableIntStateOf(initial.bedtimeStartHour) }
    var bedtimeEnd by remember { mutableIntStateOf(initial.bedtimeEndHour) }
    var weekendBedtimeEnabled by remember { mutableStateOf(initial.weekendBedtimeEnabled) }
    var weekendBedtimeStart by remember { mutableIntStateOf(initial.effectiveWeekendBedtimeStartHour().coerceIn(19, 23)) }
    var weekendBedtimeEnd by remember { mutableIntStateOf(initial.effectiveWeekendBedtimeEndHour().coerceIn(5, 11)) }
    var minutesPerStar by remember { mutableIntStateOf((if (initial.minutesPerStar > 0) initial.minutesPerStar else 10).coerceIn(5, 30)) }
    var allowedWindowsEnabled by remember { mutableStateOf(initial.allowedTimeWindowsEnabled && initial.effectiveAllowedTimeWindows().isNotEmpty()) }
    var allowedWindows by remember { mutableStateOf(initial.effectiveAllowedTimeWindows()) }
    var newWinStartHour by remember { mutableIntStateOf(7) }
    var newWinEndHour by remember { mutableIntStateOf(10) }
    var mockingStyle by remember { mutableStateOf(initial.mockingStyle) }
    var lockWallpaper by remember { mutableStateOf(initial.lockWallpaper) }
    var mockingMessage by remember { mutableStateOf(initial.mockingMessage) }
    var bedtimeMessage by remember { mutableStateOf(initial.effectiveBedtimeMessage()) }
    var parentLockMessage by remember { mutableStateOf(initial.effectiveParentLockMessage()) }
    var soundEnabled by remember { mutableStateOf(initial.soundEnabled) }
    var warningMinutes by remember { mutableIntStateOf((if (initial.warningMinutesBeforeLock in 5..30) initial.warningMinutesBeforeLock else 15).coerceIn(5, 30)) }
    var cameraCoverLock by remember { mutableStateOf(initial.cameraCoverLockEnabled) }
    var autoBlockNewApps by remember { mutableStateOf(initial.autoBlockNewApps) }
    var breakEnabled by remember { mutableStateOf(initial.breakEnabled) }
    var breakAfterMinutes by remember { mutableIntStateOf(initial.effectiveBreakAfterMinutes().coerceIn(15, 120)) }
    var breakDurationMinutes by remember { mutableIntStateOf(initial.effectiveBreakDurationMinutes().coerceIn(5, 30)) }
    var breakMessage by remember { mutableStateOf(initial.breakMessage) }
    var mathRewardEnabled by remember { mutableStateOf(initial.mathRewardEnabled) }
    var mathRewardMinutes by remember { mutableIntStateOf((if (initial.mathRewardMinutes in 5..30) initial.mathRewardMinutes else 10).coerceIn(5, 30)) }
    var mathDifficulty by remember { mutableStateOf(initial.mathDifficulty) }
    var rewardMode by remember { mutableStateOf(initial.rewardMode) }
    var sheetTitle by remember { mutableStateOf(initial.reviewSheet?.title ?: "Class Review Sheet") }
    var sheetAnswerKeyText by remember { mutableStateOf(initial.reviewSheet?.answerKey?.joinToString(", ") ?: "") }
    var sheetBase64 by remember { mutableStateOf(initial.reviewSheet?.pageImageBase64 ?: "") }
    // Accordion state: all sections start folded for a clean overview; tap any section to open it
    var expandedSection by remember { mutableStateOf<String?>(null) }
    val toggleSection: (String) -> Unit = { key ->
        expandedSection = if (expandedSection == key) null else key
    }

    val pdfPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val rendered = PdfSheetHelper.renderPdfFirstPageToBase64(context, uri)
            if (rendered != null) {
                sheetBase64 = rendered
                Toast.makeText(context, "PDF Review Sheet loaded!", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, "Could not read PDF file", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            dialogScope.launch {
                val encoded = withContext(Dispatchers.IO) {
                    ProfilePhotoHelper.encodeUriToBase64(context, uri)
                }
                if (encoded != null) {
                    profilePhotoBase64 = encoded
                    profilePhotoChanged = true
                    Toast.makeText(context, "Profile photo selected!", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, "Could not load selected photo", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.94f),
        title = {
            Text(
                if (isExisting) "Edit ${initial.name}" else "Add Child",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Single compact row: Avatar + Child Name + Change Photo + Remove Photo
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    ChildProfileAvatar(
                        name = name.ifBlank { initial.name },
                        avatarColorHex = initial.avatarColorHex,
                        profilePhotoBase64 = profilePhotoBase64,
                        size = 44.dp,
                        showCameraBadge = false,
                        onClick = { photoPickerLauncher.launch("image/*") }
                    )
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Child Name", style = MaterialTheme.typography.labelSmall) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Column(
                        modifier = Modifier
                            .height(48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .border(
                                1.dp,
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.5f),
                                RoundedCornerShape(10.dp)
                            )
                            .clickable { photoPickerLauncher.launch("image/*") }
                            .padding(horizontal = 7.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            Icons.Default.PhotoCamera,
                            contentDescription = "Change Photo",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (profilePhotoBase64.isNotBlank()) "Change" else "Photo",
                            fontSize = 9.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1
                        )
                    }
                    if (profilePhotoBase64.isNotBlank()) {
                        Column(
                            modifier = Modifier
                                .height(48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .border(
                                    1.dp,
                                    MaterialTheme.colorScheme.error.copy(alpha = 0.5f),
                                    RoundedCornerShape(10.dp)
                                )
                                .clickable {
                                    profilePhotoBase64 = ""
                                    profilePhotoChanged = true
                                }
                                .padding(horizontal = 7.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                Icons.Default.Delete,
                                contentDescription = "Remove Photo",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "Remove",
                                fontSize = 9.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.error,
                                maxLines = 1
                            )
                        }
                    }
                }

                // GroupBox 1: Daily Shared Limit
                val todayDayKey = remember { ChildProfile.dayOfWeekKey() }
                val todayActiveLimit = if (customScheduleEnabled) {
                    (perDayLimits[todayDayKey] ?: dailyLimit).coerceIn(15, 360)
                } else {
                    dailyLimit
                }
                val limitLabel = if (todayActiveLimit >= 60) {
                    val h = todayActiveLimit / 60
                    val m = todayActiveLimit % 60
                    if (m > 0) "${h}h ${m}m" else "${h}h"
                } else "${todayActiveLimit}m"
                EditSectionGroupBox(
                    title = "⏱️ Daily Shared Limit",
                    subtitle = if (customScheduleEnabled) {
                        "Today (${todayDayKey.lowercase().replaceFirstChar { it.uppercase() }}): $limitLabel • Mon–Sun ON"
                    } else {
                        "$limitLabel / day"
                    },
                    expanded = expandedSection == "limit",
                    onToggleExpand = { toggleSection("limit") }
                ) {
                    if (!customScheduleEnabled) {
                        Text(
                            "Default Limit: $limitLabel ($dailyLimit min)",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Slider(
                            value = dailyLimit.toFloat().coerceIn(15f, 360f),
                            onValueChange = { dailyLimit = ((it.toInt() / 5) * 5).coerceIn(15, 360) },
                            valueRange = 15f..360f,
                            modifier = Modifier.height(30.dp)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Dynamic Mon–Sun Limits", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                "Different limits for weekdays & weekends",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = customScheduleEnabled,
                            onCheckedChange = { enabled ->
                                customScheduleEnabled = enabled
                                if (enabled && perDayLimits.isEmpty()) {
                                    val wknd = (dailyLimit + 60).coerceAtMost(360)
                                    perDayLimits = mapOf(
                                        "MON" to dailyLimit, "TUE" to dailyLimit, "WED" to dailyLimit,
                                        "THU" to dailyLimit, "FRI" to dailyLimit,
                                        "SAT" to wknd, "SUN" to wknd
                                    )
                                }
                            }
                        )
                    }

                    if (customScheduleEnabled) {
                        val dayEntries = remember {
                            listOf(
                                "MON" to "Mon", "TUE" to "Tue", "WED" to "Wed",
                                "THU" to "Thu", "FRI" to "Fri", "SAT" to "Sat", "SUN" to "Sun"
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    perDayLimits = mapOf(
                                        "MON" to 60, "TUE" to 60, "WED" to 60, "THU" to 60, "FRI" to 60,
                                        "SAT" to 120, "SUN" to 120
                                    )
                                },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                modifier = Modifier.weight(1f).height(32.dp)
                            ) { Text("Wkdy 1h / Wknd 2h", style = MaterialTheme.typography.labelSmall) }
                            OutlinedButton(
                                onClick = {
                                    perDayLimits = mapOf(
                                        "MON" to 60, "TUE" to 60, "WED" to 60, "THU" to 60, "FRI" to 60,
                                        "SAT" to 180, "SUN" to 180
                                    )
                                },
                                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                modifier = Modifier.weight(1f).height(32.dp)
                            ) { Text("Wkdy 1h / Wknd 3h", style = MaterialTheme.typography.labelSmall) }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            dayEntries.forEach { (key, label) ->
                                val mins = perDayLimits[key] ?: dailyLimit
                                val isSelected = selectedDayKey == key
                                val isWeekend = key == "SAT" || key == "SUN"
                                Column(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(
                                            when {
                                                isSelected -> MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                                isWeekend -> Color(0xFFFFF3E0)
                                                else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                                            }
                                        )
                                        .border(
                                            width = if (isSelected) 2.dp else 1.dp,
                                            color = if (isSelected) MaterialTheme.colorScheme.primary else Color.LightGray,
                                            shape = RoundedCornerShape(8.dp)
                                        )
                                        .clickable { selectedDayKey = key }
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text(
                                        label,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isWeekend) Color(0xFFE65100) else MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        if (mins >= 60 && mins % 60 == 0) "${mins / 60}h" else "${mins}m",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }

                        val selMins = (perDayLimits[selectedDayKey] ?: dailyLimit).coerceIn(15, 360)
                        val selDayName = dayEntries.firstOrNull { it.first == selectedDayKey }?.second ?: selectedDayKey
                        val selLabel = if (selMins >= 60) {
                            val h = selMins / 60
                            val m = selMins % 60
                            if (m > 0) "${h}h ${m}m" else "${h}h"
                        } else "${selMins}m"
                        Text("$selDayName Limit: $selLabel", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        Slider(
                            value = selMins.toFloat(),
                            onValueChange = {
                                val snapped = ((it.toInt() / 5) * 5).coerceIn(15, 360)
                                perDayLimits = perDayLimits + (selectedDayKey to snapped)
                            },
                            valueRange = 15f..360f,
                            modifier = Modifier.height(30.dp)
                        )
                    }
                }

                // GroupBox 2: Bedtime Lock
                EditSectionGroupBox(
                    title = "🌙 Bedtime Lock",
                    subtitle = if (bedtimeEnabled) {
                        val wk = if (weekendBedtimeEnabled) " • Wknd $weekendBedtimeStart:00–$weekendBedtimeEnd:00" else ""
                        "$bedtimeStart:00 – $bedtimeEnd:00$wk"
                    } else "Off",
                    expanded = expandedSection == "bedtime",
                    onToggleExpand = { toggleSection("bedtime") },
                    trailing = {
                        Switch(
                            checked = bedtimeEnabled,
                            onCheckedChange = { enabled ->
                                bedtimeEnabled = enabled
                                if (enabled) expandedSection = "bedtime"
                                else if (expandedSection == "bedtime") expandedSection = null
                            }
                        )
                    }
                ) {
                    if (bedtimeEnabled) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Starts: $bedtimeStart:00", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                                Slider(
                                    value = bedtimeStart.toFloat(),
                                    onValueChange = { bedtimeStart = it.toInt() },
                                    valueRange = 18f..23f,
                                    modifier = Modifier.height(28.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Unlocks: $bedtimeEnd:00", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                                Slider(
                                    value = bedtimeEnd.toFloat(),
                                    onValueChange = { bedtimeEnd = it.toInt() },
                                    valueRange = 5f..10f,
                                    modifier = Modifier.height(28.dp)
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "Weekend (Fri/Sat): ${weekendBedtimeStart}:00 – ${weekendBedtimeEnd}:00",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                            Switch(checked = weekendBedtimeEnabled, onCheckedChange = { weekendBedtimeEnabled = it })
                        }
                        if (weekendBedtimeEnabled) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Fri/Sat: ${weekendBedtimeStart}:00", style = MaterialTheme.typography.labelSmall)
                                    Slider(
                                        value = weekendBedtimeStart.toFloat(),
                                        onValueChange = { weekendBedtimeStart = it.toInt().coerceIn(19, 23) },
                                        valueRange = 19f..23f,
                                        modifier = Modifier.height(28.dp)
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Sat/Sun: ${weekendBedtimeEnd}:00", style = MaterialTheme.typography.labelSmall)
                                    Slider(
                                        value = weekendBedtimeEnd.toFloat(),
                                        onValueChange = { weekendBedtimeEnd = it.toInt().coerceIn(5, 11) },
                                        valueRange = 5f..11f,
                                        modifier = Modifier.height(28.dp)
                                    )
                                }
                            }
                        }
                    } else {
                        Text(
                            "Enable to auto-lock at night and unlock in the morning.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // GroupBox 3: Allowed Time Windows
                EditSectionGroupBox(
                    title = "🕒 Allowed Time Windows",
                    subtitle = if (allowedWindowsEnabled) {
                        if (allowedWindows.isEmpty()) "On • No windows added"
                        else allowedWindows.joinToString(", ") { it.formatted() }
                    } else "Off",
                    expanded = expandedSection == "windows",
                    onToggleExpand = { toggleSection("windows") },
                    trailing = {
                        Switch(
                            checked = allowedWindowsEnabled,
                            onCheckedChange = { enabled ->
                                allowedWindowsEnabled = enabled
                                if (enabled && allowedWindows.isEmpty()) {
                                    allowedWindows = listOf(
                                        AllowedTimeWindow(7, 0, 10, 0),
                                        AllowedTimeWindow(12, 0, 17, 0)
                                    )
                                }
                                if (enabled) expandedSection = "windows"
                                else if (expandedSection == "windows") expandedSection = null
                            }
                        )
                    }
                ) {
                    if (allowedWindowsEnabled) {
                        allowedWindows.forEachIndexed { idx, win ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0xFFE3F2FD))
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "🕒 ${win.formatted()}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color(0xFF0D47A1)
                                )
                                TextButton(
                                    onClick = {
                                        allowedWindows = allowedWindows.filterIndexed { i, _ -> i != idx }
                                    },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                    modifier = Modifier.height(28.dp)
                                ) {
                                    Text("✕", color = Color(0xFFD32F2F), fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("From: ${AllowedTimeWindow.format12h(newWinStartHour)}", style = MaterialTheme.typography.labelSmall)
                                Slider(
                                    value = newWinStartHour.toFloat(),
                                    onValueChange = {
                                        newWinStartHour = it.toInt().coerceIn(5, 22)
                                        if (newWinEndHour <= newWinStartHour) {
                                            newWinEndHour = (newWinStartHour + 1).coerceAtMost(23)
                                        }
                                    },
                                    valueRange = 5f..22f,
                                    modifier = Modifier.height(28.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text("To: ${AllowedTimeWindow.format12h(newWinEndHour)}", style = MaterialTheme.typography.labelSmall)
                                Slider(
                                    value = newWinEndHour.toFloat(),
                                    onValueChange = {
                                        newWinEndHour = it.toInt().coerceIn(6, 23)
                                        if (newWinStartHour >= newWinEndHour) {
                                            newWinStartHour = (newWinEndHour - 1).coerceAtLeast(5)
                                        }
                                    },
                                    valueRange = 6f..23f,
                                    modifier = Modifier.height(28.dp)
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = {
                                val candidate = AllowedTimeWindow(newWinStartHour, 0, newWinEndHour, 0)
                                if (allowedWindows.none { it == candidate }) {
                                    allowedWindows = (allowedWindows + candidate).sortedBy { it.startHour * 60 + it.startMinute }
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.fillMaxWidth().height(34.dp)
                        ) {
                            Text(
                                "+ Add ${AllowedTimeWindow.format12h(newWinStartHour)} – ${AllowedTimeWindow.format12h(newWinEndHour)}",
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    } else {
                        Text(
                            "Only allow tablet use during specific daily hours.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // GroupBox 4: Lock Screen & Alerts
                EditSectionGroupBox(
                    title = "🎭 Lock Screen & Alerts",
                    subtitle = "${mockingStyle.emoji} ${mockingStyle.displayName} • ${lockWallpaper.displayName} • Warn ${warningMinutes}m",
                    expanded = expandedSection == "lockscreen",
                    onToggleExpand = { toggleSection("lockscreen") }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        MockingFaceCanvas(style = mockingStyle, size = 68.dp)
                        OutlinedTextField(
                            value = mockingMessage,
                            onValueChange = { mockingMessage = it },
                            label = { Text("⏱️ Daily Shared Limit Message", style = MaterialTheme.typography.labelSmall) },
                            maxLines = 2,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    OutlinedTextField(
                        value = bedtimeMessage,
                        onValueChange = { bedtimeMessage = it },
                        label = { Text("🌙 Bedtime Lock Message", style = MaterialTheme.typography.labelSmall) },
                        maxLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = parentLockMessage,
                        onValueChange = { parentLockMessage = it },
                        label = { Text("🔒 Parent Lock Message", style = MaterialTheme.typography.labelSmall) },
                        maxLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text("Style: ${mockingStyle.displayName}", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        MockingStyle.entries.forEach { style ->
                            val selected = style == mockingStyle
                            Column(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(
                                        if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                        else Color.Transparent
                                    )
                                    .border(
                                        width = if (selected) 2.dp else 1.dp,
                                        color = if (selected) MaterialTheme.colorScheme.primary else Color.LightGray,
                                        shape = RoundedCornerShape(8.dp)
                                    )
                                    .clickable { mockingStyle = style }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(style.emoji, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    style.displayName.substringBefore(" "),
                                    fontSize = 10.sp,
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    Text("Wallpaper: ${lockWallpaper.displayName}", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        LockWallpaper.entries.forEach { wp ->
                            val selected = wp == lockWallpaper
                            Column(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(wp.previewColorHex))
                                    .border(
                                        width = if (selected) 2.dp else 1.dp,
                                        color = if (selected) MaterialTheme.colorScheme.primary else Color.Gray,
                                        shape = RoundedCornerShape(8.dp)
                                    )
                                    .clickable { lockWallpaper = wp }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(wp.emoji, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    wp.displayName.substringBefore(" "),
                                    fontSize = 10.sp,
                                    color = if (wp == LockWallpaper.NIGHT_GALAXY) Color.White else Color(0xFF212121),
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    Text("Countdown Warning: $warningMinutes min before lock", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                    Slider(
                        value = warningMinutes.toFloat(),
                        onValueChange = { warningMinutes = (it.toInt() / 5) * 5 },
                        valueRange = 5f..30f,
                        modifier = Modifier.height(28.dp)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Taunt Sound", style = MaterialTheme.typography.bodySmall)
                            IconButton(
                                onClick = { MockingSoundPlayer.playFunnyTaunt(mockingStyle) },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = "Preview Sound", modifier = Modifier.size(18.dp))
                            }
                        }
                        Switch(checked = soundEnabled, onCheckedChange = { soundEnabled = it })
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Lock if Camera Covered", style = MaterialTheme.typography.bodySmall)
                        Switch(checked = cameraCoverLock, onCheckedChange = { cameraCoverLock = it })
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Auto-Block Newly Installed Apps", style = MaterialTheme.typography.bodySmall)
                        Switch(checked = autoBlockNewApps, onCheckedChange = { autoBlockNewApps = it })
                    }
                }

                // GroupBox 5: Healthy Short Break
                EditSectionGroupBox(
                    title = "💧 Healthy Short Break",
                    subtitle = if (breakEnabled) "Every ${breakAfterMinutes}m • Break ${breakDurationMinutes}m" else "Off",
                    expanded = expandedSection == "break",
                    onToggleExpand = { toggleSection("break") },
                    trailing = {
                        Switch(
                            checked = breakEnabled,
                            onCheckedChange = { enabled ->
                                breakEnabled = enabled
                                if (enabled) expandedSection = "break"
                                else if (expandedSection == "break") expandedSection = null
                            }
                        )
                    }
                ) {
                    if (breakEnabled) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("After: ${breakAfterMinutes}m", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                                Slider(
                                    value = breakAfterMinutes.toFloat(),
                                    onValueChange = { breakAfterMinutes = ((it.toInt() / 5) * 5).coerceIn(15, 120) },
                                    valueRange = 15f..120f,
                                    modifier = Modifier.height(28.dp)
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Duration: ${breakDurationMinutes}m", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                                Slider(
                                    value = breakDurationMinutes.toFloat(),
                                    onValueChange = { breakDurationMinutes = it.toInt().coerceIn(5, 30) },
                                    valueRange = 5f..30f,
                                    modifier = Modifier.height(28.dp)
                                )
                            }
                        }
                        if (breakAfterMinutes >= todayActiveLimit) {
                            Text(
                                "⚠️ Daily limit today is ${todayActiveLimit}m — set 'After' lower than ${todayActiveLimit}m so breaks trigger before Time's Up!",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFFE65100)
                            )
                        }
                        OutlinedTextField(
                            value = breakMessage,
                            onValueChange = { breakMessage = it },
                            label = { Text("Break Message", style = MaterialTheme.typography.labelSmall) },
                            maxLines = 2,
                            modifier = Modifier.fillMaxWidth()
                        )
                        val breakPresets = listOf(
                            "🤸 Exercise 5m" to "Exercise 5 min before continuing! 🤸",
                            "💧 Drink Water" to "Drink a glass of water & rest your eyes! 💧👀",
                            "🌳 Stretch" to "Stretch your legs & look outside! 🌳"
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            breakPresets.forEach { (chipLabel, presetText) ->
                                OutlinedButton(
                                    onClick = { breakMessage = presetText },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    modifier = Modifier.height(30.dp)
                                ) {
                                    Text(chipLabel, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    } else {
                        Text(
                            "Encourage water & eye breaks during long sessions.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                // GroupBox 6: Stars & Time's Up Rewards
                EditSectionGroupBox(
                    title = "⭐ Stars & Time's Up Rewards",
                    subtitle = "+${minutesPerStar}m/★ • Reward: ${if (mathRewardEnabled) "+${mathRewardMinutes}m (${mathDifficulty.displayName})" else "Off"}",
                    expanded = expandedSection == "rewards",
                    onToggleExpand = { toggleSection("rewards") }
                ) {
                    Text("Star Reward Value: +$minutesPerStar min / star", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                    Slider(
                        value = minutesPerStar.toFloat().coerceIn(5f, 30f),
                        onValueChange = { minutesPerStar = ((it.toInt() / 5) * 5).coerceIn(5, 30) },
                        valueRange = 5f..30f,
                        modifier = Modifier.height(28.dp)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("🧮 Time's Up Reward (1x/day)", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                        Switch(checked = mathRewardEnabled, onCheckedChange = { mathRewardEnabled = it })
                    }
                    if (mathRewardEnabled) {
                        Text("Correct answer bonus: +$mathRewardMinutes min", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                        Slider(
                            value = mathRewardMinutes.toFloat(),
                            onValueChange = { mathRewardMinutes = it.toInt().coerceIn(5, 30) },
                            valueRange = 5f..30f,
                            modifier = Modifier.height(28.dp)
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            RewardMode.entries.forEach { mode ->
                                val selected = mode == rewardMode
                                OutlinedButton(
                                    onClick = { rewardMode = mode },
                                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                    modifier = Modifier.weight(1f).height(32.dp)
                                ) {
                                    Text(
                                        when (mode) {
                                            RewardMode.MATH_QUIZ -> if (selected) "✓ Math" else "Math"
                                            RewardMode.REVIEW_SHEET -> if (selected) "✓ PDF" else "PDF"
                                            RewardMode.BOTH -> if (selected) "✓ Both" else "Both"
                                        },
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                        }
                        if (rewardMode == RewardMode.MATH_QUIZ || rewardMode == RewardMode.BOTH) {
                            Text(
                                "Math Quiz Level (3 questions): ${mathDifficulty.displayName} (${mathDifficulty.ageRange})",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            val difficultyRows = listOf(
                                listOf(MathDifficulty.EASY, MathDifficulty.MEDIUM),
                                listOf(MathDifficulty.HARD, MathDifficulty.EXPERT)
                            )
                            difficultyRows.forEach { rowLevels ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    rowLevels.forEach { level ->
                                        val selected = level == mathDifficulty
                                        OutlinedButton(
                                            onClick = { mathDifficulty = level },
                                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                                            modifier = Modifier.weight(1f).height(32.dp)
                                        ) {
                                            Text(
                                                "${if (selected) "✓ " else ""}${level.displayName} (${level.ageRange})",
                                                style = MaterialTheme.typography.labelSmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        if (rewardMode == RewardMode.REVIEW_SHEET || rewardMode == RewardMode.BOTH) {
                            OutlinedTextField(
                                value = sheetTitle,
                                onValueChange = { sheetTitle = it },
                                label = { Text("Class Review Sheet Title", style = MaterialTheme.typography.labelSmall) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                onClick = { pdfPickerLauncher.launch(arrayOf("application/pdf")) },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.fillMaxWidth().height(36.dp)
                            ) {
                                Text(
                                    if (sheetBase64.isNotBlank()) "📄 PDF Loaded ✓ (Tap to Change)"
                                    else "📄 Pick Class Review Sheet (PDF)",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            OutlinedTextField(
                                value = sheetAnswerKeyText,
                                onValueChange = { sheetAnswerKeyText = it },
                                label = { Text("Answer Key (comma/newline; / for synonyms)", style = MaterialTheme.typography.labelSmall) },
                                placeholder = { Text("e.g. happy/glad, photosynthesis") },
                                minLines = 2,
                                maxLines = 3,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (name.isNotBlank()) {
                        onSave(
                            initial.copy(
                                name = name.trim(),
                                profilePhotoBase64 = profilePhotoBase64,
                                profilePhotoUpdatedAtMs = if (profilePhotoChanged) System.currentTimeMillis() else initial.profilePhotoUpdatedAtMs,
                                dailyLimitMinutes = dailyLimit.coerceIn(15, 360),
                                perDayLimitMinutes = if (customScheduleEnabled) perDayLimits else emptyMap(),
                                bedtimeEnabled = bedtimeEnabled,
                                bedtimeStartHour = bedtimeStart,
                                bedtimeEndHour = bedtimeEnd,
                                weekendBedtimeEnabled = weekendBedtimeEnabled,
                                weekendBedtimeStartHour = weekendBedtimeStart.coerceIn(19, 23),
                                weekendBedtimeEndHour = weekendBedtimeEnd.coerceIn(5, 11),
                                minutesPerStar = minutesPerStar.coerceIn(5, 30),
                                allowedTimeWindowsEnabled = allowedWindowsEnabled && allowedWindows.isNotEmpty(),
                                allowedTimeWindows = if (allowedWindowsEnabled) allowedWindows else emptyList(),
                                mockingStyle = mockingStyle,
                                lockWallpaper = lockWallpaper,
                                mockingMessage = mockingMessage.ifBlank { "Haha! Time's up! Go play outside!" },
                                bedtimeMessage = bedtimeMessage.ifBlank { "🌙 Bedtime! Put the tablet away & go brush your teeth! 🪥😴" },
                                parentLockMessage = parentLockMessage.ifBlank { "🔒 Locked by Mom / Dad! Please come talk to your parents! ❤️" },
                                soundEnabled = soundEnabled,
                                warningMinutesBeforeLock = warningMinutes.coerceIn(5, 30),
                                cameraCoverLockEnabled = cameraCoverLock,
                                autoBlockNewApps = autoBlockNewApps,
                                breakEnabled = breakEnabled,
                                breakAfterMinutes = breakAfterMinutes.coerceIn(15, 120),
                                breakDurationMinutes = breakDurationMinutes.coerceIn(5, 30),
                                breakMessage = breakMessage.ifBlank {
                                    "Break time! Drink a glass of water & exercise 5 min before continuing! 💧🤸"
                                },
                                mathRewardEnabled = mathRewardEnabled,
                                mathRewardMinutes = mathRewardMinutes.coerceIn(5, 30),
                                mathDifficulty = mathDifficulty,
                                rewardMode = rewardMode,
                                reviewSheet = if (sheetBase64.isNotBlank()) {
                                    val parsedAnswers = sheetAnswerKeyText
                                        .split(",", "\n", ";")
                                        .map { it.trim() }
                                        .filter { it.isNotBlank() }
                                    ReviewSheet(
                                        title = sheetTitle.trim().ifBlank { "Class Review Sheet" },
                                        pageImageBase64 = sheetBase64,
                                        answerKey = parsedAnswers
                                    )
                                } else initial.reviewSheet
                            )
                        )
                    }
                }
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

private val POPULAR_APP_PRESETS = listOf(
    // Study / Online Class / Homework apps (great for Free / Study mode!)
    InstalledAppInfo("com.microsoft.teams", "Microsoft Teams"),
    InstalledAppInfo("cn.wps.moffice_eng", "WPS Office"),
    InstalledAppInfo("us.zoom.videomeetings", "Zoom"),
    InstalledAppInfo("com.google.android.apps.meetings", "Google Meet"),
    InstalledAppInfo("com.google.android.apps.classroom", "Google Classroom"),
    InstalledAppInfo("com.google.android.apps.docs.editors.docs", "Google Docs"),
    InstalledAppInfo("com.duolingo", "Duolingo"),
    InstalledAppInfo("org.khankids.android", "Khan Academy Kids"),
    // Video, Social & Games
    InstalledAppInfo("com.google.android.youtube", "YouTube"),
    InstalledAppInfo("com.zhiliaoapp.musically", "TikTok"),
    InstalledAppInfo("com.ss.android.ugc.trill", "TikTok (Asia)"),
    InstalledAppInfo("com.instagram.android", "Instagram"),
    InstalledAppInfo("com.facebook.katana", "Facebook"),
    InstalledAppInfo("com.roblox.client", "Roblox"),
    InstalledAppInfo("com.mojang.minecraftpe", "Minecraft"),
    InstalledAppInfo("com.dts.freefireth", "Free Fire"),
    InstalledAppInfo("com.tencent.ig", "PUBG Mobile"),
    InstalledAppInfo("com.mobile.legends", "Mobile Legends"),
    InstalledAppInfo("com.snapchat.android", "Snapchat"),
    InstalledAppInfo("com.android.chrome", "Google Chrome"),
    InstalledAppInfo("com.android.vending", "Google Play Store")
)

@Composable
private fun CompactAppRuleRow(
    app: InstalledAppInfo,
    isBlocked: Boolean,
    isAllowed: Boolean,
    isCounted: Boolean,
    limitMin: Int?,
    onToggleBlock: () -> Unit,
    onToggleCounted: () -> Unit,
    onCycleLimit: () -> Unit,
    onToggleAllowed: () -> Unit
) {
    val bgColor = when {
        isBlocked -> Color(0xFFFFEBEE)
        limitMin != null -> Color(0xFFFFF8E1)
        isCounted -> Color(0xFFE3F2FD)
        isAllowed -> Color(0xFFE8F5E9)
        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(bgColor)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = app.appName,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = when {
                    isBlocked -> Color(0xFFC62828)
                    isCounted -> Color(0xFF1565C0)
                    isAllowed -> Color(0xFF2E7D32)
                    else -> MaterialTheme.colorScheme.onSurface
                }
            )
            Text(
                text = app.packageName,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Compact 1-row rule chips: Count | Study | Block | Limit
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(if (isCounted) Color(0xFF1565C0) else Color.Transparent)
                .border(
                    1.dp,
                    if (isCounted) Color(0xFF1565C0) else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                    RoundedCornerShape(6.dp)
                )
                .clickable(onClick = onToggleCounted)
                .padding(horizontal = 5.dp, vertical = 4.dp)
        ) {
            Text(
                text = if (isCounted) "Count ✓" else "Count",
                fontSize = 10.sp,
                fontWeight = if (isCounted) FontWeight.Bold else FontWeight.Medium,
                color = if (isCounted) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }

        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(if (isAllowed) Color(0xFF2E7D32) else Color.Transparent)
                .border(
                    1.dp,
                    if (isAllowed) Color(0xFF2E7D32) else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                    RoundedCornerShape(6.dp)
                )
                .clickable(onClick = onToggleAllowed)
                .padding(horizontal = 5.dp, vertical = 4.dp)
        ) {
            Text(
                text = if (isAllowed) "Study ✓" else "Study",
                fontSize = 10.sp,
                fontWeight = if (isAllowed) FontWeight.Bold else FontWeight.Medium,
                color = if (isAllowed) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }

        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(if (isBlocked) Color(0xFFC62828) else Color.Transparent)
                .border(
                    1.dp,
                    if (isBlocked) Color(0xFFC62828) else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                    RoundedCornerShape(6.dp)
                )
                .clickable(onClick = onToggleBlock)
                .padding(horizontal = 5.dp, vertical = 4.dp)
        ) {
            Text(
                text = if (isBlocked) "Blk" else "Block",
                fontSize = 10.sp,
                fontWeight = if (isBlocked) FontWeight.Bold else FontWeight.Medium,
                color = if (isBlocked) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }

        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(if (limitMin != null) Color(0xFFE65100) else Color.Transparent)
                .border(
                    1.dp,
                    if (limitMin != null) Color(0xFFE65100) else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                    RoundedCornerShape(6.dp)
                )
                .clickable(onClick = onCycleLimit)
                .padding(horizontal = 5.dp, vertical = 4.dp)
        ) {
            Text(
                text = if (limitMin != null) "${limitMin}m" else "Limit",
                fontSize = 10.sp,
                fontWeight = if (limitMin != null) FontWeight.Bold else FontWeight.Medium,
                color = if (limitMin != null) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun BlockedAppsDialog(
    child: ChildProfile,
    installedAppsFromDevices: List<InstalledAppInfo>,
    onDismiss: () -> Unit,
    onSave: (blocked: List<String>, allowed: List<String>, counted: List<String>, perAppLimits: Map<String, Int>) -> Unit
) {
    var blockedSet by remember { mutableStateOf(child.blockedPackages.toSet()) }
    var allowedSet by remember { mutableStateOf(child.allowedPackages.toSet()) }
    var countedSet by remember { mutableStateOf(child.effectiveCountedPackages().toSet()) }
    var limitsMap by remember { mutableStateOf(child.perAppLimitsMinutes.toMap()) }
    var searchQuery by remember { mutableStateOf("") }
    var customPkgInput by remember { mutableStateOf("") }

    val hasInitialRules = remember {
        child.blockedPackages.isNotEmpty() ||
            child.perAppLimitsMinutes.isNotEmpty() ||
            child.allowedPackages.isNotEmpty() ||
            child.effectiveCountedPackages().isNotEmpty()
    }
    var customApkExpanded by remember { mutableStateOf(false) }
    var countedExpanded by remember { mutableStateOf(true) }
    var blockedExpanded by remember { mutableStateOf(true) }
    var limitedExpanded by remember { mutableStateOf(true) }
    var allowedExpanded by remember { mutableStateOf(true) }
    var otherExpanded by remember { mutableStateOf(!hasInitialRules) }

    val limitSteps = remember { listOf(15, 20, 30, 45, 60) }

    val allKnownApps = remember(installedAppsFromDevices, blockedSet, allowedSet, countedSet, limitsMap) {
        val map = LinkedHashMap<String, InstalledAppInfo>()
        installedAppsFromDevices.forEach { map[it.packageName] = it }
        POPULAR_APP_PRESETS.forEach { preset ->
            if (!map.containsKey(preset.packageName)) map[preset.packageName] = preset
        }
        (blockedSet + allowedSet + countedSet + limitsMap.keys).forEach { pkg ->
            if (!map.containsKey(pkg)) map[pkg] = InstalledAppInfo(pkg, pkg.substringAfterLast('.'))
        }
        map.values.sortedBy { it.appName.lowercase() }
    }

    val isSearching = searchQuery.isNotBlank()
    val filteredApps = remember(allKnownApps, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isBlank()) allKnownApps
        else allKnownApps.filter {
            it.appName.lowercase().contains(q) || it.packageName.lowercase().contains(q)
        }
    }

    val countedApps = remember(filteredApps, countedSet, blockedSet, allowedSet) {
        filteredApps.filter { !blockedSet.contains(it.packageName) && !allowedSet.contains(it.packageName) && countedSet.contains(it.packageName) }
    }
    val blockedApps = remember(filteredApps, blockedSet) {
        filteredApps.filter { blockedSet.contains(it.packageName) }
    }
    val limitedApps = remember(filteredApps, limitsMap, blockedSet) {
        filteredApps.filter { !blockedSet.contains(it.packageName) && limitsMap.containsKey(it.packageName) }
    }
    val allowedApps = remember(filteredApps, allowedSet, blockedSet, limitsMap) {
        filteredApps.filter {
            !blockedSet.contains(it.packageName) && !limitsMap.containsKey(it.packageName) && allowedSet.contains(it.packageName)
        }
    }
    val otherApps = remember(filteredApps, blockedSet, limitsMap, allowedSet, countedSet) {
        filteredApps.filter {
            !blockedSet.contains(it.packageName) &&
                !limitsMap.containsKey(it.packageName) &&
                !allowedSet.contains(it.packageName) &&
                !countedSet.contains(it.packageName)
        }
    }

    val renderAppRow: @Composable (InstalledAppInfo) -> Unit = { app ->
        val pkg = app.packageName
        val isBlocked = blockedSet.contains(pkg)
        val isAllowed = allowedSet.contains(pkg)
        val isCounted = countedSet.contains(pkg)
        val limitMin = limitsMap[pkg]
        CompactAppRuleRow(
            app = app,
            isBlocked = isBlocked,
            isAllowed = isAllowed,
            isCounted = isCounted,
            limitMin = limitMin,
            onToggleBlock = {
                if (isBlocked) {
                    blockedSet = blockedSet - pkg
                } else {
                    blockedSet = blockedSet + pkg
                    allowedSet = allowedSet - pkg
                    countedSet = countedSet - pkg
                    limitsMap = limitsMap - pkg
                }
            },
            onToggleCounted = {
                if (isCounted) {
                    countedSet = countedSet - pkg
                } else {
                    countedSet = countedSet + pkg
                    blockedSet = blockedSet - pkg
                    allowedSet = allowedSet - pkg
                }
            },
            onCycleLimit = {
                val nextIdx = if (limitMin == null) 0 else limitSteps.indexOf(limitMin) + 1
                if (nextIdx >= limitSteps.size) {
                    limitsMap = limitsMap - pkg
                } else {
                    limitsMap = limitsMap + (pkg to limitSteps[nextIdx])
                    blockedSet = blockedSet - pkg
                    allowedSet = allowedSet - pkg
                }
            },
            onToggleAllowed = {
                if (isAllowed) {
                    allowedSet = allowedSet - pkg
                } else {
                    allowedSet = allowedSet + pkg
                    blockedSet = blockedSet - pkg
                    countedSet = countedSet - pkg
                    limitsMap = limitsMap - pkg
                }
            }
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.94f),
        title = {
            Column {
                Text(
                    "App Rules — ${child.name}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "${countedSet.size} count • ${allowedSet.size} study • ${blockedSet.size} block • ${limitsMap.size} limit",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(470.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    label = { Text("Search ${installedAppsFromDevices.size} child APKs or presets", style = MaterialTheme.typography.labelSmall) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                EditSectionGroupBox(
                    title = "➕ Add Custom APK Package",
                    subtitle = "Manually add package to Count or Block",
                    expanded = customApkExpanded,
                    onToggleExpand = { customApkExpanded = !customApkExpanded }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = customPkgInput,
                            onValueChange = { customPkgInput = it.trim() },
                            label = { Text("e.g. com.game.app", style = MaterialTheme.typography.labelSmall) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = {
                                val pkg = customPkgInput.trim()
                                if (pkg.contains('.')) {
                                    countedSet = countedSet + pkg
                                    blockedSet = blockedSet - pkg
                                    allowedSet = allowedSet - pkg
                                    customPkgInput = ""
                                    countedExpanded = true
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.height(40.dp)
                        ) {
                            Text("Count", style = MaterialTheme.typography.labelSmall)
                        }
                        Button(
                            onClick = {
                                val pkg = customPkgInput.trim()
                                if (pkg.contains('.')) {
                                    blockedSet = blockedSet + pkg
                                    allowedSet = allowedSet - pkg
                                    countedSet = countedSet - pkg
                                    limitsMap = limitsMap - pkg
                                    customPkgInput = ""
                                    blockedExpanded = true
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.height(40.dp)
                        ) {
                            Text("Block", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    item(key = "section_counted") {
                        EditSectionGroupBox(
                            title = "📊 Count — Daily Limit (${countedApps.size})",
                            subtitle = if (countedSet.isNotEmpty()) {
                                "Only these ${countedSet.size} app(s) (+ limited) count toward Daily Shared Limit"
                            } else {
                                "None selected — counting all non-Study apps by default"
                            },
                            expanded = isSearching || (countedApps.isNotEmpty() && countedExpanded),
                            onToggleExpand = { countedExpanded = !countedExpanded }
                        ) {
                            if (countedApps.isEmpty()) {
                                Text(
                                    "Tap 'Count' on specific child APKs below to count ONLY those apps toward Daily Shared Limit.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                countedApps.forEach { app -> renderAppRow(app) }
                            }
                        }
                    }

                    if (allowedApps.isNotEmpty()) {
                        item(key = "section_allowed") {
                            EditSectionGroupBox(
                                title = "📚 Study Mode (${allowedApps.size})",
                                subtitle = allowedApps.take(3).joinToString(", ") { it.appName },
                                expanded = isSearching || allowedExpanded,
                                onToggleExpand = { allowedExpanded = !allowedExpanded }
                            ) {
                                allowedApps.forEach { app -> renderAppRow(app) }
                            }
                        }
                    }

                    if (blockedApps.isNotEmpty()) {
                        item(key = "section_blocked") {
                            EditSectionGroupBox(
                                title = "🚫 Block (${blockedApps.size})",
                                subtitle = blockedApps.take(3).joinToString(", ") { it.appName },
                                expanded = isSearching || blockedExpanded,
                                onToggleExpand = { blockedExpanded = !blockedExpanded }
                            ) {
                                blockedApps.forEach { app -> renderAppRow(app) }
                            }
                        }
                    }

                    if (limitedApps.isNotEmpty()) {
                        item(key = "section_limited") {
                            EditSectionGroupBox(
                                title = "⏱️ Limit (${limitedApps.size})",
                                subtitle = limitedApps.take(3).joinToString(", ") { "${it.appName} (${limitsMap[it.packageName]}m)" },
                                expanded = isSearching || limitedExpanded,
                                onToggleExpand = { limitedExpanded = !limitedExpanded }
                            ) {
                                limitedApps.forEach { app -> renderAppRow(app) }
                            }
                        }
                    }

                    item(key = "section_other_header") {
                        EditSectionGroupBox(
                            title = "📱 Saved Child APKs & Other Apps (${otherApps.size})",
                            subtitle = "Tap Count / Study / Block / Limit on any APK",
                            expanded = isSearching || otherExpanded,
                            onToggleExpand = { otherExpanded = !otherExpanded }
                        ) {
                            if (otherApps.isEmpty()) {
                                Text(
                                    "No matching apps.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                otherApps.forEach { app -> renderAppRow(app) }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(blockedSet.toList(), allowedSet.toList(), countedSet.toList(), limitsMap) }) {
                Text("Save & Sync")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun QuickLockMessageDialog(
    child: ChildProfile,
    onDismiss: () -> Unit,
    onSend: (message: String, msgType: Int, lockNow: Boolean) -> Unit
) {
    // 0 = Daily Shared Limit, 1 = Bedtime Lock, 2 = Parent Lock
    var msgType by remember { mutableIntStateOf(2) }
    var dailyMsg by remember { mutableStateOf(child.mockingMessage) }
    var bedtimeMsg by remember { mutableStateOf(child.effectiveBedtimeMessage()) }
    var parentMsg by remember { mutableStateOf(child.effectiveParentLockMessage()) }
    var presetsExpanded by remember { mutableStateOf(false) }
    val dailyPresets = remember {
        listOf(
            "Haha! Time's up! Go play outside! 😜",
            "Daily screen time is over! Come play! 🏀",
            "Time's up for today! Great job listening! 🌟",
            "Screen time finished — let's do something fun off-screen! 🎨"
        )
    }
    val bedtimePresets = remember {
        listOf(
            "🌙 Bedtime! Put the tablet away & go brush your teeth! 🪥😴",
            "😴 Sweet dreams! Screen time resumes tomorrow morning! 🌙",
            "🛌 Lights out! Time to read a story & sleep! ✨",
            "🦉 Sleepy owl says: time for bed! Good night! 🌙"
        )
    }
    val parentPresets = remember {
        listOf(
            "🔒 Locked by Mom / Dad! Please come talk to your parents! ❤️",
            "🍽️ Dinner time! Come to the table! 🍽️",
            "📚 Finish your homework first! 📚",
            "🛁 Time to take a bath & get ready! 🛁",
            "🧹 Tidy up your room, then we can unlock! 🌟"
        )
    }
    val activeMessage = when (msgType) {
        1 -> bedtimeMsg
        2 -> parentMsg
        else -> dailyMsg
    }
    val activePresets = when (msgType) {
        1 -> bedtimePresets
        2 -> parentPresets
        else -> dailyPresets
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.94f),
        title = {
            Text(
                "Lock Screen Messages — ${child.name}",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    val tabs = listOf(
                        Triple(0, "⏱️ Daily", MaterialTheme.colorScheme.primary),
                        Triple(1, "🌙 Bedtime", Color(0xFF311B92)),
                        Triple(2, "🔒 Parent", Color(0xFFC62828))
                    )
                    tabs.forEach { (typeId, label, tint) ->
                        val selected = msgType == typeId
                        OutlinedButton(
                            onClick = { msgType = typeId },
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (selected) tint.copy(alpha = 0.14f) else Color.Transparent
                            ),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
                            modifier = Modifier.weight(1f).height(34.dp)
                        ) {
                            Text(
                                if (selected) "✓ $label" else label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = activeMessage,
                    onValueChange = {
                        when (msgType) {
                            1 -> bedtimeMsg = it
                            2 -> parentMsg = it
                            else -> dailyMsg = it
                        }
                    },
                    label = {
                        Text(
                            when (msgType) {
                                1 -> "🌙 Bedtime Lock Message"
                                2 -> "🔒 Parent Lock Message"
                                else -> "⏱️ Daily Shared Limit Message"
                            },
                            style = MaterialTheme.typography.labelSmall
                        )
                    },
                    minLines = 2,
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
                EditSectionGroupBox(
                    title = "💬 Quick Messages (${activePresets.size})",
                    subtitle = "Tap to pick a ready-made lock message",
                    expanded = presetsExpanded,
                    onToggleExpand = { presetsExpanded = !presetsExpanded }
                ) {
                    activePresets.forEach { preset ->
                        OutlinedButton(
                            onClick = {
                                when (msgType) {
                                    1 -> bedtimeMsg = preset
                                    2 -> parentMsg = preset
                                    else -> dailyMsg = preset
                                }
                                presetsExpanded = false
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.fillMaxWidth().height(34.dp)
                        ) {
                            Text(
                                preset,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                    onClick = {
                        if (activeMessage.isNotBlank()) onSend(activeMessage.trim(), msgType, false)
                    },
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier.height(36.dp)
                ) {
                    Text("Save Text", style = MaterialTheme.typography.labelMedium)
                }
                if (msgType == 2) {
                    Button(
                        onClick = {
                            if (activeMessage.isNotBlank()) onSend(activeMessage.trim(), 2, true)
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier.height(36.dp)
                    ) {
                        Text("Lock & Show", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun ExtendTimeDialog(
    child: ChildProfile,
    onDismiss: () -> Unit,
    onExtend: (minutes: Int) -> Unit
) {
    var minutes by remember { mutableIntStateOf(15) }
    val quickPresets = remember { listOf(1, 5, 10, 15, 20, 30) }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.94f),
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Extend Time — ${child.name}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "+$minutes min",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Pick 1–30 min (unlocks ${child.name}'s devices immediately)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Slider(
                    value = minutes.toFloat(),
                    onValueChange = { minutes = it.toInt().coerceIn(1, 30) },
                    valueRange = 1f..30f,
                    steps = 28,
                    modifier = Modifier.height(30.dp)
                )
                // All 6 quick presets in one compact row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    quickPresets.forEach { preset ->
                        val selected = minutes == preset
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(34.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    if (selected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                                )
                                .border(
                                    1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                                    RoundedCornerShape(8.dp)
                                )
                                .clickable { minutes = preset },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "+${preset}m",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (selected) Color.White else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onExtend(minutes) },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32)),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                modifier = Modifier.height(38.dp)
            ) {
                Text("Add +${minutes}m", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun SendDeviceMessageDialog(
    targetLabel: String,
    onDismiss: () -> Unit,
    onSend: (String) -> Unit
) {
    var message by remember { mutableStateOf("") }
    val presets = remember {
        listOf(
            "It's dinner time, come on baby! 🍽️",
            "Come to your study room and do your homework! 📚",
            "Drink a glass of water & rest your eyes! 💧",
            "Time to wash up and brush your teeth! 🪥"
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("💬 Send Message to $targetLabel", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "Shows a floating message banner right on her screen (supports Unicode & Myanmar text!).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = message,
                    onValueChange = { message = it },
                    label = { Text("Message") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Quick Messages:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                presets.forEach { preset ->
                    OutlinedButton(
                        onClick = { message = preset },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(preset, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (message.isNotBlank()) onSend(message.trim())
                },
                enabled = message.isNotBlank()
            ) {
                Text("📨 Send Message")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
private fun VoiceCallDialog(
    child: ChildProfile,
    targetDeviceName: String? = null,
    onDismiss: () -> Unit,
    onSendVoice: (VoiceAnnouncement) -> Unit
) {
    val context = LocalContext.current
    val recorder = remember { VoiceRecorderHelper() }
    var isRecording by remember { mutableStateOf(false) }
    var recordSeconds by remember { mutableIntStateOf(0) }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            if (recorder.startRecording()) {
                isRecording = true
                recordSeconds = 0
            }
        } else {
            Toast.makeText(context, "Microphone permission needed for real voice call", Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(isRecording) {
        if (isRecording) {
            while (isRecording && recordSeconds < 15) {
                kotlinx.coroutines.delay(1000L)
                recordSeconds++
            }
            if (isRecording) {
                isRecording = false
                val encoded = recorder.stopAndEncodeBase64()
                if (encoded.isNotBlank()) {
                    onSendVoice(
                        VoiceAnnouncement(
                            senderName = "Mom / Dad",
                            textMessage = "",
                            audioPcmGzipBase64 = encoded,
                            sampleRate = VoiceRecorderHelper.SAMPLE_RATE
                        )
                    )
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = {
            recorder.cancel()
            onDismiss()
        },
        title = {
            Text(
                "🎙️ Call ${targetDeviceName ?: child.name}",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    "Tap to record your real voice (plays loud & clear over YouTube/games — she can tap 🎤 Talk Back to reply!).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Button(
                    onClick = {
                        if (!isRecording) {
                            val granted = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.RECORD_AUDIO
                            ) == PackageManager.PERMISSION_GRANTED
                            if (granted) {
                                if (recorder.startRecording()) {
                                    isRecording = true
                                    recordSeconds = 0
                                } else {
                                    Toast.makeText(context, "Mic busy or unavailable", Toast.LENGTH_SHORT).show()
                                }
                            } else {
                                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            }
                        } else {
                            isRecording = false
                            val encoded = recorder.stopAndEncodeBase64()
                            if (encoded.isNotBlank()) {
                                onSendVoice(
                                    VoiceAnnouncement(
                                        senderName = "Mom / Dad",
                                        textMessage = "",
                                        audioPcmGzipBase64 = encoded,
                                        sampleRate = VoiceRecorderHelper.SAMPLE_RATE
                                    )
                                )
                            } else {
                                Toast.makeText(context, "Recording too short — speak for at least 1 second!", Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isRecording) Color(0xFFD32F2F) else Color(0xFFE91E63)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(58.dp)
                ) {
                    Icon(Icons.Default.Mic, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (isRecording) "⏹️ Stop & Send Voice (0:${"%02d".format(recordSeconds)} / 0:15)"
                        else "🎙️ Record Real Voice",
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = {
                recorder.cancel()
                onDismiss()
            }) { Text("Close") }
        }
    )
}

/**
 * Optional Parent App Lock Screen supporting Fingerprint, Face Unlock, Device PIN/Pattern/Password
 * (via Android BiometricPrompt) PLUS CRayAdmin Parent PIN fallback!
 */
@Composable
private fun AdminAppLockGate(
    expectedParentPin: String,
    onUnlocked: () -> Unit
) {
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    var pinInput by remember { mutableStateOf("") }
    var pinError by remember { mutableStateOf(false) }

    fun launchBiometricOrDeviceLock() {
        val act = activity ?: return
        val bm = BiometricManager.from(act)
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.BIOMETRIC_WEAK or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (bm.canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) {
            Toast.makeText(act, "Use your CRayAdmin Parent PIN below", Toast.LENGTH_SHORT).show()
            return
        }
        val executor = ContextCompat.getMainExecutor(act)
        val prompt = BiometricPrompt(
            act,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onUnlocked()
                }
            }
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock CRayAdmin")
            .setSubtitle("Verify with Fingerprint, Face, PIN, or Password")
            .setAllowedAuthenticators(authenticators)
            .build()
        prompt.authenticate(info)
    }

    LaunchedEffect(Unit) {
        launchBiometricOrDeviceLock()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Image(
            painter = painterResource(com.cray.childcare.shared.R.drawable.cray_logo),
            contentDescription = "CRay Logo",
            modifier = Modifier
                .size(72.dp)
                .clip(RoundedCornerShape(16.dp))
        )
        Spacer(Modifier.height(16.dp))
        Text("CRayAdmin Locked", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text(
            "Verify with Fingerprint, Face Unlock, Device PIN/Password, or your Parent PIN.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = { launchBiometricOrDeviceLock() },
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
        ) {
            Text("🔐 Unlock with Fingerprint / Face / Device Lock", fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(18.dp))
        OutlinedTextField(
            value = pinInput,
            onValueChange = {
                pinInput = it.filter { c -> c.isDigit() }.take(6)
                pinError = false
            },
            label = { Text("Or Enter Parent PIN") },
            singleLine = true,
            isError = pinError,
            modifier = Modifier.fillMaxWidth()
        )
        if (pinError) {
            Text("Wrong Parent PIN!", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelSmall)
        }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(
            onClick = {
                if (pinInput == expectedParentPin) {
                    onUnlocked()
                } else {
                    pinError = true
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Unlock with Parent PIN")
        }
    }
}

/**
 * Star / Chore Reward Dialog: parents award stars for good behavior / chores,
 * and redeem 1 star for +minutesPerStar bonus screen time!
 */
@Composable
private fun StarRewardsDialog(
    child: ChildProfile,
    onDismiss: () -> Unit,
    onAwardStar: (String) -> Unit,
    onRedeemStar: () -> Unit
) {
    var customReason by remember { mutableStateOf("") }
    var expandedSection by remember { mutableStateOf<String?>("presets") }
    val chorePresets = remember {
        listOf(
            "📚 Finished homework neatly!",
            "🧹 Cleaned room & toys!",
            "🥦 Ate healthy meal!",
            "🎹 Practiced reading / music!",
            "💛 Helped Mom & Dad!"
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.94f),
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "⭐ ${child.name}'s Stars",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "⭐ ${child.starsBalance} (1★ = +${child.minutesPerStar}m)",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color(0xFFE65100)
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onRedeemStar,
                    enabled = child.starsBalance > 0,
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32)),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                    modifier = Modifier.fillMaxWidth().height(38.dp)
                ) {
                    Text(
                        "🎁 Redeem 1 Star → +${child.minutesPerStar}m Bonus Time",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                EditSectionGroupBox(
                    title = "✨ Quick Award (+1 Star)",
                    subtitle = "Tap any chore to award +1 star",
                    expanded = expandedSection == "presets",
                    onToggleExpand = {
                        expandedSection = if (expandedSection == "presets") null else "presets"
                    }
                ) {
                    chorePresets.forEach { preset ->
                        OutlinedButton(
                            onClick = { onAwardStar(preset) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                            modifier = Modifier.fillMaxWidth().height(34.dp)
                        ) {
                            Text(
                                "⭐ $preset",
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                EditSectionGroupBox(
                    title = "✏️ Custom Chore / Praise",
                    subtitle = "Type your own reason & tap +1 ⭐",
                    expanded = expandedSection == "custom",
                    onToggleExpand = {
                        expandedSection = if (expandedSection == "custom") null else "custom"
                    }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = customReason,
                            onValueChange = { customReason = it },
                            label = { Text("Reason", style = MaterialTheme.typography.labelSmall) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        Button(
                            onClick = {
                                onAwardStar(customReason.trim().ifBlank { "Great job!" })
                                customReason = ""
                            },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                            modifier = Modifier.height(40.dp)
                        ) { Text("+1 ⭐", style = MaterialTheme.typography.labelSmall) }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        }
    )
}
