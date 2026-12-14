package com.spendtrack.app.data.repository

import com.spendtrack.app.data.local.OwedDirection
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.time.LocalDate
import java.util.UUID

internal sealed interface SettlementTarget {
    data class Owed(val id: Long) : SettlementTarget
    data class Person(val normalizedName: String) : SettlementTarget
}

/** One immutable delivery. Keep the whole command for retry, including the original posting day. */
internal data class SettlementCommand(
    val target: SettlementTarget,
    val direction: OwedDirection,
    val amountPaise: Long,
    val accountId: Long?,
    val roundOff: Boolean = false,
    val dateEpochDay: Long = LocalDate.now().toEpochDay(),
    val note: String = "",
    val nonce: UUID = UUID.randomUUID(),
    val syncId: String = receiptId(nonce, target, direction, amountPaise, accountId, roundOff, dateEpochDay, note),
) {
    fun verify() {
        require(syncId == receiptId(nonce, target, direction, amountPaise, accountId, roundOff, dateEpochDay, note)) {
            "Settlement confirmation details changed"
        }
    }

    fun checkDirection(incoming: Boolean) {
        require(incoming == (direction == OwedDirection.OWED_TO_ME)) {
            "Settlement direction changed. Review the balance before confirming."
        }
    }

    companion object {
        // UUIDv8 with a SpendWise discriminator. Only these command receipts need an offline
        // reversal marker. Ordinary transaction UUIDs and statement hashes are untouched.
        fun isReceipt(syncId: String) = syncId.length == 36 && syncId.startsWith("5357") && syncId[14] == '8'

        // Bind the random confirmation to the original inputs, even after edits, unlink or
        // reversal have removed the evidence needed to reconstruct those inputs from rows.
        private fun receiptId(
            nonce: UUID, target: SettlementTarget, direction: OwedDirection, amount: Long,
            account: Long?, roundOff: Boolean, day: Long, note: String,
        ): String {
            val destination = when (target) {
                is SettlementTarget.Owed -> "owed:${target.id}"
                is SettlementTarget.Person -> "person:${target.normalizedName}"
            }
            val input = "settlement/1|$nonce|${direction.name}|$amount|$account|$roundOff|$day|" +
                "${destination.length}:$destination$note"
            val digest = ByteBuffer.wrap(MessageDigest.getInstance("SHA-256").digest(input.toByteArray()))
            val high = (digest.long and 0x0000_ffff_ffff_0fffL) or 0x5357_0000_0000_8000L
            val low = (digest.long and 0x3fff_ffff_ffff_ffffL) or Long.MIN_VALUE
            return UUID(high, low).toString()
        }
    }
}

internal class SettlementReversedException : IllegalStateException("This settlement was already reversed")
