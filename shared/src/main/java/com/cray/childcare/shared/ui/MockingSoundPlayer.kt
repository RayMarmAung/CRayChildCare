package com.cray.childcare.shared.ui

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.cray.childcare.shared.model.MockingStyle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/**
 * Synthesizes hilarious cartoon sound effects (nyah-nyah taunt + raspberry + boing,
 * slide-whistle, clown honk + giggle, sleepy owl) in real time with zero external MP3s.
 */
object MockingSoundPlayer {

    private const val SAMPLE_RATE = 22050

    fun playFunnyTaunt(style: MockingStyle = MockingStyle.TONGUE_OUT) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val pcm = when (style) {
                    MockingStyle.TONGUE_OUT -> buildNyahNyahRaspberryBoing()
                    MockingStyle.SILLY_WINK -> buildSlideWhistleBoing()
                    MockingStyle.LAUGHING_CLOWN -> buildClownHonkGiggle()
                    MockingStyle.SLEEPY_OWL -> buildSleepyOwlHoot()
                }
                playPcm(pcm)
            } catch (_: Exception) {
                // Ignore audio errors on muted/headless devices
            }
        }
    }

    /** Classic "Nyah-nyah-nyah-nyah-nyah!" + cartoon raspberry ("pfffrrrt!") + springy BOING! */
    private fun buildNyahNyahRaspberryBoing(): ShortArray {
        val parts = mutableListOf<ShortArray>()
        // Nyah-nyah-nyah-nyah-nyah (G4 - G4 - E4 - A4 - G4 - E4)
        parts += synthNasalNote(392.0, 130)
        parts += synthSilence(25)
        parts += synthNasalNote(392.0, 130)
        parts += synthSilence(25)
        parts += synthNasalNote(330.0, 130)
        parts += synthSilence(25)
        parts += synthNasalNote(440.0, 140)
        parts += synthSilence(25)
        parts += synthNasalNote(392.0, 190)
        parts += synthSilence(25)
        parts += synthNasalNote(330.0, 210)
        parts += synthSilence(60)
        // Goofy raspberry "PFFFRRRT!"
        parts += synthRaspberry(340)
        parts += synthSilence(50)
        // Springy cartoon BOING!
        parts += synthBoing(220.0, 580.0, 320)
        return concat(parts)
    }

    /** Playful cartoon slide-whistle UP-DOWN-UP + double BOING! */
    private fun buildSlideWhistleBoing(): ShortArray {
        val parts = mutableListOf<ShortArray>()
        parts += synthSlideWhistle(350.0, 1150.0, 220)
        parts += synthSlideWhistle(1150.0, 300.0, 240)
        parts += synthSilence(40)
        parts += synthBoing(240.0, 620.0, 260)
        parts += synthSilence(30)
        parts += synthBoing(280.0, 720.0, 280)
        return concat(parts)
    }

    /** Silly clown horn "HONK-HONK!" + bouncy cartoon giggle "he-he-he-ha-ha!" */
    private fun buildClownHonkGiggle(): ShortArray {
        val parts = mutableListOf<ShortArray>()
        parts += synthClownHonk(260.0, 170)
        parts += synthSilence(60)
        parts += synthClownHonk(310.0, 200)
        parts += synthSilence(80)
        // Giggle bursts descending playfully
        val giggleFreqs = listOf(660.0, 590.0, 640.0, 520.0, 480.0)
        for (f in giggleFreqs) {
            parts += synthNasalNote(f, 95)
            parts += synthSilence(35)
        }
        return concat(parts)
    }

    /** Cute descending cartoon yawn + owl "Hoo-hoooo!" */
    private fun buildSleepyOwlHoot(): ShortArray {
        val parts = mutableListOf<ShortArray>()
        parts += synthSlideWhistle(520.0, 210.0, 450)
        parts += synthSilence(90)
        parts += synthOwlHoot(420.0, 170)
        parts += synthSilence(60)
        parts += synthOwlHoot(350.0, 360)
        return concat(parts)
    }

    private fun synthNasalNote(freq: Double, durationMs: Int): ShortArray {
        val count = (SAMPLE_RATE * durationMs) / 1000
        val out = ShortArray(count)
        for (i in 0 until count) {
            val t = i.toDouble() / SAMPLE_RATE
            val vibrato = 1.0 + 0.035 * sin(2.0 * PI * 16.0 * t)
            val f = freq * vibrato
            // Nasal cartoon reed timbre (rich odd + even harmonics)
            val wave = 0.50 * sin(2.0 * PI * f * t) +
                0.30 * sin(2.0 * PI * f * 2.0 * t) +
                0.15 * sin(2.0 * PI * f * 3.0 * t) +
                0.05 * sin(2.0 * PI * f * 5.0 * t)
            val env = envelope(i, count)
            out[i] = (wave * env * 15500).toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }

    private fun synthRaspberry(durationMs: Int): ShortArray {
        val count = (SAMPLE_RATE * durationMs) / 1000
        val out = ShortArray(count)
        val rng = Random(42)
        for (i in 0 until count) {
            val t = i.toDouble() / SAMPLE_RATE
            // Buzzing lip-flap modulation (~28 Hz) mixed with filtered noise
            val flap = 0.5 + 0.5 * sin(2.0 * PI * 28.0 * t)
            val buzz = sin(2.0 * PI * (95.0 - 25.0 * t) * t)
            val noise = rng.nextDouble(-1.0, 1.0)
            val wave = (0.55 * buzz + 0.45 * noise) * flap
            val env = envelope(i, count)
            out[i] = (wave * env * 16500).toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }

    private fun synthBoing(startFreq: Double, endFreq: Double, durationMs: Int): ShortArray {
        val count = (SAMPLE_RATE * durationMs) / 1000
        val out = ShortArray(count)
        var phase = 0.0
        for (i in 0 until count) {
            val progress = i.toDouble() / count
            val t = i.toDouble() / SAMPLE_RATE
            // Springy oscillating pitch rise
            val springWobble = sin(2.0 * PI * 18.0 * t) * 75.0 * exp(-2.5 * progress)
            val freq = startFreq + (endFreq - startFreq) * progress + springWobble
            phase += 2.0 * PI * freq / SAMPLE_RATE
            val wave = 0.7 * sin(phase) + 0.3 * sin(phase * 2.0)
            val decay = exp(-2.2 * progress) * envelope(i, count)
            out[i] = (wave * decay * 17000).toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }

    private fun synthSlideWhistle(startFreq: Double, endFreq: Double, durationMs: Int): ShortArray {
        val count = (SAMPLE_RATE * durationMs) / 1000
        val out = ShortArray(count)
        var phase = 0.0
        for (i in 0 until count) {
            val progress = i.toDouble() / count
            val freq = startFreq + (endFreq - startFreq) * progress
            phase += 2.0 * PI * freq / SAMPLE_RATE
            val wave = 0.85 * sin(phase) + 0.15 * sin(phase * 2.0)
            val env = envelope(i, count)
            out[i] = (wave * env * 14500).toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }

    private fun synthClownHonk(baseFreq: Double, durationMs: Int): ShortArray {
        val count = (SAMPLE_RATE * durationMs) / 1000
        val out = ShortArray(count)
        for (i in 0 until count) {
            val t = i.toDouble() / SAMPLE_RATE
            val progress = i.toDouble() / count
            val f = baseFreq * (1.0 + 0.08 * sin(PI * progress))
            // Brassy horn overtones
            val wave = 0.45 * sin(2.0 * PI * f * t) +
                0.35 * sin(2.0 * PI * f * 2.0 * t) +
                0.20 * sin(2.0 * PI * f * 3.0 * t)
            val env = envelope(i, count)
            out[i] = (wave * env * 16500).toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }

    private fun synthOwlHoot(freq: Double, durationMs: Int): ShortArray {
        val count = (SAMPLE_RATE * durationMs) / 1000
        val out = ShortArray(count)
        for (i in 0 until count) {
            val t = i.toDouble() / SAMPLE_RATE
            val progress = i.toDouble() / count
            val f = freq * (1.0 - 0.06 * progress)
            val wave = sin(2.0 * PI * f * t)
            val env = envelope(i, count)
            out[i] = (wave * env * 15000).toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }

    private fun synthSilence(durationMs: Int): ShortArray = ShortArray((SAMPLE_RATE * durationMs) / 1000)

    private fun envelope(i: Int, count: Int): Double {
        val attack = minOf(220, count / 4).coerceAtLeast(1)
        val release = minOf(350, count / 3).coerceAtLeast(1)
        return when {
            i < attack -> i.toDouble() / attack
            i > count - release -> ((count - i).coerceAtLeast(0)).toDouble() / release
            else -> 1.0
        }
    }

    private fun concat(parts: List<ShortArray>): ShortArray {
        val total = parts.sumOf { it.size }
        val result = ShortArray(total)
        var offset = 0
        for (p in parts) {
            System.arraycopy(p, 0, result, offset, p.size)
            offset += p.size
        }
        return result
    }

    private fun playPcm(pcm: ShortArray) {
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(pcm.size * 2)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .build()

        track.write(pcm, 0, pcm.size)
        track.play()
        val durationMs = (pcm.size * 1000L) / SAMPLE_RATE
        Thread.sleep(durationMs + 150L)
        track.stop()
        track.release()
    }
}
