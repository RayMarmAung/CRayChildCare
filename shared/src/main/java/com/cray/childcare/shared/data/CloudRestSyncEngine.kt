package com.cray.childcare.shared.data

import android.util.Log
import com.cray.childcare.shared.model.ActivityLog
import com.cray.childcare.shared.model.ChildProfile
import com.cray.childcare.shared.model.FamilySettings
import com.cray.childcare.shared.model.ManagedDevice
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.HttpURLConnection
import java.net.URL

/**
 * Zero-rebuild Cloud Sync over 4G/5G Mobile Data & Internet using Firebase Realtime Database REST API
 * (e.g., https://your-project-default-rtdb.firebaseio.com or .firebasedatabase.app).
 * Works anywhere in the world without needing google-services.json baked into the APK!
 */
class CloudRestSyncEngine {

    companion object {
        private const val TAG = "CloudRestSync"
    }

    private val gson = Gson()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollJob: Job? = null

    @Volatile
    var isConnected: Boolean = false
        private set

    fun normalizeBaseUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim().trimEnd('/')
        if (trimmed.isBlank()) return ""
        return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }

    fun startPolling(
        baseUrlProvider: () -> String,
        familyCodeProvider: () -> String,
        onStateFetched: (settings: FamilySettings?, children: List<ChildProfile>, devices: List<ManagedDevice>, logs: List<ActivityLog>) -> Unit
    ) {
        stop()
        pollJob = scope.launch {
            while (isActive) {
                val base = normalizeBaseUrl(baseUrlProvider())
                val code = familyCodeProvider().trim().uppercase()
                if (base.isNotBlank() && code.isNotBlank()) {
                    val ok = fetchFamilyTree(base, code, onStateFetched)
                    isConnected = ok
                } else {
                    isConnected = false
                }
                delay(3000L)
            }
        }
    }

    fun stop() {
        pollJob?.cancel()
        pollJob = null
        isConnected = false
    }

    fun putSettings(baseUrl: String, familyCode: String, settings: FamilySettings): Boolean {
        val base = normalizeBaseUrl(baseUrl)
        if (base.isBlank() || familyCode.isBlank()) return false
        return request("PUT", "$base/families/$familyCode/settings.json", gson.toJson(settings)) != null
    }

    fun putChild(baseUrl: String, familyCode: String, child: ChildProfile): Boolean {
        val base = normalizeBaseUrl(baseUrl)
        if (base.isBlank() || familyCode.isBlank()) return false
        return request("PUT", "$base/families/$familyCode/children/${child.id}.json", gson.toJson(child)) != null
    }

    fun deleteChild(baseUrl: String, familyCode: String, childId: String): Boolean {
        val base = normalizeBaseUrl(baseUrl)
        if (base.isBlank() || familyCode.isBlank()) return false
        return request("DELETE", "$base/families/$familyCode/children/$childId.json", null) != null
    }

    fun putDevice(baseUrl: String, familyCode: String, device: ManagedDevice): Boolean {
        val base = normalizeBaseUrl(baseUrl)
        if (base.isBlank() || familyCode.isBlank()) return false
        return request("PUT", "$base/families/$familyCode/devices/${device.deviceId}.json", gson.toJson(device)) != null
    }

    fun putLog(baseUrl: String, familyCode: String, log: ActivityLog): Boolean {
        val base = normalizeBaseUrl(baseUrl)
        if (base.isBlank() || familyCode.isBlank()) return false
        return request("PUT", "$base/families/$familyCode/logs/${log.id}.json", gson.toJson(log)) != null
    }

    private fun fetchFamilyTree(
        base: String,
        code: String,
        onStateFetched: (FamilySettings?, List<ChildProfile>, List<ManagedDevice>, List<ActivityLog>) -> Unit
    ): Boolean {
        val raw = request("GET", "$base/families/$code.json", null) ?: return false
        if (raw == "null" || raw.isBlank()) {
            // Connected to DB, just no data written under this family code yet
            return true
        }
        return try {
            val rootType = object : TypeToken<Map<String, Any?>>() {}.type
            val rootMap: Map<String, Any?> = gson.fromJson(raw, rootType) ?: return true

            val settingsObj = rootMap["settings"]?.let {
                runCatching { gson.fromJson(gson.toJson(it), FamilySettings::class.java) }.getOrNull()
            }

            val childrenMap = rootMap["children"] as? Map<*, *>
            val children = childrenMap?.values?.mapNotNull {
                runCatching { gson.fromJson(gson.toJson(it), ChildProfile::class.java) }.getOrNull()
            }?.sortedBy { it.name.lowercase() } ?: emptyList()

            val devicesMap = rootMap["devices"] as? Map<*, *>
            val devices = devicesMap?.values?.mapNotNull {
                runCatching { gson.fromJson(gson.toJson(it), ManagedDevice::class.java) }.getOrNull()
            }?.sortedByDescending { it.lastSeenTimestamp } ?: emptyList()

            val logsMap = rootMap["logs"] as? Map<*, *>
            val logs = logsMap?.values?.mapNotNull {
                runCatching { gson.fromJson(gson.toJson(it), ActivityLog::class.java) }.getOrNull()
            }?.sortedByDescending { it.timestamp }?.take(80) ?: emptyList()

            onStateFetched(settingsObj, children, devices, logs)
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed parsing cloud snapshot: ${e.message}")
            false
        }
    }

    private fun request(method: String, urlStr: String, body: String?): String? {
        return try {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = 6000
                readTimeout = 6000
                setRequestProperty("Accept", "application/json")
                if (body != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                }
            }
            if (body != null) {
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val code = conn.responseCode
            val result = if (code in 200..299) {
                conn.inputStream.bufferedReader().use { it.readText() }
            } else {
                null
            }
            conn.disconnect()
            result
        } catch (e: Exception) {
            Log.w(TAG, "$method $urlStr failed: ${e.message}")
            null
        }
    }
}
