package com.cray.childcare.shared.ui

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.speech.tts.TextToSpeech
import android.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Real-voice walkie-talkie recorder/player (8kHz 16-bit PCM + GZIP + Base64)
 * and Text-to-Speech announcer for calling your child on her tablet.
 */
class VoiceRecorderHelper {

    companion object {
        const val SAMPLE_RATE = 8000
        private const val MAX_SECONDS = 15
    }

    private var audioRecord: AudioRecord? = null
    @Volatile
    private var isRecording = false
    private val pcmBuffer = ByteArrayOutputStream()
    private var recordThread: Thread? = null

    @SuppressLint("MissingPermission")
    fun startRecording(): Boolean {
        if (isRecording) return true
        return try {
            val minBuf = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(2048)

            val rec = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            )
            if (rec.state != AudioRecord.STATE_INITIALIZED) {
                rec.release()
                return false
            }

            pcmBuffer.reset()
            audioRecord = rec
            isRecording = true
            rec.startRecording()

            val maxBytes = SAMPLE_RATE * 2 * MAX_SECONDS
            recordThread = Thread {
                val chunk = ByteArray(1024)
                while (isRecording && pcmBuffer.size() < maxBytes) {
                    val read = rec.read(chunk, 0, chunk.size)
                    if (read > 0) {
                        synchronized(pcmBuffer) {
                            pcmBuffer.write(chunk, 0, read)
                        }
                    }
                }
            }.apply { start() }
            true
        } catch (_: Exception) {
            isRecording = false
            false
        }
    }

    fun stopAndEncodeBase64(): String {
        isRecording = false
        try {
            recordThread?.join(500)
        } catch (_: Exception) {
        }
        try {
            audioRecord?.stop()
            audioRecord?.release()
        } catch (_: Exception) {
        }
        audioRecord = null
        recordThread = null

        val rawBytes = synchronized(pcmBuffer) { pcmBuffer.toByteArray() }
        if (rawBytes.size < 1600) return "" // Less than 0.1s

        return try {
            val gzOut = ByteArrayOutputStream()
            GZIPOutputStream(gzOut).use { it.write(rawBytes) }
            Base64.encodeToString(gzOut.toByteArray(), Base64.NO_WRAP)
        } catch (_: Exception) {
            ""
        }
    }

    fun cancel() {
        isRecording = false
        try {
            audioRecord?.stop()
            audioRecord?.release()
        } catch (_: Exception) {
        }
        audioRecord = null
        recordThread = null
        pcmBuffer.reset()
    }
}

object VoiceAnnouncementPlayer {

    fun playRealVoice(
        context: Context,
        audioPcmGzipBase64: String,
        sampleRate: Int = VoiceRecorderHelper.SAMPLE_RATE
    ) {
        if (audioPcmGzipBase64.isBlank()) return
        CoroutineScope(Dispatchers.IO).launch {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            var focusReq: AudioFocusRequest? = null
            try {
                val compressed = Base64.decode(audioPcmGzipBase64, Base64.DEFAULT)
                val pcmBytes = GZIPInputStream(ByteArrayInputStream(compressed)).use { it.readBytes() }
                if (pcmBytes.size < 32) return@launch

                // Gently boost voice gain (~1.6x with safe soft-clipping) so Mom/Dad sounds loud & clear
                val sampleCount = pcmBytes.size / 2
                val samples = ShortArray(sampleCount)
                for (i in 0 until sampleCount) {
                    val lo = pcmBytes[i * 2].toInt() and 0xFF
                    val hi = pcmBytes[i * 2 + 1].toInt()
                    val s = (hi shl 8) or lo
                    val boosted = (s * 1.6f).toInt().coerceIn(-32767, 32767)
                    samples[i] = boosted.toShort()
                }

                // Pause YouTube / games temporarily while Mom/Dad speaks
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
                focusReq = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(attrs)
                    .setOnAudioFocusChangeListener { }
                    .build()
                audioManager?.requestAudioFocus(focusReq)

                val track = AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(samples.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()

                track.write(samples, 0, samples.size)
                track.play()
                val durationMs = (samples.size * 1000L) / sampleRate
                Thread.sleep(durationMs + 250L)
                track.stop()
                track.release()
            } catch (_: Exception) {
            } finally {
                try {
                    focusReq?.let { audioManager?.abandonAudioFocusRequest(it) }
                } catch (_: Exception) {
                }
            }
        }
    }

    fun speakText(context: Context, text: String) {
        val clean = text.trim()
        if (clean.isBlank()) return
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build()
        val focusReq = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attrs)
            .setOnAudioFocusChangeListener { }
            .build()
        try {
            audioManager?.requestAudioFocus(focusReq)
        } catch (_: Exception) {
        }

        var ttsRef: TextToSpeech? = null
        ttsRef = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                try {
                    ttsRef?.language = Locale.getDefault()
                    ttsRef?.setAudioAttributes(attrs)
                    ttsRef?.setSpeechRate(0.95f)
                    ttsRef?.speak(clean, TextToSpeech.QUEUE_FLUSH, null, "cray_voice_${System.currentTimeMillis()}")
                    CoroutineScope(Dispatchers.IO).launch {
                        kotlinx.coroutines.delay(7000L)
                        try {
                            audioManager?.abandonAudioFocusRequest(focusReq)
                            ttsRef?.shutdown()
                        } catch (_: Exception) {
                        }
                    }
                } catch (_: Exception) {
                }
            } else {
                try {
                    audioManager?.abandonAudioFocusRequest(focusReq)
                } catch (_: Exception) {
                }
            }
        }
    }
}
