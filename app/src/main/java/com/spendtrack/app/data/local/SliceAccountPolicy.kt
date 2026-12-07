package com.spendtrack.app.data.local

/**
 * Centralized rules for Slice savings accounts and Slice Atom savings goal pockets.
 *
 * External UPI credits, bank transfers, and card transactions always land in a main
 * (non-Atom) Slice savings account. Slice Atom pockets can only receive internal
 * transfers from a non-Atom Slice savings account or automated system-generated
 * Slice interest credits.
 */
object SliceAccountPolicy {

    /**
     * Returns true when [account] is a non-card Slice savings or Slice Atom account.
     */
    fun isSliceAccount(account: AccountEntity): Boolean =
        !account.isCreditCard && (
            account.bank.contains("slice", ignoreCase = true) ||
                account.name.contains("slice", ignoreCase = true) ||
                account.isSliceAtom
            )

    /**
     * Returns true when [account] is a main (non-Atom, non-card) Slice savings account.
     */
    fun isMainSliceSavingsAccount(account: AccountEntity): Boolean =
        !account.isCreditCard &&
            !account.isSliceAtom &&
            (account.bank.contains("slice", ignoreCase = true) ||
                account.name.contains("slice", ignoreCase = true))

    /**
     * Picks the primary non-Atom Slice savings account to link as a Slice Atom's parent.
     */
    fun findPrimaryMainSliceAccount(
        accounts: List<AccountEntity>,
        excludeAccountId: Long? = null,
        defaultAccountId: Long? = null,
    ): AccountEntity? {
        val candidates = accounts.filter {
            it.id != excludeAccountId && isMainSliceSavingsAccount(it)
        }
        if (candidates.isEmpty()) return null
        return candidates.sortedWith(
            compareBy<AccountEntity>(
                { if (defaultAccountId != null && it.id == defaultAccountId) 0 else 1 },
                { if (it.name.contains("atom", ignoreCase = true)) 1 else 0 },
                { if (it.maskedNumber.isNotBlank()) 0 else 1 },
                { it.id }
            )
        ).firstOrNull()
    }

    /**
     * Enforces whether [target] is allowed to receive a transaction of [type].
     *
     * A Slice Atom pocket (`isSliceAtom == true`) may only receive:
     * - a [TransactionType.TRANSFER] whose [sourceAccount] is a different, non-Atom Slice savings account, OR
     * - an automated system-generated Slice interest credit ([TransactionType.INCOME] with [isSystemInterest] == true).
     */
    fun canReceiveTransaction(
        target: AccountEntity,
        type: TransactionType,
        sourceAccount: AccountEntity? = null,
        isSystemInterest: Boolean = false,
    ): Boolean {
        if (!target.isSliceAtom) return true
        return when (type) {
            TransactionType.TRANSFER ->
                sourceAccount != null &&
                    sourceAccount.id != target.id &&
                    isMainSliceSavingsAccount(sourceAccount)
            TransactionType.INCOME -> isSystemInterest
            TransactionType.EXPENSE -> false
        }
    }

    fun filterIncomeAccounts(
        accounts: List<AccountEntity>,
        allowExistingInterestAccountId: Long? = null,
    ): List<AccountEntity> = accounts.filter {
        !it.isSliceAtom || (allowExistingInterestAccountId != null && it.id == allowExistingInterestAccountId)
    }

    fun filterExpenseAccounts(
        accounts: List<AccountEntity>,
        allowExistingAccountId: Long? = null,
    ): List<AccountEntity> = accounts.filter {
        !it.isSliceAtom || (allowExistingAccountId != null && it.id == allowExistingAccountId)
    }

    fun filterTransferSourceAccounts(
        accounts: List<AccountEntity>,
    ): List<AccountEntity> = accounts

    fun filterTransferDestinationAccounts(
        accounts: List<AccountEntity>,
        sourceAccount: AccountEntity?,
    ): List<AccountEntity> {
        val allowSliceAtom = sourceAccount != null && isMainSliceSavingsAccount(sourceAccount)
        return accounts.filter { target ->
            (sourceAccount == null || target.id != sourceAccount.id) &&
                (!target.isSliceAtom || allowSliceAtom)
        }
    }
}
