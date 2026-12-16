package com.cray.childcare.admin

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Message
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.cray.childcare.shared.data.FamilyRepository
import com.cray.childcare.shared.face.FaceEnrollmentScreen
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
import com.cray.childcare.shared.ui.CRayTheme
import com.cray.childcare.shared.ui.MockingFaceCanvas
import com.cray.childcare.shared.ui.MockingSoundPlayer
import com.cray.childcare.shared.ui.PdfSheetHelper
import com.cray.childcare.shared.ui.VoiceAnnouncementPlayer
import com.cray.childcare.shared.ui.VoiceRecorderHelper
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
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
    val logs by repository.logs.collectAsState()
    val settings by repository.settings.collectAsState()
    val cloudRestConnected by repository.cloudRestConnected.collectAsState()
    val syncStatusMessage by repository.syncStatusMessage.collectAsState()

    var familyCode by remember { mutableStateOf(repository.getSavedFamilyCode()) }
    var wifiOnlyMode by remember { mutableStateOf(repository.isWifiOnlyMode()) }
    var currentTab by remember { mutableStateOf(AdminTab.CHILDREN) }
    var editingChild by remember { mutableStateOf<ChildProfile?>(null) }
    var enrollingChild by remember { mutableStateOf<ChildProfile?>(null) }
    var managingAppsChild by remember { mutableStateOf<ChildProfile?>(null) }
    var messagingChild by remember { mutableStateOf<ChildProfile?>(null) }
    var extendingChild by remember { mutableStateOf<ChildProfile?>(null) }
    var callingChild by remember { mutableStateOf<ChildProfile?>(null) }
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

    LaunchedEffect(familyCode) {
        if (familyCode.isNotBlank()) {
            repository.startListening(familyCode)
        }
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
            // Immediate One-Tap Global Lock / Unlock Bar (visible on Children & Devices tabs)
            if (currentTab == AdminTab.CHILDREN || currentTab == AdminTab.DEVICES) {
                val anyLocked = children.any { it.forceLocked } || devices.any { it.remoteForceLock }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = {
                            scope.launch {
                                children.forEach { repository.setChildForceLock(it, true) }
                                devices.forEach { repository.setDeviceRemoteForceLock(it, true) }
                                Toast.makeText(context, "Locked all child devices immediately!", Toast.LENGTH_SHORT).show()
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFD32F2F)),
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                    ) {
                        Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("LOCK ALL NOW", fontWeight = FontWeight.Bold)
                    }
                    Button(
                        onClick = {
                            scope.launch {
                                children.forEach { repository.setChildForceLock(it, false) }
                                devices.forEach { repository.setDeviceRemoteForceLock(it, false) }
                                Toast.makeText(context, "Unlocked all child devices!", Toast.LENGTH_SHORT).show()
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (anyLocked) Color(0xFF2E7D32) else Color(0xFF546E7A)
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(44.dp)
                    ) {
                        Icon(Icons.Default.LockOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("UNLOCK ALL", fontWeight = FontWeight.Bold)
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
                                onClick = { callingChild = replyChild },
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

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (currentTab) {
                AdminTab.CHILDREN -> ChildrenTab(
                    children = children,
                    devices = devices,
                    onExtendTime = { extendingChild = it },
                    onToggleLock = { child ->
                        scope.launch {
                            repository.setChildForceLock(child, !child.forceLocked)
                        }
                    },
                    onEdit = { editingChild = it },
                    onManageBlockedApps = { managingAppsChild = it },
                    onSendLockMessage = { messagingChild = it },
                    onVoiceCall = { callingChild = it },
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
                    onToggleRemoteLock = { device ->
                        scope.launch {
                            repository.setDeviceRemoteForceLock(device, !device.remoteForceLock)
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
                    }
                )

                AdminTab.ACTIVITY -> ActivityAndReportsTab(
                    children = children,
                    devices = devices,
                    logs = logs
                )

                AdminTab.SETTINGS -> SettingsTab(
                    settings = settings.copy(familyCode = familyCode),
                    isCloudAvailable = repository.isCloudAvailable || cloudRestConnected,
                    wifiOnlyMode = wifiOnlyMode,
                    wifiIp = wifiIp,
                    savedCloudUrl = repository.getSavedCloudSyncUrl(),
                    onToggleWifiOnlyMode = { enabled ->
                        wifiOnlyMode = enabled
                        repository.setWifiOnlyMode(enabled)
                        repository.startListening(familyCode)
                        Toast.makeText(
                            context,
                            if (enabled) "Wi-Fi Only Mode enabled (no cloud needed!)"
                            else "Cloud + Wi-Fi Mode enabled",
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    onSaveCloudUrl = { url ->
                        wifiOnlyMode = false
                        repository.setWifiOnlyMode(false)
                        repository.saveCloudSyncUrl(url)
                        repository.startListening(familyCode)
                        scope.launch {
                            repository.saveSettings(settings.copy(familyCode = familyCode))
                            children.forEach { repository.saveChild(it) }
                        }
                        Toast.makeText(
                            context,
                            if (url.isBlank()) "Switched to Home Wi-Fi Sync"
                            else "Cloud Sync URL saved! Works on 4G/5G & Wi-Fi!",
                            Toast.LENGTH_LONG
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
                    repository.saveChild(updated)
                    editingChild = null
                }
            },
            onDelete = if (isExisting) {
                {
                    scope.launch {
                        repository.deleteChild(child.id)
                        editingChild = null
                    }
                }
            } else null
        )
    }

    managingAppsChild?.let { child ->
        val allDeviceApps = remember(devices) {
            devices.flatMap { it.installedApps }
                .distinctBy { it.packageName }
                .sortedBy { it.appName.lowercase() }
        }
        BlockedAppsDialog(
            child = child,
            installedAppsFromDevices = allDeviceApps,
            onDismiss = { managingAppsChild = null },
            onSave = { blocked, allowed, limits ->
                scope.launch {
                    repository.saveChild(
                        child.copy(
                            blockedPackages = blocked,
                            allowedPackages = allowed,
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
            onSend = { newText, lockNow ->
                scope.launch {
                    repository.saveChild(
                        child.copy(
                            mockingMessage = newText,
                            forceLocked = if (lockNow) true else child.forceLocked
                        )
                    )
                    Toast.makeText(
                        context,
                        if (lockNow) "Locked & sent message to ${child.name}!"
                        else "Lock screen text updated for ${child.name}!",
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

    callingChild?.let { child ->
        VoiceCallDialog(
            child = child,
            onDismiss = { callingChild = null },
            onSendVoice = { announcement ->
                scope.launch {
                    repository.saveChild(child.copy(latestVoiceAnnouncement = announcement))
                    repository.logActivity(
                        ActivityLog(
                            childId = child.id,
                            childName = child.name,
                            deviceId = repository.getOrCreateDeviceId(),
                            deviceName = "Parent Admin",
                            eventType = ActivityEventType.VOICE_CALL_SENT,
                            message = if (announcement.audioPcmGzipBase64.isNotBlank()) {
                                "Sent real voice call to ${child.name}"
                            } else {
                                "Spoke to ${child.name}: \"${announcement.textMessage}\""
                            }
                        )
                    )
                    Toast.makeText(
                        context,
                        "Voice sent to ${child.name}'s tablet!",
                        Toast.LENGTH_SHORT
                    ).show()
                    callingChild = null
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
private fun ChildrenTab(
    children: List<ChildProfile>,
    devices: List<ManagedDevice>,
    onExtendTime: (ChildProfile) -> Unit,
    onToggleLock: (ChildProfile) -> Unit,
    onEdit: (ChildProfile) -> Unit,
    onManageBlockedApps: (ChildProfile) -> Unit,
    onSendLockMessage: (ChildProfile) -> Unit,
    onVoiceCall: (ChildProfile) -> Unit,
    onEnrollFace: (ChildProfile) -> Unit
) {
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
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(Color(child.avatarColorHex)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    child.name.take(1).uppercase(),
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(
                                    "${child.name} ${child.mockingStyle.emoji}",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    "Shared today: ${child.formattedUsedTime()} / ${child.formattedAllowedTime()}",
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
                            IconButton(onClick = { onEdit(child) }) {
                                Icon(Icons.Default.Edit, contentDescription = "Edit")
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
                                if (child.bedtimeEnabled) "%02d:%02d–%02d:%02d".format(
                                    child.bedtimeStartHour, child.bedtimeStartMinute,
                                    child.bedtimeEndHour, child.bedtimeEndMinute
                                ) else "Off"
                            }"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onExtendTime(child) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("+Extend")
                        }
                        OutlinedButton(
                            onClick = { onEnrollFace(child) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Face, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Face")
                        }
                        Button(
                            onClick = { onToggleLock(child) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (child.forceLocked) Color(0xFF2E7D32) else MaterialTheme.colorScheme.error
                            ),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                if (child.forceLocked) Icons.Default.LockOpen else Icons.Default.Lock,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(if (child.forceLocked) "Unlock" else "Lock")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onManageBlockedApps(child) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Block, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(3.dp))
                            Text("Apps", style = MaterialTheme.typography.labelMedium)
                        }
                        OutlinedButton(
                            onClick = { onSendLockMessage(child) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Message, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(3.dp))
                            Text("Text", style = MaterialTheme.typography.labelMedium)
                        }
                        Button(
                            onClick = { onVoiceCall(child) },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFE91E63)),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(3.dp))
                            Text("Call", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DevicesTab(
    devices: List<ManagedDevice>,
    children: List<ChildProfile>,
    familyCode: String,
    syncStatus: String,
    onToggleRemoteLock: (ManagedDevice) -> Unit,
    onToggleIconHidden: (ManagedDevice) -> Unit,
    onUpdateDeviceMode: (ManagedDevice, Boolean, ChildProfile?) -> Unit,
    onDeleteDevice: (ManagedDevice) -> Unit
) {
    var deviceToDelete by remember { mutableStateOf<ManagedDevice?>(null) }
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

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        items(devices, key = { it.deviceId }) { device ->
            val online = device.isOnline()
            Card(elevation = CardDefaults.cardElevation(2.dp)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(device.deviceName, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(
                                "${device.manufacturer} ${device.model} • Battery ${device.batteryPercent}%",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (online) Color(0xFF2E7D32) else Color(0xFF757575))
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    if (online) "ONLINE" else "OFFLINE",
                                    color = Color.White,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            IconButton(onClick = { deviceToDelete = device }) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = "Remove Device",
                                    tint = MaterialTheme.colorScheme.error
                                )
                            }
                        }
                    }

                    val runningApps = device.activeRunningApps
                        .ifEmpty { listOfNotNull(device.currentForegroundApp.ifBlank { null }) }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (online && runningApps.isNotEmpty()) Color(0xFFE3F2FD) else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = if (runningApps.isNotEmpty()) {
                                "📱 Running Apps (${runningApps.size}):"
                            } else {
                                "📱 Running Apps: Idle / Home Screen"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (online && runningApps.isNotEmpty()) Color(0xFF0D47A1) else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        runningApps.forEach { appLabel ->
                            Text(
                                text = "• $appLabel",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = Color(0xFF1565C0)
                            )
                        }
                    }
                    Text(
                        text = "Active child: ${device.activeChildName ?: device.assignedChildName ?: "None"}",
                        style = MaterialTheme.typography.bodySmall
                    )

                    // Face Recognition ON/OFF (Shared Phone vs Dedicated Child Tablet)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (device.faceRecognitionRequired) "Face Recognition: ON" else "Face Recognition: OFF (Dedicated Tablet)",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (device.faceRecognitionRequired) {
                                    "Shared phone — checks camera for child vs adult"
                                } else {
                                    "Always tracks: ${device.assignedChildName ?: children.firstOrNull()?.name ?: "First child"}"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = device.faceRecognitionRequired,
                            onCheckedChange = { requireFace ->
                                val defaultChild = children.find { it.id == device.assignedChildId }
                                    ?: children.firstOrNull()
                                onUpdateDeviceMode(device, requireFace, if (requireFace) null else defaultChild)
                            }
                        )
                    }

                    // If Dedicated Tablet Mode & multiple children exist, allow tapping to pick which child owns this tablet
                    if (!device.faceRecognitionRequired && children.size > 1) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            children.forEach { child ->
                                val selected = device.assignedChildId == child.id
                                OutlinedButton(
                                    onClick = { onUpdateDeviceMode(device, false, child) },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(
                                        if (selected) "✓ ${child.name}" else child.name,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { onToggleIconHidden(device) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                if (device.iconHidden) Icons.Default.Visibility else Icons.Default.VisibilityOff,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (device.iconHidden) "Show Icon" else "Hide Icon")
                        }
                        Button(
                            onClick = { onToggleRemoteLock(device) },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (device.remoteForceLock) Color(0xFF2E7D32) else MaterialTheme.colorScheme.error
                            ),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                if (device.remoteForceLock) Icons.Default.LockOpen else Icons.Default.Lock,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (device.remoteForceLock) "Unlock" else "Lock Now")
                        }
                    }
                }
            }
        }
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
private fun ActivityAndReportsTab(
    children: List<ChildProfile>,
    devices: List<ManagedDevice>,
    logs: List<ActivityLog>
) {
    var showReports by remember { mutableStateOf(true) }
    val fmt = remember { SimpleDateFormat("MMM d, HH:mm:ss", Locale.getDefault()) }
    val allDeviceApps = remember(devices) {
        devices.flatMap { it.installedApps }.associateBy { it.packageName }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (showReports) {
                Button(onClick = { showReports = true }, modifier = Modifier.weight(1f)) {
                    Text("Weekly Reports")
                }
                OutlinedButton(onClick = { showReports = false }, modifier = Modifier.weight(1f)) {
                    Text("Live Log (${logs.size})")
                }
            } else {
                OutlinedButton(onClick = { showReports = true }, modifier = Modifier.weight(1f)) {
                    Text("Weekly Reports")
                }
                Button(onClick = { showReports = false }, modifier = Modifier.weight(1f)) {
                    Text("Live Log (${logs.size})")
                }
            }
        }

        if (showReports) {
            if (children.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                    Text("Add a child to see weekly screen time charts and top apps.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                val last7Days = remember {
                    val today = java.time.LocalDate.now()
                    (6 downTo 0).map { offset -> today.minusDays(offset.toLong()) }
                }
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(children, key = { it.id }) { child ->
                        Card(elevation = CardDefaults.cardElevation(2.dp)) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        "${child.name} — 7-Day Screen Time",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        "Today: ${child.formattedUsedTime()}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }

                                // 7-Day Bar Chart
                                val values = last7Days.map { date ->
                                    val key = date.toString()
                                    if (key == java.time.LocalDate.now().toString()) {
                                        (child.effectiveUsedSecondsToday() / 60L).toInt()
                                    } else {
                                        child.dailyHistoryMinutes[key] ?: 0
                                    }
                                }
                                val maxVal = (values.maxOrNull() ?: 60).coerceAtLeast(child.dailyLimitMinutes).coerceAtLeast(30)

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(130.dp),
                                    horizontalArrangement = Arrangement.SpaceEvenly,
                                    verticalAlignment = Alignment.Bottom
                                ) {
                                    last7Days.forEachIndexed { idx, date ->
                                        val mins = values[idx]
                                        val frac = (mins.toFloat() / maxVal.toFloat()).coerceIn(0.05f, 1f)
                                        val overLimit = mins >= child.dailyLimitMinutes
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.Bottom,
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text(
                                                "${mins}m",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (overLimit) Color(0xFFD32F2F) else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Spacer(Modifier.height(4.dp))
                                            Box(
                                                modifier = Modifier
                                                    .width(22.dp)
                                                    .height((82 * frac).dp)
                                                    .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                                                    .background(
                                                        if (overLimit) Color(0xFFE53935)
                                                        else Color(child.avatarColorHex)
                                                    )
                                            )
                                            Spacer(Modifier.height(4.dp))
                                            Text(
                                                date.dayOfWeek.name.take(3),
                                                style = MaterialTheme.typography.labelSmall
                                            )
                                        }
                                    }
                                }

                                // Top Apps Today
                                val topApps = child.effectiveTopAppsSecondsToday()
                                    .entries
                                    .sortedByDescending { it.value }
                                    .take(5)
                                if (topApps.isNotEmpty()) {
                                    Text(
                                        "Top Apps Today",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold
                                    )
                                    val maxAppSec = topApps.first().value.coerceAtLeast(1L)
                                    topApps.forEach { (pkg, secs) ->
                                        val label = allDeviceApps[pkg]?.appName
                                            ?: POPULAR_APP_PRESETS.find { it.packageName == pkg }?.appName
                                            ?: pkg.substringAfterLast('.')
                                        val mins = (secs / 60L).coerceAtLeast(1L)
                                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text(label, style = MaterialTheme.typography.bodySmall)
                                                Text("${mins}m", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
                                            }
                                            LinearProgressIndicator(
                                                progress = { (secs.toFloat() / maxAppSec.toFloat()).coerceIn(0f, 1f) },
                                                modifier = Modifier.fillMaxWidth().height(5.dp)
                                            )
                                        }
                                    }
                                } else {
                                    Text(
                                        "No app usage recorded today yet.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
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
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(logs, key = { it.id }) { log ->
                        Card(elevation = CardDefaults.cardElevation(1.dp)) {
                            Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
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
                                Spacer(Modifier.height(4.dp))
                                Text(log.message, style = MaterialTheme.typography.bodyMedium)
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
    savedCloudUrl: String,
    onToggleWifiOnlyMode: (Boolean) -> Unit,
    onSaveCloudUrl: (String) -> Unit,
    onSaveSettings: (FamilySettings) -> Unit,
    onCopyCode: () -> Unit
) {
    var pin by remember(settings.parentPin) { mutableStateOf(settings.parentPin) }
    var interval by remember(settings.checkIntervalSeconds) { mutableIntStateOf(settings.checkIntervalSeconds) }
    var threshold by remember(settings.faceMatchThreshold) { mutableFloatStateOf(settings.faceMatchThreshold) }
    var cloudUrl by remember(savedCloudUrl) { mutableStateOf(savedCloudUrl) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Card(elevation = CardDefaults.cardElevation(2.dp)) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Family Pairing Code", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = settings.familyCode,
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    OutlinedButton(onClick = onCopyCode) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Copy")
                    }
                }
                Text(
                    text = if (isCloudAvailable) {
                        "Cloud Sync is ACTIVE (works anywhere over 4G/5G Mobile Data or Wi-Fi!)."
                    } else {
                        "Home Wi-Fi Auto-Sync is active (Admin IP: ${wifiIp.ifBlank { "Connect to Wi-Fi" }}). Add a free Cloud Sync URL below to also work over 4G/5G Mobile Data!"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Sync Mode Card: Wi-Fi Only Mode vs Cloud Sync
        Card(elevation = CardDefaults.cardElevation(2.dp)) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Wi-Fi Only Mode",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (wifiOnlyMode) {
                                "ON — Fast local Home Wi-Fi sync (Host IP: ${wifiIp.ifBlank { "Connect to Wi-Fi" }}). No internet or cloud account needed."
                            } else {
                                "OFF — Uses Cloud Sync URL for 4G/5G Mobile Data + Home Wi-Fi."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = wifiOnlyMode,
                        onCheckedChange = onToggleWifiOnlyMode
                    )
                }

                if (!wifiOnlyMode) {
                    OutlinedTextField(
                        value = cloudUrl,
                        onValueChange = { cloudUrl = it.trim() },
                        label = { Text("Cloud Sync URL (Firebase / Worker)") },
                        placeholder = { Text("https://your-project-default-rtdb.firebaseio.com") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = { onSaveCloudUrl(cloudUrl) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Save & Activate Cloud Sync")
                    }
                }
            }
        }

        Card(elevation = CardDefaults.cardElevation(2.dp)) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Parent Controls", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

                OutlinedTextField(
                    value = pin,
                    onValueChange = { pin = it.filter { c -> c.isDigit() }.take(6) },
                    label = { Text("Parent Unlock PIN") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("Face Check Interval: ${interval}s")
                Slider(
                    value = interval.toFloat(),
                    onValueChange = { interval = it.toInt() },
                    valueRange = 5f..60f
                )

                Text("Face Recognition Strictness: ${(threshold * 100).toInt()}%")
                Slider(
                    value = threshold,
                    onValueChange = { threshold = it },
                    valueRange = 0.60f..0.90f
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
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Save Settings")
                }
            }
        }
    }
}

@Composable
private fun EditChildDialog(
    initial: ChildProfile,
    isExisting: Boolean,
    onDismiss: () -> Unit,
    onSave: (ChildProfile) -> Unit,
    onDelete: (() -> Unit)?
) {
    val context = LocalContext.current
    var name by remember { mutableStateOf(initial.name) }
    var dailyLimit by remember { mutableIntStateOf(initial.dailyLimitMinutes) }
    var bedtimeEnabled by remember { mutableStateOf(initial.bedtimeEnabled) }
    var bedtimeStart by remember { mutableIntStateOf(initial.bedtimeStartHour) }
    var bedtimeEnd by remember { mutableIntStateOf(initial.bedtimeEndHour) }
    var mockingStyle by remember { mutableStateOf(initial.mockingStyle) }
    var lockWallpaper by remember { mutableStateOf(initial.lockWallpaper) }
    var mockingMessage by remember { mutableStateOf(initial.mockingMessage) }
    var soundEnabled by remember { mutableStateOf(initial.soundEnabled) }
    var warningMinutes by remember { mutableIntStateOf(initial.warningMinutesBeforeLock) }
    var cameraCoverLock by remember { mutableStateOf(initial.cameraCoverLockEnabled) }
    var breakEnabled by remember { mutableStateOf(initial.breakEnabled) }
    var breakAfterMinutes by remember { mutableIntStateOf(initial.breakAfterMinutes) }
    var breakDurationMinutes by remember { mutableIntStateOf(initial.breakDurationMinutes) }
    var breakMessage by remember { mutableStateOf(initial.breakMessage) }
    var mathRewardEnabled by remember { mutableStateOf(initial.mathRewardEnabled) }
    var mathRewardMinutes by remember { mutableIntStateOf(initial.mathRewardMinutes) }
    var rewardMode by remember { mutableStateOf(initial.rewardMode) }
    var sheetTitle by remember { mutableStateOf(initial.reviewSheet?.title ?: "Class Review Sheet") }
    var sheetAnswerKeyText by remember { mutableStateOf(initial.reviewSheet?.answerKey?.joinToString(", ") ?: "") }
    var sheetBase64 by remember { mutableStateOf(initial.reviewSheet?.pageImageBase64 ?: "") }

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

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isExisting) "Edit ${initial.name}" else "Add Child") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Child Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                val limitLabel = if (dailyLimit >= 60) {
                    val h = dailyLimit / 60
                    val m = dailyLimit % 60
                    if (m > 0) "$dailyLimit min (${h}h ${m}m)" else "$dailyLimit min (${h}h)"
                } else "$dailyLimit min"
                Text("Daily Shared Limit: $limitLabel", fontWeight = FontWeight.SemiBold)
                Slider(
                    value = dailyLimit.toFloat().coerceIn(15f, 360f),
                    onValueChange = { dailyLimit = ((it.toInt() / 5) * 5).coerceIn(15, 360) },
                    valueRange = 15f..360f
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Bedtime Lock ($bedtimeStart:00 – $bedtimeEnd:00)")
                    Switch(checked = bedtimeEnabled, onCheckedChange = { bedtimeEnabled = it })
                }

                if (bedtimeEnabled) {
                    Text("Bedtime starts at ${bedtimeStart}:00")
                    Slider(
                        value = bedtimeStart.toFloat(),
                        onValueChange = { bedtimeStart = it.toInt() },
                        valueRange = 18f..23f
                    )
                    Text("Morning unlock at ${bedtimeEnd}:00")
                    Slider(
                        value = bedtimeEnd.toFloat(),
                        onValueChange = { bedtimeEnd = it.toInt() },
                        valueRange = 5f..10f
                    )
                }

                Text("Mocking Face Style: ${mockingStyle.displayName}", fontWeight = FontWeight.SemiBold)
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    MockingFaceCanvas(style = mockingStyle, size = 128.dp)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MockingStyle.entries.forEach { style ->
                        val selected = style == mockingStyle
                        Column(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                    else Color.Transparent
                                )
                                .border(
                                    width = if (selected) 2.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.primary else Color.LightGray,
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .clickable { mockingStyle = style }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(style.emoji, style = MaterialTheme.typography.titleLarge)
                            Text(
                                style.displayName.substringBefore(" "),
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1
                            )
                        }
                    }
                }

                Text("Lock Screen Wallpaper: ${lockWallpaper.displayName}", fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LockWallpaper.entries.forEach { wp ->
                        val selected = wp == lockWallpaper
                        Column(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color(wp.previewColorHex))
                                .border(
                                    width = if (selected) 3.dp else 1.dp,
                                    color = if (selected) MaterialTheme.colorScheme.primary else Color.Gray,
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .clickable { lockWallpaper = wp }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(wp.emoji, style = MaterialTheme.typography.titleMedium)
                            Text(
                                wp.displayName.substringBefore(" "),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (wp == LockWallpaper.NIGHT_GALAXY) Color.White else Color(0xFF212121),
                                maxLines = 1
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = mockingMessage,
                    onValueChange = { mockingMessage = it },
                    label = { Text("Mocking Message on Lock Screen") },
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Funny Taunt Sound")
                        IconButton(onClick = { MockingSoundPlayer.playFunnyTaunt(mockingStyle) }) {
                            Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = "Preview Sound")
                        }
                    }
                    Switch(checked = soundEnabled, onCheckedChange = { soundEnabled = it })
                }

                Text("Countdown Warning: $warningMinutes min before lock", fontWeight = FontWeight.SemiBold)
                Slider(
                    value = warningMinutes.toFloat(),
                    onValueChange = { warningMinutes = (it.toInt() / 5) * 5 },
                    valueRange = 5f..30f
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Lock if Camera Covered")
                    Switch(checked = cameraCoverLock, onCheckedChange = { cameraCoverLock = it })
                }

                // Healthy Short Break Settings
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Healthy Short Break", fontWeight = FontWeight.Bold)
                    Switch(checked = breakEnabled, onCheckedChange = { breakEnabled = it })
                }
                if (breakEnabled) {
                    Text("Take break after: $breakAfterMinutes min of use", fontWeight = FontWeight.SemiBold)
                    Slider(
                        value = breakAfterMinutes.toFloat(),
                        onValueChange = { breakAfterMinutes = ((it.toInt() / 5) * 5).coerceIn(15, 120) },
                        valueRange = 15f..120f
                    )
                    Text("Break duration: $breakDurationMinutes min (5–30m)", fontWeight = FontWeight.SemiBold)
                    Slider(
                        value = breakDurationMinutes.toFloat(),
                        onValueChange = { breakDurationMinutes = it.toInt().coerceIn(5, 30) },
                        valueRange = 5f..30f
                    )
                    OutlinedTextField(
                        value = breakMessage,
                        onValueChange = { breakMessage = it },
                        label = { Text("Break Message") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                    val breakPresets = listOf(
                        "Exercise 5 min before continuing! 🤸",
                        "Drink a glass of water & rest your eyes! 💧👀",
                        "Stretch your legs & look outside! 🌳"
                    )
                    breakPresets.forEach { preset ->
                        OutlinedButton(
                            onClick = { breakMessage = preset },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(preset, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }

                // Reward Settings (1x/day bonus on Time's Up: Math Quiz OR PDF Class Review Sheet!)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("🧮 Time's Up Reward (1x/day)", fontWeight = FontWeight.Bold)
                    Switch(checked = mathRewardEnabled, onCheckedChange = { mathRewardEnabled = it })
                }
                if (mathRewardEnabled) {
                    Text(
                        "Correct answer bonus: +$mathRewardMinutes min (5–30m)",
                        fontWeight = FontWeight.SemiBold
                    )
                    Slider(
                        value = mathRewardMinutes.toFloat(),
                        onValueChange = { mathRewardMinutes = it.toInt().coerceIn(5, 30) },
                        valueRange = 5f..30f
                    )

                    Text("Reward Type:", fontWeight = FontWeight.SemiBold)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        RewardMode.entries.forEach { mode ->
                            val selected = mode == rewardMode
                            OutlinedButton(
                                onClick = { rewardMode = mode },
                                modifier = Modifier.weight(1f)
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

                    if (rewardMode == RewardMode.REVIEW_SHEET || rewardMode == RewardMode.BOTH) {
                        OutlinedTextField(
                            value = sheetTitle,
                            onValueChange = { sheetTitle = it },
                            label = { Text("Class Review Sheet Title") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = { pdfPickerLauncher.launch(arrayOf("application/pdf")) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                if (sheetBase64.isNotBlank()) "📄 PDF Loaded ✓ (Tap to Change)"
                                else "📄 Pick Class Review Sheet (PDF)"
                            )
                        }
                        OutlinedTextField(
                            value = sheetAnswerKeyText,
                            onValueChange = { sheetAnswerKeyText = it },
                            label = { Text("Answer Key (comma or newline separated; use / for synonyms)") },
                            placeholder = { Text("e.g. happy/glad, photosynthesis, sun gives light and heat") },
                            minLines = 2,
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                if (onDelete != null) {
                    TextButton(
                        onClick = onDelete,
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Delete Child Profile")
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
                                dailyLimitMinutes = dailyLimit.coerceIn(15, 360),
                                bedtimeEnabled = bedtimeEnabled,
                                bedtimeStartHour = bedtimeStart,
                                bedtimeEndHour = bedtimeEnd,
                                mockingStyle = mockingStyle,
                                lockWallpaper = lockWallpaper,
                                mockingMessage = mockingMessage.ifBlank { "Haha! Time's up! Go play outside!" },
                                soundEnabled = soundEnabled,
                                warningMinutesBeforeLock = warningMinutes.coerceIn(5, 30),
                                cameraCoverLockEnabled = cameraCoverLock,
                                breakEnabled = breakEnabled,
                                breakAfterMinutes = breakAfterMinutes.coerceIn(15, 120),
                                breakDurationMinutes = breakDurationMinutes.coerceIn(5, 30),
                                breakMessage = breakMessage.ifBlank {
                                    "Break time! Drink a glass of water & exercise 5 min before continuing! 💧🤸"
                                },
                                mathRewardEnabled = mathRewardEnabled,
                                mathRewardMinutes = mathRewardMinutes.coerceIn(5, 30),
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
private fun BlockedAppsDialog(
    child: ChildProfile,
    installedAppsFromDevices: List<InstalledAppInfo>,
    onDismiss: () -> Unit,
    onSave: (blocked: List<String>, allowed: List<String>, perAppLimits: Map<String, Int>) -> Unit
) {
    var blockedSet by remember { mutableStateOf(child.blockedPackages.toSet()) }
    var allowedSet by remember { mutableStateOf(child.allowedPackages.toSet()) }
    var limitsMap by remember { mutableStateOf(child.perAppLimitsMinutes.toMap()) }
    var searchQuery by remember { mutableStateOf("") }
    var customPkgInput by remember { mutableStateOf("") }

    val limitSteps = remember { listOf(15, 20, 30, 45, 60) }

    val allKnownApps = remember(installedAppsFromDevices, blockedSet, allowedSet, limitsMap) {
        val map = LinkedHashMap<String, InstalledAppInfo>()
        installedAppsFromDevices.forEach { map[it.packageName] = it }
        POPULAR_APP_PRESETS.forEach { preset ->
            if (!map.containsKey(preset.packageName)) map[preset.packageName] = preset
        }
        (blockedSet + allowedSet + limitsMap.keys).forEach { pkg ->
            if (!map.containsKey(pkg)) map[pkg] = InstalledAppInfo(pkg, pkg.substringAfterLast('.'))
        }
        map.values.sortedWith(
            compareByDescending<InstalledAppInfo> {
                blockedSet.contains(it.packageName) ||
                    limitsMap.containsKey(it.packageName) ||
                    allowedSet.contains(it.packageName)
            }.thenBy { it.appName.lowercase() }
        )
    }

    val filteredApps = remember(allKnownApps, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isBlank()) allKnownApps
        else allKnownApps.filter {
            it.appName.lowercase().contains(q) || it.packageName.lowercase().contains(q)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("App Rules — ${child.name}", fontWeight = FontWeight.Bold)
                Text(
                    "${blockedSet.size} blocked • ${limitsMap.size} limited • ${allowedSet.size} Free/Study (no time count)",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(440.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    label = { Text("Search apps or package name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = customPkgInput,
                        onValueChange = { customPkgInput = it.trim() },
                        label = { Text("Custom APK (e.g. com.game.app)") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            val pkg = customPkgInput.trim()
                            if (pkg.contains('.')) {
                                blockedSet = blockedSet + pkg
                                allowedSet = allowedSet - pkg
                                limitsMap = limitsMap - pkg
                                customPkgInput = ""
                            }
                        }
                    ) {
                        Text("Block")
                    }
                }

                LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(filteredApps, key = { it.packageName }) { app ->
                        val pkg = app.packageName
                        val isBlocked = blockedSet.contains(pkg)
                        val isAllowed = allowedSet.contains(pkg)
                        val limitMin = limitsMap[pkg]

                        val bgColor = when {
                            isBlocked -> Color(0xFFFFEBEE)
                            limitMin != null -> Color(0xFFFFF8E1)
                            isAllowed -> Color(0xFFE8F5E9)
                            else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(bgColor)
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Column {
                                Text(
                                    text = app.appName,
                                    fontWeight = FontWeight.SemiBold,
                                    color = when {
                                        isBlocked -> Color(0xFFC62828)
                                        isAllowed -> Color(0xFF2E7D32)
                                        else -> MaterialTheme.colorScheme.onSurface
                                    }
                                )
                                Text(
                                    text = pkg,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                // Block toggle
                                TextButton(
                                    onClick = {
                                        if (isBlocked) {
                                            blockedSet = blockedSet - pkg
                                        } else {
                                            blockedSet = blockedSet + pkg
                                            allowedSet = allowedSet - pkg
                                            limitsMap = limitsMap - pkg
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(
                                        if (isBlocked) "Blocked ✓" else "Block",
                                        color = if (isBlocked) Color(0xFFC62828) else MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (isBlocked) FontWeight.Bold else FontWeight.Normal
                                    )
                                }

                                // Per-App Limit cycle (Off -> 15m -> 20m -> 30m -> 45m -> 60m -> Off)
                                TextButton(
                                    onClick = {
                                        val nextIdx = if (limitMin == null) 0 else limitSteps.indexOf(limitMin) + 1
                                        if (nextIdx >= limitSteps.size) {
                                            limitsMap = limitsMap - pkg
                                        } else {
                                            limitsMap = limitsMap + (pkg to limitSteps[nextIdx])
                                            blockedSet = blockedSet - pkg
                                            allowedSet = allowedSet - pkg
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(
                                        if (limitMin != null) "${limitMin}m/day" else "Limit",
                                        color = if (limitMin != null) Color(0xFFE65100) else MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (limitMin != null) FontWeight.Bold else FontWeight.Normal
                                    )
                                }

                                // Exclusive Free / Study app toggle (excluded from usage time & break count!)
                                TextButton(
                                    onClick = {
                                        if (isAllowed) {
                                            allowedSet = allowedSet - pkg
                                        } else {
                                            allowedSet = allowedSet + pkg
                                            blockedSet = blockedSet - pkg
                                            limitsMap = limitsMap - pkg
                                        }
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(
                                        if (isAllowed) "Free/Study ✓" else "Free/Study",
                                        color = if (isAllowed) Color(0xFF2E7D32) else MaterialTheme.colorScheme.onSurfaceVariant,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (isAllowed) FontWeight.Bold else FontWeight.Normal
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(blockedSet.toList(), allowedSet.toList(), limitsMap) }) {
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
    onSend: (message: String, lockNow: Boolean) -> Unit
) {
    var message by remember { mutableStateOf(child.mockingMessage) }
    val presets = remember {
        listOf(
            "Haha! Time's up! Go play outside! 😜",
            "Dinner time! Come to the table! 🍽️",
            "Finish your homework first! 📚",
            "Bedtime! Go brush your teeth! 🪥",
            "Come talk to Mom & Dad! ❤️"
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Lock Screen Text — ${child.name}", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Type any message to display on ${child.name}'s lock screen (updates live if already locked!).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = message,
                    onValueChange = { message = it },
                    label = { Text("Message shown on lock screen") },
                    minLines = 2,
                    maxLines = 4,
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
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                    onClick = {
                        if (message.isNotBlank()) onSend(message.trim(), false)
                    }
                ) {
                    Text("Save Text")
                }
                Button(
                    onClick = {
                        if (message.isNotBlank()) onSend(message.trim(), true)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Lock & Show")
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
    val quickRow1 = remember { listOf(1, 5, 10) }
    val quickRow2 = remember { listOf(15, 20, 30) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Extend Time — ${child.name}", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "+$minutes min",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "Slide or pick 1–30 minutes (also unlocks devices immediately)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Slider(
                    value = minutes.toFloat(),
                    onValueChange = { minutes = it.toInt().coerceIn(1, 30) },
                    valueRange = 1f..30f,
                    steps = 28
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    quickRow1.forEach { preset ->
                        OutlinedButton(
                            onClick = { minutes = preset },
                            modifier = Modifier.weight(1f)
                        ) { Text("+${preset}m") }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    quickRow2.forEach { preset ->
                        OutlinedButton(
                            onClick = { minutes = preset },
                            modifier = Modifier.weight(1f)
                        ) { Text("+${preset}m") }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onExtend(minutes) },
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32))
            ) {
                Text("Add +${minutes}m")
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
    onDismiss: () -> Unit,
    onSendVoice: (VoiceAnnouncement) -> Unit
) {
    val context = LocalContext.current
    val recorder = remember { VoiceRecorderHelper() }
    var isRecording by remember { mutableStateOf(false) }
    var recordSeconds by remember { mutableIntStateOf(0) }
    var textMessage by remember { mutableStateOf("It's dinner time, come on baby!") }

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
                // Auto-send at 15s max
                isRecording = false
                val encoded = recorder.stopAndEncodeBase64()
                if (encoded.isNotBlank()) {
                    onSendVoice(
                        VoiceAnnouncement(
                            senderName = "Mom / Dad",
                            textMessage = textMessage.trim(),
                            audioPcmGzipBase64 = encoded,
                            sampleRate = VoiceRecorderHelper.SAMPLE_RATE
                        )
                    )
                }
            }
        }
    }

    val quickCalls = remember {
        listOf(
            "It's dinner time, come on baby!",
            "Come to your study room and do your homework!",
            "Time to wash up and brush your teeth!",
            "Come give Mom & Dad a hug!"
        )
    }

    AlertDialog(
        onDismissRequest = {
            recorder.cancel()
            onDismiss()
        },
        title = { Text("🎙️ Call ${child.name} on Tablet", fontWeight = FontWeight.Bold) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "Record your real voice (plays loud & clear over YouTube/games!) OR tap Speak Text below.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // Big Real Voice Record / Stop & Send Button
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
                                        textMessage = textMessage.trim(),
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
                        .height(54.dp)
                ) {
                    Icon(Icons.Default.Mic, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (isRecording) "⏹️ Stop & Send Voice (0:${"%02d".format(recordSeconds)} / 0:15)"
                        else "🎙️ Record Real Voice",
                        fontWeight = FontWeight.Bold
                    )
                }

                OutlinedTextField(
                    value = textMessage,
                    onValueChange = { textMessage = it },
                    label = { Text("Banner Caption / Spoken Text") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )

                Text("Quick Call Presets:", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                quickCalls.forEach { preset ->
                    OutlinedButton(
                        onClick = { textMessage = preset },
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
                    if (textMessage.isNotBlank()) {
                        recorder.cancel()
                        onSendVoice(
                            VoiceAnnouncement(
                                senderName = "Mom / Dad",
                                textMessage = textMessage.trim(),
                                audioPcmGzipBase64 = ""
                            )
                        )
                    }
                },
                enabled = !isRecording
            ) {
                Text("🔊 Speak Text")
            }
        },
        dismissButton = {
            TextButton(onClick = {
                recorder.cancel()
                onDismiss()
            }) { Text("Cancel") }
        }
    )
}
