package com.spendtrack.app.ui.ledger

import androidx.compose.runtime.saveable.listSaver
import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.OwedDirection
import com.spendtrack.app.data.repository.SettlementCommand
import com.spendtrack.app.data.repository.SettlementTarget
import com.spendtrack.app.domain.money
import java.util.UUID

internal enum class SettlementSheetTab { RECORD_NEW, LINK_EXISTING }

internal data class BoundAccountSelection(
    val selectedAccount: AccountEntity?,
    val wasSelectedAccountRemoved: Boolean,
)

/**
 * Resolves a selected account strictly by stable [AccountEntity.id] rather than list position.
 * Never falls back to another account if [selectedAccountId] was removed or became ineligible.
 */
internal fun resolveBoundAccount(
    eligibleAccounts: List<AccountEntity>,
    selectedAccountId: Long?,
): BoundAccountSelection {
    if (selectedAccountId == null) {
        return BoundAccountSelection(selectedAccount = null, wasSelectedAccountRemoved = false)
    }
    val match = eligibleAccounts.firstOrNull { it.id == selectedAccountId }
    return BoundAccountSelection(
        selectedAccount = match,
        wasSelectedAccountRemoved = match == null,
    )
}

internal data class SettlementMaterialContext(
    val tab: SettlementSheetTab,
    val isIncoming: Boolean,
    val pendingAmountPaise: Long,
    val accountId: Long?,
    val accountBalancePaise: Long?,
    val accountRemoved: Boolean,
    val selectedTxId: Long?,
    val selectedTxAmountPaise: Long?,
    val selectedTxAccountId: Long?,
    val selectedTxAccountBalancePaise: Long?,
    val targetRemoved: Boolean = false,
)

/**
 * Computes human-readable re-review reasons when external state alters the meaning of an open
 * settlement confirmation sheet while respecting Hide Amounts privacy rules.
 */
internal fun detectSettlementMeaningChanges(
    acknowledged: SettlementMaterialContext,
    current: SettlementMaterialContext,
    amountsHidden: Boolean,
): List<String> = buildList {
    if (current.targetRemoved) {
        add("This settlement target is no longer active. Review before continuing.")
        return@buildList
    }
    if (acknowledged.isIncoming != current.isIncoming) {
        add("Settlement direction reversed.")
    }
    if (acknowledged.pendingAmountPaise != current.pendingAmountPaise) {
        if (amountsHidden) {
            add("Pending settlement balance updated.")
        } else {
            add(
                "Pending balance changed from ${money(acknowledged.pendingAmountPaise)} to ${money(current.pendingAmountPaise)}."
            )
        }
    }
    if (current.tab == SettlementSheetTab.RECORD_NEW) {
        if (current.accountRemoved || (acknowledged.accountId != null && current.accountId == null)) {
            add("Selected account is no longer available. Choose an account to continue.")
        } else if (
            acknowledged.accountId != null &&
            acknowledged.accountId == current.accountId &&
            acknowledged.accountBalancePaise != current.accountBalancePaise
        ) {
            val balText = current.accountBalancePaise?.let { bal ->
                if (amountsHidden) "updated" else "changed to ${money(bal)}"
            } ?: "changed"
            add("Selected account balance $balText.")
        }
    } else if (acknowledged.tab == SettlementSheetTab.LINK_EXISTING && current.tab == SettlementSheetTab.LINK_EXISTING) {
        if (acknowledged.selectedTxId != null && current.selectedTxId == null) {
            add("Selected transaction is no longer available to link.")
        } else if (
            acknowledged.selectedTxId != null &&
            acknowledged.selectedTxId == current.selectedTxId &&
            (
                acknowledged.selectedTxAmountPaise != current.selectedTxAmountPaise ||
                    acknowledged.selectedTxAccountId != current.selectedTxAccountId ||
                    acknowledged.selectedTxAccountBalancePaise != current.selectedTxAccountBalancePaise
                )
        ) {
            add("Selected transaction details or account balance changed.")
        }
    }
}

internal data class SettlementIntentKey(
    val target: SettlementTarget,
    val direction: OwedDirection,
    val amountPaise: Long,
    val accountId: Long,
    val roundOff: Boolean,
)

internal data class SettlementSubmissionFingerprint(
    val target: SettlementTarget,
    val direction: OwedDirection,
    val amountPaise: Long,
    val accountId: Long,
    val accountBalancePaise: Long,
    val pendingAmountPaise: Long,
    val roundOff: Boolean,
) {
    fun intentKey(): SettlementIntentKey = SettlementIntentKey(
        target = target,
        direction = direction,
        amountPaise = amountPaise,
        accountId = accountId,
        roundOff = roundOff,
    )
}

/**
 * Owns one idempotent retry token for a reviewed confirmation intent.
 *
 * Keyed on immutable command payload ([SettlementIntentKey]) rather than volatile account/pending
 * balances so a retry after a lost acknowledgement keeps the original nonce and posting day even
 * after live balances refresh. Never reuses an existing nonce for a changed payload, and refuses
 * silent replacement while a previous attempt has an uncertain outcome.
 */
internal class SettlementRetryTokenCache {
    private var lastIntentKey: SettlementIntentKey? = null
    private var lastCommand: SettlementCommand? = null
    private var uncertain: Boolean = false

    val hasUncertainAttempt: Boolean
        get() = uncertain && lastCommand != null

    val pendingCommand: SettlementCommand?
        get() = lastCommand

    fun matchesPendingIntent(fingerprint: SettlementSubmissionFingerprint): Boolean =
        lastIntentKey == null || lastIntentKey == fingerprint.intentKey()

    fun commandFor(
        fingerprint: SettlementSubmissionFingerprint,
        dateEpochDay: Long = java.time.LocalDate.now().toEpochDay(),
    ): SettlementCommand {
        val intent = fingerprint.intentKey()
        val cached = lastCommand
        if (cached != null && lastIntentKey == intent) {
            return cached
        }
        if (cached != null && uncertain) {
            throw IllegalStateException(
                "A previous settlement confirmation has an unconfirmed result. Retry with the original details or explicitly discard the pending attempt before changing details."
            )
        }
        return SettlementCommand(
            target = fingerprint.target,
            direction = fingerprint.direction,
            amountPaise = fingerprint.amountPaise,
            accountId = fingerprint.accountId,
            roundOff = fingerprint.roundOff,
            dateEpochDay = dateEpochDay,
        ).also { created ->
            lastIntentKey = intent
            lastCommand = created
            uncertain = false
        }
    }

    fun markAttemptDispatched() {
        if (lastCommand != null) {
            uncertain = true
        }
    }

    fun clear() {
        lastIntentKey = null
        lastCommand = null
        uncertain = false
    }

    fun saveState(): List<String> {
        val cmd = lastCommand ?: return emptyList()
        val targetType = when (cmd.target) {
            is SettlementTarget.Owed -> "owed"
            is SettlementTarget.Person -> "person"
        }
        val targetValue = when (val t = cmd.target) {
            is SettlementTarget.Owed -> t.id.toString()
            is SettlementTarget.Person -> t.normalizedName
        }
        return listOf(
            cmd.nonce.toString(),
            targetType,
            targetValue,
            cmd.direction.name,
            cmd.amountPaise.toString(),
            cmd.accountId?.toString().orEmpty(),
            cmd.roundOff.toString(),
            cmd.dateEpochDay.toString(),
            cmd.note,
            cmd.syncId,
            uncertain.toString(),
        )
    }

    companion object {
        fun restoreState(saved: List<String>): SettlementRetryTokenCache {
            val cache = SettlementRetryTokenCache()
            if (saved.size < 11) return cache
            val nonce = runCatching { UUID.fromString(saved[0]) }.getOrNull() ?: return cache
            val target: SettlementTarget = when (saved[1]) {
                "owed" -> saved[2].toLongOrNull()?.let { SettlementTarget.Owed(it) } ?: return cache
                "person" -> SettlementTarget.Person(saved[2])
                else -> return cache
            }
            val direction = OwedDirection.entries.firstOrNull { it.name == saved[3] } ?: return cache
            val amount = saved[4].toLongOrNull() ?: return cache
            val accountId = saved[5].toLongOrNull() ?: return cache
            val roundOff = saved[6].toBooleanStrictOrNull() ?: return cache
            val dateEpochDay = saved[7].toLongOrNull() ?: return cache
            val note = saved[8]
            val syncId = saved[9]
            val uncertain = saved[10].toBooleanStrictOrNull() ?: false
            val command = SettlementCommand(
                target = target,
                direction = direction,
                amountPaise = amount,
                accountId = accountId,
                roundOff = roundOff,
                dateEpochDay = dateEpochDay,
                note = note,
                nonce = nonce,
                syncId = syncId,
            )
            return runCatching {
                command.verify()
                cache.lastCommand = command
                cache.lastIntentKey = SettlementIntentKey(
                    target = target,
                    direction = direction,
                    amountPaise = amount,
                    accountId = accountId,
                    roundOff = roundOff,
                )
                cache.uncertain = uncertain
                cache
            }.getOrDefault(SettlementRetryTokenCache())
        }

        val Saver = listSaver<SettlementRetryTokenCache, String>(
            save = { it.saveState() },
            restore = { restoreState(it) },
        )
    }
}
