package com.cray.childcare.shared.model

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Base64
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Exact, ultra-compact 24-hour daily usage bitset (1 bit per 5-second slot = 17,280 slots = 2,160 bytes raw,
 * ~50-120 bytes GZIP+Base64).
 *
 * When a child uses 2 or more tablets at the SAME time, bitwise-ORing their slot bitsets counts
 * overlapping wall-clock time ONLY ONCE (as 1 device), while non-overlapping time across tablets
 * adds together accurately — even after hours offline!
 */
object DailyTimeSlots {
    const val SLOT_SECONDS = 5
    const val TOTAL_SLOTS = 86_400 / SLOT_SECONDS // 17,280 slots/day
    const val RAW_BYTES = TOTAL_SLOTS / 8         // 2,160 bytes

    fun decode(encoded: String?): ByteArray {
        if (encoded.isNullOrBlank()) return ByteArray(RAW_BYTES)
        return try {
            val gz = Base64.getDecoder().decode(encoded)
            val raw = GZIPInputStream(ByteArrayInputStream(gz)).use { it.readBytes() }
            if (raw.size == RAW_BYTES) raw else ByteArray(RAW_BYTES).also {
                System.arraycopy(raw, 0, it, 0, minOf(raw.size, RAW_BYTES))
            }
        } catch (_: Exception) {
            ByteArray(RAW_BYTES)
        }
    }

    fun encode(bits: ByteArray): String {
        val normalized = if (bits.size == RAW_BYTES) bits else ByteArray(RAW_BYTES).also {
            System.arraycopy(bits, 0, it, 0, minOf(bits.size, RAW_BYTES))
        }
        val baos = ByteArrayOutputStream()
        GZIPOutputStream(baos).use { it.write(normalized) }
        return Base64.getEncoder().encodeToString(baos.toByteArray())
    }

    /** Marks every 5-second slot within [fromMs, toMs] that falls on today's local date. */
    fun markRange(bits: ByteArray, fromMs: Long, toMs: Long, zone: ZoneId = ZoneId.systemDefault()): ByteArray {
        val start = minOf(fromMs, toMs)
        val end = maxOf(fromMs, toMs)
        val today = LocalDate.now(zone)
        val dayStartMs = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val dayEndMs = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

        val clampedStart = maxOf(start, dayStartMs)
        val clampedEnd = minOf(end, dayEndMs - 1L)
        if (clampedEnd < clampedStart) return bits

        val startSlot = (((clampedStart - dayStartMs) / 1000L) / SLOT_SECONDS).toInt().coerceIn(0, TOTAL_SLOTS - 1)
        val endSlot = (((clampedEnd - dayStartMs) / 1000L) / SLOT_SECONDS).toInt().coerceIn(0, TOTAL_SLOTS - 1)
        for (slot in startSlot..endSlot) {
            bits[slot ushr 3] = (bits[slot ushr 3].toInt() or (1 shl (slot and 7))).toByte()
        }
        return bits
    }

    /** Bitwise OR of multiple devices' encoded bitsets -> overlapping time counted ONLY ONCE! */
    fun unionEncoded(encodedList: Collection<String>): String {
        val acc = ByteArray(RAW_BYTES)
        for (enc in encodedList) {
            if (enc.isBlank()) continue
            val b = decode(enc)
            for (i in 0 until RAW_BYTES) {
                acc[i] = (acc[i].toInt() or b[i].toInt()).toByte()
            }
        }
        return encode(acc)
    }

    /** Counts total unique active seconds across the bitset (each set bit = 5 seconds). */
    fun countSeconds(bits: ByteArray): Long {
        var count = 0
        for (b in bits) {
            count += Integer.bitCount(b.toInt() and 0xFF)
        }
        return count.toLong() * SLOT_SECONDS.toLong()
    }

    fun countSecondsFromEncoded(encoded: String?): Long = countSeconds(decode(encoded))
}
