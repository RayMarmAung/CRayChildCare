package com.cray.childcare.child

import android.Manifest
import android.app.Activity
import android.app.AppOpsManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.cray.childcare.child.service.ChildDeviceAdminReceiver
import com.cray.childcare.child.service.ChildLockAccessibilityService
import com.cray.childcare.child.service.DeviceOwnerProtectionHelper
import com.cray.childcare.child.service.LauncherIconHelper
import com.cray.childcare.child.service.ScreenTimeMonitorService
import com.cray.childcare.shared.data.FamilyRepository
import com.cray.childcare.shared.model.ActivityEventType
import com.cray.childcare.shared.model.ActivityLog
import com.cray.childcare.shared.model.FamilySettings
import com.cray.childcare.shared.model.ManagedDevice
import com.cray.childcare.shared.ui.CRayTheme
import kotlinx.coroutines.launch

/**
 * One-time Parent Setup screen for CRayChild Daemon.
 * All child profiles, face enrollment, limits, and blocked apps are managed exclusively in CRayAdmin.
 * Once paired & permissions granted, tap "Start Daemon & Hide Icon" to run invisibly in the background.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            CRayTheme {
                ChildDaemonSetupRoot()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChildDaemonSetupRoot() {
    val context = LocalContext.current
    val activity = context as? Activity
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val repository = remember { FamilyRepository(context) }

    val children by repository.children.collectAsState()
    val settings by repository.settings.collectAsState()
    val lanConnected by repository.lanConnected.collectAsState()
    val cloudRestConnected by repository.cloudRestConnected.collectAsState()
    val syncStatusMessage by repository.syncStatusMessage.collectAsState()
    val monitorStatus by ScreenTimeMonitorService.status.collectAsState()

    var familyCodeInput by remember { mutableStateOf(repository.getSavedFamilyCode()) }
    var deviceNameInput by remember { mutableStateOf(repository.getSavedDeviceName()) }
    var adminIpInput by remember { mutableStateOf(repository.getSavedAdminHostIp()) }
    var faceRecogRequired by remember { mutableStateOf(repository.getLocalFaceRecognitionRequired()) }
    var isPaired by remember { mutableStateOf(repository.getSavedFamilyCode().isNotBlank()) }
    var parentAuthenticated by remember { mutableStateOf(repository.getSavedFamilyCode().isBlank()) }
    var gatePinInput by remember { mutableStateOf("") }
    var showStopPinDialog by remember { mutableStateOf(false) }
    var showDeviceOwnerDialog by remember { mutableStateOf(false) }
    var permissionRefreshTick by remember { mutableIntStateOf(0) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                permissionRefreshTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(isPaired) {
        val code = repository.getSavedFamilyCode()
        if (isPaired && code.isNotBlank()) {
            repository.startListening(code)
        }
    }

    LaunchedEffect(lanConnected, cloudRestConnected, isPaired) {
        if ((lanConnected || cloudRestConnected) && isPaired) {
            val dev = ManagedDevice(
                deviceId = repository.getOrCreateDeviceId(),
                deviceName = repository.getSavedDeviceName(),
                manufacturer = Build.MANUFACTURER,
                model = Build.MODEL,
                lastSeenTimestamp = System.currentTimeMillis(),
                faceRecognitionRequired = faceRecogRequired,
                cameraMonitoringActive = faceRecogRequired
            )
            repository.updateDeviceStatus(dev)
        }
    }

    // Parent PIN Gate: once paired, children cannot open or change settings without Parent PIN!
    if (isPaired && !parentAuthenticated) {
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
            Text(
                "System Guard Protected",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Enter Parent PIN to access settings.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(20.dp))
            OutlinedTextField(
                value = gatePinInput,
                onValueChange = { gatePinInput = it.filter { c -> c.isDigit() }.take(6) },
                label = { Text("Parent PIN") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = {
                    val expected = settings.parentPin.ifBlank { "1234" }
                    if (gatePinInput == expected) {
                        parentAuthenticated = true
                        ChildLockAccessibilityService.parentAuthorizedUntilMs =
                            System.currentTimeMillis() + 5 * 60_000L
                    } else {
                        gatePinInput = ""
                        Toast.makeText(context, "Incorrect Parent PIN", Toast.LENGTH_SHORT).show()
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
            ) {
                Text("Unlock Parent Settings")
            }
        }
        return
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { permissionRefreshTick++ }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { permissionRefreshTick++ }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { permissionRefreshTick++ }

    val hasCamera = remember(permissionRefreshTick) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    }
    val hasMic = remember(permissionRefreshTick) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }
    val hasOverlay = remember(permissionRefreshTick) {
        Settings.canDrawOverlays(context)
    }
    val hasNotif = remember(permissionRefreshTick) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        } else true
    }
    val hasUsageStats = remember(permissionRefreshTick) { hasUsageAccessPermission(context) }
    val hasAccessibility = remember(permissionRefreshTick) { ChildLockAccessibilityService.isRunning }
    val hasBatteryUnrestricted = remember(permissionRefreshTick) {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
        pm?.isIgnoringBatteryOptimizations(context.packageName) ?: true
    }
    val hasDeviceAdmin = remember(permissionRefreshTick) { isDeviceAdminActive(context) }
    val hasDeviceOwner = remember(permissionRefreshTick) { DeviceOwnerProtectionHelper.isDeviceOwner(context) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Image(
                            painter = painterResource(com.cray.childcare.shared.R.drawable.cray_logo),
                            contentDescription = "CRay Logo",
                            modifier = Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(8.dp))
                        )
                        Spacer(Modifier.width(10.dp))
                        Text("CRayChild Daemon Setup", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary
                )
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Mode info card
            val isConnected = repository.isCloudAvailable || cloudRestConnected || lanConnected
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (isConnected) Color(0xFFE8F5E9) else Color(0xFFFFF8E1)
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        if (isConnected) Icons.Default.CheckCircle else Icons.Default.Warning,
                        contentDescription = null,
                        tint = if (isConnected) Color(0xFF2E7D32) else Color(0xFFF57F17)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = when {
                            repository.isCloudAvailable || cloudRestConnected ->
                                "Cloud Sync Active (4G/5G & Wi-Fi) • ${children.size} child profile(s) synced!"
                            lanConnected ->
                                "Connected to CRayAdmin on Wi-Fi (${repository.getDiscoveredAdminIp()}) • ${children.size} child profile(s) synced!"
                            isPaired ->
                                "Sync Status: $syncStatusMessage"
                            else ->
                                "Enter Family Code from CRayAdmin (works on 4G/5G Mobile Data & Home Wi-Fi)."
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            // 1. Pair with CRayAdmin
            Card(elevation = CardDefaults.cardElevation(2.dp)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "1. Link to CRayAdmin",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Enroll children and faces inside CRayAdmin on your parent phone, then enter your Family Code here.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = familyCodeInput,
                        onValueChange = { familyCodeInput = it.uppercase().take(8) },
                        label = { Text("Family Code (from CRayAdmin)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = deviceNameInput,
                        onValueChange = { deviceNameInput = it },
                        label = { Text("Device Name (e.g., Kids Tablet)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (!repository.isCloudAvailable) {
                        OutlinedTextField(
                            value = adminIpInput,
                            onValueChange = { adminIpInput = it.trim() },
                            label = { Text("Admin Wi-Fi IP (Optional — auto on same Wi-Fi)") },
                            placeholder = { Text("Leave blank for auto-discovery") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Require Face Recognition", fontWeight = FontWeight.SemiBold)
                            Text(
                                text = if (faceRecogRequired) {
                                    "ON — Shared parent phone (checks front camera)"
                                } else {
                                    "OFF — Dedicated child tablet (no camera needed!)"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = faceRecogRequired,
                            onCheckedChange = {
                                faceRecogRequired = it
                                repository.saveLocalFaceRecognitionRequired(it)
                            }
                        )
                    }
                    Button(
                        onClick = {
                            val code = familyCodeInput.trim()
                            if (code.isBlank()) {
                                Toast.makeText(context, "Enter the Family Code from CRayAdmin", Toast.LENGTH_SHORT).show()
                                return@Button
                            }
                            repository.saveFamilyCode(code)
                            repository.saveDeviceName(deviceNameInput.ifBlank { "Child Device" })
                            repository.saveAdminHostIp(adminIpInput)
                            repository.setWifiOnlyMode(false)
                            isPaired = true
                            scope.launch {
                                repository.startListening(code)
                                // Immediately register this device with CRayAdmin so it shows up in Devices right away!
                                val dev = ManagedDevice(
                                    deviceId = repository.getOrCreateDeviceId(),
                                    deviceName = repository.getSavedDeviceName(),
                                    manufacturer = Build.MANUFACTURER,
                                    model = Build.MODEL,
                                    lastSeenTimestamp = System.currentTimeMillis(),
                                    faceRecognitionRequired = faceRecogRequired,
                                    cameraMonitoringActive = faceRecogRequired
                                )
                                repository.updateDeviceStatus(dev)
                                repository.logActivity(
                                    ActivityLog(
                                        deviceId = dev.deviceId,
                                        deviceName = dev.deviceName,
                                        eventType = ActivityEventType.DEVICE_PAIRED,
                                        message = "${dev.deviceName} paired to family $code"
                                    )
                                )
                            }
                            if (hasOverlay) {
                                val reloadIntent = Intent(context, ScreenTimeMonitorService::class.java).apply {
                                    action = ScreenTimeMonitorService.ACTION_RELOAD_CONFIG
                                }
                                ContextCompat.startForegroundService(context, reloadIntent)
                                Toast.makeText(context, "Linked & Cloud/Wi-Fi Sync Active!", Toast.LENGTH_LONG).show()
                            } else {
                                Toast.makeText(context, "Linked! Now grant 'Display Over Other Apps' so Lock Screen can show.", Toast.LENGTH_LONG).show()
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (isPaired) "Update Family Link" else "Link Device")
                    }
                }
            }

            // 2. Permissions Checklist
            Card(elevation = CardDefaults.cardElevation(2.dp)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "2. Grant Daemon Permissions",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    PermissionRow("Front Camera (Video Call / Face ID)", hasCamera) {
                        cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                    }
                    PermissionRow("Microphone (Talk Back to Mom/Dad)", hasMic) {
                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                    PermissionRow("Display Over Other Apps (Mocking Lock)", hasOverlay) {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:${context.packageName}")
                            )
                        )
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        PermissionRow("Notifications (Background Daemon)", hasNotif) {
                            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                    PermissionRow("Usage Access (App Activity Report)", hasUsageStats) {
                        context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                    }
                    PermissionRow("Accessibility Guard (Block Prohibited Apps)", hasAccessibility) {
                        ChildLockAccessibilityService.parentAuthorizedUntilMs =
                            System.currentTimeMillis() + 5 * 60_000L
                        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    }
                    PermissionRow("Battery Unrestricted (Stay Online Screen-Off)", hasBatteryUnrestricted) {
                        try {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                    Uri.parse("package:${context.packageName}")
                                )
                            )
                        } catch (_: Exception) {
                            context.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                        }
                    }
                    PermissionRow("Uninstall Protection (Device Admin)", hasDeviceAdmin) {
                        val adminComp = ComponentName(context, ChildDeviceAdminReceiver::class.java)
                        val adminIntent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                            putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComp)
                            putExtra(
                                DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                                "Prevents children from uninstalling System Guard without parent permission."
                            )
                        }
                        context.startActivity(adminIntent)
                    }
                    PermissionRow("OS Uninstall Lock (Device Owner)", hasDeviceOwner) {
                        showDeviceOwnerDialog = true
                    }
                }
            }

            // 3. Start Daemon & Hide Icon
            Card(elevation = CardDefaults.cardElevation(2.dp)) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "3. Background Daemon",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (monitorStatus.running) Color(0xFF2E7D32) else Color(0xFF757575))
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = if (monitorStatus.running) "RUNNING" else "STOPPED",
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Text("Status: ${monitorStatus.statusNote}", style = MaterialTheme.typography.bodyMedium)

                    // Primary one-tap action: start background daemon & close setup UI
                    Button(
                        onClick = {
                            if ((faceRecogRequired && !hasCamera) || !hasOverlay) {
                                Toast.makeText(
                                    context,
                                    if (faceRecogRequired) "Please grant Camera & Display Over Apps first!"
                                    else "Please grant Display Over Apps first!",
                                    Toast.LENGTH_LONG
                                ).show()
                                return@Button
                            }
                            if (repository.getSavedFamilyCode().isBlank()) {
                                Toast.makeText(
                                    context,
                                    "Please link your Family Code first!",
                                    Toast.LENGTH_LONG
                                ).show()
                                return@Button
                            }
                            if (!hasDeviceAdmin) {
                                Toast.makeText(
                                    context,
                                    "Please activate Uninstall Protection (Device Admin) so child cannot uninstall!",
                                    Toast.LENGTH_LONG
                                ).show()
                                val adminComp = ComponentName(context, ChildDeviceAdminReceiver::class.java)
                                val adminIntent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
                                    putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComp)
                                    putExtra(
                                        DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                                        "Prevents children from uninstalling System Guard without parent permission."
                                    )
                                }
                                context.startActivity(adminIntent)
                                return@Button
                            }
                            // Re-arm uninstall protection (including OS-level setUninstallBlocked if Device Owner)
                            ChildLockAccessibilityService.parentAuthorizedUntilMs = 0L
                            DeviceOwnerProtectionHelper.applyProtectionState(context, true)
                            val svcIntent = Intent(context, ScreenTimeMonitorService::class.java)
                            ContextCompat.startForegroundService(context, svcIntent)
                            Toast.makeText(
                                context,
                                "Daemon running in background! Protected by Parent PIN.",
                                Toast.LENGTH_LONG
                            ).show()
                            activity?.finishAndRemoveTask()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Start Background Daemon")
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!monitorStatus.running) {
                            OutlinedButton(
                                onClick = {
                                    if ((faceRecogRequired && !hasCamera) || !hasOverlay) {
                                        Toast.makeText(
                                            context,
                                            if (faceRecogRequired) "Grant Camera & Overlay first!" else "Grant Overlay first!",
                                            Toast.LENGTH_SHORT
                                        ).show()
                                        return@OutlinedButton
                                    }
                                    // Re-arm uninstall protection immediately once parent starts daemon!
                                    ChildLockAccessibilityService.parentAuthorizedUntilMs = 0L
                                    ContextCompat.startForegroundService(
                                        context,
                                        Intent(context, ScreenTimeMonitorService::class.java)
                                    )
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null)
                                Spacer(Modifier.width(4.dp))
                                Text("Start (Keep Icon)")
                            }
                        } else {
                            OutlinedButton(
                                onClick = { showStopPinDialog = true },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Default.Stop, contentDescription = null)
                                Spacer(Modifier.width(4.dp))
                                Text("Stop Daemon")
                            }
                        }

                        OutlinedButton(
                            onClick = {
                                if (!hasOverlay) {
                                    Toast.makeText(context, "Grant Display Over Apps first!", Toast.LENGTH_SHORT).show()
                                    return@OutlinedButton
                                }
                                val intent = Intent(context, ScreenTimeMonitorService::class.java).apply {
                                    action = ScreenTimeMonitorService.ACTION_TEST_LOCK
                                }
                                ContextCompat.startForegroundService(context, intent)
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.Lock, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text("Test Lock")
                        }
                    }
                }
            }
        }
    }

    if (showDeviceOwnerDialog) {
        AlertDialog(
            onDismissRequest = { showDeviceOwnerDialog = false },
            title = { Text("OS Uninstall Lock (Device Owner)") },
            text = {
                Text(
                    "To make Xiaomi HyperOS / Android completely disable the Uninstall button everywhere:\n\n" +
                        "1. Temporarily remove Google & Xiaomi accounts in tablet Settings.\n" +
                        "2. Enable USB Debugging and connect tablet to PC.\n" +
                        "3. Run this one-time command on PC:\n\n" +
                        DeviceOwnerProtectionHelper.ADB_SET_DEVICE_OWNER_CMD +
                        "\n\n4. Sign back into your accounts. CRayChild will automatically lock uninstall at the OS level!"
                )
            },
            confirmButton = {
                Button(onClick = { showDeviceOwnerDialog = false }) { Text("OK") }
            }
        )
    }

    if (showStopPinDialog) {
        var pinInput by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showStopPinDialog = false },
            title = { Text("Enter Parent PIN") },
            text = {
                OutlinedTextField(
                    value = pinInput,
                    onValueChange = { pinInput = it.filter { c -> c.isDigit() }.take(6) },
                    label = { Text("Parent PIN (default: 1234)") },
                    singleLine = true
                )
            },
            confirmButton = {
                Button(onClick = {
                    if (pinInput == settings.parentPin) {
                        val stopIntent = Intent(context, ScreenTimeMonitorService::class.java).apply {
                            action = ScreenTimeMonitorService.ACTION_STOP_SERVICE
                        }
                        context.startService(stopIntent)
                        showStopPinDialog = false
                    } else {
                        Toast.makeText(context, "Incorrect PIN", Toast.LENGTH_SHORT).show()
                    }
                }) { Text("Stop Daemon") }
            },
            dismissButton = {
                TextButton(onClick = { showStopPinDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun PermissionRow(label: String, granted: Boolean, onGrant: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
            Icon(
                imageVector = if (granted) Icons.Default.CheckCircle else Icons.Default.Warning,
                contentDescription = null,
                tint = if (granted) Color(0xFF2E7D32) else Color(0xFFF57F17),
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(label, style = MaterialTheme.typography.bodyMedium)
        }
        if (!granted) {
            TextButton(onClick = onGrant) { Text("Grant") }
        } else {
            Text("OK", color = Color(0xFF2E7D32), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelMedium)
        }
    }
}

private fun hasUsageAccessPermission(context: Context): Boolean {
    return try {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = appOps.checkOpNoThrow(
            AppOpsManager.OPSTR_GET_USAGE_STATS,
            Process.myUid(),
            context.packageName
        )
        mode == AppOpsManager.MODE_ALLOWED
    } catch (_: Exception) {
        false
    }
}

private fun isDeviceAdminActive(context: Context): Boolean {
    return try {
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
        dpm.isAdminActive(ComponentName(context, ChildDeviceAdminReceiver::class.java))
    } catch (_: Exception) {
        false
    }
}
