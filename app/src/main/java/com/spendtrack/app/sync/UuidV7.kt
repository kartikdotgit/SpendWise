package com.spendtrack.app.sync

import java.security.SecureRandom
import java.util.UUID

/**
 * Zero-dependency monotonic RFC 9562 UUIDv7 generator.
 *
 * Bit layout (128 bits):
 * - 48 bits: Unix timestamp in milliseconds
 * - 4 bits:  Version 7 (0b0111)
 * - 12 bits: Monotonic sub-millisecond counter (rand_a)
 * - 2 bits:  RFC 9562 variant (0b10)
 * - 62 bits: Cryptographic random bits (rand_b)
 */
object UuidV7 {
    private val random = SecureRandom()
    private val lock = Any()
    private var lastTimestampMs: Long = -1L
    private var sequence: Int = 0

    fun generate(nowEpochMs: Long = System.currentTimeMillis()): String {
        val (timestampMs, seq) = synchronized(lock) {
            val clampedNow = nowEpochMs.coerceAtLeast(0L)
            if (clampedNow > lastTimestampMs) {
                lastTimestampMs = clampedNow
                // Seed lower 11 bits randomly so each new ms leaves headroom for >= 2048 same-ms monotonic IDs
                sequence = random.nextInt(0x0800)
            } else {
                sequence += 1
                if (sequence > 0x0FFF) {
                    lastTimestampMs += 1L
                    sequence = 0
                }
            }
            lastTimestampMs to sequence
        }

        val msb = ((timestampMs and 0xFFFF_FFFF_FFFFL) shl 16) or
            (0x7L shl 12) or
            (seq.toLong() and 0x0FFFL)

        val randB = random.nextLong()
        val lsb = (0x2L shl 62) or (randB and 0x3FFF_FFFF_FFFF_FFFFL)

        return UUID(msb, lsb).toString()
    }
}
