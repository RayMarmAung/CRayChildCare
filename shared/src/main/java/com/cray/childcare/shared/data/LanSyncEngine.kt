package com.cray.childcare.shared.data

import android.content.Context
import android.net.wifi.WifiManager
import android.util.Log
import com.cray.childcare.shared.model.ActivityLog
import com.cray.childcare.shared.model.ChildProfile
import com.cray.childcare.shared.model.FamilySettings
import com.cray.childcare.shared.model.ManagedDevice
import com.google.gson.Gson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URL

data class LanSyncSnapshot(
    val settings: FamilySettings = FamilySettings(),
    val children: List<ChildProfile> = emptyList(),
    val devices: List<ManagedDevice> = emptyList(),
    val logs: List<ActivityLog> = emptyList()
)

data class LanTimeIncrementRequest(
    val childId: String = "",
    val deltaSeconds: Long = 0L,
    val foregroundPackage: String = ""
)

/**
 * Zero-config Home Wi-Fi LAN Sync Engine.
 * - CRayAdmin runs as the LAN Host (HTTP JSON server on port 48291 + UDP discovery on port 48292).
 * - CRayChild runs as the LAN Client (auto-discovers CRayAdmin on the same Wi-Fi and syncs every 2s).
 */
class LanSyncEngine(
    private val context: Context,
    private val isAdminHost: Boolean
) {
    companion object {
        private const val TAG = "LanSyncEngine"
        const val HTTP_PORT = 48291
        const val UDP_PORT = 48292
        private const val BEACON_PREFIX = "CRAY_ADMIN|"
        private const val DISCOVER_PREFIX = "CRAY_DISCOVER|"
    }

    private val gson = Gson()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var serverJob: Job? = null
    private var beaconJob: Job? = null
    private var clientPollJob: Job? = null
    private var serverSocket: ServerSocket? = null
    private var udpSocket: DatagramSocket? = null
    private var multicastLock: WifiManager.MulticastLock? = null

    @Volatile
    var discoveredAdminHost: String? = null
        private set

    @Volatile
    var isConnectedToLanHost: Boolean = false
        private set

    fun getLocalWifiIpAddress(): String {
        return try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        if (ip.startsWith("192.168.") || ip.startsWith("10.") || ip.startsWith("172.")) {
                            return ip
                        }
                    }
                }
            }
            ""
        } catch (_: Exception) {
            ""
        }
    }

    fun startAdminHost(
        familyCodeProvider: () -> String,
        snapshotProvider: () -> LanSyncSnapshot,
        onDeviceHeartbeat: (ManagedDevice) -> Unit,
        onTimeIncrement: (LanTimeIncrementRequest) -> Unit,
        onActivityLog: (ActivityLog) -> Unit
    ) {
        stop()
        acquireMulticastLock()

        // 1. Embedded lightweight HTTP/JSON server on port 48291
        serverJob = scope.launch {
            try {
                val ss = ServerSocket(HTTP_PORT)
                ss.reuseAddress = true
                serverSocket = ss
                Log.i(TAG, "Admin LAN Sync Server listening on ${getLocalWifiIpAddress()}:$HTTP_PORT")
                while (isActive && !ss.isClosed) {
                    val client = try {
                        ss.accept()
                    } catch (_: Exception) {
                        break
                    }
                    launch {
                        handleHttpClient(
                            client,
                            familyCodeProvider,
                            snapshotProvider,
                            onDeviceHeartbeat,
                            onTimeIncrement,
                            onActivityLog
                        )
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Admin HTTP server error: ${e.message}")
            }
        }

        // 2. UDP beacon broadcaster + discovery responder on port 48292
        beaconJob = scope.launch {
            try {
                val sock = DatagramSocket(UDP_PORT)
                sock.broadcast = true
                sock.soTimeout = 2000
                udpSocket = sock
                val buf = ByteArray(512)

                while (isActive && !sock.isClosed) {
                    val code = familyCodeProvider().trim().uppercase()
                    if (code.isNotBlank()) {
                        // Broadcast presence to local Wi-Fi subnet
                        val msg = "$BEACON_PREFIX$code|$HTTP_PORT".toByteArray(Charsets.UTF_8)
                        try {
                            val bcast = DatagramPacket(msg, msg.size, InetAddress.getByName("255.255.255.255"), UDP_PORT)
                            sock.send(bcast)
                        } catch (_: Exception) {
                        }
                    }

                    // Listen briefly for direct DISCOVER probes from Child devices
                    try {
                        val rx = DatagramPacket(buf, buf.size)
                        sock.receive(rx)
                        val text = String(rx.data, 0, rx.length, Charsets.UTF_8).trim()
                        if (text.startsWith(DISCOVER_PREFIX) && code.isNotBlank()) {
                            val requestedCode = text.removePrefix(DISCOVER_PREFIX).trim().uppercase()
                            if (requestedCode == code) {
                                val reply = "$BEACON_PREFIX$code|$HTTP_PORT".toByteArray(Charsets.UTF_8)
                                sock.send(DatagramPacket(reply, reply.size, rx.address, rx.port))
                            }
                        }
                    } catch (_: Exception) {
                        // Receive timeout every 2s -> loop to send next beacon
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Admin UDP beacon error: ${e.message}")
            }
        }
    }

    fun startChildClient(
        familyCodeProvider: () -> String,
        manualHostIpProvider: () -> String,
        onSnapshotReceived: (LanSyncSnapshot) -> Unit
    ) {
        stop()
        acquireMulticastLock()

        // 1. Discover Admin IP via UDP beacon + active DISCOVER probe
        beaconJob = scope.launch {
            try {
                val sock = DatagramSocket(UDP_PORT)
                sock.broadcast = true
                sock.soTimeout = 2500
                udpSocket = sock
                val buf = ByteArray(512)

                while (isActive && !sock.isClosed) {
                    val code = familyCodeProvider().trim().uppercase()
                    val manual = manualHostIpProvider().trim()
                    if (manual.isNotBlank()) {
                        discoveredAdminHost = manual
                    }
                    if (code.isNotBlank()) {
                        // Send active DISCOVER probe to Wi-Fi broadcast
                        try {
                            val probe = "$DISCOVER_PREFIX$code".toByteArray(Charsets.UTF_8)
                            sock.send(DatagramPacket(probe, probe.size, InetAddress.getByName("255.255.255.255"), UDP_PORT))
                        } catch (_: Exception) {
                        }
                        try {
                            val rx = DatagramPacket(buf, buf.size)
                            sock.receive(rx)
                            val text = String(rx.data, 0, rx.length, Charsets.UTF_8).trim()
                            if (text.startsWith(BEACON_PREFIX)) {
                                val parts = text.removePrefix(BEACON_PREFIX).split("|")
                                if (parts.isNotEmpty() && parts[0].equals(code, ignoreCase = true)) {
                                    val ip = rx.address.hostAddress
                                    if (!ip.isNullOrBlank()) {
                                        discoveredAdminHost = ip
                                    }
                                }
                            }
                        } catch (_: Exception) {
                        }
                    } else {
                        delay(2000L)
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG, "Child UDP listener fallback (ephemeral port): ${e.message}")
                // Fallback if port 48292 is busy: probe from ephemeral port
                runChildEphemeralProbeLoop(familyCodeProvider, manualHostIpProvider)
            }
        }

        // 2. Poll Admin HTTP server every 2 seconds for instant lock/unlock/text/rules sync
        clientPollJob = scope.launch {
            while (isActive) {
                val code = familyCodeProvider().trim().uppercase()
                val manual = manualHostIpProvider().trim()
                val hostIp = manual.ifBlank { discoveredAdminHost.orEmpty() }
                if (code.isNotBlank() && hostIp.isNotBlank()) {
                    val snap = fetchSnapshot(hostIp, code)
                    if (snap != null) {
                        isConnectedToLanHost = true
                        onSnapshotReceived(snap)
                    } else {
                        isConnectedToLanHost = false
                    }
                } else {
                    isConnectedToLanHost = false
                }
                delay(2000L)
            }
        }
    }

    private suspend fun runChildEphemeralProbeLoop(
        familyCodeProvider: () -> String,
        manualHostIpProvider: () -> String
    ) {
        try {
            val sock = DatagramSocket()
            sock.broadcast = true
            sock.soTimeout = 2500
            udpSocket = sock
            val buf = ByteArray(512)
            while (scope.isActive && !sock.isClosed) {
                val manual = manualHostIpProvider().trim()
                if (manual.isNotBlank()) discoveredAdminHost = manual
                val code = familyCodeProvider().trim().uppercase()
                if (code.isNotBlank()) {
                    try {
                        val probe = "$DISCOVER_PREFIX$code".toByteArray(Charsets.UTF_8)
                        sock.send(DatagramPacket(probe, probe.size, InetAddress.getByName("255.255.255.255"), UDP_PORT))
                        val rx = DatagramPacket(buf, buf.size)
                        sock.receive(rx)
                        val text = String(rx.data, 0, rx.length, Charsets.UTF_8).trim()
                        if (text.startsWith(BEACON_PREFIX)) {
                            val parts = text.removePrefix(BEACON_PREFIX).split("|")
                            if (parts.isNotEmpty() && parts[0].equals(code, ignoreCase = true)) {
                                rx.address.hostAddress?.let { discoveredAdminHost = it }
                            }
                        }
                    } catch (_: Exception) {
                    }
                }
                delay(2000L)
            }
        } catch (_: Exception) {
        }
    }

    fun pushDeviceHeartbeat(familyCode: String, manualHostIp: String, device: ManagedDevice): Boolean {
        val hostIp = manualHostIp.trim().ifBlank { discoveredAdminHost.orEmpty() }
        if (hostIp.isBlank() || familyCode.isBlank()) return false
        return postJson(hostIp, "/device?code=${familyCode.trim().uppercase()}", gson.toJson(device))
    }

    fun pushTimeIncrement(familyCode: String, manualHostIp: String, req: LanTimeIncrementRequest): Boolean {
        val hostIp = manualHostIp.trim().ifBlank { discoveredAdminHost.orEmpty() }
        if (hostIp.isBlank() || familyCode.isBlank()) return false
        return postJson(hostIp, "/time?code=${familyCode.trim().uppercase()}", gson.toJson(req))
    }

    fun pushActivityLog(familyCode: String, manualHostIp: String, log: ActivityLog): Boolean {
        val hostIp = manualHostIp.trim().ifBlank { discoveredAdminHost.orEmpty() }
        if (hostIp.isBlank() || familyCode.isBlank()) return false
        return postJson(hostIp, "/log?code=${familyCode.trim().uppercase()}", gson.toJson(log))
    }

    private fun fetchSnapshot(hostIp: String, familyCode: String): LanSyncSnapshot? {
        return try {
            val conn = (URL("http://$hostIp:$HTTP_PORT/sync?code=$familyCode").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 2500
                readTimeout = 2500
            }
            val code = conn.responseCode
            val body = if (code == 200) conn.inputStream.bufferedReader().use { it.readText() } else null
            conn.disconnect()
            if (body != null) gson.fromJson(body, LanSyncSnapshot::class.java) else null
        } catch (_: Exception) {
            null
        }
    }

    private fun postJson(hostIp: String, path: String, json: String): Boolean {
        return try {
            val bytes = json.toByteArray(Charsets.UTF_8)
            val conn = (URL("http://$hostIp:$HTTP_PORT$path").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 2500
                readTimeout = 2500
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("Content-Length", bytes.size.toString())
            }
            conn.outputStream.use { it.write(bytes) }
            val ok = conn.responseCode in 200..299
            conn.disconnect()
            ok
        } catch (_: Exception) {
            false
        }
    }

    private fun handleHttpClient(
        socket: Socket,
        familyCodeProvider: () -> String,
        snapshotProvider: () -> LanSyncSnapshot,
        onDeviceHeartbeat: (ManagedDevice) -> Unit,
        onTimeIncrement: (LanTimeIncrementRequest) -> Unit,
        onActivityLog: (ActivityLog) -> Unit
    ) {
        socket.use { s ->
            try {
                s.soTimeout = 3000
                val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
                val requestLine = reader.readLine() ?: return
                val parts = requestLine.split(" ")
                if (parts.size < 2) return
                val method = parts[0]
                val fullPath = parts[1]

                var contentLength = 0
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                    if (line.startsWith("Content-Length:", ignoreCase = true)) {
                        contentLength = line.substringAfter(":").trim().toIntOrNull() ?: 0
                    }
                }

                val expectedCode = familyCodeProvider().trim().uppercase()
                val queryCode = fullPath.substringAfter("code=", "").substringBefore("&").trim().uppercase()
                if (expectedCode.isBlank() || queryCode != expectedCode) {
                    writeHttpResponse(s, 403, """{"error":"family_code_mismatch"}""")
                    return
                }

                val body = if (contentLength > 0) {
                    val chars = CharArray(contentLength)
                    var read = 0
                    while (read < contentLength) {
                        val n = reader.read(chars, read, contentLength - read)
                        if (n <= 0) break
                        read += n
                    }
                    String(chars, 0, read)
                } else ""

                val route = fullPath.substringBefore("?")
                when {
                    method == "GET" && route == "/sync" -> {
                        val json = gson.toJson(snapshotProvider())
                        writeHttpResponse(s, 200, json)
                    }
                    method == "POST" && route == "/device" -> {
                        val dev = gson.fromJson(body, ManagedDevice::class.java)
                        if (dev != null && dev.deviceId.isNotBlank()) {
                            onDeviceHeartbeat(dev)
                        }
                        writeHttpResponse(s, 200, """{"ok":true}""")
                    }
                    method == "POST" && route == "/time" -> {
                        val req = gson.fromJson(body, LanTimeIncrementRequest::class.java)
                        if (req != null && req.childId.isNotBlank()) {
                            onTimeIncrement(req)
                        }
                        writeHttpResponse(s, 200, """{"ok":true}""")
                    }
                    method == "POST" && route == "/log" -> {
                        val log = gson.fromJson(body, ActivityLog::class.java)
                        if (log != null) {
                            onActivityLog(log)
                        }
                        writeHttpResponse(s, 200, """{"ok":true}""")
                    }
                    else -> writeHttpResponse(s, 404, """{"error":"not_found"}""")
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun writeHttpResponse(socket: Socket, status: Int, jsonBody: String) {
        val bytes = jsonBody.toByteArray(Charsets.UTF_8)
        val header = "HTTP/1.1 $status OK\r\n" +
            "Content-Type: application/json; charset=UTF-8\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Connection: close\r\n\r\n"
        val out = socket.getOutputStream()
        out.write(header.toByteArray(Charsets.UTF_8))
        out.write(bytes)
        out.flush()
    }

    private fun acquireMulticastLock() {
        try {
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            multicastLock = wm?.createMulticastLock("CRayChildCareLanLock")?.apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (_: Exception) {
        }
    }

    fun stop() {
        serverJob?.cancel()
        beaconJob?.cancel()
        clientPollJob?.cancel()
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        try {
            udpSocket?.close()
        } catch (_: Exception) {
        }
        try {
            multicastLock?.release()
        } catch (_: Exception) {
        }
        serverSocket = null
        udpSocket = null
        multicastLock = null
        isConnectedToLanHost = false
    }
}
