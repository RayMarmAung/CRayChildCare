package com.cray.childcare.shared.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import com.cray.childcare.shared.data.CloudRestSyncEngine
import com.google.gson.Gson
import com.google.gson.JsonParser
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.UUID

/**
 * Built-in 2-way live WebRTC Video Call screen shared by CRayAdmin (caller) and CRayChild (callee).
 * Uses Android System WebView's hardware-accelerated WebRTC engine with native Kotlin signaling
 * bridged over the existing VPS / Cloud Sync Relay (zero extra native library bloat).
 */
class VideoCallActivity : Activity() {

    companion object {
        @Volatile
        var isCallActive: Boolean = false
            private set

        private const val EXTRA_CALL_ID = "extra_call_id"
        private const val EXTRA_FAMILY_CODE = "extra_family_code"
        private const val EXTRA_CLOUD_URL = "extra_cloud_url"
        private const val EXTRA_IS_CALLER = "extra_is_caller"
        private const val EXTRA_PEER_NAME = "extra_peer_name"
        private const val REQ_PERMISSIONS = 4102

        fun createIntent(
            context: Context,
            callId: String,
            familyCode: String,
            cloudUrl: String,
            isCaller: Boolean,
            peerName: String
        ): Intent {
            return Intent(context, VideoCallActivity::class.java).apply {
                putExtra(EXTRA_CALL_ID, callId)
                putExtra(EXTRA_FAMILY_CODE, familyCode)
                putExtra(EXTRA_CLOUD_URL, cloudUrl)
                putExtra(EXTRA_IS_CALLER, isCaller)
                putExtra(EXTRA_PEER_NAME, peerName)
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cloudSync = CloudRestSyncEngine()
    private val gson = Gson()

    private var webView: WebView? = null
    private var pollJob: Job? = null
    private var prevAudioMode: Int = AudioManager.MODE_NORMAL
    private var prevSpeakerOn: Boolean = false

    private var callId: String = ""
    private var familyCode: String = ""
    private var cloudUrl: String = ""
    private var isCaller: Boolean = true
    private var peerName: String = "Family"

    private var appliedOffer = false
    private var appliedAnswer = false
    private val appliedIceKeys = mutableSetOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        isCallActive = true

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }

        callId = intent.getStringExtra(EXTRA_CALL_ID).orEmpty()
        familyCode = intent.getStringExtra(EXTRA_FAMILY_CODE).orEmpty()
        cloudUrl = intent.getStringExtra(EXTRA_CLOUD_URL).orEmpty()
        isCaller = intent.getBooleanExtra(EXTRA_IS_CALLER, true)
        peerName = intent.getStringExtra(EXTRA_PEER_NAME).orEmpty().ifBlank { "Family" }

        if (callId.isBlank() || familyCode.isBlank() || cloudUrl.isBlank()) {
            Toast.makeText(this, "Video call requires Cloud Sync connection", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        configureCallAudio()

        val needed = listOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
            .filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (needed.isNotEmpty()) {
            requestPermissions(needed.toTypedArray(), REQ_PERMISSIONS)
        } else {
            initWebRtcView()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_PERMISSIONS) {
            if (grantResults.any { it == PackageManager.PERMISSION_GRANTED }) {
                initWebRtcView()
            } else {
                Toast.makeText(this, "Camera & Microphone permissions are needed for video call", Toast.LENGTH_LONG).show()
                finish()
            }
        }
    }

    private fun configureCallAudio() {
        try {
            val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            prevAudioMode = am.mode
            @Suppress("DEPRECATION")
            prevSpeakerOn = am.isSpeakerphoneOn
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            @Suppress("DEPRECATION")
            am.isSpeakerphoneOn = true
        } catch (_: Exception) {
        }
    }

    private fun restoreAudio() {
        try {
            val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
            @Suppress("DEPRECATION")
            am.isSpeakerphoneOn = prevSpeakerOn
            am.mode = prevAudioMode
        } catch (_: Exception) {
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun initWebRtcView() {
        val wv = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.cacheMode = WebSettings.LOAD_NO_CACHE
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    if (pollJob == null) {
                        startSignalingPoll()
                    }
                }
            }
            webChromeClient = object : WebChromeClient() {
                override fun onPermissionRequest(request: PermissionRequest?) {
                    request ?: return
                    runOnUiThread {
                        try {
                            request.grant(request.resources)
                        } catch (_: Exception) {
                            request.deny()
                        }
                    }
                }
            }
            addJavascriptInterface(SignalingBridge(), "AndroidBridge")
        }
        webView = wv
        setContentView(wv)
        wv.loadDataWithBaseURL(
            "https://cray.local/",
            buildVideoCallHtml(isCaller = isCaller, peerName = peerName),
            "text/html",
            "UTF-8",
            null
        )
    }

    private fun startSignalingPoll() {
        pollJob?.cancel()
        pollJob = scope.launch {
            while (isActive) {
                try {
                    val res = cloudSync.getVideoCallSignal(cloudUrl, familyCode, callId)
                    val body = res.body?.trim().orEmpty()
                    if (res.ok && body.isNotBlank() && body != "null") {
                        val obj = JsonParser.parseString(body).asJsonObject
                        if (obj.has("ended") && obj.get("ended").asBoolean) {
                            runOnUiThread {
                                Toast.makeText(this@VideoCallActivity, "Video call ended", Toast.LENGTH_SHORT).show()
                                finish()
                            }
                            break
                        }
                        if (!isCaller && !appliedOffer && obj.has("offer") && obj.get("offer").isJsonPrimitive) {
                            val offerSdp = obj.get("offer").asString
                            if (offerSdp.isNotBlank()) {
                                appliedOffer = true
                                evalJs("window.onRemoteOffer(${JSONObject.quote(offerSdp)});")
                            }
                        }
                        if (isCaller && !appliedAnswer && obj.has("answer") && obj.get("answer").isJsonPrimitive) {
                            val answerSdp = obj.get("answer").asString
                            if (answerSdp.isNotBlank()) {
                                appliedAnswer = true
                                evalJs("window.onRemoteAnswer(${JSONObject.quote(answerSdp)});")
                            }
                        }
                        val remoteIceField = if (isCaller) "calleeIce" else "callerIce"
                        if (obj.has(remoteIceField) && obj.get(remoteIceField).isJsonObject) {
                            val iceObj = obj.getAsJsonObject(remoteIceField)
                            for ((k, v) in iceObj.entrySet()) {
                                if (appliedIceKeys.add(k) && v.isJsonPrimitive) {
                                    val candJson = v.asString
                                    if (candJson.isNotBlank()) {
                                        evalJs("window.onRemoteIce(${JSONObject.quote(candJson)});")
                                    }
                                }
                            }
                        }
                    }
                } catch (_: Exception) {
                }
                delay(650L)
            }
        }
    }

    private fun evalJs(script: String) {
        runOnUiThread {
            try {
                webView?.evaluateJavascript(script, null)
            } catch (_: Exception) {
            }
        }
    }

    private inner class SignalingBridge {
        @JavascriptInterface
        fun sendOffer(sdp: String) {
            scope.launch {
                val payload = gson.toJson(mapOf("offer" to sdp, "ended" to false, "startedAt" to System.currentTimeMillis()))
                cloudSync.patchVideoCallSignal(cloudUrl, familyCode, callId, payload)
            }
        }

        @JavascriptInterface
        fun sendAnswer(sdp: String) {
            scope.launch {
                val payload = gson.toJson(mapOf("answer" to sdp))
                cloudSync.patchVideoCallSignal(cloudUrl, familyCode, callId, payload)
            }
        }

        @JavascriptInterface
        fun sendIceCandidate(candidateJson: String) {
            scope.launch {
                val field = if (isCaller) "callerIce" else "calleeIce"
                val key = UUID.randomUUID().toString().replace("-", "").take(12)
                cloudSync.putVideoCallSubNode(cloudUrl, familyCode, callId, "$field/$key", gson.toJson(candidateJson))
            }
        }

        @JavascriptInterface
        fun endCall() {
            scope.launch {
                cloudSync.patchVideoCallSignal(cloudUrl, familyCode, callId, gson.toJson(mapOf("ended" to true)))
            }
            runOnUiThread { finish() }
        }
    }

    override fun onDestroy() {
        isCallActive = false
        pollJob?.cancel()
        scope.launch {
            runCatching {
                cloudSync.patchVideoCallSignal(cloudUrl, familyCode, callId, gson.toJson(mapOf("ended" to true)))
            }
        }
        try {
            webView?.loadUrl("about:blank")
            webView?.destroy()
        } catch (_: Exception) {
        }
        webView = null
        restoreAudio()
        scope.cancel()
        super.onDestroy()
    }

    private fun buildVideoCallHtml(isCaller: Boolean, peerName: String): String {
        val safePeer = peerName.replace("<", "&lt;").replace(">", "&gt;")
        return """
<!DOCTYPE html>
<html>
<head>
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no">
<style>
  * { box-sizing: border-box; margin: 0; padding: 0; font-family: system-ui, -apple-system, sans-serif; }
  body { background: #10131a; color: #fff; width: 100vw; height: 100vh; overflow: hidden; }
  #remoteVideo { position: fixed; inset: 0; width: 100%; height: 100%; object-fit: cover; background: #161b26; }
  #localVideo { position: fixed; top: 18px; right: 16px; width: 112px; height: 158px; object-fit: cover;
    border-radius: 14px; border: 2px solid rgba(255,255,255,0.65); background: #222; z-index: 10; transform: scaleX(-1); }
  #header { position: fixed; top: 18px; left: 16px; z-index: 10; background: rgba(0,0,0,0.52);
    padding: 8px 14px; border-radius: 14px; backdrop-filter: blur(6px); max-width: 58%; }
  #peer { font-size: 15px; font-weight: 700; }
  #status { font-size: 12px; color: #b2dfdb; margin-top: 2px; }
  #controls { position: fixed; bottom: 26px; left: 0; right: 0; display: flex; justify-content: center;
    gap: 16px; z-index: 12; }
  .btn { width: 58px; height: 58px; border-radius: 50%; border: none; color: #fff; font-size: 22px;
    display: flex; align-items: center; justify-content: center; background: rgba(255,255,255,0.18);
    backdrop-filter: blur(8px); }
  .btn.off { background: rgba(255,152,0,0.85); }
  .btn.end { background: #d32f2f; width: 64px; height: 64px; font-size: 24px; }
</style>
</head>
<body>
  <video id="remoteVideo" autoplay playsinline></video>
  <video id="localVideo" autoplay playsinline muted></video>
  <div id="header">
    <div id="peer">📹 $safePeer</div>
    <div id="status">${if (isCaller) "Calling..." else "Connecting..."}</div>
  </div>
  <div id="controls">
    <button id="muteBtn" class="btn" onclick="toggleMute()">🎤</button>
    <button id="camBtn" class="btn" onclick="toggleCam()">📷</button>
    <button id="flipBtn" class="btn" onclick="flipCamera()">🔄</button>
    <button class="btn end" onclick="hangup()">📞</button>
  </div>
<script>
  const IS_CALLER = ${if (isCaller) "true" else "false"};
  let pc = null;
  let startPromise = null;
  let localStream = null;
  let facingMode = 'user';
  let muted = false;
  let camOff = false;
  let pendingIce = [];
  let connectedAt = 0;
  let timerHandle = null;

  function setStatus(txt) {
    document.getElementById('status').textContent = txt;
  }

  function startCallTimer() {
    if (timerHandle) return;
    connectedAt = Date.now();
    timerHandle = setInterval(() => {
      const sec = Math.floor((Date.now() - connectedAt) / 1000);
      const m = String(Math.floor(sec / 60)).padStart(2, '0');
      const s = String(sec % 60).padStart(2, '0');
      setStatus('Live • ' + m + ':' + s);
    }, 1000);
  }

  async function initMedia() {
    try {
      localStream = await navigator.mediaDevices.getUserMedia({
        video: { facingMode: facingMode, width: { ideal: 640 }, height: { ideal: 480 } },
        audio: true
      });
    } catch (e) {
      localStream = await navigator.mediaDevices.getUserMedia({ audio: true, video: false });
    }
    document.getElementById('localVideo').srcObject = localStream;
  }

  function createPeerConnection() {
    pc = new RTCPeerConnection({
      iceServers: [
        { urls: 'stun:stun.l.google.com:19302' },
        { urls: 'stun:stun1.l.google.com:19302' },
        { urls: 'stun:stun2.l.google.com:19302' }
      ]
    });
    localStream.getTracks().forEach(t => pc.addTrack(t, localStream));
    pc.ontrack = (ev) => {
      const rv = document.getElementById('remoteVideo');
      if (ev.streams && ev.streams[0]) {
        rv.srcObject = ev.streams[0];
      }
      startCallTimer();
    };
    pc.onicecandidate = (ev) => {
      if (ev.candidate) {
        AndroidBridge.sendIceCandidate(JSON.stringify(ev.candidate));
      }
    };
    pc.onconnectionstatechange = () => {
      if (!pc) return;
      if (pc.connectionState === 'connected') startCallTimer();
      else if (pc.connectionState === 'disconnected' || pc.connectionState === 'failed') {
        setStatus('Reconnecting...');
      }
    };
  }

  async function flushPendingIce() {
    if (!pc || !pc.remoteDescription) return;
    while (pendingIce.length > 0) {
      const c = pendingIce.shift();
      try { await pc.addIceCandidate(new RTCIceCandidate(c)); } catch (_) {}
    }
  }

  window.onRemoteOffer = async function(sdp) {
    try {
      await ensureStarted();
      await pc.setRemoteDescription(new RTCSessionDescription({ type: 'offer', sdp: sdp }));
      await flushPendingIce();
      const answer = await pc.createAnswer();
      await pc.setLocalDescription(answer);
      AndroidBridge.sendAnswer(answer.sdp);
      setStatus('Connecting video...');
    } catch (e) {
      setStatus('Error: ' + e.message);
    }
  };

  window.onRemoteAnswer = async function(sdp) {
    try {
      if (!pc) return;
      await pc.setRemoteDescription(new RTCSessionDescription({ type: 'answer', sdp: sdp }));
      await flushPendingIce();
      setStatus('Connecting video...');
    } catch (e) {
      setStatus('Error: ' + e.message);
    }
  };

  window.onRemoteIce = async function(candStr) {
    try {
      const c = JSON.parse(candStr);
      if (pc && pc.remoteDescription) {
        await pc.addIceCandidate(new RTCIceCandidate(c));
      } else {
        pendingIce.push(c);
      }
    } catch (_) {}
  };

  function toggleMute() {
    muted = !muted;
    if (localStream) localStream.getAudioTracks().forEach(t => t.enabled = !muted);
    const b = document.getElementById('muteBtn');
    b.textContent = muted ? '🔇' : '🎤';
    b.classList.toggle('off', muted);
  }

  function toggleCam() {
    camOff = !camOff;
    if (localStream) localStream.getVideoTracks().forEach(t => t.enabled = !camOff);
    const b = document.getElementById('camBtn');
    b.textContent = camOff ? '🚫' : '📷';
    b.classList.toggle('off', camOff);
  }

  async function flipCamera() {
    try {
      facingMode = (facingMode === 'user') ? 'environment' : 'user';
      const newStream = await navigator.mediaDevices.getUserMedia({
        video: { facingMode: facingMode, width: { ideal: 640 }, height: { ideal: 480 } },
        audio: false
      });
      const newTrack = newStream.getVideoTracks()[0];
      const sender = pc ? pc.getSenders().find(s => s.track && s.track.kind === 'video') : null;
      if (sender && newTrack) await sender.replaceTrack(newTrack);
      if (localStream) {
        localStream.getVideoTracks().forEach(t => { t.stop(); localStream.removeTrack(t); });
        if (newTrack) localStream.addTrack(newTrack);
      }
      document.getElementById('localVideo').style.transform = (facingMode === 'user') ? 'scaleX(-1)' : 'none';
    } catch (_) {}
  }

  function hangup() {
    try { if (pc) pc.close(); } catch (_) {}
    try { if (localStream) localStream.getTracks().forEach(t => t.stop()); } catch (_) {}
    AndroidBridge.endCall();
  }

  function ensureStarted() {
    if (!startPromise) {
      startPromise = (async () => {
        await initMedia();
        createPeerConnection();
        if (IS_CALLER) {
          const offer = await pc.createOffer();
          await pc.setLocalDescription(offer);
          AndroidBridge.sendOffer(offer.sdp);
          setStatus('Ringing...');
        }
      })();
    }
    return startPromise;
  }

  ensureStarted().catch(e => setStatus('Camera/Mic error: ' + e.message));
</script>
</body>
</html>
        """.trimIndent()
    }
}
