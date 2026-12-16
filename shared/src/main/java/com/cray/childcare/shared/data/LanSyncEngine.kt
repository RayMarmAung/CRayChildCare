package com.cray.childcare.shared.data

import android.content.Context
import android.net.wifi.WifiManager
import android.util.Log
import com.cray.childcare.shared.model.ActivityLog
import com.cray.childcare.shared.model.ChildProfile
import com.cray.childcare.shared.model.FamilySettings
import com.cray.childcare.shared.model.ManagedDevice
import com.cray.childcare.shared.model.VoiceAnnouncement
import com.google.gson.Gson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

data class LanSyncSnapshot(
    val settings: FamilySettings = FamilySettings(),
    val children: List<ChildProfile> = emptyList(),
    val devices: List<ManagedDevice> = emptyList(),
    val logs: List<ActivityLog> = emptyList(),
    val adminUpdatedAt: Long = 0L
)

data class LanTimeIncrementRequest(
    val childId: String = "",
    val deltaSeconds: Long = 0L,
    val foregroundPackage: String = ""
)

data class LanChildVoiceReplyRequest(
    val childId: String = "",
    val reply: VoiceAnnouncement = VoiceAnnouncement()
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
    private var adminPeerSyncJob: Job? = null
    private var serverSocket: ServerSocket? = null
    private var udpSocket: DatagramSocket? = null
    private var multicastLock: WifiManager.MulticastLock? = null

    /** All active CRayAdmin IPs discovered on Wi-Fi (ip -> lastSeenMs). Supports Mom + Dad + multiple admins! */
    private val discoveredAdminHosts = ConcurrentHashMap<String, Long>()

    @Volatile
    var discoveredAdminHost: String? = null
        private set

    @Volatile
    var isConnectedToLanHost: Boolean = false
        private set

    fun getActiveAdminHosts(manualHostIp: String = ""): List<String> {
        val now = System.currentTimeMillis()
        // Keep admins heard from within the last 45 seconds
        discoveredAdminHosts.entries.removeIf { now - it.value > 45_000L }
        val result = linkedSetOf<String>()
        val manual = manualHostIp.trim()
        if (manual.isNotBlank()) {
            // Support comma-separated manual IPs too (e.g. "192.168.1.10, 192.168.1.20")
            manual.split(",", ";", " ")
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .forEach { result.add(it) }
        }
        result.addAll(discoveredAdminHosts.keys)
        return result.toList()
    }

    fun getDiscoveredAdminHostsSummary(manualHostIp: String = ""): String {
        val hosts = getActiveAdminHosts(manualHostIp)
        return when {
            hosts.isEmpty() -> ""
            hosts.size == 1 -> hosts.first()
            else -> "${hosts.size} Admins (${hosts.joinToString(", ")})"
        }
    }

    private fun recordAdminHost(ip: String?) {
        val clean = ip?.trim().orEmpty()
        if (clean.isBlank()) return
        val selfIp = getLocalWifiIpAddress()
        if (isAdminHost && clean == selfIp) return
        discoveredAdminHosts[clean] = System.currentTimeMillis()
        discoveredAdminHost = clean
    }

    fun getBroadcastAddresses(): List<InetAddress> {
        val result = mutableListOf<InetAddress>()
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                for (ia in iface.interfaceAddresses) {
                    val bcast = ia.broadcast
                    if (bcast is Inet4Address) {
                        result.add(bcast)
                    }
                }
            }
        } catch (_: Exception) {
        }
        try {
            result.add(InetAddress.getByName("255.255.255.255"))
        } catch (_: Exception) {
        }
        return result.distinctBy { it.hostAddress }
    }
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
        onActivityLog: (ActivityLog) -> Unit,
        onPeerAdminSnapshot: (LanSyncSnapshot) -> Unit = {},
        onChildVoiceReply: (LanChildVoiceReplyRequest) -> Unit = {}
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
                            onActivityLog,
                            onPeerAdminSnapshot,
                            onChildVoiceReply
                        )
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Admin HTTP server error: ${e.message}")
            }
        }

        // 2. UDP beacon broadcaster + discovery responder + peer-admin listener on port 48292
        beaconJob = scope.launch {
            try {
                val sock = DatagramSocket(UDP_PORT)
                sock.broadcast = true
                sock.soTimeout = 1500
                udpSocket = sock
                val buf = ByteArray(512)

                while (isActive && !sock.isClosed) {
                    val code = familyCodeProvider().trim().uppercase()
                    if (code.isNotBlank()) {
                        // Broadcast presence to local Wi-Fi subnet(s) and global broadcast
                        val msg = "$BEACON_PREFIX$code|$HTTP_PORT".toByteArray(Charsets.UTF_8)
                        for (bcastAddr in getBroadcastAddresses()) {
                            try {
                                sock.send(DatagramPacket(msg, msg.size, bcastAddr, UDP_PORT))
                            } catch (_: Exception) {
                            }
                        }
                    }

                    // Listen briefly for DISCOVER probes from Child devices OR beacons from Peer Admins (Mom/Dad)
                    try {
                        val rx = DatagramPacket(buf, buf.size)
                        sock.receive(rx)
                        val text = String(rx.data, 0, rx.length, Charsets.UTF_8).trim()
                        val senderIp = rx.address.hostAddress.orEmpty()
                        if (text.startsWith(DISCOVER_PREFIX) && code.isNotBlank()) {
                            val requestedCode = text.removePrefix(DISCOVER_PREFIX).trim().uppercase()
                            if (requestedCode == code) {
                                val reply = "$BEACON_PREFIX$code|$HTTP_PORT".toByteArray(Charsets.UTF_8)
                                sock.send(DatagramPacket(reply, reply.size, rx.address, rx.port))
                            }
                        } else if (text.startsWith(BEACON_PREFIX) && code.isNotBlank()) {
                            val parts = text.removePrefix(BEACON_PREFIX).split("|")
                            if (parts.isNotEmpty() && parts[0].equals(code, ignoreCase = true)) {
                                recordAdminHost(senderIp)
                            }
                        }
                    } catch (_: Exception) {
                        // Receive timeout -> loop to send next beacon
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Admin UDP beacon error: ${e.message}")
            }
        }

        // 3. Peer-Admin Sync Loop: keeps Mom's & Dad's CRayAdmin phones automatically in sync over Wi-Fi!
        adminPeerSyncJob = scope.launch {
            while (isActive) {
                val code = familyCodeProvider().trim().uppercase()
                val peers = getActiveAdminHosts()
                if (code.isNotBlank() && peers.isNotEmpty()) {
                    for (peerIp in peers) {
                        val snap = fetchSnapshot(peerIp, code)
                        if (snap != null) {
                            onPeerAdminSnapshot(snap)
                        }
                    }
                }
                delay(3000L)
            }
        }
    }

    /** Immediately broadcasts a UDP presence beacon and pulls fresh snapshots from all peer Admins. */
    fun triggerImmediateAdminRefresh(
        familyCode: String,
        onPeerAdminSnapshot: (LanSyncSnapshot) -> Unit
    ) {
        val code = familyCode.trim().uppercase()
        if (code.isBlank()) return
        scope.launch {
            // 1. Send immediate UDP beacon so child devices & peer admins discover us right away
            try {
                val msg = "$BEACON_PREFIX$code|$HTTP_PORT".toByteArray(Charsets.UTF_8)
                val sock = udpSocket
                if (sock != null && !sock.isClosed) {
                    for (bcastAddr in getBroadcastAddresses()) {
                        try {
                            sock.send(DatagramPacket(msg, msg.size, bcastAddr, UDP_PORT))
                        } catch (_: Exception) {
                        }
                    }
                }
            } catch (_: Exception) {
            }
            // 2. Pull fresh snapshots from all discovered peer Admin phones immediately
            for (peerIp in getActiveAdminHosts()) {
                val snap = fetchSnapshot(peerIp, code)
                if (snap != null) {
                    onPeerAdminSnapshot(snap)
                }
            }
        }
    }

    /** Immediately pushes updated Admin settings/rules/locks to all peer Admin phones on Wi-Fi! */
    fun pushSnapshotToPeerAdmins(familyCode: String, snapshot: LanSyncSnapshot) {
        val code = familyCode.trim().uppercase()
        if (code.isBlank()) return
        val peers = getActiveAdminHosts()
        if (peers.isEmpty()) return
        val json = gson.toJson(snapshot)
        for (peerIp in peers) {
            scope.launch {
                postJson(peerIp, "/admin-sync?code=$code", json)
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

        // 1. Discover Admin IP via active UDP DISCOVER probe from ephemeral port (avoids port conflicts!)
        beaconJob = scope.launch {
            runChildEphemeralProbeLoop(familyCodeProvider, manualHostIpProvider)
        }

        // 2. Poll ALL active Admin HTTP servers every 2 seconds and pick the newest state!
        clientPollJob = scope.launch {
            while (isActive) {
                val code = familyCodeProvider().trim().uppercase()
                val hosts = getActiveAdminHosts(manualHostIpProvider())
                if (code.isNotBlank() && hosts.isNotEmpty()) {
                    var bestSnap: LanSyncSnapshot? = null
                    for (hostIp in hosts) {
                        val snap = fetchSnapshot(hostIp, code)
                        if (snap != null) {
                            recordAdminHost(hostIp)
                            if (bestSnap == null || snap.adminUpdatedAt > bestSnap.adminUpdatedAt) {
                                bestSnap = snap
                            }
                        }
                    }
                    if (bestSnap != null) {
                        isConnectedToLanHost = true
                        onSnapshotReceived(bestSnap)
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
            sock.soTimeout = 700
            udpSocket = sock
            val buf = ByteArray(512)
            while (scope.isActive && !sock.isClosed) {
                val manual = manualHostIpProvider().trim()
                if (manual.isNotBlank()) {
                    manual.split(",", ";", " ")
                        .map { it.trim() }
                        .filter { it.isNotBlank() }
                        .forEach { recordAdminHost(it) }
                }
                val code = familyCodeProvider().trim().uppercase()
                if (code.isNotBlank()) {
                    try {
                        val probe = "$DISCOVER_PREFIX$code".toByteArray(Charsets.UTF_8)
                        for (bcastAddr in getBroadcastAddresses()) {
                            try {
                                sock.send(DatagramPacket(probe, probe.size, bcastAddr, UDP_PORT))
                            } catch (_: Exception) {
                            }
                        }
                        // Drain multiple replies so BOTH Mom's phone AND Dad's phone are discovered!
                        val deadline = System.currentTimeMillis() + 1400L
                        while (System.currentTimeMillis() < deadline && scope.isActive) {
                            try {
                                val rx = DatagramPacket(buf, buf.size)
                                sock.receive(rx)
                                val text = String(rx.data, 0, rx.length, Charsets.UTF_8).trim()
                                if (text.startsWith(BEACON_PREFIX)) {
                                    val parts = text.removePrefix(BEACON_PREFIX).split("|")
                                    if (parts.isNotEmpty() && parts[0].equals(code, ignoreCase = true)) {
                                        recordAdminHost(rx.address.hostAddress)
                                    }
                                }
                            } catch (_: Exception) {
                                break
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
        val hosts = getActiveAdminHosts(manualHostIp)
        if (hosts.isEmpty() || familyCode.isBlank()) return false
        val path = "/device?code=${familyCode.trim().uppercase()}"
        val json = gson.toJson(device)
        var anyOk = false
        for (hostIp in hosts) {
            if (postJson(hostIp, path, json)) anyOk = true
        }
        return anyOk
    }

    fun pushTimeIncrement(familyCode: String, manualHostIp: String, req: LanTimeIncrementRequest): Boolean {
        val hosts = getActiveAdminHosts(manualHostIp)
        if (hosts.isEmpty() || familyCode.isBlank()) return false
        val path = "/time?code=${familyCode.trim().uppercase()}"
        val json = gson.toJson(req)
        var anyOk = false
        for (hostIp in hosts) {
            if (postJson(hostIp, path, json)) anyOk = true
        }
        return anyOk
    }

    fun pushActivityLog(familyCode: String, manualHostIp: String, log: ActivityLog): Boolean {
        val hosts = getActiveAdminHosts(manualHostIp)
        if (hosts.isEmpty() || familyCode.isBlank()) return false
        val path = "/log?code=${familyCode.trim().uppercase()}"
        val json = gson.toJson(log)
        var anyOk = false
        for (hostIp in hosts) {
            if (postJson(hostIp, path, json)) anyOk = true
        }
        return anyOk
    }

    fun pushChildVoiceReply(familyCode: String, manualHostIp: String, req: LanChildVoiceReplyRequest): Boolean {
        val hosts = getActiveAdminHosts(manualHostIp)
        if (hosts.isEmpty() || familyCode.isBlank()) return false
        val path = "/child-voice?code=${familyCode.trim().uppercase()}"
        val json = gson.toJson(req)
        var anyOk = false
        for (hostIp in hosts) {
            if (postJson(hostIp, path, json)) anyOk = true
        }
        return anyOk
    }

    private fun fetchSnapshot(hostIp: String, familyCode: String): LanSyncSnapshot? {
        return try {
            val conn = (URL("http://$hostIp:$HTTP_PORT/sync?code=$familyCode").openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 2500
                readTimeout = 2500
            }
            val code = conn.responseCode
            val body = if (code == 200) conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() } else null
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
        onActivityLog: (ActivityLog) -> Unit,
        onPeerAdminSnapshot: (LanSyncSnapshot) -> Unit = {},
        onChildVoiceReply: (LanChildVoiceReplyRequest) -> Unit = {}
    ) {
        socket.use { s ->
            try {
                s.soTimeout = 3000
                val input = BufferedInputStream(s.getInputStream())
                val requestLine = readHttpLine(input) ?: return
                val parts = requestLine.split(" ")
                if (parts.size < 2) return
                val method = parts[0]
                val fullPath = parts[1]

                var contentLength = 0
                while (true) {
                    val line = readHttpLine(input) ?: break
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

                // Read exact UTF-8 byte length (Content-Length is in BYTES, not UTF-16 chars!)
                // This ensures Myanmar Unicode, emojis, and all multi-byte scripts never hang or truncate.
                val body = if (contentLength > 0) {
                    val buf = ByteArray(contentLength)
                    var read = 0
                    while (read < contentLength) {
                        val n = input.read(buf, read, contentLength - read)
                        if (n <= 0) break
                        read += n
                    }
                    String(buf, 0, read, Charsets.UTF_8)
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
                    method == "POST" && route == "/admin-sync" -> {
                        val peerSnap = gson.fromJson(body, LanSyncSnapshot::class.java)
                        if (peerSnap != null) {
                            onPeerAdminSnapshot(peerSnap)
                        }
                        writeHttpResponse(s, 200, """{"ok":true}""")
                    }
                    method == "POST" && route == "/child-voice" -> {
                        val req = gson.fromJson(body, LanChildVoiceReplyRequest::class.java)
                        if (req != null && req.childId.isNotBlank()) {
                            onChildVoiceReply(req)
                        }
                        writeHttpResponse(s, 200, """{"ok":true}""")
                    }
                    else -> writeHttpResponse(s, 404, """{"error":"not_found"}""")
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun readHttpLine(input: BufferedInputStream): String? {
        val baos = ByteArrayOutputStream()
        var prev = -1
        while (true) {
            val b = input.read()
            if (b == -1) {
                return if (baos.size() == 0) null else baos.toString("UTF-8")
            }
            if (b == '\n'.code) {
                val bytes = baos.toByteArray()
                val len = if (prev == '\r'.code && bytes.isNotEmpty()) bytes.size - 1 else bytes.size
                return String(bytes, 0, len, Charsets.UTF_8)
            }
            baos.write(b)
            prev = b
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
        adminPeerSyncJob?.cancel()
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
