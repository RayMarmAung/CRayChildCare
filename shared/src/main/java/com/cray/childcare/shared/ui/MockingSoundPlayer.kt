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
import kotlin.math.tanh
import kotlin.random.Random

/**
 * Real-time cartoon sound synthesizer designed to make children giggle!
 * Features chipmunk laughs, rubber-chicken squeaks, big silly raspberries,
 * duck quacks, bubble pops, bouncy boings, and classic cartoon "wah-wah-waaah" trombones.
 */
object MockingSoundPlayer {

    private const val SAMPLE_RATE = 22050
    private val recentSoundIds = ArrayDeque<Int>(5)

    private fun pickNextSoundId(style: MockingStyle): Int {
        // Total 17 distinct funny cartoon sounds:
        // 0..8 = character signature sounds, 9..16 = extra hilarious cartoon effects!
        val signatureId = style.ordinal
        val allIds = (0..16).toList()
        val candidates = synchronized(recentSoundIds) {
            val fresh = allIds.filter { it !in recentSoundIds }
            val chosen = if (recentSoundIds.isEmpty()) {
                signatureId
            } else if (fresh.isNotEmpty()) {
                fresh[Random.nextInt(fresh.size)]
            } else {
                Random.nextInt(allIds.size)
            }
            recentSoundIds.addLast(chosen)
            while (recentSoundIds.size > 5) recentSoundIds.removeFirst()
            chosen
        }
        return candidates
    }

    fun playFunnyTaunt(style: MockingStyle = MockingStyle.TONGUE_OUT) {
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val pcm = when (pickNextSoundId(style)) {
                    0 -> buildNyahNyahGiggleRaspberry()
                    1 -> buildSqueakyBubblesGiggle()
                    2 -> buildClownQuackTrombone()
                    3 -> buildSleepyYawnSnoreOwl()
                    4 -> buildComoChickGiggleBoing()
                    5 -> buildLarvaRedCrazySqueak()
                    6 -> buildLarvaYellowBlubTrombone()
                    7 -> buildBunnyTripleHopGiggle()
                    8 -> buildFrogRibbitBubblesBoing()
                    9 -> buildRubberChickenChaos()
                    10 -> buildCartoonSlipBonk()
                    11 -> buildWhoopeeCushionToot()
                    12 -> buildKazooPartyFanfare()
                    13 -> buildAlienBloopBleep()
                    14 -> buildPuppySqueakYip()
                    15 -> buildPinballBoingDing()
                    else -> buildGigglyDuckParade()
                }
                playPcm(pcm)
            } catch (_: Exception) {
                // Ignore audio errors on muted/headless devices
            }
        }
    }

    /** Classic "Nyah-nyah-nyah-nyah-nyah!" + big goofy raspberry + chipmunk giggle + BOING! */
    private fun buildNyahNyahGiggleRaspberry(): ShortArray {
        val parts = mutableListOf<ShortArray>()
        // Playful cartoon taunt melody (G4-G4-E4-A4-G4-E4)
        parts += synthNasalNote(440.0, 110)
        parts += synthSilence(20)
        parts += synthNasalNote(440.0, 110)
        parts += synthSilence(20)
        parts += synthNasalNote(370.0, 110)
        parts += synthSilence(20)
        parts += synthNasalNote(494.0, 120)
        parts += synthSilence(20)
        parts += synthNasalNote(440.0, 150)
        parts += synthSilence(20)
        parts += synthNasalNote(370.0, 160)
        parts += synthSilence(45)
        // Big wet cartoon raspberry "PFFFRRRRRRT!"
        parts += synthBigRaspberry(420)
        parts += synthSilence(40)
        // Silly high-pitched chipmunk giggle "he-he-he-ha-ha!"
        parts += synthChipmunkLaugh()
        parts += synthSilence(35)
        parts += synthBoing(240.0, 740.0, 290)
        return concat(parts)
    }

    /** Rubber squeaky toy + slide whistle zip-zoop + bubble pops + chipmunk giggle! */
    private fun buildSqueakyBubblesGiggle(): ShortArray {
        val parts = mutableListOf<ShortArray>()
        parts += synthSqueakyToy(720.0, 1450.0, 170)
        parts += synthSilence(30)
        parts += synthSlideWhistle(420.0, 1550.0, 180)
        parts += synthSlideWhistle(1550.0, 340.0, 190)
        parts += synthSilence(35)
        parts += synthBubblePop(320.0, 1100.0, 75)
        parts += synthSilence(25)
        parts += synthBubblePop(420.0, 1300.0, 75)
        parts += synthSilence(25)
        parts += synthBubblePop(540.0, 1600.0, 85)
        parts += synthSilence(40)
        parts += synthChipmunkLaugh()
        return concat(parts)
    }

    /** Clown HONK-HONK + silly duck QUACK-QUACK + chipmunk laugh + sad trombone "wah-wah-waaah!" */
    private fun buildClownQuackTrombone(): ShortArray {
        val parts = mutableListOf<ShortArray>()
        parts += synthClownHonk(265.0, 145)
        parts += synthSilence(45)
        parts += synthClownHonk(320.0, 165)
        parts += synthSilence(55)
        parts += synthDuckQuack(145)
        parts += synthSilence(40)
        parts += synthDuckQuack(165)
        parts += synthSilence(50)
        parts += synthChipmunkLaugh()
        parts += synthSilence(45)
        parts += synthSadTrombone()
        return concat(parts)
    }

    /** Comical cartoon yawn + funny snore-snort + cute owl "Hoo-hoooo!" + tiny squeak! */
    private fun buildSleepyYawnSnoreOwl(): ShortArray {
        val parts = mutableListOf<ShortArray>()
        parts += synthSlideWhistle(600.0, 190.0, 420)
        parts += synthSilence(60)
        // Silly vibrating snore + pop
        parts += synthBigRaspberry(220, baseHz = 62.0)
        parts += synthSilence(55)
        parts += synthOwlHoot(430.0, 150)
        parts += synthSilence(45)
        parts += synthOwlHoot(350.0, 300)
        parts += synthSilence(40)
        parts += synthSqueakyToy(900.0, 1500.0, 120)
        return concat(parts)
    }

    /** Adorable Como chick "peep-peep-peep!" + squeaky toy + chipmunk giggle + springy boing! */
    private fun buildComoChickGiggleBoing(): ShortArray {
        val parts = mutableListOf<ShortArray>()
        parts += synthSlideWhistle(1050.0, 1750.0, 95)
        parts += synthSilence(35)
        parts += synthSlideWhistle(1120.0, 1880.0, 95)
        parts += synthSilence(35)
        parts += synthSlideWhistle(1200.0, 2050.0, 120)
        parts += synthSilence(45)
        parts += synthSqueakyToy(850.0, 1650.0, 150)
        parts += synthSilence(35)
        parts += synthChipmunkLaugh()
        parts += synthSilence(35)
        parts += synthBoing(340.0, 920.0, 260)
        return concat(parts)
    }

    /** Hilarious Red Larva rubber-chicken squeak + giant raspberry + crazy high giggle + boing! */
    private fun buildLarvaRedCrazySqueak(): ShortArray {
        val parts = mutableListOf<ShortArray>()
        parts += synthSqueakyToy(520.0, 1700.0, 210)
        parts += synthSilence(25)
        parts += synthSlideWhistle(1650.0, 460.0, 170)
        parts += synthSilence(35)
        parts += synthBigRaspberry(460, baseHz = 82.0)
        parts += synthSilence(35)
        parts += synthChipmunkLaugh(pitchScale = 1.18)
        parts += synthSilence(30)
        parts += synthBoing(210.0, 760.0, 280)
        return concat(parts)
    }

    /** Goofy Yellow Larva bubble pops + silly duck quack + big raspberry + sad trombone! */
    private fun buildLarvaYellowBlubTrombone(): ShortArray {
        val parts = mutableListOf<ShortArray>()
        parts += synthBubblePop(220.0, 760.0, 90)
        parts += synthSilence(25)
        parts += synthBubblePop(260.0, 880.0, 90)
        parts += synthSilence(25)
        parts += synthBubblePop(300.0, 1020.0, 100)
        parts += synthSilence(40)
        parts += synthDuckQuack(160)
        parts += synthSilence(35)
        parts += synthBigRaspberry(360, baseHz = 70.0)
        parts += synthSilence(45)
        parts += synthSadTrombone()
        return concat(parts)
    }

    /** Cheeky Bunny 3x bouncy spring hops + cute squeaky toy + chipmunk giggle! */
    private fun buildBunnyTripleHopGiggle(): ShortArray {
        val parts = mutableListOf<ShortArray>()
        parts += synthBoing(320.0, 760.0, 145)
        parts += synthSilence(30)
        parts += synthBoing(380.0, 880.0, 145)
        parts += synthSilence(30)
        parts += synthBoing(440.0, 1040.0, 165)
        parts += synthSilence(40)
        parts += synthSqueakyToy(900.0, 1680.0, 140)
        parts += synthSilence(35)
        parts += synthChipmunkLaugh(pitchScale = 1.12)
        return concat(parts)
    }

    /** Silly Frog "ribbit-ribbit!" + bubble pops + duck quack + giant tongue BOING! */
    private fun buildFrogRibbitBubblesBoing(): ShortArray {
        val parts = mutableListOf<ShortArray>()
        parts += synthClownHonk(180.0, 105)
        parts += synthSlideWhistle(220.0, 620.0, 115)
        parts += synthSilence(50)
        parts += synthClownHonk(195.0, 105)
        parts += synthSlideWhistle(240.0, 720.0, 125)
        parts += synthSilence(40)
        parts += synthBubblePop(300.0, 980.0, 80)
        parts += synthSilence(20)
        parts += synthBubblePop(380.0, 1220.0, 85)
        parts += synthSilence(35)
        parts += synthChipmunkLaugh()
        parts += synthSilence(30)
        parts += synthBoing(200.0, 680.0, 270)
        return concat(parts)
    }

    /** 9. Frantic rubber-chicken squawk-squawk-SQUAWK + dizzy slide + chipmunk laugh! */
    private fun buildRubberChickenChaos(): ShortArray {
        val parts = mutableListOf<ShortArray>()
        parts += synthSqueakyToy(460.0, 1480.0, 160)
        parts += synthSilence(25)
        parts += synthSqueakyToy(520.0, 1680.0, 180)
        parts += synthSilence(25)
        parts += synthSqueakyToy(600.0, 1950.0, 260)
        parts += synthSilence(30)
        parts += synthSlideWhistle(1700.0, 320.0, 240)
        parts += synthSilence(35)
        parts += synthChipmunkLaugh(pitchScale = 1.2)
        return concat(parts)
    }

    /** 10. Classic banana-peel slip whistle UP -> cartoon BONK! -> dizzy wobble -> giggles! */
    private fun buildCartoonSlipBonk(): ShortArray {
        val parts = mutableListOf<ShortArray>()
        parts += synthSlideWhistle(320.0, 1900.0, 260)
        parts += synthSilence(20)
        parts += synthCartoonBonk()
        parts += synthSilence(40)
        parts += synthBoing(220.0, 620.0, 220)
        parts += synthSilence(30)
        parts += synthChipmunkLaugh(pitchScale = 1.08)
        return concat(parts)
    }

    /** 11. Silly whoopee-cushion toot-toot-PFFFRRRT + shy squeak + giggles! */
    private fun buildWhoopeeCushionToot(): ShortArray {
        val parts = mutableListOf<ShortArray>()
        parts += synthBigRaspberry(160, baseHz = 92.0)
        parts += synthSilence(40)
        parts += synthBigRaspberry(180, baseHz = 78.0)
        parts += synthSilence(35)
        parts += synthBigRaspberry(460, baseHz = 66.0)
        parts += synthSilence(45)
        parts += synthSqueakyToy(950.0, 1650.0, 130)
        parts += synthSilence(30)
        parts += synthChipmunkLaugh()
        return concat(parts)
    }

    /** 12. Goofy kazoo party horn "ta-da-da-DAAA!" + bubble pops + big boing! */
    private fun buildKazooPartyFanfare(): ShortArray {
        val parts = mutableListOf<ShortArray>()
        parts += synthNasalNote(523.0, 100)
        parts += synthSilence(20)
        parts += synthNasalNote(659.0, 100)
        parts += synthSilence(20)
        parts += synthNasalNote(784.0, 110)
        parts += synthSilence(20)
        parts += synthNasalNote(1046.0, 260)
        parts += synthSilence(35)
        parts += synthBubblePop(420.0, 1400.0, 75)
        parts += synthSilence(20)
        parts += synthBubblePop(540.0, 1650.0, 85)
        parts += synthSilence(30)
        parts += synthBoing(300.0, 960.0, 250)
        return concat(parts)
    }

    /** 13. Goofy cartoon alien warble + laser pew-pew + silly bubble pop! */
    private fun buildAlienBloopBleep(): ShortArray {
        val parts = mutableListOf<ShortArray>()
        parts += synthAlienWarble(340)
        parts += synthSilence(30)
        parts += synthSlideWhistle(1850.0, 380.0, 130)
        parts += synthSilence(25)
        parts += synthSlideWhistle(1950.0, 420.0, 130)
        parts += synthSilence(35)
        parts += synthBubblePop(260.0, 1250.0, 95)
        parts += synthSilence(30)
        parts += synthChipmunkLaugh(pitchScale = 1.25)
        return concat(parts)
    }

    /** 14. Playful cartoon puppy yip-yip-yip + squeaky ball + happy giggle! */
    private fun buildPuppySqueakYip(): ShortArray {
        val parts = mutableListOf<ShortArray>()
        parts += synthSlideWhistle(580.0, 1280.0, 85)
        parts += synthSilence(45)
        parts += synthSlideWhistle(640.0, 1380.0, 85)
        parts += synthSilence(45)
        parts += synthSlideWhistle(720.0, 1520.0, 110)
        parts += synthSilence(40)
        parts += synthSqueakyToy(880.0, 1750.0, 145)
        parts += synthSilence(30)
        parts += synthChipmunkLaugh(pitchScale = 1.15)
        return concat(parts)
    }

    /** 15. Rapid pinball boing-boing-boing-BOING + cartoon bell DING! */
    private fun buildPinballBoingDing(): ShortArray {
        val parts = mutableListOf<ShortArray>()
        parts += synthBoing(280.0, 720.0, 125)
        parts += synthSilence(20)
        parts += synthBoing(340.0, 860.0, 125)
        parts += synthSilence(20)
        parts += synthBoing(420.0, 1020.0, 135)
        parts += synthSilence(20)
        parts += synthBoing(500.0, 1240.0, 175)
        parts += synthSilence(30)
        parts += synthCartoonBellDing(1568.0, 320)
        return concat(parts)
    }

    /** 16. Silly duck parade QUACK-QUACK-QUACK + clown honk + chipmunk laugh! */
    private fun buildGigglyDuckParade(): ShortArray {
        val parts = mutableListOf<ShortArray>()
        parts += synthDuckQuack(125)
        parts += synthSilence(30)
        parts += synthDuckQuack(125)
        parts += synthSilence(30)
        parts += synthDuckQuack(155)
        parts += synthSilence(40)
        parts += synthClownHonk(310.0, 155)
        parts += synthSilence(35)
        parts += synthChipmunkLaugh(pitchScale = 1.1)
        return concat(parts)
    }

    /** Hollow wooden cartoon BONK! */
    private fun synthCartoonBonk(): ShortArray {
        val count = (SAMPLE_RATE * 165) / 1000
        val out = ShortArray(count)
        var phase = 0.0
        for (i in 0 until count) {
            val p = i.toDouble() / count
            val freq = 420.0 * exp(-5.0 * p) + 115.0
            phase += 2.0 * PI * freq / SAMPLE_RATE
            val wave = sin(phase) + 0.45 * sin(phase * 2.3)
            val env = exp(-8.5 * p)
            out[i] = (wave * env * 31000).toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }

    /** Wobbly cartoon alien "woo-wee-woo-wee!" */
    private fun synthAlienWarble(durationMs: Int): ShortArray {
        val count = (SAMPLE_RATE * durationMs) / 1000
        val out = ShortArray(count)
        var phase = 0.0
        for (i in 0 until count) {
            val t = i.toDouble() / SAMPLE_RATE
            val freq = 760.0 + 340.0 * sin(2.0 * PI * 14.0 * t)
            phase += 2.0 * PI * freq / SAMPLE_RATE
            val wave = 0.7 * sin(phase) + 0.3 * sin(phase * 2.0)
            val env = envelope(i, count)
            out[i] = (wave * env * 29500).toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }

    /** Bright cartoon bell DING! */
    private fun synthCartoonBellDing(freq: Double, durationMs: Int): ShortArray {
        val count = (SAMPLE_RATE * durationMs) / 1000
        val out = ShortArray(count)
        for (i in 0 until count) {
            val t = i.toDouble() / SAMPLE_RATE
            val p = i.toDouble() / count
            val wave = 0.65 * sin(2.0 * PI * freq * t) + 0.35 * sin(2.0 * PI * freq * 2.756 * t)
            val env = exp(-6.0 * p)
            out[i] = (wave * env * 30500).toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }

    /** High-pitched bouncy cartoon chipmunk/minion giggle "he-he-he-ha-ha-hee!" */
    private fun synthChipmunkLaugh(pitchScale: Double = 1.0): ShortArray {
        val bursts = listOf(780.0, 860.0, 740.0, 920.0, 820.0, 980.0)
        val parts = mutableListOf<ShortArray>()
        for ((idx, baseFreq) in bursts.withIndex()) {
            val f0 = baseFreq * pitchScale
            val durMs = if (idx == bursts.lastIndex) 125 else 72
            val count = (SAMPLE_RATE * durMs) / 1000
            val out = ShortArray(count)
            var phase = 0.0
            for (i in 0 until count) {
                val p = i.toDouble() / count
                // Cute rising-then-falling "hee!" pitch contour
                val freq = f0 * (1.0 + 0.14 * sin(PI * p))
                phase += 2.0 * PI * freq / SAMPLE_RATE
                // Bright nasal cartoon vocal harmonics
                val raw = 0.45 * sin(phase) +
                    0.32 * sin(phase * 2.0) +
                    0.16 * sin(phase * 3.0) +
                    0.07 * sin(phase * 4.0)
                val env = sin(PI * p) // soft bouncy syllable bell
                out[i] = (raw * env * 30500).toInt().coerceIn(-32767, 32767).toShort()
            }
            parts += out
            parts += synthSilence(26)
        }
        return concat(parts)
    }

    /** Hilarious rubber-chicken / bath-duck squeaky toy! */
    private fun synthSqueakyToy(lowFreq: Double, highFreq: Double, durationMs: Int): ShortArray {
        val count = (SAMPLE_RATE * durationMs) / 1000
        val out = ShortArray(count)
        var phase = 0.0
        for (i in 0 until count) {
            val p = i.toDouble() / count
            // Quick squeeze up then rubbery release down
            val arch = sin(PI * p)
            val freq = lowFreq + (highFreq - lowFreq) * arch * arch
            phase += 2.0 * PI * freq / SAMPLE_RATE
            val wave = tanh(1.6 * (0.65 * sin(phase) + 0.35 * sin(phase * 2.0)))
            val env = envelope(i, count)
            out[i] = (wave * env * 29500).toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }

    /** Silly nasal cartoon duck "QUACK!" */
    private fun synthDuckQuack(durationMs: Int): ShortArray {
        val count = (SAMPLE_RATE * durationMs) / 1000
        val out = ShortArray(count)
        var phase = 0.0
        for (i in 0 until count) {
            val p = i.toDouble() / count
            val f = 310.0 * (1.0 + 0.22 * sin(PI * p) - 0.15 * p)
            phase += 2.0 * PI * f / SAMPLE_RATE
            // Nasal reed harmonics with formant emphasis
            val wave = tanh(
                1.9 * (
                    0.30 * sin(phase) +
                        0.38 * sin(phase * 2.0) +
                        0.26 * sin(phase * 3.0) +
                        0.18 * sin(phase * 4.0) +
                        0.10 * sin(phase * 5.0)
                    )
            )
            val env = envelope(i, count)
            out[i] = (wave * env * 29000).toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }

    /** Fast comic cartoon bubble "BLOOP-POP!" */
    private fun synthBubblePop(startFreq: Double, endFreq: Double, durationMs: Int): ShortArray {
        val count = (SAMPLE_RATE * durationMs) / 1000
        val out = ShortArray(count)
        var phase = 0.0
        for (i in 0 until count) {
            val p = i.toDouble() / count
            // Exponential pitch pop
            val freq = startFreq + (endFreq - startFreq) * (p * p)
            phase += 2.0 * PI * freq / SAMPLE_RATE
            val wave = sin(phase)
            val env = sin(PI * p)
            out[i] = (wave * env * 31000).toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }

    /** Classic funny cartoon sad trombone "Wah - Wah - Wah - Waaaaaah!" */
    private fun synthSadTrombone(): ShortArray {
        val parts = mutableListOf<ShortArray>()
        parts += synthBrassNote(311.1, 305.0, 170) // Eb4
        parts += synthSilence(25)
        parts += synthBrassNote(293.7, 288.0, 170) // D4
        parts += synthSilence(25)
        parts += synthBrassNote(277.2, 272.0, 170) // Db4
        parts += synthSilence(25)
        parts += synthBrassNote(261.6, 232.0, 420, vibrato = true) // C4 drooping down!
        return concat(parts)
    }

    private fun synthBrassNote(startFreq: Double, endFreq: Double, durationMs: Int, vibrato: Boolean = false): ShortArray {
        val count = (SAMPLE_RATE * durationMs) / 1000
        val out = ShortArray(count)
        var phase = 0.0
        for (i in 0 until count) {
            val p = i.toDouble() / count
            val t = i.toDouble() / SAMPLE_RATE
            val vib = if (vibrato) 1.0 + 0.032 * sin(2.0 * PI * 7.5 * t) else 1.0
            val freq = (startFreq + (endFreq - startFreq) * p) * vib
            phase += 2.0 * PI * freq / SAMPLE_RATE
            val wave = tanh(
                1.5 * (
                    0.46 * sin(phase) +
                        0.32 * sin(phase * 2.0) +
                        0.16 * sin(phase * 3.0) +
                        0.08 * sin(phase * 4.0)
                    )
            )
            val env = envelope(i, count)
            out[i] = (wave * env * 29500).toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }

    /** Big wet goofy cartoon raspberry / fart buzz ("PFFFRRRRRRRT!") */
    private fun synthBigRaspberry(durationMs: Int, baseHz: Double = 88.0): ShortArray {
        val count = (SAMPLE_RATE * durationMs) / 1000
        val out = ShortArray(count)
        val rng = Random(System.currentTimeMillis().toInt())
        var phase = 0.0
        for (i in 0 until count) {
            val t = i.toDouble() / SAMPLE_RATE
            val p = i.toDouble() / count
            // Funny sputtering lip-flap slowdown
            val flapRate = 32.0 - 12.0 * p
            val flap = 0.45 + 0.55 * sin(2.0 * PI * flapRate * t)
            val freq = baseHz * (1.0 - 0.35 * p)
            phase += 2.0 * PI * freq / SAMPLE_RATE
            val buzz = tanh(2.2 * (0.6 * sin(phase) + 0.4 * sin(phase * 2.0)))
            val noise = rng.nextDouble(-1.0, 1.0)
            val wave = (0.62 * buzz + 0.38 * noise) * flap
            val env = envelope(i, count)
            out[i] = (wave * env * 31000).toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }

    private fun synthNasalNote(freq: Double, durationMs: Int): ShortArray {
        val count = (SAMPLE_RATE * durationMs) / 1000
        val out = ShortArray(count)
        for (i in 0 until count) {
            val t = i.toDouble() / SAMPLE_RATE
            val vibrato = 1.0 + 0.04 * sin(2.0 * PI * 18.0 * t)
            val f = freq * vibrato
            val wave = 0.48 * sin(2.0 * PI * f * t) +
                0.30 * sin(2.0 * PI * f * 2.0 * t) +
                0.15 * sin(2.0 * PI * f * 3.0 * t) +
                0.07 * sin(2.0 * PI * f * 5.0 * t)
            val env = envelope(i, count)
            out[i] = (wave * env * 30000).toInt().coerceIn(-32767, 32767).toShort()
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
            val springWobble = sin(2.0 * PI * 21.0 * t) * 95.0 * exp(-2.2 * progress)
            val freq = startFreq + (endFreq - startFreq) * progress + springWobble
            phase += 2.0 * PI * freq / SAMPLE_RATE
            val wave = 0.68 * sin(phase) + 0.32 * sin(phase * 2.0)
            val decay = exp(-1.9 * progress) * envelope(i, count)
            out[i] = (wave * decay * 31000).toInt().coerceIn(-32767, 32767).toShort()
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
            out[i] = (wave * env * 29500).toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }

    private fun synthClownHonk(baseFreq: Double, durationMs: Int): ShortArray {
        val count = (SAMPLE_RATE * durationMs) / 1000
        val out = ShortArray(count)
        for (i in 0 until count) {
            val t = i.toDouble() / SAMPLE_RATE
            val progress = i.toDouble() / count
            val f = baseFreq * (1.0 + 0.10 * sin(PI * progress))
            val wave = tanh(
                1.7 * (
                    0.45 * sin(2.0 * PI * f * t) +
                        0.35 * sin(2.0 * PI * f * 2.0 * t) +
                        0.20 * sin(2.0 * PI * f * 3.0 * t)
                    )
            )
            val env = envelope(i, count)
            out[i] = (wave * env * 30500).toInt().coerceIn(-32767, 32767).toShort()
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
            out[i] = (wave * env * 29500).toInt().coerceIn(-32767, 32767).toShort()
        }
        return out
    }

    private fun synthSilence(durationMs: Int): ShortArray = ShortArray((SAMPLE_RATE * durationMs) / 1000)

    private fun envelope(i: Int, count: Int): Double {
        val attack = minOf(200, count / 4).coerceAtLeast(1)
        val release = minOf(320, count / 3).coerceAtLeast(1)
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
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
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
