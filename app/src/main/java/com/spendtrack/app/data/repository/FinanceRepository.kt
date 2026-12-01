package com.spendtrack.app.data.repository

import androidx.room.withTransaction
import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.FixedDepositEntity
import com.spendtrack.app.data.local.FixedDepositStatus
import com.spendtrack.app.data.local.CompoundingFrequency
import com.spendtrack.app.data.local.RecurringTransactionEntity
import com.spendtrack.app.data.local.RecurringOccurrenceEntity
import com.spendtrack.app.data.local.RecurringTransactionScheduler
import com.spendtrack.app.data.local.SpendTrackDatabase
import com.spendtrack.app.data.local.SettlementAllocationEntity
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.data.local.OwedDirection
import com.spendtrack.app.data.local.OwedEntity
import com.spendtrack.app.data.local.CardPaymentEntity
import com.spendtrack.app.data.local.SharedExpenseHelper
import com.spendtrack.app.data.local.SavingsInterestCalculator
import com.spendtrack.app.data.local.InterestCreditFrequency
import com.spendtrack.app.data.local.InterestCalculationMethod
import com.spendtrack.app.data.local.SavingsInterestPeriod
import com.spendtrack.app.data.local.SavingsInterestPeriods
import com.spendtrack.app.data.local.PersonEntity
import com.spendtrack.app.ui.ledger.EligibleSettlementTransaction
import com.spendtrack.app.ui.ledger.PersonalLedgerCalculator
import com.spendtrack.app.ui.ledger.SettlementTransactionMatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

data class MissingInterestDayPreview(
    val accrualDate: LocalDate,
    val postingDate: LocalDate,
    val eodBalancePaise: Long,
    val effectiveRateBps: Int,
    val amountPaise: Long,
    val description: String,
)

data class DateShiftedInterestItem(
    val transactionId: Long,
    val description: String,
    val accrualDate: LocalDate,
    val currentPostingDate: LocalDate,
    val expectedPostingDate: LocalDate,
)

data class InterestBackfillPreview(
    val account: AccountEntity,
    val missingDays: List<MissingInterestDayPreview>,
    val dateShiftedRows: List<DateShiftedInterestItem>,
    val totalMissingInterestPaise: Long,
    val currentBalancePaise: Long,
    val projectedBalancePaise: Long,
)

data class InterestBackfillResult(
    val postedCount: Int,
    val addedInterestPaise: Long,
    val fixedDateCount: Int,
    val newBalancePaise: Long,
)

/** Local-only accounting gateway. Balance-changing writes run atomically. */
class FinanceRepository(private val database: SpendTrackDatabase) {
    val accounts: Flow<List<AccountEntity>> = database.accounts().observeAll()
    val categories: Flow<List<CategoryEntity>> = database.categories().observeAll()
    val transactions: Flow<List<TransactionEntity>> = database.transactions().observeAll()
    val loans = database.loans().observeAll()
    val owed = database.owed().observeAll()
    val settlementAllocations = database.settlementAllocations().observeAll()
    val budgets = database.budgets().observeAll()
    val fixedDeposits = database.fixedDeposits().observeAll()
    val recurringTransactions: Flow<List<RecurringTransactionEntity>> = database.recurringTransactions().observeAll()
    val people: Flow<List<PersonEntity>> = database.people().observeAll()
    val activePeople: Flow<List<PersonEntity>> = database.people().observeActive()

    private fun normalizePersonName(name: String) = name.trim().replace(Regex("\\s+"), " ").lowercase(Locale.ROOT)

    private suspend fun ensurePerson(name: String) {
        val clean = name.trim().replace(Regex("\\s+"), " ")
        if (clean.isBlank() || clean.equals("you", true) || clean.equals("me", true)) return
        val key = normalizePersonName(clean)
        val existing = database.people().getByNormalizedName(key)
        if (existing == null) database.people().insert(PersonEntity(name = clean, normalizedName = key))
    }

    suspend fun syncPeopleFromHistory() = database.withTransaction {
        database.owed().observeAll().first().forEach { ensurePerson(it.personName) }
        database.transactions().observeAll().first().forEach { transaction ->
            val split = SharedExpenseHelper.deserialize(transaction.splitDetails)
            split?.participants?.forEach { ensurePerson(it) }
            split?.shares?.keys?.forEach { ensurePerson(it) }
            transaction.sharedWith.split(",").forEach { ensurePerson(it) }
        }
        database.recurringTransactions().observeAll().first().filter { it.isShared }
            .flatMap { it.sharedWith.split(",") }.forEach { ensurePerson(it) }
    }

    suspend fun createPerson(name: String): Long = database.withTransaction {
        val clean = name.trim().replace(Regex("\\s+"), " ")
        require(clean.isNotBlank()) { "Person name cannot be blank" }
        val key = normalizePersonName(clean)
        val existing = database.people().getByNormalizedName(key)
        if (existing != null) {
            if (!existing.isActive) database.people().update(existing.copy(isActive = true))
            existing.id
        } else database.people().insert(PersonEntity(name = clean, normalizedName = key))
    }

    suspend fun renamePerson(personId: Long, name: String) = database.withTransaction {
        val person = database.people().getById(personId) ?: error("Person not found")
        val clean = name.trim().replace(Regex("\\s+"), " ")
        require(clean.isNotBlank()) { "Person name cannot be blank" }
        val key = normalizePersonName(clean)
        val duplicate = database.people().getByNormalizedName(key)
        require(duplicate == null || duplicate.id == personId) { "A person with this name already exists" }
        if (clean == person.name) return@withTransaction
        database.transactions().observeAll().first().forEach { tx ->
            val split = SharedExpenseHelper.deserialize(tx.splitDetails)
            val updatedSplit = split?.let {
                it.copy(
                    payer = it.payer.replacePersonName(person.name, clean),
                    participants = it.participants.map { n -> n.replacePersonName(person.name, clean) },
                    shares = it.shares.entries.associate { entry -> entry.key.replacePersonName(person.name, clean) to entry.value }
                )
            }
            val updatedSharedWith = tx.sharedWith.split(",").joinToString(", ") { it.trim().replacePersonName(person.name, clean) }
            if ((updatedSplit != null && updatedSplit != split) || updatedSharedWith != tx.sharedWith) {
                database.transactions().update(tx.copy(
                    splitDetails = if (updatedSplit != null) SharedExpenseHelper.serialize(updatedSplit) else tx.splitDetails,
                    sharedWith = updatedSharedWith
                ))
            }
        }
        database.owed().observeAll().first().filter { normalizePersonName(it.personName) == person.normalizedName }
            .forEach { database.owed().update(it.copy(personName = clean)) }
        database.recurringTransactions().observeAll().first().filter { it.isShared }.forEach { schedule ->
            val names = schedule.sharedWith.split(",").map { it.trim().replacePersonName(person.name, clean) }
            if (names.joinToString(", ") != schedule.sharedWith) database.recurringTransactions().update(schedule.copy(sharedWith = names.joinToString(", ")))
        }
        database.people().update(person.copy(name = clean, normalizedName = key))
    }

    private fun String.replacePersonName(old: String, new: String) =
        if (normalizePersonName(this) == normalizePersonName(old)) new else this

    suspend fun setPersonActive(personId: Long, active: Boolean) = database.people().getById(personId)?.let {
        database.people().update(it.copy(isActive = active))
    }

    suspend fun deletePerson(personId: Long) = database.withTransaction {
        val person = database.people().getById(personId) ?: return@withTransaction
        val owed = database.owed().observeAll().first().any { normalizePersonName(it.personName) == person.normalizedName }
        val shared = database.transactions().observeAll().first().any { tx ->
            val split = SharedExpenseHelper.deserialize(tx.splitDetails)
            listOfNotNull(split?.payer).plus(split?.participants.orEmpty()).plus(split?.shares?.keys.orEmpty())
                .any { normalizePersonName(it) == person.normalizedName } ||
                tx.sharedWith.split(",").any { normalizePersonName(it) == person.normalizedName }
        }
        val recurring = database.recurringTransactions().observeAll().first().any { it.sharedWith.split(",").any { n -> normalizePersonName(n) == person.normalizedName } }
        require(!owed && !shared && !recurring) { "Person has historical records and cannot be deleted" }
        database.people().delete(person)
    }

    suspend fun ensureStarterData() = database.withTransaction {
        if (database.categories().count() > 0) return@withTransaction
        listOf("Food", "Transport", "Shopping", "Bills", "Other").forEach {
            database.categories().insert(CategoryEntity(name = it, isSystemFallback = it == "Other"))
        }
        listOf("Salary", "Freelance Income", "Interest", "Refunds", "Other income").forEach {
            database.categories().insert(CategoryEntity(name = it, isIncomeCategory = true))
        }
        database.accounts().insert(AccountEntity(name = "Cash", bank = "Wallet"))
    }

    private suspend fun validateAndPrepareCategoryForWrite(
        transaction: TransactionEntity,
        previous: TransactionEntity? = null,
    ): TransactionEntity {
        if (transaction.type == TransactionType.TRANSFER || transaction.categoryId <= 0L) {
            return transaction
        }
        val category = database.categories().getById(transaction.categoryId) ?: return transaction
        val expectedIncome = transaction.type == TransactionType.INCOME
        require(category.isIncomeCategory == expectedIncome) {
            "Category '${category.name}' is an ${if (category.isIncomeCategory) "Income" else "Expense"} category and cannot be used for ${transaction.type}"
        }
        if (transaction.type == TransactionType.INCOME) {
            val shouldSyncFromCategory = if (previous == null) {
                transaction.recordAsIncome && !category.recordAsIncome
            } else {
                previous.categoryId != transaction.categoryId && transaction.recordAsIncome == previous.recordAsIncome
            }
            if (shouldSyncFromCategory) {
                return transaction.copy(recordAsIncome = category.recordAsIncome)
            }
        }
        return transaction
    }

    suspend fun addTransaction(transaction: TransactionEntity): Long = database.withTransaction {
        val preparedTx = validateAndPrepareCategoryForWrite(transaction)
        val split = SharedExpenseHelper.deserialize(preparedTx.splitDetails)
        split?.participants?.forEach { ensurePerson(it) }
        split?.shares?.keys?.forEach { ensurePerson(it) }
        preparedTx.sharedWith.split(",").forEach { ensurePerson(it) }
        val account = database.accounts().getById(preparedTx.accountId) ?: error("Choose a valid account")
        if (preparedTx.type == TransactionType.TRANSFER) {
            val destAccount = preparedTx.destinationAccountId?.let { database.accounts().getById(it) }
            val sourceDelta = if (account.isCreditCard) preparedTx.amountPaise else -preparedTx.amountPaise
            val id = database.transactions().insert(preparedTx)
            if (!preparedTx.isExcludedFromCalculations) {
                database.accounts().update(account.copy(balancePaise = account.balancePaise + sourceDelta))
                if (destAccount != null) {
                    val destDelta = if (destAccount.isCreditCard) -preparedTx.amountPaise else preparedTx.amountPaise
                    database.accounts().update(destAccount.copy(balancePaise = destAccount.balancePaise + destDelta))
                }
            }
            recalculateSliceAccountInterestIfNeeded(preparedTx.accountId, preparedTx.dateEpochDay)
            recalculateSliceAccountInterestIfNeeded(preparedTx.destinationAccountId, preparedTx.dateEpochDay)
            id
        } else {
            val delta = when {
                account.isCreditCard && preparedTx.type == TransactionType.EXPENSE -> preparedTx.amountPaise
                account.isCreditCard -> -preparedTx.amountPaise
                preparedTx.type == TransactionType.EXPENSE -> -preparedTx.amountPaise
                else -> preparedTx.amountPaise
            }
            val id = database.transactions().insert(preparedTx)
            if (!preparedTx.isExcludedFromCalculations) {
                database.accounts().update(account.copy(balancePaise = account.balancePaise + delta))
            }
            recordSharedRecovery(preparedTx.copy(id = id))
            if (!(preparedTx.type == TransactionType.INCOME && SavingsInterestCalculator.isAutomatedInterestDescription(preparedTx.description))) {
                recalculateSliceAccountInterestIfNeeded(preparedTx.accountId, preparedTx.dateEpochDay)
            }
            id
        }
    }

    suspend fun deleteTransaction(id: Long) = database.withTransaction {
        val transaction = database.transactions().getById(id) ?: return@withTransaction
        val account = database.accounts().getById(transaction.accountId)
        val isAutomatedInterest = transaction.type == TransactionType.INCOME &&
            SavingsInterestCalculator.isAutomatedInterestDescription(transaction.description)

        // Clean up recurring occurrence FK links unconditionally on delete
        database.recurringOccurrences().deleteByTransactionId(transaction.id)

        // Reverse any settlement FIFO allocations referencing this transaction
        val reversedSettlement = reverseSettlementAllocationsForTransaction(transaction.id)

        // Clean up owed rows originated from this split expense & any allocations referencing them
        val ownedOwedRows = database.owed().getBySourceTransactionId(transaction.id)
        for (ownedOwed in ownedOwedRows) {
            database.settlementAllocations().deleteByOwedId(ownedOwed.id)
        }
        database.owed().deleteForTransaction(transaction.id)

        if (transaction.type == TransactionType.TRANSFER) {
            val destAccount = transaction.destinationAccountId?.let { database.accounts().getById(it) }
            database.transactions().delete(transaction)
            database.cardPayments().deleteByTransactionId(transaction.id)
            if (destAccount?.isCreditCard == true) {
                database.cardPayments().deleteMatching(
                    cardId = destAccount.id,
                    sourceId = transaction.accountId,
                    amountPaise = transaction.amountPaise,
                    dateEpochDay = transaction.dateEpochDay
                )
            }
            if (!transaction.isExcludedFromCalculations) {
                if (account != null) {
                    val sourceDelta = if (account.isCreditCard) transaction.amountPaise else -transaction.amountPaise
                    database.accounts().update(account.copy(balancePaise = account.balancePaise - sourceDelta))
                }
                if (destAccount != null) {
                    val destDelta = if (destAccount.isCreditCard) -transaction.amountPaise else transaction.amountPaise
                    database.accounts().update(destAccount.copy(balancePaise = destAccount.balancePaise - destDelta))
                }
            }
            recalculateSliceAccountInterestIfNeeded(transaction.accountId, transaction.dateEpochDay)
            recalculateSliceAccountInterestIfNeeded(transaction.destinationAccountId, transaction.dateEpochDay)
        } else {
            database.transactions().delete(transaction)
            val revertAccountBalance = !transaction.isExcludedFromCalculations ||
                transaction.isLoanRepayment ||
                transaction.keepInAccountBalance ||
                reversedSettlement.hadAffectedBalanceAllocation ||
                (transaction.originalExpenseId != null && !transaction.isLoanRepayment)
            if (revertAccountBalance && account != null) {
                val delta = when {
                    account.isCreditCard && transaction.type == TransactionType.EXPENSE -> transaction.amountPaise
                    account.isCreditCard -> -transaction.amountPaise
                    transaction.type == TransactionType.EXPENSE -> -transaction.amountPaise
                    else -> transaction.amountPaise
                }
                database.accounts().update(account.copy(balancePaise = account.balancePaise - delta))
            }
            if (transaction.isLoanRepayment) {
                transaction.originalExpenseId?.let { database.loans().getById(it) }?.let { loan ->
                    database.loans().update(
                        loan.copy(
                            currentOutstandingPaise = loan.currentOutstandingPaise + transaction.amountPaise,
                            principalPaidPaise = (loan.principalPaidPaise - transaction.amountPaise).coerceAtLeast(0L)
                        )
                    )
                }
            }
            if (!isAutomatedInterest) {
                recalculateSliceAccountInterestIfNeeded(transaction.accountId, transaction.dateEpochDay)
            }
        }
    }

    suspend fun updateTransaction(transaction: TransactionEntity) = database.withTransaction {
        updateTransactionInternal(transaction)
    }

    suspend fun updateTransactionAndLinkSettlement(
        transaction: TransactionEntity,
        personId: Long,
    ): Long = database.withTransaction {
        val previous = database.transactions().getById(transaction.id)
            ?: throw IllegalArgumentException("Transaction not found")
        val targetExclude = transaction.isExcludedFromCalculations
        // Keep previous exclusion flag during field update so toggling exclusion for linking
        // does not reverse the account balance; linkTransactionToSettlementInternal applies targetExclude.
        updateTransactionInternal(
            transaction.copy(
                isExcludedFromCalculations = previous.isExcludedFromCalculations,
                keepInAccountBalance = previous.keepInAccountBalance
            )
        )
        linkTransactionToSettlementInternal(
            transactionId = transaction.id,
            personId = personId,
            excludeFromCalculations = targetExclude
        )
    }

    private suspend fun updateTransactionInternal(transaction: TransactionEntity) {
        val previous = database.transactions().getById(transaction.id) ?: return
        val existingAllocations = database.settlementAllocations().getByTransactionId(previous.id)
        val legacyLinkedOwed = database.owed().getByLinkedTransactionId(previous.id)
        val linkedPersonName = existingAllocations.firstOrNull()?.personName ?: legacyLinkedOwed?.personName
        val isLinkedSettlement = existingAllocations.isNotEmpty() || legacyLinkedOwed != null
        if (linkedPersonName != null) {
            require(transaction.type == previous.type) {
                "Unlink this transaction from $linkedPersonName's settlement before changing its type"
            }
            require(transaction.amountPaise > 0L) {
                "Linked settlement amount must be positive"
            }
        }
        val validatedTx = validateAndPrepareCategoryForWrite(transaction, previous)
        val wasInBalanceBefore = !previous.isExcludedFromCalculations ||
            previous.isLoanRepayment ||
            previous.keepInAccountBalance ||
            existingAllocations.any { it.affectedAccountBalance }
        val updated = when {
            previous.isLoanRepayment -> {
                require(validatedTx.type == TransactionType.EXPENSE) { "A loan repayment must remain an expense" }
                require(validatedTx.amountPaise > 0L) { "Repayment amount must be positive" }
                val account = database.accounts().getById(validatedTx.accountId) ?: error("Choose a valid account")
                require(!account.isCreditCard) { "Loan repayment cannot be paid from a credit card" }
                val loan = previous.originalExpenseId?.let { database.loans().getById(it) }
                if (loan != null) {
                    require(validatedTx.amountPaise <= loan.currentOutstandingPaise + previous.amountPaise) {
                        "Repayment cannot exceed outstanding principal"
                    }
                }
                validatedTx.copy(
                    isExcludedFromCalculations = true,
                    originalExpenseId = previous.originalExpenseId,
                    isLoanRepayment = true,
                    keepInAccountBalance = false
                )
            }
            isLinkedSettlement -> {
                validatedTx.copy(
                    keepInAccountBalance = false,
                    recordAsIncome = if (validatedTx.type == TransactionType.INCOME) false else validatedTx.recordAsIncome,
                )
            }
            else -> {
                val nextKeepInBalance = if (validatedTx.isExcludedFromCalculations) {
                    previous.keepInAccountBalance
                } else {
                    false
                }
                validatedTx.copy(keepInAccountBalance = nextKeepInBalance)
            }
        }
        val split = SharedExpenseHelper.deserialize(updated.splitDetails)
        split?.participants?.forEach { ensurePerson(it) }
        split?.shares?.keys?.forEach { ensurePerson(it) }
        updated.sharedWith.split(",").forEach { ensurePerson(it) }

        // Collect all balance adjustments by account ID, then apply them at the end.
        val adjustments = mutableMapOf<Long, Long>()
        fun adjust(accountId: Long, delta: Long) { adjustments[accountId] = (adjustments[accountId] ?: 0L) + delta }
        val updatedAffectsBalance = if (isLinkedSettlement) {
            !updated.isExcludedFromCalculations || wasInBalanceBefore
        } else {
            !updated.isExcludedFromCalculations || updated.isLoanRepayment || updated.keepInAccountBalance
        }

        // Helper: balance delta for a non-transfer transaction on a given account.
        fun incExpDelta(account: AccountEntity, value: TransactionEntity): Long = when {
            account.isCreditCard && value.type == TransactionType.EXPENSE -> value.amountPaise
            account.isCreditCard -> -value.amountPaise
            value.type == TransactionType.EXPENSE -> -value.amountPaise
            else -> value.amountPaise
        }

        // 1. Reverse the previous transaction's balance effect.
        if (wasInBalanceBefore) {
            val prevSource = database.accounts().getById(previous.accountId)
            if (prevSource != null) {
                if (previous.type == TransactionType.TRANSFER) {
                    val srcDelta = if (prevSource.isCreditCard) previous.amountPaise else -previous.amountPaise
                    adjust(prevSource.id, -srcDelta)
                } else {
                    adjust(prevSource.id, -incExpDelta(prevSource, previous))
                }
            }
            if (previous.type == TransactionType.TRANSFER && previous.destinationAccountId != null) {
                val prevDest = database.accounts().getById(previous.destinationAccountId)
                if (prevDest != null) {
                    val dstDelta = if (prevDest.isCreditCard) -previous.amountPaise else previous.amountPaise
                    adjust(prevDest.id, -dstDelta)
                }
            }
        }

        // 2. Apply the new transaction's balance effect.
        if (updatedAffectsBalance) {
            val newSource = database.accounts().getById(updated.accountId)
            if (newSource != null) {
                if (updated.type == TransactionType.TRANSFER) {
                    val srcDelta = if (newSource.isCreditCard) updated.amountPaise else -updated.amountPaise
                    adjust(newSource.id, srcDelta)
                } else {
                    adjust(newSource.id, incExpDelta(newSource, updated))
                }
            }
            if (updated.type == TransactionType.TRANSFER && updated.destinationAccountId != null) {
                val newDest = database.accounts().getById(updated.destinationAccountId)
                if (newDest != null) {
                    val dstDelta = if (newDest.isCreditCard) -updated.amountPaise else updated.amountPaise
                    adjust(newDest.id, dstDelta)
                }
            }
        }

        // 3. Apply all adjustments.
        for ((accountId, delta) in adjustments) {
            if (delta != 0L) {
                val acct = database.accounts().getById(accountId) ?: continue
                database.accounts().update(acct.copy(balancePaise = acct.balancePaise + delta))
            }
        }

        if (previous.isLoanRepayment) {
            previous.originalExpenseId?.let { database.loans().getById(it) }?.let { loan ->
                database.loans().update(
                    loan.copy(
                        currentOutstandingPaise = loan.currentOutstandingPaise + previous.amountPaise,
                        principalPaidPaise = (loan.principalPaidPaise - previous.amountPaise).coerceAtLeast(0L)
                    )
                )
            }
        }
        if (updated.isLoanRepayment) {
            updated.originalExpenseId?.let { database.loans().getById(it) }?.let { loan ->
                database.loans().update(
                    loan.copy(
                        currentOutstandingPaise = loan.currentOutstandingPaise - updated.amountPaise,
                        principalPaidPaise = loan.principalPaidPaise + updated.amountPaise
                    )
                )
            }
        }

        database.transactions().update(updated)
        reconcileSharedRecovery(previous.id, updated)
        if (isLinkedSettlement && linkedPersonName != null &&
            (previous.amountPaise != updated.amountPaise || previous.dateEpochDay != updated.dateEpochDay)
        ) {
            reverseSettlementAllocationsForTransaction(previous.id)
            val direction = if (updated.type == TransactionType.INCOME) OwedDirection.OWED_TO_ME else OwedDirection.I_OWE
            val resolvedSourceId = allocateSettlementFifo(
                tx = updated,
                personName = linkedPersonName,
                targetDirection = direction,
                affectedAccountBalance = wasInBalanceBefore,
            )
            if (resolvedSourceId != null && updated.originalExpenseId == null) {
                database.transactions().update(updated.copy(originalExpenseId = resolvedSourceId))
            }
        }

        if (!(updated.type == TransactionType.INCOME && SavingsInterestCalculator.isAutomatedInterestDescription(updated.description))) {
            val earliestEpochDay = minOf(previous.dateEpochDay, updated.dateEpochDay)
            setOfNotNull(
                previous.accountId,
                previous.destinationAccountId,
                updated.accountId,
                updated.destinationAccountId
            ).forEach { affectedId ->
                recalculateSliceAccountInterestIfNeeded(affectedId, earliestEpochDay)
            }
        }
    }

    private suspend fun reconcileSharedRecovery(previousId: Long, updated: TransactionEntity) {
        if (updated.type != TransactionType.EXPENSE || !updated.isShared) {
            val staleAll = database.owed().getBySourceTransactionId(previousId)
            staleAll.forEach { database.settlementAllocations().deleteByOwedId(it.id) }
            database.owed().deleteForTransaction(previousId)
            return
        }
        val targets = buildOwedEntities(updated)
        val existingRemaining = database.owed().getBySourceTransactionId(previousId).toMutableList()
        for (target in targets) {
            val matchIndex = existingRemaining.indexOfFirst {
                it.direction == target.direction &&
                    it.personName.trim().equals(target.personName.trim(), ignoreCase = true)
            }
            if (matchIndex >= 0) {
                val existing = existingRemaining.removeAt(matchIndex)
                val preservedRepaid = existing.repaidAmountPaise.coerceIn(0L, target.originalAmountPaise)
                val remaining = (target.originalAmountPaise - preservedRepaid).coerceAtLeast(0L)
                database.owed().update(
                    existing.copy(
                        personName = target.personName,
                        amountPaise = remaining,
                        originalAmountPaise = target.originalAmountPaise,
                        repaidAmountPaise = preservedRepaid,
                        note = target.note
                    )
                )
            } else {
                database.owed().insert(target)
            }
        }
        for (stale in existingRemaining) {
            database.settlementAllocations().deleteByOwedId(stale.id)
            database.owed().delete(stale)
        }
    }

    private suspend fun recordSharedRecovery(transaction: TransactionEntity) {
        val entries = buildOwedEntities(transaction)
        for (entry in entries) {
            database.owed().insert(entry)
        }
    }

    private fun buildOwedEntities(transaction: TransactionEntity): List<OwedEntity> {
        if (transaction.type != TransactionType.EXPENSE || !transaction.isShared) return emptyList()
        val result = mutableListOf<OwedEntity>()

        // 1. Check if detailed split information exists
        val split = SharedExpenseHelper.deserialize(transaction.splitDetails)
        if (split != null && split.shares.isNotEmpty()) {
            val payer = split.payer
            val isUserPayer = payer.equals("You", ignoreCase = true) || payer.equals("Me", ignoreCase = true)
            if (isUserPayer) {
                // I paid for the group -> participants owe me their shares
                for ((person, share) in split.shares) {
                    if (!person.equals(payer, ignoreCase = true) && !person.equals("You", ignoreCase = true) && !person.equals("Me", ignoreCase = true) && share > 0L) {
                        result.add(
                            OwedEntity(
                                personName = person.trim(),
                                amountPaise = share,
                                originalAmountPaise = share,
                                repaidAmountPaise = 0L,
                                direction = OwedDirection.OWED_TO_ME,
                                note = transaction.description,
                                sourceTransactionId = transaction.id
                            )
                        )
                    }
                }
            } else {
                // Another person paid -> I owe the payer my share
                val myShare = split.shares["You"] ?: split.shares["Me"] ?: (transaction.mySharePaise ?: 0L)
                if (myShare > 0L) {
                    result.add(
                        OwedEntity(
                            personName = payer.trim(),
                            amountPaise = myShare,
                            originalAmountPaise = myShare,
                            repaidAmountPaise = 0L,
                            direction = OwedDirection.I_OWE,
                            note = transaction.description,
                            sourceTransactionId = transaction.id
                        )
                    )
                }
            }
            return result
        }

        // 2. Comma-separated names in sharedWith or single person
        val recoverable = transaction.amountPaise - (transaction.mySharePaise ?: transaction.amountPaise)
        if (recoverable > 0 && transaction.sharedWith.isNotBlank()) {
            val names = transaction.sharedWith.split(",").map { it.trim() }.filter { it.isNotBlank() }
            if (names.size > 1) {
                val base = recoverable / names.size
                var remainder = recoverable % names.size
                for (name in names) {
                    val share = base + if (remainder > 0L) { remainder--; 1L } else 0L
                    result.add(
                        OwedEntity(
                            personName = name,
                            amountPaise = share,
                            originalAmountPaise = share,
                            repaidAmountPaise = 0L,
                            direction = OwedDirection.OWED_TO_ME,
                            note = transaction.description,
                            sourceTransactionId = transaction.id
                        )
                    )
                }
            } else if (names.size == 1) {
                result.add(
                    OwedEntity(
                        personName = names[0],
                        amountPaise = recoverable,
                        originalAmountPaise = recoverable,
                        repaidAmountPaise = 0L,
                        direction = OwedDirection.OWED_TO_ME,
                        note = transaction.description,
                        sourceTransactionId = transaction.id
                    )
                )
            }
        }
        return result
    }

    suspend fun addAccount(
        name: String,
        isCreditCard: Boolean,
        openingPaise: Long,
        maskedNumber: String = "",
        creditLimitPaise: Long? = null,
        statementCycleDay: Int? = null,
        dueDay: Int? = null,
        minimumBalancePaise: Long = 0,
    ) {
        val sanitizedMinBalance = if (isCreditCard) 0L else minimumBalancePaise.coerceAtLeast(0L)
        database.accounts().insert(
            AccountEntity(
                name = name,
                maskedNumber = maskedNumber,
                balancePaise = openingPaise,
                isCreditCard = isCreditCard,
                creditLimitPaise = creditLimitPaise,
                statementCycleDay = statementCycleDay,
                dueDay = dueDay,
                minimumBalancePaise = sanitizedMinBalance
            )
        )
    }

    suspend fun addCategory(name: String, income: Boolean, colorHex: String? = null, iconName: String? = null, recordAsIncome: Boolean = true) {
        database.categories().insert(CategoryEntity(name = name, isIncomeCategory = income, colorHex = colorHex, iconName = iconName, recordAsIncome = recordAsIncome))
    }

    suspend fun updateAccount(account: AccountEntity) = database.withTransaction {
        val sanitizedMinBalance = if (account.isCreditCard) 0L else account.minimumBalancePaise.coerceAtLeast(0L)
        val baselineInterestDay = if (!account.isCreditCard && account.interestRateBps > 0 && account.lastInterestPostingEpochDay == null) {
            LocalDate.now().minusDays(1).toEpochDay()
        } else account.lastInterestPostingEpochDay
        val isSliceAccount = SavingsInterestCalculator.isSliceSfbAccount(account)
        val effectiveFrequency = if (isSliceAccount)
            InterestCreditFrequency.DAILY.name
        else account.interestCreditFrequency
        val effectiveSchedule = when {
            !isSliceAccount -> account.interestRateSchedule
            account.interestRateBps <= 0 -> account.interestRateSchedule
            account.interestRateSchedule.isBlank() &&
                (account.interestRateBps == SavingsInterestCalculator.SLICE_PRE_OCT_2026_RATE_BPS ||
                    account.interestRateBps == SavingsInterestCalculator.SLICE_OCT_2026_RATE_BPS) ->
                SavingsInterestCalculator.defaultSliceRateScheduleSerialized()
            account.interestRateSchedule.isBlank() ->
                SavingsInterestCalculator.upsertRateScheduleEntry(
                    existingSerialized = SavingsInterestCalculator.defaultSliceRateScheduleSerialized(),
                    effectiveDate = LocalDate.now(),
                    annualRateBps = account.interestRateBps
                )
            else -> {
                val previous = database.accounts().getById(account.id)
                if (previous != null && previous.interestRateBps != account.interestRateBps) {
                    SavingsInterestCalculator.upsertRateScheduleEntry(
                        existingSerialized = account.interestRateSchedule,
                        effectiveDate = LocalDate.now(),
                        annualRateBps = account.interestRateBps
                    )
                } else {
                    account.interestRateSchedule
                }
            }
        }
        database.accounts().update(
            account.copy(
                minimumBalancePaise = sanitizedMinBalance,
                interestCalculationMethod = InterestCalculationMethod.DAILY.name,
                interestCreditFrequency = effectiveFrequency,
                lastInterestPostingEpochDay = baselineInterestDay,
                interestRateSchedule = effectiveSchedule,
            )
        )
    }

    suspend fun deleteAccount(account: AccountEntity): Boolean = database.withTransaction {
        if (database.accounts().transactionCount(account.id) > 0 ||
            database.fixedDeposits().activeCountForAccount(account.id) > 0 ||
            database.accounts().recurringCount(account.id) > 0) return@withTransaction false
        database.accounts().delete(account)
        true
    }

    suspend fun updateCategory(category: CategoryEntity) = database.withTransaction {
        database.categories().update(category)
        if (category.isIncomeCategory) {
            database.transactions().updateRecordAsIncomeForCategory(category.id, category.recordAsIncome)
        }
    }

    suspend fun deleteCategory(category: CategoryEntity): Boolean = database.withTransaction {
        if (category.isSystemFallback) return@withTransaction false
        val hasTransactions = database.categories().transactionCount(category.id) > 0
        val hasBudgets = database.categories().budgetCount(category.id) > 0
        val hasRecurring = database.categories().recurringCount(category.id) > 0

        if (hasTransactions || hasBudgets || hasRecurring) {
            database.categories().update(category.copy(isDisabled = true))
            return@withTransaction true
        }
        database.categories().delete(category)
        true
    }

    suspend fun saveBudget(categoryId: Long, monthKey: String, limitPaise: Long) = database.withTransaction {
        val existing = database.budgets().find(categoryId, monthKey)
        if (existing == null) database.budgets().insert(com.spendtrack.app.data.local.BudgetEntity(categoryId = categoryId, monthKey = monthKey, limitPaise = limitPaise))
        else database.budgets().update(existing.copy(limitPaise = limitPaise))
    }

    /** Carries budget limits forward, never spending: every month begins with zero usage. */
    suspend fun ensureBudgetMonth(monthKey: String) = database.withTransaction {
        if (database.budgets().forMonth(monthKey).isNotEmpty()) return@withTransaction
        val previousMonth = database.budgets().latestMonthBefore(monthKey) ?: return@withTransaction
        database.budgets().forMonth(previousMonth).forEach { previous ->
            database.budgets().insert(previous.copy(id = 0, monthKey = monthKey))
        }
    }

    suspend fun deleteBudget(budget: com.spendtrack.app.data.local.BudgetEntity) = database.budgets().delete(budget)

    suspend fun addLoan(loan: com.spendtrack.app.data.local.LoanEntity) = database.loans().insert(loan)
    suspend fun addOwed(owed: com.spendtrack.app.data.local.OwedEntity) = database.withTransaction {
        require(database.people().getByNormalizedName(normalizePersonName(owed.personName))?.isActive == true) {
            "Choose an active person from Shared Expenses"
        }
        database.owed().insert(owed)
    }

    suspend fun updateLoan(loan: com.spendtrack.app.data.local.LoanEntity) = database.loans().update(loan)
    suspend fun deleteLoan(loan: com.spendtrack.app.data.local.LoanEntity) = database.loans().delete(loan)
    suspend fun updateOwed(owed: com.spendtrack.app.data.local.OwedEntity) = database.owed().update(owed)
    suspend fun deleteOwed(owed: com.spendtrack.app.data.local.OwedEntity) = database.withTransaction {
        database.settlementAllocations().deleteByOwedId(owed.id)
        database.owed().delete(owed)
    }

    suspend fun settleOwed(
        owedId: Long,
        amountPaise: Long,
        accountId: Long,
        dateEpochDay: Long = LocalDate.now().toEpochDay(),
        settlementNote: String = ""
    ): Long = database.withTransaction {
        val owed = database.owed().getById(owedId) ?: error("Owed record not found")
        require(!owed.isSettlement && owed.linkedTransactionId == null) {
            "Linked settlement entries cannot be settled directly"
        }
        require(amountPaise > 0) { "Settlement amount must be positive" }
        require(amountPaise <= owed.amountPaise) { "Settlement amount ($amountPaise) cannot exceed outstanding balance (${owed.amountPaise})" }
        val account = database.accounts().getById(accountId) ?: error("Account not found")

        val isIncoming = owed.direction == OwedDirection.OWED_TO_ME
        val transactionType = if (isIncoming) TransactionType.INCOME else TransactionType.EXPENSE

        // Balance delta:
        // When a person repays me: credit account (+ for bank/cash, - for credit card)
        // When I repay someone: debit account (- for bank/cash, + for credit card)
        val delta = when {
            account.isCreditCard && isIncoming -> -amountPaise
            account.isCreditCard -> amountPaise
            isIncoming -> amountPaise
            else -> -amountPaise
        }

        val desc = when {
            settlementNote.isNotBlank() -> settlementNote
            isIncoming -> "Settlement from ${owed.personName}${if (owed.note.isNotBlank()) ": ${owed.note}" else ""}"
            else -> "Settlement to ${owed.personName}${if (owed.note.isNotBlank()) ": ${owed.note}" else ""}"
        }

        // Avoid duplicate transaction entries on retry
        val existingLinked = if (owed.sourceTransactionId != null) {
            database.transactions().getByOriginalExpenseId(owed.sourceTransactionId)
                .firstOrNull { it.dateEpochDay == dateEpochDay && it.amountPaise == amountPaise && it.accountId == accountId && it.description == desc }
        } else null

        val txId = if (existingLinked != null) {
            existingLinked.id
        } else {
            val transaction = TransactionEntity(
                dateEpochDay = dateEpochDay,
                description = desc,
                amountPaise = amountPaise,
                categoryId = 0L,
                accountId = accountId,
                type = transactionType,
                isExcludedFromCalculations = true,
                originalExpenseId = owed.sourceTransactionId
            )
            val newId = database.transactions().insert(transaction)
            database.accounts().update(account.copy(balancePaise = account.balancePaise + delta))
            newId
        }

        val originalAmt = if (owed.originalAmountPaise > 0L) owed.originalAmountPaise else owed.amountPaise
        val newRepaid = owed.repaidAmountPaise + amountPaise
        val remaining = (owed.amountPaise - amountPaise).coerceAtLeast(0L)

        database.owed().update(owed.copy(amountPaise = remaining, originalAmountPaise = originalAmt, repaidAmountPaise = newRepaid))
        recalculateSliceAccountInterestIfNeeded(accountId, dateEpochDay)
        txId
    }

    suspend fun settlePersonNet(
        normalizedPersonName: String,
        amountPaise: Long,
        accountId: Long,
        dateEpochDay: Long = LocalDate.now().toEpochDay(),
        settlementNote: String = ""
    ): Long = database.withTransaction {
        require(amountPaise > 0L) { "Settlement amount must be positive" }
        val account = database.accounts().getById(accountId) ?: error("Account not found")
        val targetKey = normalizedPersonName.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
        val allPersonEntries = database.owed().observeAll().first().filter {
            it.personName.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ") == targetKey
        }
        val openEntries = allPersonEntries.filter {
            !it.isSettlement && it.linkedTransactionId == null && it.amountPaise > 0L
        }
        val netSigned = PersonalLedgerCalculator.consolidateByPerson(allPersonEntries)
            .firstOrNull()?.netSignedPaise ?: 0L
        require(netSigned != 0L) { "Person balance is already settled" }
        val absNet = kotlin.math.abs(netSigned)
        require(amountPaise <= absNet) { "Settlement amount ($amountPaise) cannot exceed net balance ($absNet)" }

        val isIncoming = netSigned > 0L
        val displayName = database.people().getByNormalizedName(targetKey)?.name?.trim()?.takeIf { it.isNotBlank() }
            ?: allPersonEntries.firstOrNull { it.personName.isNotBlank() }?.personName?.trim()
            ?: normalizedPersonName
        val transactionType = if (isIncoming) TransactionType.INCOME else TransactionType.EXPENSE
        val delta = when {
            account.isCreditCard && isIncoming -> -amountPaise
            account.isCreditCard -> amountPaise
            isIncoming -> amountPaise
            else -> -amountPaise
        }
        val desc = when {
            settlementNote.isNotBlank() -> settlementNote
            isIncoming -> "Net Settlement from $displayName"
            else -> "Net Settlement to $displayName"
        }

        val txId = database.transactions().insert(
            TransactionEntity(
                dateEpochDay = dateEpochDay,
                description = desc,
                amountPaise = amountPaise,
                categoryId = 0L,
                accountId = accountId,
                type = transactionType,
                isExcludedFromCalculations = true
            )
        )
        database.accounts().update(account.copy(balancePaise = account.balancePaise + delta))

        // Cancel opposite-direction entries in full and deduct remaining (offset + settled) FIFO from majority side.
        val majorityDirection = if (isIncoming) OwedDirection.OWED_TO_ME else OwedDirection.I_OWE
        val minorityDirection = if (isIncoming) OwedDirection.I_OWE else OwedDirection.OWED_TO_ME
        var offsetTotal = 0L
        for (entry in openEntries) {
            if (entry.direction == minorityDirection) {
                offsetTotal += entry.amountPaise
                val orig = if (entry.originalAmountPaise > 0L) entry.originalAmountPaise else entry.amountPaise
                database.owed().update(
                    entry.copy(
                        amountPaise = 0L,
                        originalAmountPaise = orig,
                        repaidAmountPaise = entry.repaidAmountPaise + entry.amountPaise
                    )
                )
            }
        }
        var remainingReduction = offsetTotal + amountPaise
        for (entry in openEntries.filter { it.direction == majorityDirection }.sortedBy { it.id }) {
            if (remainingReduction <= 0L) break
            val deduct = minOf(entry.amountPaise, remainingReduction)
            val orig = if (entry.originalAmountPaise > 0L) entry.originalAmountPaise else entry.amountPaise
            database.owed().update(
                entry.copy(
                    amountPaise = entry.amountPaise - deduct,
                    originalAmountPaise = orig,
                    repaidAmountPaise = entry.repaidAmountPaise + deduct
                )
            )
            remainingReduction -= deduct
        }
        if (remainingReduction > 0L) {
            database.owed().insert(
                OwedEntity(
                    personName = displayName,
                    amountPaise = remainingReduction,
                    direction = majorityDirection,
                    note = desc,
                    originalAmountPaise = remainingReduction,
                    repaidAmountPaise = remainingReduction,
                    isSettlement = true,
                    dateEpochDay = dateEpochDay
                )
            )
        }

        recalculateSliceAccountInterestIfNeeded(accountId, dateEpochDay)
        txId
    }

    suspend fun squareOffPersonBalances(normalizedPersonName: String): Int = database.withTransaction {
        val targetKey = normalizedPersonName.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ")
        val allPersonEntries = database.owed().observeAll().first().filter {
            it.personName.trim().lowercase(Locale.ROOT).replace(Regex("\\s+"), " ") == targetKey
        }
        val hasLinkedSettlements = allPersonEntries.any { it.isSettlement || it.linkedTransactionId != null } ||
            database.settlementAllocations().getAll().any { normalizePersonName(it.personName) == targetKey }
        require(!hasLinkedSettlements) {
            "Square off is unavailable when linked settlements exist for this person"
        }
        val openEntries = allPersonEntries.filter { it.amountPaise > 0L }
        val owedToMe = openEntries.filter { it.direction == OwedDirection.OWED_TO_ME }.sumOf { it.amountPaise }
        val iOwe = openEntries.filter { it.direction == OwedDirection.I_OWE }.sumOf { it.amountPaise }
        require(owedToMe > 0L && owedToMe == iOwe) {
            "Square off is only available when equal pending amounts are owed to you and by you"
        }

        for (entry in openEntries) {
            val orig = if (entry.originalAmountPaise > 0L) entry.originalAmountPaise else entry.amountPaise
            database.owed().update(
                entry.copy(
                    amountPaise = 0L,
                    originalAmountPaise = orig,
                    repaidAmountPaise = entry.repaidAmountPaise + entry.amountPaise
                )
            )
        }
        openEntries.size
    }

    private data class ReversedSettlementSummary(
        val hadAnyLink: Boolean,
        val hadAffectedBalanceAllocation: Boolean,
        val restoredSourceTransactionIds: Set<Long>,
    )

    private suspend fun reverseSettlementAllocationsForTransaction(transactionId: Long): ReversedSettlementSummary {
        val allocations = database.settlementAllocations().getByTransactionId(transactionId)
        val legacyLinked = database.owed().getByLinkedTransactionId(transactionId)
        if (allocations.isEmpty() && legacyLinked == null) {
            return ReversedSettlementSummary(false, false, emptySet())
        }
        val restoredSources = hashSetOf<Long>()
        var affectedBalance = false
        for (alloc in allocations) {
            if (alloc.affectedAccountBalance) affectedBalance = true
            database.owed().getById(alloc.owedId)?.let { owed ->
                owed.sourceTransactionId?.let { restoredSources += it }
                val nextRepaid = (owed.repaidAmountPaise - alloc.appliedPaise).coerceAtLeast(0L)
                val orig = if (owed.originalAmountPaise > 0L) owed.originalAmountPaise
                else (owed.amountPaise + owed.repaidAmountPaise)
                val nextAmount = (orig - nextRepaid).coerceAtLeast(0L)
                database.owed().update(
                    owed.copy(
                        amountPaise = nextAmount,
                        originalAmountPaise = orig,
                        repaidAmountPaise = nextRepaid
                    )
                )
            }
        }
        if (allocations.isNotEmpty()) {
            database.settlementAllocations().deleteByTransactionId(transactionId)
        }
        if (legacyLinked != null) {
            database.owed().deleteByLinkedTransactionId(transactionId)
        }
        return ReversedSettlementSummary(
            hadAnyLink = true,
            hadAffectedBalanceAllocation = affectedBalance,
            restoredSourceTransactionIds = restoredSources,
        )
    }

    private suspend fun allocateSettlementFifo(
        tx: TransactionEntity,
        personName: String,
        targetDirection: OwedDirection,
        affectedAccountBalance: Boolean,
    ): Long? {
        val personKey = normalizePersonName(personName)
        val personEntries = database.owed().observeAll().first().filter {
            normalizePersonName(it.personName) == personKey && !it.isSettlement && it.linkedTransactionId == null
        }
        val txDatesById = database.transactions().observeAll().first().associate { it.id to it.dateEpochDay }
        val minorityDirection = if (targetDirection == OwedDirection.OWED_TO_ME) OwedDirection.I_OWE else OwedDirection.OWED_TO_ME

        var offsetTotal = 0L
        for (entry in personEntries.filter { it.direction == minorityDirection && it.amountPaise > 0L }.sortedBy { it.id }) {
            val orig = if (entry.originalAmountPaise > 0L) entry.originalAmountPaise else entry.amountPaise
            val applied = entry.amountPaise
            database.owed().update(
                entry.copy(
                    amountPaise = 0L,
                    originalAmountPaise = orig,
                    repaidAmountPaise = entry.repaidAmountPaise + applied
                )
            )
            database.settlementAllocations().insert(
                SettlementAllocationEntity(
                    settlementTransactionId = tx.id,
                    owedId = entry.id,
                    appliedPaise = applied,
                    personName = personName,
                    direction = entry.direction,
                    dateEpochDay = tx.dateEpochDay,
                    affectedAccountBalance = affectedAccountBalance,
                )
            )
            offsetTotal += applied
        }

        var remaining = offsetTotal + tx.amountPaise
        val allocatedSourceIds = mutableListOf<Long>()
        val openMajorityEntries = personEntries
            .filter { it.direction == targetDirection && it.amountPaise > 0L }
            .sortedWith(
                compareBy<OwedEntity> { it.dateEpochDay ?: it.sourceTransactionId?.let { src -> txDatesById[src] } ?: Long.MAX_VALUE }
                    .thenBy { it.id }
            )
        for (entry in openMajorityEntries) {
            if (remaining <= 0L) break
            val deduct = minOf(entry.amountPaise, remaining)
            val orig = if (entry.originalAmountPaise > 0L) entry.originalAmountPaise else entry.amountPaise
            val nextRepaid = entry.repaidAmountPaise + deduct
            val nextAmount = (orig - nextRepaid).coerceAtLeast(0L)
            database.owed().update(
                entry.copy(
                    amountPaise = nextAmount,
                    originalAmountPaise = orig,
                    repaidAmountPaise = nextRepaid
                )
            )
            database.settlementAllocations().insert(
                SettlementAllocationEntity(
                    settlementTransactionId = tx.id,
                    owedId = entry.id,
                    appliedPaise = deduct,
                    personName = personName,
                    direction = targetDirection,
                    dateEpochDay = tx.dateEpochDay,
                    affectedAccountBalance = affectedAccountBalance,
                )
            )
            entry.sourceTransactionId?.let { allocatedSourceIds += it }
            remaining -= deduct
        }

        // Only if payment exceeds all open debts, record the excess in the opposite direction (never duplicate positive debt in same direction)
        if (remaining > 0L) {
            val note = tx.description.trim().ifBlank {
                if (targetDirection == OwedDirection.OWED_TO_ME) "Excess settlement from $personName"
                else "Advance settlement to $personName"
            }
            database.owed().insert(
                OwedEntity(
                    personName = personName,
                    amountPaise = remaining,
                    direction = minorityDirection,
                    note = note,
                    sourceTransactionId = null,
                    originalAmountPaise = remaining,
                    repaidAmountPaise = 0L,
                    linkedTransactionId = tx.id,
                    isSettlement = true,
                    dateEpochDay = tx.dateEpochDay,
                )
            )
        }
        return allocatedSourceIds.distinct().singleOrNull() ?: allocatedSourceIds.firstOrNull()
    }

    suspend fun linkTransactionToSettlement(
        transactionId: Long,
        personId: Long,
        excludeFromCalculations: Boolean = true,
    ): Long = database.withTransaction {
        linkTransactionToSettlementInternal(transactionId, personId, excludeFromCalculations)
    }

    private suspend fun linkTransactionToSettlementInternal(
        transactionId: Long,
        personId: Long,
        excludeFromCalculations: Boolean,
    ): Long {
        val tx = database.transactions().getById(transactionId)
            ?: throw IllegalArgumentException("Transaction not found")
        require(tx.type != TransactionType.TRANSFER) {
            "Transfer transactions cannot be linked to a Personal Ledger settlement"
        }
        require(!tx.isLoanRepayment) {
            "Loan repayment transactions cannot be linked to a Personal Ledger settlement"
        }
        require(tx.amountPaise > 0L) {
            "Transaction amount must be positive"
        }
        val person = database.people().getById(personId)
            ?: throw IllegalArgumentException("Person not found")

        val existingAllocations = database.settlementAllocations().getByTransactionId(transactionId)
        val existingLink = database.owed().getByLinkedTransactionId(transactionId)
        val existingLinkedPerson = existingAllocations.firstOrNull()?.personName ?: existingLink?.personName
        if (existingLinkedPerson != null) {
            if (normalizePersonName(existingLinkedPerson) == person.normalizedName) {
                // Idempotent no-op if already linked to the exact same person (no delete/reinsert or PK churn)
                if (tx.isExcludedFromCalculations != excludeFromCalculations || tx.keepInAccountBalance) {
                    database.transactions().update(
                        tx.copy(
                            isExcludedFromCalculations = excludeFromCalculations,
                            keepInAccountBalance = false,
                            recordAsIncome = if (tx.type == TransactionType.INCOME) false else tx.recordAsIncome,
                        )
                    )
                }
                return existingAllocations.firstOrNull()?.id ?: existingLink?.id ?: tx.id
            }
            throw IllegalArgumentException("Transaction is already linked to $existingLinkedPerson")
        }

        val allOwed = database.owed().observeAll().first()
        val personEntries = allOwed.filter {
            normalizePersonName(it.personName) == person.normalizedName
        }
        val summary = PersonalLedgerCalculator.consolidateByPerson(personEntries).firstOrNull()
        require(summary != null && summary.netDirection != null && summary.netAmountPaise > 0L) {
            "${person.name} has no open balance to settle"
        }
        val requiredTxType = SettlementTransactionMatcher.requiredTransactionTypeForDirection(summary.netDirection)
        require(tx.type == requiredTxType) {
            if (summary.netDirection == OwedDirection.OWED_TO_ME) {
                "Direction mismatch: ${person.name} owes you, so only Income transactions can be linked"
            } else {
                "Direction mismatch: you owe ${person.name}, so only Expense transactions can be linked"
            }
        }

        val wasAlreadyAppliedToBalance =
            !tx.isExcludedFromCalculations || tx.isLoanRepayment || tx.keepInAccountBalance
        val singleSourceExpenseId = allocateSettlementFifo(
            tx = tx,
            personName = person.name,
            targetDirection = summary.netDirection,
            affectedAccountBalance = wasAlreadyAppliedToBalance,
        )

        val updatedRecordAsIncome = if (tx.type == TransactionType.INCOME) false else tx.recordAsIncome
        val resolvedOriginalExpenseId = tx.originalExpenseId ?: singleSourceExpenseId
        if (tx.isExcludedFromCalculations != excludeFromCalculations ||
            tx.keepInAccountBalance ||
            tx.recordAsIncome != updatedRecordAsIncome ||
            tx.originalExpenseId != resolvedOriginalExpenseId
        ) {
            database.transactions().update(
                tx.copy(
                    isExcludedFromCalculations = excludeFromCalculations,
                    keepInAccountBalance = false,
                    recordAsIncome = updatedRecordAsIncome,
                    originalExpenseId = resolvedOriginalExpenseId,
                )
            )
        }
        return database.settlementAllocations().getByTransactionId(tx.id).firstOrNull()?.id
            ?: database.owed().getByLinkedTransactionId(tx.id)?.id
            ?: tx.id
    }

    suspend fun unlinkTransactionFromSettlement(transactionId: Long): Boolean = database.withTransaction {
        val reversed = reverseSettlementAllocationsForTransaction(transactionId)
        if (!reversed.hadAnyLink) return@withTransaction false
        val tx = database.transactions().getById(transactionId)
        if (tx != null && tx.isExcludedFromCalculations && reversed.hadAffectedBalanceAllocation) {
            database.transactions().update(
                tx.copy(
                    keepInAccountBalance = true,
                    originalExpenseId = if (tx.originalExpenseId in reversed.restoredSourceTransactionIds) null else tx.originalExpenseId,
                )
            )
        } else if (tx != null && tx.originalExpenseId in reversed.restoredSourceTransactionIds) {
            database.transactions().update(tx.copy(originalExpenseId = null))
        }
        true
    }

    suspend fun unlinkSettlementFromTransaction(transactionId: Long): Boolean =
        unlinkTransactionFromSettlement(transactionId)

    suspend fun findEligibleTransactionsForSettlement(
        personId: Long,
        today: LocalDate = LocalDate.now(),
    ): List<EligibleSettlementTransaction> {
        val person = database.people().getById(personId) ?: return emptyList()
        val personEntries = database.owed().observeAll().first().filter {
            normalizePersonName(it.personName) == person.normalizedName
        }
        val summary = PersonalLedgerCalculator.consolidateByPerson(personEntries).firstOrNull()
            ?: return emptyList()
        val linkedIds = (database.settlementAllocations().getAllLinkedTransactionIds() +
            database.owed().getAllLinkedTransactionIds()).toSet()
        val cutoffEpoch = today.minusDays(SettlementTransactionMatcher.LOOKBACK_DAYS).toEpochDay()
        val recentTxns = database.transactions().getDateRange(cutoffEpoch, Long.MAX_VALUE)
        return SettlementTransactionMatcher.findEligibleTransactions(
            personSummary = summary,
            transactions = recentTxns,
            linkedTransactionIds = linkedIds,
            today = today,
        )
    }

    suspend fun settleOwed(owed: com.spendtrack.app.data.local.OwedEntity, amountPaise: Long) = database.withTransaction {
        val accounts = database.accounts().observeAll().first()
        val defaultAccount = accounts.firstOrNull { !it.isCreditCard } ?: accounts.firstOrNull()
        if (defaultAccount != null) {
            settleOwed(owed.id, amountPaise, defaultAccount.id)
        } else {
            val remaining = (owed.amountPaise - amountPaise).coerceAtLeast(0)
            if (remaining == 0L) database.owed().delete(owed) else database.owed().update(owed.copy(amountPaise = remaining))
        }
    }

    suspend fun repayLoan(
        loanId: Long,
        accountId: Long,
        amountPaise: Long,
        dateEpochDay: Long = LocalDate.now().toEpochDay(),
        note: String = ""
    ): Long = database.withTransaction {
        val loan = database.loans().getById(loanId) ?: error("Loan not found")
        require(amountPaise > 0) { "Repayment amount must be positive" }
        require(amountPaise <= loan.currentOutstandingPaise) { "Repayment cannot exceed outstanding principal" }
        val account = database.accounts().getById(accountId) ?: error("Choose a valid account")
        require(!account.isCreditCard) { "Loan repayment cannot be paid from a credit card" }

        val newOutstanding = loan.currentOutstandingPaise - amountPaise
        val newPaidPrincipal = loan.principalPaidPaise + amountPaise
        database.loans().update(
            loan.copy(
                currentOutstandingPaise = newOutstanding,
                principalPaidPaise = newPaidPrincipal
            )
        )

        // Deduct payment from selected account
        database.accounts().update(account.copy(balancePaise = account.balancePaise - amountPaise))

        // Record repayment transaction linked to the loan, excluded from reporting
        val desc = "Loan Repayment: ${loan.name}" + if (note.isNotBlank()) " — $note" else ""
        val tx = TransactionEntity(
            dateEpochDay = dateEpochDay,
            description = desc,
            amountPaise = amountPaise,
            categoryId = 0L,
            accountId = accountId,
            type = TransactionType.EXPENSE,
            isExcludedFromCalculations = true,
            originalExpenseId = loanId,
            isLoanRepayment = true
        )
        val txId = database.transactions().insert(tx)
        recalculateSliceAccountInterestIfNeeded(accountId, dateEpochDay)
        txId
    }

    suspend fun postSavingsInterest(
        accountId: Long,
        amountPaise: Long,
        postingDateEpochDay: Long = LocalDate.now().toEpochDay(),
        calculationPeriodStartEpochDay: Long = postingDateEpochDay,
        calculationPeriodEndEpochDay: Long = calculationPeriodStartEpochDay
    ): Long = database.withTransaction {
        val account = database.accounts().getById(accountId) ?: error("Account not found")
        require(!account.isCreditCard) { "Interest cannot be posted to a credit card" }
        require(amountPaise > 0) { "Interest amount must be positive" }

        val isSliceAccount = SavingsInterestCalculator.isSliceSfbAccount(account)
        val frequency = if (isSliceAccount) InterestCreditFrequency.DAILY
            else runCatching { InterestCreditFrequency.valueOf(account.interestCreditFrequency) }
                .getOrDefault(InterestCreditFrequency.QUARTERLY)
        val period = SavingsInterestPeriod(
            LocalDate.ofEpochDay(calculationPeriodStartEpochDay),
            LocalDate.ofEpochDay(calculationPeriodEndEpochDay)
        )
        require(!period.end.isBefore(period.start)) { "Invalid interest calculation period" }
        val desc = if (isSliceAccount && frequency == InterestCreditFrequency.DAILY) {
            SavingsInterestPeriods.sliceDailyDescription(period.end)
        } else {
            SavingsInterestPeriods.description(frequency, period)
        }

        // Prevent duplicate interest posting on retry (matches internal and statement formats)
        val endEpoch = period.end.toEpochDay()
        val existing = database.transactions().getDateRange(endEpoch - 1L, endEpoch + 2L)
            .firstOrNull { tx ->
                SavingsInterestCalculator.isDuplicateInterest(
                    tx = tx,
                    accountId = accountId,
                    date = period.end,
                    frequency = frequency,
                    periodDescription = desc
                )
            }
        if (existing != null) {
            return@withTransaction existing.id
        }

        val existingInterestCategory = database.categories().observeAll().first()
            .firstOrNull { it.isIncomeCategory && it.name.equals("Interest", ignoreCase = true) }
        val catId = existingInterestCategory?.id
            ?: database.categories().insert(CategoryEntity(name = "Interest", isIncomeCategory = true))
        val recordAsIncome = existingInterestCategory?.recordAsIncome ?: true

        // Credit to the savings account
        val updatedCursor = maxOf(account.lastInterestPostingEpochDay ?: Long.MIN_VALUE, calculationPeriodEndEpochDay)
        database.accounts().update(
            account.copy(
                balancePaise = account.balancePaise + amountPaise,
                lastInterestPostingEpochDay = updatedCursor
            )
        )

        // Record transaction
        val tx = TransactionEntity(
            dateEpochDay = postingDateEpochDay,
            description = desc,
            amountPaise = amountPaise,
            categoryId = catId,
            accountId = accountId,
            type = TransactionType.INCOME,
            isExcludedFromCalculations = false,
            recordAsIncome = recordAsIncome
        )
        database.transactions().insert(tx)
    }

    suspend fun previewMissingDailyInterest(
        accountId: Long,
        fromEpochDay: Long? = null,
        today: LocalDate = LocalDate.now(),
    ): InterestBackfillPreview {
        val account = database.accounts().getById(accountId) ?: error("Account not found")
        val allTransactions = database.transactions().observeAll().first()
        val settlementTxIds = database.settlementAllocations().getAllLinkedTransactionIds().toHashSet()
        return buildDailyInterestBackfillPreview(
            account = account,
            allTransactions = allTransactions,
            settlementTxIds = settlementTxIds,
            explicitFromEpochDay = fromEpochDay,
            today = today,
        )
    }

    suspend fun recalculateAndBackfillInterest(
        accountId: Long,
        fromEpochDay: Long? = null,
        fixShiftedDates: Boolean = true,
        today: LocalDate = LocalDate.now(),
    ): InterestBackfillResult = database.withTransaction {
        recalculateAndBackfillInterestInternal(
            accountId = accountId,
            fromEpochDay = fromEpochDay,
            fixShiftedDates = fixShiftedDates,
            today = today,
        )
    }

    private suspend fun recalculateAndBackfillInterestInternal(
        accountId: Long,
        fromEpochDay: Long? = null,
        fixShiftedDates: Boolean = true,
        today: LocalDate = LocalDate.now(),
    ): InterestBackfillResult {
        val account = database.accounts().getById(accountId) ?: error("Account not found")
        require(!account.isCreditCard) { "Interest applies only to savings accounts" }
        val isSliceAccount = SavingsInterestCalculator.isSliceSfbAccount(account)
        val frequency = if (isSliceAccount) InterestCreditFrequency.DAILY
        else runCatching { InterestCreditFrequency.valueOf(account.interestCreditFrequency) }
            .getOrDefault(InterestCreditFrequency.QUARTERLY)

        var fixedDatesCount = 0
        val allTransactions = database.transactions().observeAll().first().toMutableList()
        if (fixShiftedDates && frequency == InterestCreditFrequency.DAILY) {
            for (index in allTransactions.indices) {
                val tx = allTransactions[index]
                if (tx.accountId != accountId || tx.type != TransactionType.INCOME || tx.isStatementVerified) continue
                val isInterestTx = SavingsInterestCalculator.isAutomatedInterestDescription(tx.description) ||
                    tx.description.contains("interest", ignoreCase = true)
                if (!isInterestTx) continue
                val accrualDate = SavingsInterestCalculator.extractAccrualDate(tx, InterestCreditFrequency.DAILY) ?: continue
                val expectedPosting = SavingsInterestCalculator.expectedPostingEpochDay(
                    accrualDate = accrualDate,
                    frequency = InterestCreditFrequency.DAILY,
                    today = today,
                )
                if (tx.dateEpochDay != expectedPosting) {
                    val repaired = tx.copy(dateEpochDay = expectedPosting)
                    database.transactions().update(repaired)
                    allTransactions[index] = repaired
                    fixedDatesCount++
                }
            }
        }

        val normalizedAccount = if (isSliceAccount && account.interestCreditFrequency != InterestCreditFrequency.DAILY.name) {
            account.copy(interestCreditFrequency = InterestCreditFrequency.DAILY.name).also {
                database.accounts().update(it)
            }
        } else {
            account
        }

        val scanStartDate = when {
            fromEpochDay != null -> LocalDate.ofEpochDay(fromEpochDay)
            else -> resolveDefaultBackfillStartDate(normalizedAccount, allTransactions, frequency, today)
        }
        val initialCatId = database.categories().observeAll().first()
            .firstOrNull { it.isIncomeCategory && it.name.equals("Interest", ignoreCase = true) }?.id
        val settlementTxIds = database.settlementAllocations().getAllLinkedTransactionIds().toHashSet()
        val (postedCount, _) = processAccountDueInterest(
            database = database,
            account = normalizedAccount,
            allTransactions = allTransactions,
            initialCategoryId = initialCatId,
            today = today,
            explicitScanStartDate = scanStartDate,
            additionalSettlementTxIds = settlementTxIds,
        )
        val updated = database.accounts().getById(accountId) ?: normalizedAccount
        return InterestBackfillResult(
            postedCount = postedCount,
            addedInterestPaise = (updated.balancePaise - account.balancePaise).coerceAtLeast(0L),
            fixedDateCount = fixedDatesCount,
            newBalancePaise = updated.balancePaise,
        )
    }

    suspend fun auditDataHealth(today: LocalDate = LocalDate.now()): DataHealthReport {
        val accounts = database.accounts().observeAll().first()
        val categories = database.categories().observeAll().first()
        val transactions = database.transactions().observeAll().first()
        val owed = database.owed().observeAll().first()
        val allocations = database.settlementAllocations().getAll()
        val cardPayments = database.cardPayments().observeAll().first()
        val recurringSchedules = database.recurringTransactions().observeAll().first()
        val recurringOccurrences = database.recurringOccurrences().getAll()
        return DataHealthAuditor.analyze(
            accounts = accounts,
            categories = categories,
            transactions = transactions,
            owed = owed,
            settlementAllocations = allocations,
            cardPayments = cardPayments,
            recurringTransactions = recurringSchedules,
            recurringOccurrences = recurringOccurrences,
            today = today,
        )
    }

    suspend fun repairDataHealth(today: LocalDate = LocalDate.now()): DataHealthRepairSummary = database.withTransaction {
        var categoryFixed = 0
        var malformedOwedFixed = 0
        var orphanedOccurrencesRemoved = 0
        var cardPaymentsPaired = 0
        var interestDaysBackfilled = 0
        var interestDatesAligned = 0
        var interestAddedPaise = 0L

        val initialReport = auditDataHealth(today)

        // 1. Repair category direction mismatches (e.g. 'Return' EXPENSE -> INCOME for INCOME rows)
        val settlementTxIds = database.settlementAllocations().getAllLinkedTransactionIds().toHashSet()
        for (mismatch in initialReport.categoryMismatches) {
            val targetCat = mismatch.suggestedCategory ?: continue
            val tx = mismatch.transaction
            val isLinkedPeerSettlement = tx.id in settlementTxIds ||
                database.owed().getByLinkedTransactionId(tx.id) != null ||
                (tx.originalExpenseId != null && !tx.isLoanRepayment && tx.isExcludedFromCalculations)
            val nextRecordAsIncome = when {
                tx.type != TransactionType.INCOME -> tx.recordAsIncome
                isLinkedPeerSettlement -> false
                else -> targetCat.recordAsIncome
            }
            database.transactions().update(
                tx.copy(
                    categoryId = targetCat.id,
                    recordAsIncome = nextRecordAsIncome,
                )
            )
            categoryFixed++
        }

        // 2. Repair malformed owed & legacy duplicate isSettlement rows -> FIFO allocations
        val currentOwed = database.owed().observeAll().first()
        val currentTxMap = database.transactions().observeAll().first().associateBy { it.id }
        val currentAllocTxIds = database.settlementAllocations().getAllLinkedTransactionIds().toHashSet()
        val openKeysAndDirections = currentOwed
            .filter { !it.isSettlement && it.linkedTransactionId == null && it.amountPaise > 0L }
            .map { normalizePersonName(it.personName) to it.direction }
            .toHashSet()

        for (entry in currentOwed) {
            val linkedTxId = entry.linkedTransactionId
            val key = normalizePersonName(entry.personName)
            val isSameDirDuplicate = entry.isSettlement && entry.amountPaise > 0L && (key to entry.direction) in openKeysAndDirections
            val isUnallocatedLinked = linkedTxId != null && linkedTxId !in currentAllocTxIds && (key to entry.direction) in openKeysAndDirections
            if (isSameDirDuplicate || isUnallocatedLinked) {
                database.owed().delete(entry)
                val tx = linkedTxId?.let { currentTxMap[it] }
                if (tx != null) {
                    ensurePerson(entry.personName)
                    val person = database.people().getByNormalizedName(key)
                    if (person != null) {
                        val refreshedTx = database.transactions().getById(tx.id) ?: tx
                        if (refreshedTx.isExcludedFromCalculations && !refreshedTx.keepInAccountBalance) {
                            database.transactions().update(refreshedTx.copy(keepInAccountBalance = true))
                        }
                        linkTransactionToSettlementInternal(tx.id, person.id, excludeFromCalculations = true)
                    }
                }
                malformedOwedFixed++
            } else if (linkedTxId != null && linkedTxId !in currentTxMap) {
                database.owed().delete(entry)
                malformedOwedFixed++
            } else {
                var repairedEntry = entry
                var changed = false
                if (repairedEntry.sourceTransactionId != null && repairedEntry.sourceTransactionId !in currentTxMap) {
                    repairedEntry = repairedEntry.copy(sourceTransactionId = null)
                    changed = true
                }
                if (repairedEntry.amountPaise < 0L || repairedEntry.repaidAmountPaise < 0L) {
                    repairedEntry = repairedEntry.copy(
                        amountPaise = repairedEntry.amountPaise.coerceAtLeast(0L),
                        repaidAmountPaise = repairedEntry.repaidAmountPaise.coerceAtLeast(0L),
                    )
                    changed = true
                }
                val orig = repairedEntry.originalAmountPaise
                if (orig > 0L && repairedEntry.amountPaise + repairedEntry.repaidAmountPaise != orig) {
                    val fixedRemaining = (orig - repairedEntry.repaidAmountPaise).coerceAtLeast(0L)
                    repairedEntry = repairedEntry.copy(amountPaise = fixedRemaining)
                    changed = true
                }
                if (changed) {
                    database.owed().update(repairedEntry)
                    malformedOwedFixed++
                }
            }
        }

        // 3. Remove orphaned recurringOccurrences pointing to deleted transactions or schedules
        val txIdsAfter = database.transactions().observeAll().first().mapTo(HashSet()) { it.id }
        val scheduleIds = database.recurringTransactions().observeAll().first().mapTo(HashSet()) { it.id }
        for (occ in database.recurringOccurrences().getAll()) {
            if (occ.transactionId !in txIdsAfter) {
                database.recurringOccurrences().deleteByTransactionId(occ.transactionId)
                orphanedOccurrencesRemoved++
            } else if (occ.scheduleId !in scheduleIds) {
                database.recurringOccurrences().deleteForSchedule(occ.scheduleId)
                orphanedOccurrencesRemoved++
            }
        }

        // 4. Pair cardPayments cleanly: first populate FKs for existing matching transfers, then backfill missing TRANSFER txs
        val accountMap = database.accounts().observeAll().first().associateBy { it.id }
        val transferTxs = database.transactions().observeAll().first().filter { it.type == TransactionType.TRANSFER }
        val transferIdSet = transferTxs.mapTo(HashSet()) { it.id }
        for (cp in database.cardPayments().observeAll().first()) {
            if (cp.transactionId != null && cp.transactionId in transferIdSet) continue
            val existingTransfer = DataHealthAuditor.findMatchingTransferForCardPayment(cp, transferTxs)
            if (existingTransfer != null) {
                database.cardPayments().update(cp.copy(transactionId = existingTransfer.id))
            } else {
                val cardName = accountMap[cp.cardAccountId]?.name ?: "Credit Card"
                val newTransferId = database.transactions().insert(
                    TransactionEntity(
                        dateEpochDay = cp.dateEpochDay,
                        description = "Bill Payment: $cardName",
                        amountPaise = cp.amountPaise,
                        categoryId = 0L,
                        accountId = cp.sourceAccountId,
                        destinationAccountId = cp.cardAccountId,
                        type = TransactionType.TRANSFER,
                        isExcludedFromCalculations = false,
                    )
                )
                database.cardPayments().update(cp.copy(transactionId = newTransferId))
                cardPaymentsPaired++
            }
        }

        // 5. Heal daily interest gaps & align shifted posting dates
        for (issue in initialReport.interestIssues) {
            val res = recalculateAndBackfillInterestInternal(
                accountId = issue.account.id,
                fixShiftedDates = true,
                today = today,
            )
            interestDaysBackfilled += res.postedCount
            interestDatesAligned += res.fixedDateCount
            interestAddedPaise += res.addedInterestPaise
        }

        DataHealthRepairSummary(
            categoryMismatchesFixed = categoryFixed,
            malformedOwedFixed = malformedOwedFixed,
            orphanedOccurrencesRemoved = orphanedOccurrencesRemoved,
            cardPaymentsPaired = cardPaymentsPaired,
            interestDaysBackfilled = interestDaysBackfilled,
            interestDatesAligned = interestDatesAligned,
            interestAddedPaise = interestAddedPaise,
        )
    }

    suspend fun processDueSavingsInterest(today: LocalDate = LocalDate.now()): Int = database.withTransaction {
        val allTransactions = database.transactions().observeAll().first().toMutableList()
        var categoryId = database.categories().observeAll().first()
            .firstOrNull { it.isIncomeCategory && it.name.equals("Interest", ignoreCase = true) }?.id
        var postedCount = 0
        val settlementTxIds = database.settlementAllocations().getAllLinkedTransactionIds().toHashSet()

        database.accounts().observeAll().first().forEach { account ->
            val (addedCount, resolvedCatId) = processAccountDueInterest(
                database = database,
                account = account,
                allTransactions = allTransactions,
                initialCategoryId = categoryId,
                today = today,
                additionalSettlementTxIds = settlementTxIds,
            )
            postedCount += addedCount
            if (resolvedCatId != null) categoryId = resolvedCatId
        }
        postedCount
    }

    suspend fun recalculateSliceInterestFrom(
        accountId: Long,
        fromEpochDay: Long,
        today: LocalDate = LocalDate.now()
    ): Int = database.withTransaction {
        recalculateSliceAccountInterestIfNeeded(accountId, fromEpochDay, today)
    }

    internal suspend fun recalculateSliceAccountInterestIfNeeded(
        accountId: Long?,
        fromEpochDay: Long,
        today: LocalDate = LocalDate.now()
    ): Int = recalculateSliceAccountInterest(database, accountId, fromEpochDay, today)

    private suspend fun processAccountDueInterest(
        account: AccountEntity,
        allTransactions: MutableList<TransactionEntity>,
        initialCategoryId: Long?,
        today: LocalDate
    ): Pair<Int, Long?> = processAccountDueInterest(database, account, allTransactions, initialCategoryId, today)

    suspend fun payCard(cardId: Long, sourceId: Long, amountPaise: Long, dateEpochDay: Long) = database.withTransaction {
        val card = database.accounts().getById(cardId) ?: error("Card not found")
        val source = database.accounts().getById(sourceId) ?: error("Payment account not found")
        require(card.isCreditCard && !source.isCreditCard && amountPaise > 0 && amountPaise <= card.balancePaise) { "Invalid payment" }
        database.accounts().update(card.copy(balancePaise = card.balancePaise - amountPaise))
        database.accounts().update(source.copy(balancePaise = source.balancePaise - amountPaise))
        val tx = TransactionEntity(
            dateEpochDay = dateEpochDay,
            description = "Bill Payment: ${card.name}",
            amountPaise = amountPaise,
            categoryId = 0L,
            accountId = sourceId,
            destinationAccountId = cardId,
            type = TransactionType.TRANSFER,
            isExcludedFromCalculations = false
        )
        val txId = database.transactions().insert(tx)
        database.cardPayments().insert(
            CardPaymentEntity(
                cardAccountId = cardId,
                sourceAccountId = sourceId,
                amountPaise = amountPaise,
                dateEpochDay = dateEpochDay,
                transactionId = txId
            )
        )
        recalculateSliceAccountInterestIfNeeded(sourceId, dateEpochDay)
    }

    suspend fun addFixedDeposit(
        name: String,
        linkedAccountId: Long,
        principalPaise: Long,
        interestRateBps: Int,
        startDateEpochDay: Long,
        maturityDateEpochDay: Long,
        maturityAmountPaise: Long,
        description: String = "",
        compoundingFrequency: CompoundingFrequency = CompoundingFrequency.QUARTERLY,
        isExisting: Boolean = false
    ): Long = database.withTransaction {
        require(name.isNotBlank()) { "Name cannot be blank" }
        require(principalPaise > 0) { "Principal must be positive" }
        require(interestRateBps >= 0) { "Interest rate cannot be negative" }
        require(maturityDateEpochDay > startDateEpochDay) { "Maturity date must be after start date" }
        require(maturityAmountPaise >= principalPaise) { "Maturity amount must be at least principal" }
        val account = database.accounts().getById(linkedAccountId) ?: error("Account not found")
        require(!account.isCreditCard) { "Fixed deposits cannot be linked to credit cards" }
        if (!isExisting) {
            require(account.balancePaise >= principalPaise) { "Insufficient account balance" }
            database.accounts().update(account.copy(balancePaise = account.balancePaise - principalPaise))
        }

        database.fixedDeposits().insert(
            FixedDepositEntity(
                name = name.trim(),
                linkedAccountId = linkedAccountId,
                principalPaise = principalPaise,
                interestRateBps = interestRateBps,
                startDateEpochDay = startDateEpochDay,
                maturityDateEpochDay = maturityDateEpochDay,
                maturityAmountPaise = maturityAmountPaise,
                description = description.trim(),
                status = FixedDepositStatus.ACTIVE,
                compoundingFrequency = compoundingFrequency,
                isExisting = isExisting
            )
        )
    }

    suspend fun updateFixedDeposit(fd: FixedDepositEntity) = database.withTransaction {
        val previous = database.fixedDeposits().getById(fd.id) ?: error("Deposit not found")
        if (previous.status == FixedDepositStatus.MATURED) {
            database.fixedDeposits().update(
                previous.copy(
                    name = fd.name.trim(),
                    description = fd.description.trim()
                )
            )
            return@withTransaction
        }

        require(fd.name.isNotBlank()) { "Name cannot be blank" }
        require(fd.principalPaise > 0) { "Principal must be positive" }
        require(fd.interestRateBps >= 0) { "Interest rate cannot be negative" }
        require(fd.maturityDateEpochDay > fd.startDateEpochDay) { "Maturity date must be after start date" }
        require(fd.maturityAmountPaise >= fd.principalPaise) { "Maturity amount must be at least principal" }

        if (!previous.isExisting && !fd.isExisting) {
            if (previous.linkedAccountId == fd.linkedAccountId) {
                val account = database.accounts().getById(fd.linkedAccountId) ?: error("Account not found")
                require(!account.isCreditCard) { "Fixed deposits cannot be linked to credit cards" }
                val diff = fd.principalPaise - previous.principalPaise
                if (diff > 0) {
                    require(account.balancePaise >= diff) { "Insufficient account balance" }
                }
                database.accounts().update(account.copy(balancePaise = account.balancePaise - diff))
            } else {
                val oldAccount = database.accounts().getById(previous.linkedAccountId) ?: error("Previous account not found")
                val newAccount = database.accounts().getById(fd.linkedAccountId) ?: error("New account not found")
                require(!newAccount.isCreditCard) { "Fixed deposits cannot be linked to credit cards" }
                require(newAccount.balancePaise >= fd.principalPaise) { "Insufficient account balance in new account" }
                database.accounts().update(oldAccount.copy(balancePaise = oldAccount.balancePaise + previous.principalPaise))
                database.accounts().update(newAccount.copy(balancePaise = newAccount.balancePaise - fd.principalPaise))
            }
        }
        database.fixedDeposits().update(
            fd.copy(
                name = fd.name.trim(),
                description = fd.description.trim()
            )
        )
    }

    suspend fun deleteFixedDeposit(fd: FixedDepositEntity) = database.withTransaction {
        val current = database.fixedDeposits().getById(fd.id) ?: return@withTransaction
        if (current.status == FixedDepositStatus.ACTIVE && !current.isExisting) {
            val account = database.accounts().getById(current.linkedAccountId)
            if (account != null) {
                database.accounts().update(account.copy(balancePaise = account.balancePaise + current.principalPaise))
            }
        }
        database.fixedDeposits().delete(current)
    }

    suspend fun matureFixedDeposit(fdId: Long, maturityEpochDay: Long = LocalDate.now().toEpochDay()): Boolean = database.withTransaction {
        val fd = database.fixedDeposits().getById(fdId) ?: return@withTransaction false
        if (fd.status != FixedDepositStatus.ACTIVE) return@withTransaction false
        val account = database.accounts().getById(fd.linkedAccountId) ?: error("Linked account not found")

        val interestPaise = (fd.maturityAmountPaise - fd.principalPaise).coerceAtLeast(0L)
        if (interestPaise > 0L) {
            val category = (database.categories().getByName("FD Interest")
                ?: database.categories().getByName("Interest"))
                ?: run {
                    val newCat = CategoryEntity(name = "FD Interest", isIncomeCategory = true)
                    val catId = database.categories().insert(newCat)
                    newCat.copy(id = catId)
                }
            database.transactions().insert(
                TransactionEntity(
                    dateEpochDay = maturityEpochDay,
                    description = "FD Maturity Interest - ${fd.name}",
                    amountPaise = interestPaise,
                    categoryId = category.id,
                    accountId = account.id,
                    type = TransactionType.INCOME,
                    recordAsIncome = category.recordAsIncome
                )
            )
        }

        database.accounts().update(account.copy(balancePaise = account.balancePaise + fd.maturityAmountPaise))
        database.fixedDeposits().update(fd.copy(status = FixedDepositStatus.MATURED))
        recalculateSliceAccountInterestIfNeeded(account.id, maturityEpochDay)
        true
    }

    suspend fun matureDueDeposits(todayEpochDay: Long = LocalDate.now().toEpochDay()): Int = database.withTransaction {
        val dueList = database.fixedDeposits().getDueActiveDeposits(todayEpochDay)
        var count = 0
        for (due in dueList) {
            if (matureFixedDeposit(due.id, due.maturityDateEpochDay)) {
                count++
            }
        }
        count
    }

    suspend fun addRecurringTransaction(schedule: RecurringTransactionEntity, todayEpochDay: Long = LocalDate.now().toEpochDay()): Long = database.withTransaction {
        val id = database.recurringTransactions().insert(schedule)
        val saved = schedule.copy(id = id)
        if (saved.isEnabled && saved.nextOccurrenceEpochDay <= todayEpochDay) {
            processDueRecurringSchedule(saved, todayEpochDay)
        }
        id
    }

    suspend fun updateRecurringTransaction(schedule: RecurringTransactionEntity) = database.recurringTransactions().update(schedule)

    suspend fun deleteRecurringTransaction(schedule: RecurringTransactionEntity) = database.withTransaction {
        // Deleting schedule does NOT delete historical transactions that were already generated
        database.recurringOccurrences().deleteForSchedule(schedule.id)
        database.recurringTransactions().delete(schedule)
    }

    suspend fun toggleRecurringTransaction(id: Long, isEnabled: Boolean) = database.withTransaction {
        val schedule = database.recurringTransactions().getById(id) ?: return@withTransaction
        database.recurringTransactions().update(schedule.copy(isEnabled = isEnabled))
    }

    suspend fun processDueRecurringTransactions(todayEpochDay: Long = LocalDate.now().toEpochDay()): Int = database.withTransaction {
        val dueSchedules = database.recurringTransactions().getDueSchedules(todayEpochDay)
        var count = 0
        for (schedule in dueSchedules) {
            count += processDueRecurringSchedule(schedule, todayEpochDay)
        }
        count
    }

    private suspend fun processDueRecurringSchedule(schedule: RecurringTransactionEntity, todayEpochDay: Long): Int {
        var generatedCount = 0
        var currentNext = schedule.nextOccurrenceEpochDay
        val startDate = LocalDate.ofEpochDay(schedule.startDateEpochDay)
        var updatedSchedule = schedule

        while (currentNext <= todayEpochDay && (schedule.endDateEpochDay == null || currentNext <= schedule.endDateEpochDay)) {
            val alreadyGenerated = database.recurringOccurrences().hasOccurrence(schedule.id, currentNext)
            if (!alreadyGenerated) {
                val category = database.categories().getById(schedule.categoryId)
                val transaction = TransactionEntity(
                    dateEpochDay = currentNext,
                    description = schedule.description,
                    amountPaise = schedule.amountPaise,
                    categoryId = schedule.categoryId,
                    accountId = schedule.accountId,
                    type = schedule.type,
                    isShared = schedule.isShared,
                    mySharePaise = schedule.mySharePaise,
                    sharedWith = schedule.sharedWith,
                    destinationAccountId = schedule.destinationAccountId,
                    recordAsIncome = category?.recordAsIncome ?: true,
                )
                val txId = addTransaction(transaction)
                database.recurringOccurrences().insert(
                    RecurringOccurrenceEntity(
                        scheduleId = schedule.id,
                        occurrenceEpochDay = currentNext,
                        transactionId = txId
                    )
                )
                generatedCount++
            }

            val nextDate = RecurringTransactionScheduler.calculateNextOccurrence(
                startDate = startDate,
                currentOccurrence = LocalDate.ofEpochDay(currentNext),
                frequency = schedule.frequency
            ).toEpochDay()

            currentNext = nextDate
            updatedSchedule = updatedSchedule.copy(nextOccurrenceEpochDay = currentNext)
        }

        if (schedule.endDateEpochDay != null && currentNext > schedule.endDateEpochDay) {
            updatedSchedule = updatedSchedule.copy(isEnabled = false, nextOccurrenceEpochDay = currentNext)
        }

        database.recurringTransactions().update(updatedSchedule)
        return generatedCount
    }

    companion object {
        private fun buildDailyInterestAccountTransactions(
            account: AccountEntity,
            allTransactions: List<TransactionEntity>,
            isSliceAccount: Boolean,
            settlementTxIds: Set<Long>,
        ): List<TransactionEntity> = allTransactions.asSequence()
            .filter { tx ->
                val touchesAccount = tx.accountId == account.id || tx.destinationAccountId == account.id
                if (!touchesAccount) return@filter false
                if (isSliceAccount) {
                    true
                } else {
                    !tx.isExcludedFromCalculations ||
                        tx.isLoanRepayment ||
                        tx.keepInAccountBalance ||
                        tx.originalExpenseId != null ||
                        tx.id in settlementTxIds ||
                        tx.description.startsWith("Settlement", ignoreCase = true) ||
                        tx.description.startsWith("Net Settlement", ignoreCase = true)
                }
            }
            .map { transaction ->
                if (transaction.type == TransactionType.TRANSFER && transaction.accountId != account.id) {
                    transaction.copy(type = TransactionType.INCOME, destinationAccountId = null)
                } else transaction
            }
            .toList()

        internal fun resolveDefaultBackfillStartDate(
            account: AccountEntity,
            allTransactions: List<TransactionEntity>,
            frequency: InterestCreditFrequency,
            today: LocalDate,
        ): LocalDate? {
            val through = SavingsInterestPeriods.lastCompletedThrough(today, frequency)
            val earliestInterest = allTransactions.asSequence()
                .filter { tx ->
                    tx.accountId == account.id &&
                        tx.type == TransactionType.INCOME &&
                        (SavingsInterestCalculator.isAutomatedInterestDescription(tx.description) ||
                            tx.description.contains("interest", ignoreCase = true))
                }
                .mapNotNull { SavingsInterestCalculator.extractAccrualDate(it, frequency)?.toEpochDay() }
                .minOrNull()
            val earliestTx = allTransactions.asSequence()
                .filter { it.accountId == account.id || it.destinationAccountId == account.id }
                .minOfOrNull { it.dateEpochDay }
            val startEpoch = listOfNotNull(earliestInterest, earliestTx).minOrNull()
                ?: account.lastInterestPostingEpochDay?.let { it + 1L }
                ?: return null
            return LocalDate.ofEpochDay(startEpoch).takeIf { !it.isAfter(through) }
        }

        internal fun buildDailyInterestBackfillPreview(
            account: AccountEntity,
            allTransactions: List<TransactionEntity>,
            settlementTxIds: Set<Long> = emptySet(),
            explicitFromEpochDay: Long? = null,
            today: LocalDate = LocalDate.now(),
        ): InterestBackfillPreview {
            if (account.isCreditCard ||
                (account.interestRateBps <= 0 && SavingsInterestCalculator.parseRateSchedule(account.interestRateSchedule).isEmpty())
            ) {
                return InterestBackfillPreview(account, emptyList(), emptyList(), 0L, account.balancePaise, account.balancePaise)
            }
            val isSliceAccount = SavingsInterestCalculator.isSliceSfbAccount(account)
            val frequency = if (isSliceAccount) InterestCreditFrequency.DAILY
            else runCatching { InterestCreditFrequency.valueOf(account.interestCreditFrequency) }
                .getOrDefault(InterestCreditFrequency.QUARTERLY)
            if (frequency != InterestCreditFrequency.DAILY) {
                return InterestBackfillPreview(account, emptyList(), emptyList(), 0L, account.balancePaise, account.balancePaise)
            }

            val through = SavingsInterestPeriods.lastCompletedThrough(today, frequency)
            val existingByAccrual = mutableMapOf<Long, TransactionEntity>()
            val shifted = mutableListOf<DateShiftedInterestItem>()
            for (tx in allTransactions) {
                if (tx.accountId != account.id || tx.type != TransactionType.INCOME) continue
                val isInterest = SavingsInterestCalculator.isAutomatedInterestDescription(tx.description) ||
                    tx.description.contains("interest", ignoreCase = true)
                if (!isInterest) continue
                val accDate = SavingsInterestCalculator.extractAccrualDate(tx, frequency) ?: continue
                existingByAccrual.putIfAbsent(accDate.toEpochDay(), tx)
                val expectedPost = SavingsInterestCalculator.expectedPostingEpochDay(accDate, frequency, today)
                if (tx.dateEpochDay != expectedPost && !tx.isStatementVerified) {
                    shifted += DateShiftedInterestItem(
                        transactionId = tx.id,
                        description = tx.description,
                        accrualDate = accDate,
                        currentPostingDate = LocalDate.ofEpochDay(tx.dateEpochDay),
                        expectedPostingDate = LocalDate.ofEpochDay(expectedPost),
                    )
                }
            }

            val startDate = explicitFromEpochDay?.let { LocalDate.ofEpochDay(it) }
                ?: resolveDefaultBackfillStartDate(account, allTransactions, frequency, today)
                ?: return InterestBackfillPreview(account, emptyList(), shifted, 0L, account.balancePaise, account.balancePaise)
            if (startDate.isAfter(through)) {
                return InterestBackfillPreview(account, emptyList(), shifted, 0L, account.balancePaise, account.balancePaise)
            }

            val simulatedTransactions = allTransactions.map { tx ->
                val fix = shifted.firstOrNull { it.transactionId == tx.id }
                if (fix != null) tx.copy(dateEpochDay = fix.expectedPostingDate.toEpochDay()) else tx
            }
            val accountTransactions = buildDailyInterestAccountTransactions(account, simulatedTransactions, isSliceAccount, settlementTxIds)
            val dailyBalances = SavingsInterestCalculator.reconstructDailyBalances(
                currentBalancePaise = account.balancePaise,
                todayEpochDay = today.toEpochDay(),
                accountTransactions = accountTransactions,
                startEpochDay = startDate.toEpochDay(),
                endEpochDay = through.toEpochDay(),
            ).toMutableMap()

            val missingDays = mutableListOf<MissingInterestDayPreview>()
            var runningAdded = 0L
            var subPaisaRemainder = 0.0
            var cursor = startDate
            while (!cursor.isAfter(through)) {
                val epoch = cursor.toEpochDay()
                val dayBal = dailyBalances[epoch] ?: (account.balancePaise + runningAdded)
                val rateBps = SavingsInterestCalculator.effectiveRateBpsForDate(account, cursor)
                val existingTx = existingByAccrual[epoch]
                if (existingTx == null) {
                    val interestPaise = if (isSliceAccount) {
                        SavingsInterestCalculator.calculateNominalDailyInterestPaise(dayBal, rateBps, cursor)
                    } else {
                        val (payout, rem) = SavingsInterestCalculator.calculateDailyInterestPaise(
                            balancePaise = dayBal,
                            interestRateBps = rateBps,
                            daysInYear = cursor.lengthOfYear(),
                            subPaisaRemainder = subPaisaRemainder
                        )
                        subPaisaRemainder = rem
                        payout
                    }
                    if (interestPaise >= 1L) {
                        val postDate = cursor.plusDays(1)
                        val desc = if (isSliceAccount) SavingsInterestPeriods.sliceDailyDescription(cursor)
                        else SavingsInterestPeriods.description(frequency, SavingsInterestPeriod(cursor, cursor))
                        missingDays += MissingInterestDayPreview(
                            accrualDate = cursor,
                            postingDate = postDate,
                            eodBalancePaise = dayBal,
                            effectiveRateBps = rateBps,
                            amountPaise = interestPaise,
                            description = desc,
                        )
                        runningAdded += interestPaise
                        for (d in postDate.toEpochDay()..through.toEpochDay()) {
                            dailyBalances[d]?.let { dailyBalances[d] = it + interestPaise }
                        }
                    }
                } else if (!isSliceAccount && dayBal > 0L) {
                    val prevRate = BigDecimal(rateBps).divide(BigDecimal(10000), 12, RoundingMode.HALF_UP)
                    val prevAccrual = BigDecimal(dayBal).multiply(prevRate)
                        .divide(BigDecimal(cursor.lengthOfYear()), 12, RoundingMode.HALF_UP).toDouble()
                    subPaisaRemainder = (prevAccrual - existingTx.amountPaise).coerceIn(-0.5, 0.5)
                }
                cursor = cursor.plusDays(1)
            }
            return InterestBackfillPreview(
                account = account,
                missingDays = missingDays,
                dateShiftedRows = shifted,
                totalMissingInterestPaise = runningAdded,
                currentBalancePaise = account.balancePaise,
                projectedBalancePaise = account.balancePaise + runningAdded,
            )
        }

        internal suspend fun recalculateSliceAccountInterest(
            database: SpendTrackDatabase,
            accountId: Long?,
            fromEpochDay: Long,
            today: LocalDate = LocalDate.now()
        ): Int {
            if (accountId == null) return 0
            val account = database.accounts().getById(accountId) ?: return 0
            if (!SavingsInterestCalculator.isSliceSfbAccount(account)) return 0
            if (account.interestRateBps <= 0 && SavingsInterestCalculator.parseRateSchedule(account.interestRateSchedule).isEmpty()) return 0

            val yesterdayEpochDay = today.minusDays(1).toEpochDay()
            if (fromEpochDay > yesterdayEpochDay) return 0

            val allTransactions = database.transactions().observeAll().first().toMutableList()
            val automatedInterests = allTransactions.filter { tx ->
                tx.accountId == accountId &&
                    tx.type == TransactionType.INCOME &&
                    SavingsInterestCalculator.isAutomatedInterestDescription(tx.description)
            }
            val earliestExistingAccrual = automatedInterests
                .mapNotNull { SavingsInterestCalculator.parseInterestDate(it.description)?.toEpochDay() }
                .minOrNull()

            val lastCursor = account.lastInterestPostingEpochDay
            val hasRelevantPostings = (lastCursor != null && lastCursor >= fromEpochDay) ||
                automatedInterests.any { (SavingsInterestCalculator.parseInterestDate(it.description)?.toEpochDay() ?: Long.MIN_VALUE) >= fromEpochDay }
            if (!hasRelevantPostings) return 0

            val effectiveStartDay = if (earliestExistingAccrual != null) {
                maxOf(fromEpochDay, earliestExistingAccrual)
            } else {
                fromEpochDay
            }

            // Preserve bank statement-verified interest rows so recalculation never deletes reconciled entries.
            val toDelete = automatedInterests.filter { tx ->
                if (tx.isStatementVerified) return@filter false
                val accrualDay = SavingsInterestCalculator.parseInterestDate(tx.description)?.toEpochDay()
                    ?: return@filter false
                accrualDay >= effectiveStartDay
            }
            var reversedPaise = 0L
            for (interestTx in toDelete) {
                database.transactions().delete(interestTx)
                allTransactions.removeAll { it.id == interestTx.id }
                reversedPaise += interestTx.amountPaise
            }

            val resetCursor = minOf(
                effectiveStartDay - 1L,
                lastCursor ?: (effectiveStartDay - 1L)
            )
            val refreshedAccount = account.copy(
                balancePaise = account.balancePaise - reversedPaise,
                lastInterestPostingEpochDay = resetCursor,
                interestCreditFrequency = InterestCreditFrequency.DAILY.name
            )
            database.accounts().update(refreshedAccount)

            val categoryId = database.categories().observeAll().first()
                .firstOrNull { it.isIncomeCategory && it.name.equals("Interest", ignoreCase = true) }?.id
            val explicitGapHealStart = earliestExistingAccrual?.let { LocalDate.ofEpochDay(it) }
            return processAccountDueInterest(
                database = database,
                account = refreshedAccount,
                allTransactions = allTransactions,
                initialCategoryId = categoryId,
                today = today,
                explicitScanStartDate = explicitGapHealStart,
            ).first
        }

        internal suspend fun processAccountDueInterest(
            database: SpendTrackDatabase,
            account: AccountEntity,
            allTransactions: MutableList<TransactionEntity>,
            initialCategoryId: Long?,
            today: LocalDate,
            explicitScanStartDate: LocalDate? = null,
            additionalSettlementTxIds: Set<Long>? = null,
        ): Pair<Int, Long?> {
            val isSliceAccount = SavingsInterestCalculator.isSliceSfbAccount(account)
            if (account.isCreditCard) return 0 to initialCategoryId
            val hasSchedule = SavingsInterestCalculator.parseRateSchedule(account.interestRateSchedule).isNotEmpty()
            if (account.interestRateBps <= 0 && !hasSchedule) return 0 to initialCategoryId

            val frequency = if (isSliceAccount) InterestCreditFrequency.DAILY
            else runCatching { InterestCreditFrequency.valueOf(account.interestCreditFrequency) }
                .getOrDefault(InterestCreditFrequency.QUARTERLY)
            val through = SavingsInterestPeriods.lastCompletedThrough(today, frequency)
            val nominalNextDay = account.lastInterestPostingEpochDay?.let { LocalDate.ofEpochDay(it).plusDays(1) }
                ?: SavingsInterestPeriods.containing(through, frequency).start

            val existingInterestByAccrualEpochDay = mutableMapOf<Long, TransactionEntity>()
            if (frequency == InterestCreditFrequency.DAILY) {
                for (tx in allTransactions) {
                    if (tx.accountId != account.id || tx.type != TransactionType.INCOME) continue
                    val isInterest = SavingsInterestCalculator.isAutomatedInterestDescription(tx.description) ||
                        tx.description.contains("interest", ignoreCase = true)
                    if (!isInterest) continue
                    val accDate = SavingsInterestCalculator.extractAccrualDate(tx, frequency) ?: continue
                    existingInterestByAccrualEpochDay.putIfAbsent(accDate.toEpochDay(), tx)
                }
            }

            val earliestExistingAccrualDay = if (frequency == InterestCreditFrequency.DAILY) {
                existingInterestByAccrualEpochDay.keys.minOrNull()?.let { LocalDate.ofEpochDay(it) }
            } else null

            var nextDay = when {
                explicitScanStartDate != null -> explicitScanStartDate
                earliestExistingAccrualDay != null -> minOf(earliestExistingAccrualDay, nominalNextDay)
                else -> nominalNextDay
            }
            var currentBalance = account.balancePaise
            var cursor = account.lastInterestPostingEpochDay

            if (nextDay.isAfter(through)) return 0 to initialCategoryId

            val settlementTxIds = additionalSettlementTxIds
                ?: database.settlementAllocations().getAllLinkedTransactionIds().toHashSet()
            val accountTransactions = buildDailyInterestAccountTransactions(
                account = account,
                allTransactions = allTransactions,
                isSliceAccount = isSliceAccount,
                settlementTxIds = settlementTxIds,
            )

            val firstPeriodStartEpoch = SavingsInterestPeriods.containing(nextDay, frequency).start.toEpochDay()
            val startEpoch = minOf(
                account.lastInterestPostingEpochDay ?: firstPeriodStartEpoch,
                firstPeriodStartEpoch
            )

            val dailyBalances = SavingsInterestCalculator.reconstructDailyBalances(
                currentBalancePaise = account.balancePaise,
                todayEpochDay = today.toEpochDay(),
                accountTransactions = accountTransactions,
                startEpochDay = startEpoch,
                endEpochDay = through.toEpochDay(),
            ).toMutableMap()

            var subPaisaRemainder = 0.0
            if (!isSliceAccount && frequency == InterestCreditFrequency.DAILY) {
                val preScanDay = nextDay.minusDays(1).toEpochDay()
                val prevBal = dailyBalances[preScanDay] ?: account.balancePaise
                val prevTx = existingInterestByAccrualEpochDay[preScanDay]
                if (prevTx != null && prevBal > 0L) {
                    val prevRate = BigDecimal(SavingsInterestCalculator.effectiveRateBpsForDate(account, LocalDate.ofEpochDay(preScanDay)))
                        .divide(BigDecimal(10000), 12, RoundingMode.HALF_UP)
                    val daysInYear = LocalDate.ofEpochDay(preScanDay).lengthOfYear()
                    val prevAccrual = BigDecimal(prevBal).multiply(prevRate)
                        .divide(BigDecimal(daysInYear), 12, RoundingMode.HALF_UP).toDouble()
                    subPaisaRemainder = (prevAccrual - prevTx.amountPaise).coerceIn(-0.5, 0.5)
                }
            }

            var categoryId = initialCategoryId
            var interestRecordAsIncome: Boolean? = null
            var postedCount = 0

            while (!nextDay.isAfter(through)) {
                val period = SavingsInterestPeriods.containing(nextDay, frequency)
                if (period.end.isAfter(through)) break
                val description = if (isSliceAccount && frequency == InterestCreditFrequency.DAILY) {
                    SavingsInterestPeriods.sliceDailyDescription(period.end)
                } else {
                    SavingsInterestPeriods.description(frequency, period)
                }
                val existingForDay = if (frequency == InterestCreditFrequency.DAILY) {
                    existingInterestByAccrualEpochDay[period.end.toEpochDay()]
                } else null
                val duplicate = existingForDay != null || allTransactions.any { tx ->
                    SavingsInterestCalculator.isDuplicateInterest(
                        tx = tx,
                        accountId = account.id,
                        date = period.end,
                        frequency = frequency,
                        periodDescription = description
                    )
                }
                if (!duplicate) {
                    val interest = when {
                        isSliceAccount -> {
                            val dayBalance = dailyBalances[period.end.toEpochDay()] ?: currentBalance
                            val rateBpsForDay = SavingsInterestCalculator.effectiveRateBpsForDate(account, period.end)
                            SavingsInterestCalculator.calculateNominalDailyInterestPaise(
                                eodBalancePaise = dayBalance,
                                annualRateBps = rateBpsForDay,
                                date = period.end
                            )
                        }
                        frequency == InterestCreditFrequency.DAILY -> {
                            val dayBalance = dailyBalances[period.end.toEpochDay()] ?: currentBalance
                            val daysInYear = period.end.lengthOfYear()
                            val rateBpsForDay = SavingsInterestCalculator.effectiveRateBpsForDate(account, period.end)
                            val (payout, newRem) = SavingsInterestCalculator.calculateDailyInterestPaise(
                                balancePaise = dayBalance,
                                interestRateBps = rateBpsForDay,
                                daysInYear = daysInYear,
                                subPaisaRemainder = subPaisaRemainder
                            )
                            subPaisaRemainder = newRem
                            payout
                        }
                        else -> {
                            SavingsInterestCalculator.calculateInterestPaise(
                                dailyBalances = dailyBalances,
                                fallbackBalancePaise = currentBalance,
                                interestRateBps = account.interestRateBps,
                                method = runCatching { InterestCalculationMethod.valueOf(account.interestCalculationMethod) }
                                    .getOrDefault(InterestCalculationMethod.DAILY),
                                startEpochDay = period.start.toEpochDay(),
                                endEpochDay = period.end.toEpochDay(),
                            )
                        }
                    }

                    if (interest >= 1L) {
                        if (categoryId == null) {
                            val existingIncomeInterest = database.categories().observeAll().first()
                                .firstOrNull { it.isIncomeCategory && it.name.equals("Interest", ignoreCase = true) }
                            if (existingIncomeInterest != null) {
                                categoryId = existingIncomeInterest.id
                                interestRecordAsIncome = existingIncomeInterest.recordAsIncome
                            } else {
                                val newCategory = CategoryEntity(name = "Interest", isIncomeCategory = true)
                                categoryId = database.categories().insert(newCategory)
                                interestRecordAsIncome = newCategory.recordAsIncome
                            }
                        } else if (interestRecordAsIncome == null) {
                            interestRecordAsIncome = database.categories().getById(requireNotNull(categoryId))?.recordAsIncome ?: true
                        }
                        currentBalance += interest
                        val postingEpoch = SavingsInterestCalculator.expectedPostingEpochDay(
                            accrualDate = period.end,
                            frequency = frequency,
                            today = today,
                        )
                        val transaction = TransactionEntity(
                            dateEpochDay = postingEpoch,
                            description = description,
                            amountPaise = interest,
                            categoryId = requireNotNull(categoryId),
                            accountId = account.id,
                            type = TransactionType.INCOME,
                            recordAsIncome = interestRecordAsIncome ?: true
                        )
                        val txId = database.transactions().insert(transaction)
                        val insertedTx = transaction.copy(id = txId)
                        allTransactions += insertedTx
                        if (frequency == InterestCreditFrequency.DAILY) {
                            existingInterestByAccrualEpochDay[period.end.toEpochDay()] = insertedTx
                        }
                        postedCount++

                        val balanceCreditEpochDay = period.end.plusDays(1).toEpochDay()
                        for (d in balanceCreditEpochDay..through.toEpochDay()) {
                            dailyBalances[d]?.let { existingBal ->
                                dailyBalances[d] = existingBal + interest
                            }
                        }
                    }
                } else if (!isSliceAccount && frequency == InterestCreditFrequency.DAILY && existingForDay != null) {
                    val dayBalance = dailyBalances[period.end.toEpochDay()] ?: currentBalance
                    if (dayBalance > 0L) {
                        val rate = BigDecimal(SavingsInterestCalculator.effectiveRateBpsForDate(account, period.end))
                            .divide(BigDecimal(10000), 12, RoundingMode.HALF_UP)
                        val accrual = BigDecimal(dayBalance).multiply(rate)
                            .divide(BigDecimal(period.end.lengthOfYear()), 12, RoundingMode.HALF_UP).toDouble()
                        subPaisaRemainder = (accrual - existingForDay.amountPaise).coerceIn(-0.5, 0.5)
                    }
                }
                cursor = maxOf(cursor ?: Long.MIN_VALUE, period.end.toEpochDay())
                nextDay = period.end.plusDays(1)
            }
            if (cursor != account.lastInterestPostingEpochDay || currentBalance != account.balancePaise) {
                database.accounts().update(account.copy(balancePaise = currentBalance, lastInterestPostingEpochDay = cursor))
            }
            return postedCount to categoryId
        }
    }
}
