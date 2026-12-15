package com.spendtrack.app.data.repository

import androidx.room.withTransaction
import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.BudgetEntity
import com.spendtrack.app.data.local.CardPaymentEntity
import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.CompoundingFrequency
import com.spendtrack.app.data.local.FixedDepositEntity
import com.spendtrack.app.data.local.InterestCalculationMethod
import com.spendtrack.app.data.local.InterestCreditFrequency
import com.spendtrack.app.data.local.LoanEntity
import com.spendtrack.app.data.local.OwedDirection
import com.spendtrack.app.data.local.OwedEntity
import com.spendtrack.app.data.local.PersonEntity
import com.spendtrack.app.data.local.RecurringTransactionEntity
import com.spendtrack.app.data.local.SavingsInterestCalculator
import com.spendtrack.app.data.local.SharedExpenseHelper
import com.spendtrack.app.data.local.SliceAccountPolicy
import com.spendtrack.app.data.local.SpendTrackDatabase
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.data.local.WalletEffect
import com.spendtrack.app.data.local.walletEffect
import com.spendtrack.app.sync.*
import com.spendtrack.app.domain.EligibleSettlementTransaction
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.util.Locale

internal fun TransactionEntity.isAutomatedInterestCredit(): Boolean =
    type == TransactionType.INCOME && SavingsInterestCalculator.isAutomatedInterestDescription(description)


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

    private val interestEngine = SavingsInterestEngine(database)
    private val settlementManager = SettlementLedgerManager(
        database = database,
        ensurePerson = ::ensurePerson,
        normalizePersonName = ::normalizePersonName,
        onBalanceHistoryChanged = ::recalculateSliceAccountInterestIfNeeded,
    )
    private val fdAndRecurringManager = FixedDepositAndRecurringManager(
        database = database,
        addTransactionFn = { addTransactionInternal(it, recalculateInterest = false) },
        onBalanceHistoryChanged = ::recalculateSliceAccountInterestIfNeeded,
    )
    private val dataHealthRepairManager = DataHealthRepairManager(
        database = database,
        settlementManager = settlementManager,
        interestEngine = interestEngine,
        ensurePerson = ::ensurePerson,
        normalizePersonName = ::normalizePersonName,
    )

    private fun normalizePersonName(name: String) = name.trim().replace(Regex("\\s+"), " ").lowercase(Locale.ROOT)

    private suspend fun ensurePerson(name: String) {
        val clean = name.trim().replace(Regex("\\s+"), " ")
        if (clean.isBlank() || clean.equals("you", true) || clean.equals("me", true)) return
        val key = normalizePersonName(clean)
        if (database.people().getByNormalizedName(key) == null) {
            restoreOrInsertPerson(clean, key)
        }
    }

    private suspend fun restoreOrInsertPerson(clean: String, key: String): Long {
        val softDeleted = database.syncQueries().getPersonByNormalizedNameIncludingDeleted(key)
        return if (softDeleted != null) {
            val now = System.currentTimeMillis()
            database.people().update(
                softDeleted.copy(
                    name = clean,
                    isActive = true,
                    deletedAt = null,
                    updatedAt = now,
                    syncStatus = softDeleted.syncStatus.nextOnRevive(softDeleted.serverUpdatedAt),
                )
            )
            notifySyncMutation(SyncTables.PEOPLE)
            softDeleted.id
        } else {
            database.people().insert(PersonEntity(name = clean, normalizedName = key)).also {
                notifySyncMutation(SyncTables.PEOPLE)
            }
        }
    }

    suspend fun syncPeopleFromHistory() = database.withTransaction {
        database.owed().getAll().forEach { ensurePerson(it.personName) }
        database.transactions().getSharedTransactions().forEach { transaction ->
            val split = SharedExpenseHelper.deserialize(transaction.splitDetails)
            split?.participants?.forEach { ensurePerson(it) }
            split?.shares?.keys?.forEach { ensurePerson(it) }
            transaction.sharedWith.split(",").forEach { ensurePerson(it) }
        }
        database.recurringTransactions().getSharedSchedules().filter { it.isShared }
            .flatMap { it.sharedWith.split(",") }.forEach { ensurePerson(it) }
    }

    suspend fun createPerson(name: String): Long = database.withTransaction {
        val clean = name.trim().replace(Regex("\\s+"), " ")
        require(clean.isNotBlank()) { "Person name cannot be blank" }
        val key = normalizePersonName(clean)
        val existing = database.people().getByNormalizedName(key)
        if (existing != null) {
            if (!existing.isActive) database.updateSyncedPerson(existing.copy(isActive = true))
            existing.id
        } else {
            restoreOrInsertPerson(clean, key)
        }
    }

    private fun cleanPersonDisplayName(name: String) = name.trim().replace(Regex("\\s+"), " ")

    private fun sharedTransactionPersonKeys(tx: TransactionEntity): Set<String> {
        val keys = LinkedHashSet<String>()
        val split = SharedExpenseHelper.deserialize(tx.splitDetails)
        if (split != null) {
            listOf(split.payer).plus(split.participants).plus(split.shares.keys).forEach { raw ->
                val key = normalizePersonName(raw)
                if (key.isNotBlank() && key != "you" && key != "me") keys += key
            }
        }
        tx.sharedWith.split(",").forEach { raw ->
            val key = normalizePersonName(raw)
            if (key.isNotBlank() && key != "you" && key != "me") keys += key
        }
        return keys
    }

    private fun recurringSchedulePersonKeys(schedule: RecurringTransactionEntity): Set<String> =
        schedule.sharedWith.split(",").mapNotNullTo(LinkedHashSet()) { raw ->
            normalizePersonName(raw).takeIf { it.isNotBlank() && it != "you" && it != "me" }
        }

    suspend fun renamePerson(personId: Long, name: String) = database.withTransaction {
        val person = database.people().getById(personId) ?: error("Person not found")
        val clean = cleanPersonDisplayName(name)
        require(clean.isNotBlank()) { "Person name cannot be blank" }
        val key = normalizePersonName(clean)
        require(key != "you" && key != "me") { "Person name cannot be 'You' or 'Me'" }
        val oldKeys = setOf(person.normalizedName, normalizePersonName(person.name))
            .filter { it.isNotBlank() }
            .toSet()
        val isSameIdentityKey = key in oldKeys

        val allPeople = database.people().observeAll().first()
        require(
            allPeople.none {
                it.id != personId && (it.normalizedName == key || normalizePersonName(it.name) == key)
            }
        ) { "A person with this name already exists" }
        require(
            allPeople.none {
                it.id != personId && (it.normalizedName in oldKeys || normalizePersonName(it.name) in oldKeys)
            }
        ) { "Ambiguous duplicate person record for ${person.name}" }

        val allOwed = database.owed().getAll()
        val allAllocations = database.settlementAllocations().getAll()
        val sharedTxs = database.transactions().getSharedTransactions()
        val sharedSchedules = database.recurringTransactions().getSharedSchedules().filter { it.isShared }

        if (!isSameIdentityKey) {
            val targetHasRecords =
                allOwed.any { normalizePersonName(it.personName) == key } ||
                    allAllocations.any { normalizePersonName(it.personName) == key } ||
                    sharedTxs.any { key in sharedTransactionPersonKeys(it) } ||
                    sharedSchedules.any { key in recurringSchedulePersonKeys(it) }
            require(!targetHasRecords) {
                "Cannot rename ${person.name} to $clean because financial records already exist for $clean"
            }
        }

        val existingAny = database.syncQueries().getPersonByNormalizedNameIncludingDeleted(key)
        if (existingAny != null && existingAny.id != personId) {
            require(existingAny.deletedAt != null) { "A person with this name already exists" }
            if (existingAny.serverUpdatedAt == null && !SyncCoordinatorProvider.get().isEnabled()) {
                database.people().delete(existingAny)
            }
        }

        val targetOwedRows = allOwed.filter { normalizePersonName(it.personName) in oldKeys }
        val targetOwedIds = targetOwedRows.mapTo(HashSet()) { it.id }
        val targetAllocations = allAllocations.filter { it.owedId in targetOwedIds }

        for (alloc in allAllocations) {
            val inTargetOwed = alloc.owedId in targetOwedIds
            val matchesOldName = normalizePersonName(alloc.personName) in oldKeys
            if (inTargetOwed && !matchesOldName) {
                throw IllegalStateException(
                    "Cannot rename ${person.name}: linked settlement allocation #${alloc.id} belongs to '${alloc.personName}'"
                )
            }
            if (!inTargetOwed && matchesOldName) {
                throw IllegalStateException(
                    "Cannot rename ${person.name}: settlement allocation #${alloc.id} references an inconsistent obligation"
                )
            }
        }

        val touchedSettlementTxIds = targetAllocations.mapTo(HashSet()) { it.settlementTransactionId }
        for (alloc in allAllocations) {
            if (alloc.settlementTransactionId in touchedSettlementTxIds) {
                require(alloc.owedId in targetOwedIds) {
                    "Cannot rename ${person.name}: settlement transaction #${alloc.settlementTransactionId} mixes counterparties"
                }
            }
        }
        for (owedRow in allOwed) {
            if (owedRow.linkedTransactionId in touchedSettlementTxIds && owedRow.id !in targetOwedIds) {
                throw IllegalStateException(
                    "Cannot rename ${person.name}: linked obligation #${owedRow.id} has a conflicting counterparty"
                )
            }
        }

        val txUpdates = sharedTxs.mapNotNull { tx ->
            val split = SharedExpenseHelper.deserialize(tx.splitDetails)
            if (split != null && split.shares.keys.count { normalizePersonName(it) in oldKeys } > 1) {
                throw IllegalStateException(
                    "Cannot rename ${person.name}: transaction #${tx.id} has duplicate share entries"
                )
            }
            val splitMatchesOld = split != null && (
                normalizePersonName(split.payer) in oldKeys ||
                    split.participants.any { normalizePersonName(it) in oldKeys } ||
                    split.shares.keys.any { normalizePersonName(it) in oldKeys }
                )
            val updatedSplit = if (splitMatchesOld) {
                split.copy(
                    payer = split.payer.replacePersonKeys(oldKeys, clean),
                    participants = split.participants.map { n -> n.replacePersonKeys(oldKeys, clean) },
                    shares = split.shares.entries.associate { entry ->
                        entry.key.replacePersonKeys(oldKeys, clean) to entry.value
                    }
                )
            } else {
                null
            }
            val rawSharedTokens = tx.sharedWith.split(",").map { it.trim() }.filter { it.isNotBlank() }
            val sharedWithMatchesOld = rawSharedTokens.any { normalizePersonName(it) in oldKeys }
            val updatedSharedWith = if (sharedWithMatchesOld) {
                rawSharedTokens.joinToString(", ") { it.replacePersonKeys(oldKeys, clean) }
            } else {
                tx.sharedWith
            }
            if ((updatedSplit != null && updatedSplit != split) || updatedSharedWith != tx.sharedWith) {
                tx to tx.copy(
                    splitDetails = if (updatedSplit != null) SharedExpenseHelper.serialize(updatedSplit) else tx.splitDetails,
                    sharedWith = updatedSharedWith,
                )
            } else {
                null
            }
        }
        val owedUpdates = targetOwedRows.filter { it.personName != clean }
        val allocationUpdates = targetAllocations.filter { it.personName != clean }
        val scheduleUpdates = sharedSchedules.mapNotNull { schedule ->
            val tokens = schedule.sharedWith.split(",").map { it.trim() }.filter { it.isNotBlank() }
            if (tokens.none { normalizePersonName(it) in oldKeys }) {
                null
            } else {
                val updatedNames = tokens.joinToString(", ") { it.replacePersonKeys(oldKeys, clean) }
                if (updatedNames != schedule.sharedWith) {
                    schedule to schedule.copy(sharedWith = updatedNames)
                } else {
                    null
                }
            }
        }
        val personNeedsUpdate = person.name != clean || person.normalizedName != key

        if (txUpdates.isEmpty() && owedUpdates.isEmpty() && allocationUpdates.isEmpty() &&
            scheduleUpdates.isEmpty() && !personNeedsUpdate
        ) {
            return@withTransaction
        }

        val maxUpdatedAt = maxOf(
            person.updatedAt,
            txUpdates.maxOfOrNull { it.first.updatedAt } ?: 0L,
            owedUpdates.maxOfOrNull { it.updatedAt } ?: 0L,
            allocationUpdates.maxOfOrNull { it.updatedAt } ?: 0L,
            scheduleUpdates.maxOfOrNull { it.first.updatedAt } ?: 0L,
        )
        val mutationTime = maxOf(System.currentTimeMillis(), maxUpdatedAt + 1L)

        txUpdates.forEach { (_, updatedTx) ->
            database.updateSyncedTransaction(updatedTx, now = mutationTime)
        }
        owedUpdates.forEach { owedRow ->
            database.updateSyncedOwed(owedRow.copy(personName = clean), now = mutationTime)
        }
        allocationUpdates.forEach { alloc ->
            database.updateSyncedSettlementAllocation(alloc.copy(personName = clean), now = mutationTime)
        }
        scheduleUpdates.forEach { (_, updatedSchedule) ->
            database.updateSyncedRecurringTransaction(updatedSchedule, now = mutationTime)
        }
        if (personNeedsUpdate) {
            database.updateSyncedPerson(person.copy(name = clean, normalizedName = key), now = mutationTime)
        }
    }

    private fun String.replacePersonKeys(oldKeys: Set<String>, new: String) =
        if (normalizePersonName(this) in oldKeys) new else this

    suspend fun setPersonActive(personId: Long, active: Boolean) = database.people().getById(personId)?.let {
        database.updateSyncedPerson(it.copy(isActive = active))
    }

    suspend fun deletePerson(personId: Long) = database.withTransaction {
        val person = database.people().getById(personId) ?: return@withTransaction
        val personKeys = setOf(person.normalizedName, normalizePersonName(person.name))
            .filter { it.isNotBlank() }
            .toSet()
        val owed = database.owed().getAll().any { normalizePersonName(it.personName) in personKeys }
        val allocations = database.settlementAllocations().getAll()
            .any { normalizePersonName(it.personName) in personKeys }
        val shared = database.transactions().getSharedTransactions()
            .any { tx -> sharedTransactionPersonKeys(tx).any { it in personKeys } }
        val recurring = database.recurringTransactions().getSharedSchedules()
            .any { schedule -> recurringSchedulePersonKeys(schedule).any { it in personKeys } }
        require(!owed && !allocations && !shared && !recurring) { "Person has historical records and cannot be deleted" }
        database.smartDeletePerson(person)
    }

    suspend fun ensureStarterData() = database.withTransaction {
        if (database.categories().count() == 0) {
            com.spendtrack.app.data.local.StandardCategories.NON_SYSTEM_STARTER.forEach { spec ->
                database.categories().insert(
                    CategoryEntity(
                        name = spec.name,
                        isIncomeCategory = spec.isIncomeCategory,
                        isSystemFallback = spec.isSystemFallback,
                        isSystemCategory = spec.isSystemCategory,
                        recordAsIncome = spec.recordAsIncome,
                        externalKey = spec.externalKey,
                        updatedAt = 0L,
                    )
                )
            }
            notifySyncMutation(SyncTables.CATEGORIES)
        }
        if (!database.accounts().hasAccounts()) {
            database.accounts().insert(
                AccountEntity(
                    name = "Cash",
                    bank = "Wallet",
                    updatedAt = 0L,
                )
            )
            notifySyncMutation(SyncTables.ACCOUNTS)
        }
        settlementManager.ensureSystemRoundOffCategories()
    }

    private suspend fun validateAndPrepareCategoryForWrite(
        transaction: TransactionEntity,
        previous: TransactionEntity? = null,
    ): TransactionEntity {
        val baseTx = transaction.copy(
            externalHash = transaction.externalHash.nullIfBlank(),
            settlementGroupId = transaction.settlementGroupId.nullIfBlank(),
        )
        require(baseTx.amountPaise > 0L) { "Transaction amount must be positive" }
        if (baseTx.type == TransactionType.TRANSFER || baseTx.categoryId <= 0L) {
            return baseTx
        }
        val category = database.categories().getById(baseTx.categoryId) ?: error("Choose a valid category")
        val expectedIncome = baseTx.type == TransactionType.INCOME
        require(category.isIncomeCategory == expectedIncome) {
            "Category '${category.name}' is an ${if (category.isIncomeCategory) "Income" else "Expense"} category and cannot be used for ${baseTx.type}"
        }
        if (baseTx.type == TransactionType.INCOME) {
            val shouldSyncFromCategory = if (previous == null) {
                baseTx.recordAsIncome && !category.recordAsIncome
            } else {
                previous.categoryId != baseTx.categoryId && baseTx.recordAsIncome == previous.recordAsIncome
            }
            if (shouldSyncFromCategory) {
                return baseTx.copy(recordAsIncome = category.recordAsIncome)
            }
        }
        return baseTx
    }

    suspend fun addTransaction(transaction: TransactionEntity): Long =
        addTransactionInternal(transaction, isSystemInterest = false)

    internal suspend fun addTransactionInternal(
        transaction: TransactionEntity,
        isSystemInterest: Boolean = false,
        recalculateInterest: Boolean = true,
    ): Long = database.withTransaction {
        val preparedTx = validateAndPrepareCategoryForWrite(transaction)
        val split = SharedExpenseHelper.deserialize(preparedTx.splitDetails)
        split?.participants?.forEach { ensurePerson(it) }
        split?.shares?.keys?.forEach { ensurePerson(it) }
        preparedTx.sharedWith.split(",").forEach { ensurePerson(it) }
        val isNonCashRoundOff = preparedTx.isSettlementRoundoff || !preparedTx.affectsWalletBalance
        if (isNonCashRoundOff) {
            val normalizedTx = preparedTx.copy(
                affectsWalletBalance = false,
                keepInAccountBalance = false,
            )
            val id = database.transactions().insert(normalizedTx)
            notifySyncMutation(SyncTables.TRANSACTIONS)
            recordSharedRecovery(normalizedTx.copy(id = id))
            return@withTransaction id
        }
        val account = database.accounts().getById(preparedTx.accountId) ?: error("Choose a valid account")
        if (preparedTx.type == TransactionType.TRANSFER) {
            val destId = preparedTx.destinationAccountId
            require(destId != null && destId > 0L && destId != preparedTx.accountId) {
                "Source and destination accounts must be valid and different for a transfer"
            }
            val destAccount = database.accounts().getById(destId) ?: error("Choose a valid destination account")
            require(
                SliceAccountPolicy.canReceiveTransaction(
                    target = destAccount,
                    type = TransactionType.TRANSFER,
                    sourceAccount = account,
                )
            ) {
                "Slice Atom pockets can only receive transfers from a non-Atom Slice savings account"
            }
            val sourceDelta = if (account.isCreditCard) preparedTx.amountPaise else -preparedTx.amountPaise
            val id = database.transactions().insert(preparedTx)
            notifySyncMutation(SyncTables.TRANSACTIONS)
            if (!preparedTx.isExcludedFromCalculations) {
                database.updateSyncedAccount(account.copy(balancePaise = account.balancePaise + sourceDelta))
                val destDelta = if (destAccount.isCreditCard) -preparedTx.amountPaise else preparedTx.amountPaise
                database.updateSyncedAccount(destAccount.copy(balancePaise = destAccount.balancePaise + destDelta))
            }
            if (recalculateInterest) {
                recalculateSliceAccountInterestIfNeeded(preparedTx.accountId, preparedTx.dateEpochDay)
                recalculateSliceAccountInterestIfNeeded(preparedTx.destinationAccountId, preparedTx.dateEpochDay)
            }
            id
        } else {
            require(
                SliceAccountPolicy.canReceiveTransaction(
                    target = account,
                    type = preparedTx.type,
                    isSystemInterest = isSystemInterest,
                )
            ) {
                if (preparedTx.type == TransactionType.INCOME) {
                    "Slice Atom pockets cannot receive external income"
                } else {
                    "Slice Atom pockets cannot have direct external expenses"
                }
            }
            val delta = when {
                account.isCreditCard && preparedTx.type == TransactionType.EXPENSE -> preparedTx.amountPaise
                account.isCreditCard -> -preparedTx.amountPaise
                preparedTx.type == TransactionType.EXPENSE -> -preparedTx.amountPaise
                else -> preparedTx.amountPaise
            }
            val id = database.transactions().insert(preparedTx)
            notifySyncMutation(SyncTables.TRANSACTIONS)
            if (!preparedTx.isExcludedFromCalculations) {
                database.updateSyncedAccount(account.copy(balancePaise = account.balancePaise + delta))
            }
            recordSharedRecovery(preparedTx.copy(id = id))
            if (recalculateInterest && !preparedTx.isAutomatedInterestCredit()) {
                recalculateSliceAccountInterestIfNeeded(preparedTx.accountId, preparedTx.dateEpochDay)
            }
            id
        }
    }

    suspend fun deleteTransaction(id: Long, deleteLinkedSettlementGroup: Boolean = false) = database.withTransaction {
        val target = database.transactions().getById(id) ?: return@withTransaction
        val groupId = target.settlementGroupId?.takeIf { it.isNotBlank() }
        val groupTransactions = if (groupId != null) {
            database.transactions().getBySettlementGroupId(groupId)
        } else {
            emptyList()
        }
        val pairedSibling = groupTransactions.firstOrNull { it.id != target.id }
        val isOverpaymentPair = SettlementRoundOffPolicy.isOverpaymentSettlementPair(target, pairedSibling)
        if (!deleteLinkedSettlementGroup && isOverpaymentPair) {
            throw IllegalStateException("Overpayment settlement and round-off entry must be deleted together")
        }
        if (deleteLinkedSettlementGroup && groupId != null) {
            for (groupTx in groupTransactions) {
                deleteSingleTransactionInternal(groupTx)
            }
        } else {
            deleteSingleTransactionInternal(target)
            if (groupId != null) {
                for (sibling in groupTransactions) {
                    if (sibling.id != target.id) {
                        database.updateSyncedTransaction(sibling.copy(settlementGroupId = null))
                    }
                }
            }
        }
    }

    private suspend fun deleteSingleTransactionInternal(transaction: TransactionEntity) {
        val account = if (transaction.accountId > 0L) database.accounts().getById(transaction.accountId) else null
        val isAutomatedInterest = transaction.type == TransactionType.INCOME &&
            SavingsInterestCalculator.isAutomatedInterestDescription(transaction.description)

        // Clean up recurring occurrence FK links unconditionally on delete
        database.smartDeleteRecurringOccurrencesByTransaction(transaction.id)

        // Reverse any settlement FIFO allocations referencing this transaction
        val links = settlementManager.settlementLinks(transaction)
        settlementManager.reverseSettlementAllocationsForTransaction(transaction, links)

        // Clean up owed rows originated from this split expense & any allocations referencing them
        val ownedOwedRows = database.owed().getBySourceTransactionId(transaction.id)
        for (ownedOwed in ownedOwedRows) {
            settlementManager.removeAllocationsForOwed(ownedOwed.id)
        }
        database.smartDeleteOwedBySourceTransaction(transaction.id)

        // Detach active non-loan child transactions (e.g. recoveries) before deleting parent transaction
        database.transactions().getByOriginalExpenseId(transaction.id)
            .filter { !it.isLoanRepayment }
            .forEach { child ->
                // Split settlements were pinned before their allocations were removed above.
                // Preserve the existing non-ledger refund policy for ordinary purchases.
                val preserveInBalance = if (transaction.isShared) {
                    settlementManager.settlementLinks(child).affectedWallet && child.isExcludedFromCalculations
                } else {
                    child.keepInAccountBalance ||
                        (child.isExcludedFromCalculations && child.affectsWalletBalance && !child.isSettlementRoundoff)
                }
                database.updateSyncedTransaction(
                    child.copy(
                        originalExpenseId = null,
                        keepInAccountBalance = preserveInBalance,
                    )
                )
            }

        if (transaction.type == TransactionType.TRANSFER) {
            val destAccount = transaction.destinationAccountId?.let { database.accounts().getById(it) }
            deleteTransactionRow(transaction)
            database.smartDeleteCardPaymentsByTransaction(transaction.id)
            if (destAccount?.isCreditCard == true) {
                database.smartDeleteCardPaymentsMatching(
                    cardId = destAccount.id,
                    sourceId = transaction.accountId,
                    amountPaise = transaction.amountPaise,
                    dateEpochDay = transaction.dateEpochDay
                )
            }
            if (links.affectedWallet) {
                val dstId = transaction.destinationAccountId
                if (dstId == null && account != null) {
                    // Legacy importer credits were saved as TRANSFER without a destination,
                    // but increased the bank balance (or reduced card outstanding) like income.
                    val legacyCreditDelta = if (account.isCreditCard) -transaction.amountPaise else transaction.amountPaise
                    database.updateSyncedAccount(account.copy(balancePaise = account.balancePaise - legacyCreditDelta))
                } else if (dstId != null && dstId > 0L && dstId != transaction.accountId) {
                    if (account != null) {
                        val sourceDelta = if (account.isCreditCard) transaction.amountPaise else -transaction.amountPaise
                        database.updateSyncedAccount(account.copy(balancePaise = account.balancePaise - sourceDelta))
                    }
                    if (destAccount != null) {
                        val destDelta = if (destAccount.isCreditCard) -transaction.amountPaise else transaction.amountPaise
                        database.updateSyncedAccount(destAccount.copy(balancePaise = destAccount.balancePaise - destDelta))
                    }
                }
            }
            recalculateSliceAccountInterestIfNeeded(transaction.accountId, transaction.dateEpochDay)
            recalculateSliceAccountInterestIfNeeded(transaction.destinationAccountId, transaction.dateEpochDay)
        } else {
            deleteTransactionRow(transaction)
            database.smartDeleteCardPaymentsByTransaction(transaction.id)
            val revertAccountBalance = links.affectedWallet
            if (revertAccountBalance && account != null) {
                val delta = when {
                    account.isCreditCard && transaction.type == TransactionType.EXPENSE -> transaction.amountPaise
                    account.isCreditCard -> -transaction.amountPaise
                    transaction.type == TransactionType.EXPENSE -> -transaction.amountPaise
                    else -> transaction.amountPaise
                }
                val balance = if (links.personName != null) Math.subtractExact(account.balancePaise, delta)
                    else account.balancePaise - delta
                database.updateSyncedAccount(account.copy(balancePaise = balance))
            }
            if (transaction.isLoanRepayment) {
                transaction.originalExpenseId?.let { database.loans().getById(it) }?.let { loan ->
                    database.updateSyncedLoan(
                        loan.copy(
                            currentOutstandingPaise = loan.currentOutstandingPaise + transaction.amountPaise,
                            principalPaidPaise = (loan.principalPaidPaise - transaction.amountPaise).coerceAtLeast(0L)
                        )
                    )
                }
            }
            if (!isAutomatedInterest && revertAccountBalance && transaction.accountId > 0L) {
                recalculateSliceAccountInterestIfNeeded(transaction.accountId, transaction.dateEpochDay)
            }
        }
    }

    private suspend fun deleteTransactionRow(tx: TransactionEntity) {
        if (!SettlementCommand.isReceipt(tx.syncId) || tx.serverUpdatedAt != null ||
            SyncCoordinatorProvider.get().isEnabled()
        ) {
            database.smartDeleteTransaction(tx)
            return
        }
        // An offline hard delete would make a delayed confirmation look new. Keep only
        // the spent identity in a local tombstone, with no personal data or pending push.
        val now = System.currentTimeMillis()
        database.transactions().update(
            TransactionEntity(
                id = tx.id, syncId = tx.syncId, updatedAt = now, deletedAt = now, syncStatus = SyncStatus.SYNCED,
                dateEpochDay = 0, description = "", amountPaise = 0, categoryId = 0, accountId = 0,
                affectsWalletBalance = false,
            )
        )
        notifySyncMutation(SyncTables.TRANSACTIONS)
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
            ),
            linkingSettlement = true,
        )
        settlementManager.linkTransactionToSettlementInternal(
            transactionId = transaction.id,
            personId = personId,
            excludeFromCalculations = targetExclude
        )
    }

    private suspend fun updateTransactionInternal(transaction: TransactionEntity, linkingSettlement: Boolean = false) {
        val previous = database.transactions().getById(transaction.id) ?: return
        val links = settlementManager.settlementLinks(previous)
        check(!links.hasUnverifiedAllocationTarget) {
            "Cannot verify the allocation for this wallet payment. Review the original settlement."
        }
        val existingAllocations = links.allocations
        val linkedPersonName = links.personName
        val isLinkedSettlement = linkedPersonName != null
        settlementManager.checkOriginChange(previous, links, transaction)
        if (!previous.isSettlementRoundoff && !previous.settlementGroupId.isNullOrBlank()) {
            val amountOrAccountChanged = transaction.amountPaise != previous.amountPaise ||
                transaction.type != previous.type ||
                transaction.accountId != previous.accountId ||
                transaction.destinationAccountId != previous.destinationAccountId
            if (amountOrAccountChanged) {
                throw IllegalStateException("Delete and re-create grouped settlement entries to change the amount or account")
            }
        }
        if (!previous.isSettlementRoundoff && linkedPersonName != null) {
            require(transaction.type == previous.type) {
                "Unlink this transaction from $linkedPersonName's settlement before changing its type"
            }
            require(transaction.amountPaise > 0L) {
                "Linked settlement amount must be positive"
            }
        }
        val candidateTx = if (previous.isSettlementRoundoff) {
            SettlementRoundOffPolicy.applyRoundOffEditRestrictions(
                previous = previous,
                editedDescription = transaction.description,
                editedDateEpochDay = transaction.dateEpochDay,
            )
        } else {
            transaction
        }
        val validatedTx = validateAndPrepareCategoryForWrite(candidateTx, previous).copy(
            externalHash = candidateTx.externalHash.nullIfBlank() ?: previous.externalHash,
            isStatementVerified = candidateTx.isStatementVerified || previous.isStatementVerified,
            syncId = previous.syncId,
            syncStatus = previous.syncStatus,
            updatedAt = previous.updatedAt,
            serverUpdatedAt = previous.serverUpdatedAt,
            deletedAt = previous.deletedAt,
        )
        val wasInBalanceBefore = links.affectedWallet
        if ((previous.isShared || candidateTx.isShared) &&
            transaction.updatedAt < previous.updatedAt &&
            sharedTransactionPersonKeys(candidateTx) != sharedTransactionPersonKeys(previous)
        ) {
            throw IllegalStateException(
                "This shared expense changed since the editor opened. Refresh before saving."
            )
        }
        val updated = when {
            previous.isSettlementRoundoff -> validatedTx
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
                    originalExpenseId = previous.originalExpenseId,
                    recordAsIncome = if (validatedTx.type == TransactionType.INCOME) false else validatedTx.recordAsIncome,
                    settlementGroupId = previous.settlementGroupId,
                    isSettlementRoundoff = previous.isSettlementRoundoff,
                    originalPendingPaise = previous.originalPendingPaise,
                    actualSettledPaise = previous.actualSettledPaise,
                ).withWalletEffect(wasInBalanceBefore)
            }
            else -> {
                val nextKeepInBalance = if (validatedTx.isExcludedFromCalculations) {
                    previous.keepInAccountBalance
                } else {
                    false
                }
                validatedTx.copy(
                    keepInAccountBalance = nextKeepInBalance,
                    affectsWalletBalance = previous.affectsWalletBalance,
                    settlementGroupId = previous.settlementGroupId,
                    isSettlementRoundoff = previous.isSettlementRoundoff,
                    originalPendingPaise = previous.originalPendingPaise,
                    actualSettledPaise = previous.actualSettledPaise,
                )
            }
        }
        val split = SharedExpenseHelper.deserialize(updated.splitDetails)
        split?.participants?.forEach { ensurePerson(it) }
        split?.shares?.keys?.forEach { ensurePerson(it) }
        updated.sharedWith.split(",").forEach { ensurePerson(it) }

        if (!updated.isSettlementRoundoff && updated.affectsWalletBalance) {
            val targetSource = database.accounts().getById(updated.accountId)
            if (targetSource == null) {
                if (updated.accountId != previous.accountId) {
                    error("Choose a valid account")
                }
            } else if (updated.type == TransactionType.TRANSFER) {
                val destId = updated.destinationAccountId
                require(destId != null && destId > 0L && destId != updated.accountId) {
                    "Source and destination accounts must be valid and different for a transfer"
                }
                val targetDest = database.accounts().getById(destId) ?: error("Choose a valid destination account")
                require(
                    SliceAccountPolicy.canReceiveTransaction(
                        target = targetDest,
                        type = TransactionType.TRANSFER,
                        sourceAccount = targetSource,
                    )
                ) {
                    "Slice Atom pockets can only receive transfers from a non-Atom Slice savings account"
                }
            } else {
                val isExistingSystemInterest = previous.type == TransactionType.INCOME &&
                    updated.type == TransactionType.INCOME &&
                    previous.accountId == updated.accountId &&
                    SavingsInterestCalculator.isAutomatedInterestDescription(previous.description)
                val isExistingLegacyExpense = previous.type == TransactionType.EXPENSE &&
                    updated.type == TransactionType.EXPENSE &&
                    previous.accountId == updated.accountId
                if (!isExistingSystemInterest && !isExistingLegacyExpense) {
                    require(
                        SliceAccountPolicy.canReceiveTransaction(
                            target = targetSource,
                            type = updated.type,
                            isSystemInterest = isExistingSystemInterest,
                        )
                    ) {
                        if (updated.type == TransactionType.INCOME) {
                            "Slice Atom pockets cannot receive external income"
                        } else {
                            "Slice Atom pockets cannot have direct external expenses"
                        }
                    }
                }
            }
        }

        // Collect all balance adjustments by account ID, then apply them at the end.
        val adjustments = mutableMapOf<Long, Long>()
        fun adjust(accountId: Long, delta: Long) {
            val prior = adjustments[accountId] ?: 0L
            adjustments[accountId] = if (isLinkedSettlement || linkingSettlement) Math.addExact(prior, delta) else prior + delta
        }
        val updatedAffectsBalance = if (isLinkedSettlement) wasInBalanceBefore else updated.walletEffect(null).requireKnown()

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
            val prevDstId = previous.destinationAccountId
            val isPrevTwoLegTransfer = previous.type == TransactionType.TRANSFER &&
                prevDstId != null && prevDstId > 0L && prevDstId != previous.accountId
            if (prevSource != null) {
                if (previous.type == TransactionType.TRANSFER) {
                    if (isPrevTwoLegTransfer) {
                        val srcDelta = if (prevSource.isCreditCard) previous.amountPaise else -previous.amountPaise
                        adjust(prevSource.id, -srcDelta)
                    }
                } else {
                    adjust(prevSource.id, -incExpDelta(prevSource, previous))
                }
            }
            if (isPrevTwoLegTransfer) {
                val prevDest = database.accounts().getById(prevDstId)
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
                val balance = if (isLinkedSettlement || linkingSettlement) Math.addExact(acct.balancePaise, delta) else acct.balancePaise + delta
                database.updateSyncedAccount(acct.copy(balancePaise = balance))
            }
        }

        if (previous.isLoanRepayment) {
            previous.originalExpenseId?.let { database.loans().getById(it) }?.let { loan ->
                database.updateSyncedLoan(
                    loan.copy(
                        currentOutstandingPaise = loan.currentOutstandingPaise + previous.amountPaise,
                        principalPaidPaise = (loan.principalPaidPaise - previous.amountPaise).coerceAtLeast(0L)
                    )
                )
            }
        }
        if (updated.isLoanRepayment) {
            updated.originalExpenseId?.let { database.loans().getById(it) }?.let { loan ->
                database.updateSyncedLoan(
                    loan.copy(
                        currentOutstandingPaise = loan.currentOutstandingPaise - updated.amountPaise,
                        principalPaidPaise = loan.principalPaidPaise + updated.amountPaise
                    )
                )
            }
        }

        val persistedUpdated = database.updateSyncedTransaction(updated)
        val existingCardPayment = database.cardPayments().getByTransactionId(previous.id)
        if (existingCardPayment != null) {
            val updatedDestAccount = if (updated.type == TransactionType.TRANSFER) {
                updated.destinationAccountId?.let { database.accounts().getById(it) }
            } else null
            if (updated.type == TransactionType.TRANSFER &&
                updatedDestAccount?.isCreditCard == true &&
                updated.accountId != updatedDestAccount.id
            ) {
                database.updateSyncedCardPayment(
                    existingCardPayment.copy(
                        cardAccountId = updatedDestAccount.id,
                        sourceAccountId = updated.accountId,
                        amountPaise = updated.amountPaise,
                        dateEpochDay = updated.dateEpochDay,
                    )
                )
            } else if (existingCardPayment.sourceAccountId == 0L &&
                updated.type == TransactionType.INCOME &&
                updated.destinationAccountId == null &&
                database.accounts().getById(updated.accountId)?.isCreditCard == true
            ) {
                database.updateSyncedCardPayment(
                    existingCardPayment.copy(
                        cardAccountId = updated.accountId,
                        amountPaise = updated.amountPaise,
                        dateEpochDay = updated.dateEpochDay,
                    )
                )
            } else {
                database.smartDeleteCardPaymentsByTransaction(previous.id)
            }
        }
        if ((previous.isShared || updated.isShared) && links.originRows.isEmpty()) {
            reconcileSharedRecovery(previous.id, updated)
        }
        if (!previous.isSettlementRoundoff && linkedPersonName != null) {
            if (previous.amountPaise != updated.amountPaise) {
                settlementManager.reverseSettlementAllocationsForTransaction(previous, links)
                val direction = if (updated.type == TransactionType.INCOME) OwedDirection.OWED_TO_ME else OwedDirection.I_OWE
                val resolvedSourceId = settlementManager.allocateSettlementFifo(
                    tx = updated,
                    personName = linkedPersonName,
                    targetDirection = direction,
                    affectedAccountBalance = wasInBalanceBefore,
                )
                if (persistedUpdated.originalExpenseId != resolvedSourceId) {
                    database.updateSyncedTransaction(persistedUpdated.copy(originalExpenseId = resolvedSourceId))
                }
            } else if (previous.dateEpochDay != updated.dateEpochDay) {
                for (alloc in existingAllocations) {
                    database.updateSyncedSettlementAllocation(
                        alloc.copy(dateEpochDay = updated.dateEpochDay)
                    )
                }
                for (row in links.originRows) {
                    database.updateSyncedOwed(row.copy(dateEpochDay = updated.dateEpochDay))
                }
            }
        }

        if (!updated.isSettlementRoundoff && updated.affectsWalletBalance &&
            !(updated.type == TransactionType.INCOME && SavingsInterestCalculator.isAutomatedInterestDescription(updated.description))
        ) {
            val earliestEpochDay = minOf(previous.dateEpochDay, updated.dateEpochDay)
            setOfNotNull(
                previous.accountId.takeIf { it > 0L },
                previous.destinationAccountId,
                updated.accountId.takeIf { it > 0L },
                updated.destinationAccountId
            ).forEach { affectedId ->
                recalculateSliceAccountInterestIfNeeded(affectedId, earliestEpochDay)
            }
        }
    }

    private suspend fun reconcileSharedRecovery(previousId: Long, updated: TransactionEntity) {
        if (updated.type != TransactionType.EXPENSE || !updated.isShared) {
            val staleAll = database.owed().getBySourceTransactionId(previousId)
            staleAll.forEach { settlementManager.removeAllocationsForOwed(it.id) }
            database.smartDeleteOwedBySourceTransaction(previousId)
            return
        }
        val targets = buildOwedEntities(updated)
        val existingRemaining = database.owed().getBySourceTransactionId(previousId).toMutableList()
        for (target in targets) {
            val matchIndex = existingRemaining.indexOfFirst {
                it.direction == target.direction &&
                    normalizePersonName(it.personName) == normalizePersonName(target.personName)
            }
            if (matchIndex >= 0) {
                val existing = existingRemaining.removeAt(matchIndex)
                val preservedRepaid = existing.repaidAmountPaise.coerceIn(0L, target.originalAmountPaise)
                val remaining = (target.originalAmountPaise - preservedRepaid).coerceAtLeast(0L)
                database.updateSyncedOwed(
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
                notifySyncMutation(SyncTables.OWED)
            }
        }
        for (stale in existingRemaining) {
            settlementManager.removeAllocationsForOwed(stale.id)
            database.smartDeleteOwed(stale)
        }
    }

    private suspend fun recordSharedRecovery(transaction: TransactionEntity) {
        val entries = buildOwedEntities(transaction)
        for (entry in entries) {
            database.owed().insert(entry)
        }
        if (entries.isNotEmpty()) notifySyncMutation(SyncTables.OWED)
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
        bank: String = "",
        isSliceAtom: Boolean = false,
        parentAccountId: Long? = null,
    ) = database.withTransaction {
        val sanitizedMinBalance = if (isCreditCard) 0L else minimumBalancePaise.coerceAtLeast(0L)
        val sanitizedIsAtom = !isCreditCard && isSliceAtom
        val resolvedParentId = if (sanitizedIsAtom) {
            resolveSliceParent(parentAccountId)
        } else {
            null
        }
        database.accounts().insert(
            AccountEntity(
                name = name,
                bank = bank,
                maskedNumber = maskedNumber,
                balancePaise = openingPaise,
                isCreditCard = isCreditCard,
                creditLimitPaise = creditLimitPaise,
                statementCycleDay = statementCycleDay,
                dueDay = dueDay,
                minimumBalancePaise = sanitizedMinBalance,
                isSliceAtom = sanitizedIsAtom,
                parentAccountId = resolvedParentId,
            )
        ).also { notifySyncMutation(SyncTables.ACCOUNTS) }
    }

    suspend fun addCategory(name: String, income: Boolean, colorHex: String? = null, iconName: String? = null, recordAsIncome: Boolean = true) {
        database.categories().insert(
            CategoryEntity(
                name = name,
                isIncomeCategory = income,
                colorHex = colorHex,
                iconName = iconName,
                recordAsIncome = recordAsIncome,
                // User-created custom categories never claim canonical seeded externalKey values.
                externalKey = null,
            )
        )
        notifySyncMutation(SyncTables.CATEGORIES)
    }

    suspend fun updateAccount(account: AccountEntity) = database.withTransaction {
        val previous = database.accounts().getById(account.id) ?: error("Account not found")
        require(account.name.isNotBlank()) { "Account name cannot be blank" }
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
                if (previous.interestRateBps != account.interestRateBps) {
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
        val sanitizedIsSliceAtom = !account.isCreditCard && account.isSliceAtom
        val resolvedParentAccountId = if (sanitizedIsSliceAtom) {
            resolveSliceParent(account.parentAccountId, excludeAccountId = account.id)
        } else {
            null
        }
        database.updateSyncedAccount(
            account.copy(
                minimumBalancePaise = sanitizedMinBalance,
                interestCalculationMethod = InterestCalculationMethod.DAILY.name,
                interestCreditFrequency = effectiveFrequency,
                lastInterestPostingEpochDay = baselineInterestDay,
                interestRateSchedule = effectiveSchedule,
                isSliceAtom = sanitizedIsSliceAtom,
                parentAccountId = resolvedParentAccountId,
                syncId = previous.syncId,
                syncStatus = previous.syncStatus,
                updatedAt = previous.updatedAt,
                serverUpdatedAt = previous.serverUpdatedAt,
                deletedAt = previous.deletedAt,
            )
        )
    }

    private suspend fun resolveSliceParent(parentId: Long?, excludeAccountId: Long? = null): Long? =
        parentId?.takeIf { it != excludeAccountId }
            ?.let { database.accounts().getById(it) }
            ?.takeIf(SliceAccountPolicy::isMainSliceSavingsAccount)?.id
            ?: SliceAccountPolicy.findPrimaryMainSliceAccount(
                database.accounts().getMainSliceAccounts(), excludeAccountId = excludeAccountId,
            )?.id

    suspend fun deleteAccount(account: AccountEntity): Boolean = database.withTransaction {
        if (database.accounts().transactionCount(account.id) > 0 ||
            database.fixedDeposits().activeCountForAccount(account.id) > 0 ||
            database.accounts().recurringCount(account.id) > 0) return@withTransaction false
        database.accounts().getChildren(account.id)
            .forEach { child -> database.updateSyncedAccount(child.copy(parentAccountId = null)) }
        database.smartDeleteAccount(account)
        true
    }

    suspend fun updateCategory(category: CategoryEntity) = database.withTransaction {
        val previous = database.categories().getById(category.id) ?: error("Category not found")
        val cleanName = category.name.trim()
        require(cleanName.isNotBlank()) { "Category name cannot be blank" }
        val toSave = category.copy(
            name = cleanName,
            externalKey = (category.externalKey.nullIfBlank() ?: previous.externalKey).nullIfBlank(),
            syncId = previous.syncId,
            syncStatus = previous.syncStatus,
            updatedAt = previous.updatedAt,
            serverUpdatedAt = previous.serverUpdatedAt,
            deletedAt = previous.deletedAt,
        )
        database.updateSyncedCategory(toSave)
        if (toSave.isIncomeCategory) {
            database.transactions().updateRecordAsIncomeForCategory(
                categoryId = toSave.id,
                recordAsIncome = toSave.recordAsIncome,
                nowMs = System.currentTimeMillis(),
            )
            notifySyncMutation(SyncTables.TRANSACTIONS)
        }
    }

    suspend fun deleteCategory(category: CategoryEntity): Boolean = database.withTransaction {
        if (category.isSystemFallback || category.isSystemCategory) return@withTransaction false
        val hasTransactions = database.categories().transactionCount(category.id) > 0
        val hasBudgets = database.categories().budgetCount(category.id) > 0
        val hasRecurring = database.categories().recurringCount(category.id) > 0
        val hasDirtyTombstoneRefs = database.syncQueries().hasDirtyCategoryReferences(category.id)

        if (hasTransactions || hasBudgets || hasRecurring || hasDirtyTombstoneRefs) {
            database.updateSyncedCategory(category.copy(isDisabled = true))
            return@withTransaction true
        }
        val activeRulesReferencing = database.merchantRules().getByCategoryId(category.id)
        if (activeRulesReferencing.isNotEmpty()) {
            val allCategories = database.categories().getByDirectionExcluding(category.isIncomeCategory, category.id)
            val fallbackId = DataHealthAuditor.resolveFallbackCategory(
                isIncome = category.isIncomeCategory,
                allCategories = allCategories,
            )?.id ?: 0L
            val now = System.currentTimeMillis()
            var updatedAnyRule = false
            for (rule in activeRulesReferencing) {
                val targetCatId = if (rule.defaultType == TransactionType.TRANSFER) 0L else fallbackId
                database.merchantRules().upsert(
                    rule.copy(
                        categoryId = targetCatId,
                        lastUpdatedAt = now,
                        updatedAt = now,
                        syncStatus = rule.syncStatus.nextOnLocalUpdate(),
                    )
                )
                updatedAnyRule = true
            }
            if (updatedAnyRule) {
                notifySyncMutation(SyncTables.MERCHANT_RULES)
            }
        }
        database.smartDeleteCategory(category)
        true
    }

    suspend fun saveBudget(categoryId: Long, monthKey: String, limitPaise: Long) = database.withTransaction {
        require(limitPaise >= 0L) { "Budget limit cannot be negative" }
        database.categories().getById(categoryId) ?: error("Category not found")
        val existing = database.budgets().find(categoryId, monthKey)
        if (existing == null) {
            database.budgets().insert(BudgetEntity(categoryId = categoryId, monthKey = monthKey, limitPaise = limitPaise))
            notifySyncMutation(SyncTables.BUDGETS)
        } else database.updateSyncedBudget(existing.copy(limitPaise = limitPaise))
    }

    /** Carries budget limits forward, never spending: every month begins with zero usage. */
    suspend fun ensureBudgetMonth(monthKey: String) = database.withTransaction {
        if (database.budgets().forMonth(monthKey).isNotEmpty()) return@withTransaction
        val previousMonth = database.budgets().latestMonthBefore(monthKey) ?: return@withTransaction
        val previousBudgets = database.budgets().forMonth(previousMonth)
        previousBudgets.forEach { previous ->
            database.budgets().insert(
                BudgetEntity(
                    categoryId = previous.categoryId,
                    monthKey = monthKey,
                    limitPaise = previous.limitPaise,
                )
            )
        }
        if (previousBudgets.isNotEmpty()) notifySyncMutation(SyncTables.BUDGETS)
    }

    suspend fun deleteBudget(budget: BudgetEntity) = database.smartDeleteBudget(budget)

    suspend fun addLoan(loan: LoanEntity) = database.loans().insert(loan).also { notifySyncMutation(SyncTables.LOANS) }
    suspend fun addOwed(owed: OwedEntity) = database.withTransaction {
        require(database.people().getByNormalizedName(normalizePersonName(owed.personName))?.isActive == true) {
            "Choose an active person from Shared Expenses"
        }
        database.owed().insert(owed).also { notifySyncMutation(SyncTables.OWED) }
    }

    /**
     * Updates loan metadata and principal figures in-place without creating, modifying,
     * or deleting any [TransactionEntity] or modifying any [AccountEntity.balancePaise].
     */
    suspend fun updateLoanDetails(
        loanId: Long,
        name: String,
        originalPrincipalPaise: Long,
        principalPaidPaise: Long,
        interestRateBps: Int,
        emiPaise: Long,
        nextDueEpochDay: Long,
        remainingTenureMonths: Int,
        interestPaidPaise: Long,
        includeInNetWorth: Boolean,
        expectedOutstandingPaise: Long? = null,
    ): LoanEntity = database.withTransaction {
        val existing = database.loans().getById(loanId) ?: error("Loan not found")
        val cleanName = name.trim()
        require(cleanName.isNotBlank()) { "Loan name cannot be blank" }
        require(originalPrincipalPaise > 0L) { "Total principal must be greater than zero" }
        require(principalPaidPaise >= 0L) { "Paid principal cannot be negative" }
        require(principalPaidPaise <= originalPrincipalPaise) { "Paid principal cannot exceed total principal" }
        require(interestRateBps >= 0) { "Interest rate cannot be negative" }
        require(emiPaise >= 0L) { "EMI cannot be negative" }
        require(remainingTenureMonths >= 0) { "Remaining tenure cannot be negative" }
        require(interestPaidPaise >= 0L) { "Interest paid cannot be negative" }
        val outstandingPaise = originalPrincipalPaise - principalPaidPaise
        if (expectedOutstandingPaise != null) {
            require(expectedOutstandingPaise == outstandingPaise) {
                "Outstanding principal must equal total principal minus paid principal"
            }
        }
        val updated = existing.copy(
            name = cleanName,
            originalPrincipalPaise = originalPrincipalPaise,
            currentOutstandingPaise = outstandingPaise,
            interestRateBps = interestRateBps,
            emiPaise = emiPaise,
            nextDueEpochDay = nextDueEpochDay,
            remainingTenureMonths = remainingTenureMonths,
            principalPaidPaise = principalPaidPaise,
            interestPaidPaise = interestPaidPaise,
            includeInNetWorth = includeInNetWorth,
        )
        database.updateSyncedLoan(updated)
    }

    suspend fun updateLoanDetails(loan: LoanEntity): LoanEntity = updateLoanDetails(
        loanId = loan.id,
        name = loan.name,
        originalPrincipalPaise = loan.originalPrincipalPaise,
        principalPaidPaise = loan.principalPaidPaise,
        interestRateBps = loan.interestRateBps,
        emiPaise = loan.emiPaise,
        nextDueEpochDay = loan.nextDueEpochDay,
        remainingTenureMonths = loan.remainingTenureMonths,
        interestPaidPaise = loan.interestPaidPaise,
        includeInNetWorth = loan.includeInNetWorth,
        expectedOutstandingPaise = loan.currentOutstandingPaise,
    )

    suspend fun updateLoan(loan: LoanEntity) {
        updateLoanDetails(loan)
    }

    suspend fun deleteLoan(loan: LoanEntity) = database.withTransaction {
        val current = database.loans().getById(loan.id) ?: return@withTransaction
        database.transactions().getByOriginalExpenseId(current.id)
            .filter { it.isLoanRepayment }
            .forEach { repaymentTx ->
                database.updateSyncedTransaction(repaymentTx.copy(originalExpenseId = null))
            }
        database.smartDeleteLoan(current)
    }
    suspend fun updateOwed(owed: OwedEntity) = database.withTransaction {
        val previous = database.owed().getById(owed.id) ?: error("Owed entry not found")
        settlementManager.requireEditableObligation(previous)
        settlementManager.requireEditableObligation(owed)
        val cleanPersonName = cleanPersonDisplayName(owed.personName)
        require(cleanPersonName.isNotBlank()) { "Person name cannot be blank" }
        val nextKey = normalizePersonName(cleanPersonName)
        require(nextKey != "you" && nextKey != "me") { "Person name cannot be 'You' or 'Me'" }
        require(owed.amountPaise >= 0L && owed.originalAmountPaise >= 0L && owed.repaidAmountPaise >= 0L) {
            "Owed amounts cannot be negative"
        }
        val prevKey = normalizePersonName(previous.personName)
        if (nextKey != prevKey || cleanPersonName != previous.personName) {
            val hasAllocations = previous.repaidAmountPaise > 0L ||
                database.settlementAllocations().getByOwedId(previous.id).isNotEmpty()
            require(!hasAllocations && previous.sourceTransactionId == null) {
                "Use Rename person to update counterparty names on shared or settled obligations"
            }
            ensurePerson(cleanPersonName)
        }
        database.updateSyncedOwed(
            owed.copy(
                personName = cleanPersonName,
                syncId = previous.syncId,
                syncStatus = previous.syncStatus,
                updatedAt = previous.updatedAt,
                serverUpdatedAt = previous.serverUpdatedAt,
                deletedAt = previous.deletedAt,
            )
        )
    }
    suspend fun deleteOwed(owed: OwedEntity) = database.withTransaction {
        val current = database.owed().getById(owed.id) ?: return@withTransaction
        settlementManager.requireEditableObligation(current)
        settlementManager.removeAllocationsForOwed(current.id)
        database.smartDeleteOwed(current)
    }

    /** Deliver the same command again if acknowledgement is lost. */
    internal suspend fun confirmSettlement(command: SettlementCommand) = settlementManager.confirm(command)

    // One-shot calls are always new payments. Retryable callers must use confirmSettlement.
    suspend fun settleOwed(
        owedId: Long,
        amountPaise: Long,
        accountId: Long,
        dateEpochDay: Long = LocalDate.now().toEpochDay(),
        settlementNote: String = ""
    ): Long = settlementManager.settleOwed(owedId, amountPaise, accountId, dateEpochDay, settlementNote)

    suspend fun settleOwed(owed: OwedEntity, amountPaise: Long) =
        settlementManager.settleOwed(owed, amountPaise)

    suspend fun settlePersonNet(
        normalizedPersonName: String,
        amountPaise: Long,
        accountId: Long,
        dateEpochDay: Long = LocalDate.now().toEpochDay(),
        settlementNote: String = ""
    ): Long = settlementManager.settlePersonNet(normalizedPersonName, amountPaise, accountId, dateEpochDay, settlementNote)

    suspend fun settlePersonWithRoundOff(
        normalizedPersonName: String,
        actualAmountPaise: Long,
        accountId: Long?,
        dateEpochDay: Long = LocalDate.now().toEpochDay(),
        settlementNote: String = "",
    ): SettlementRoundOffResult = settlementManager.settlePersonWithRoundOff(
        normalizedPersonName = normalizedPersonName,
        actualAmountPaise = actualAmountPaise,
        accountId = accountId,
        dateEpochDay = dateEpochDay,
        settlementNote = settlementNote,
    )

    suspend fun settleOwedWithRoundOff(
        owedId: Long,
        actualAmountPaise: Long,
        accountId: Long?,
        dateEpochDay: Long = LocalDate.now().toEpochDay(),
        settlementNote: String = "",
    ): SettlementRoundOffResult = settlementManager.settleOwedWithRoundOff(
        owedId = owedId,
        actualAmountPaise = actualAmountPaise,
        accountId = accountId,
        dateEpochDay = dateEpochDay,
        settlementNote = settlementNote,
    )

    suspend fun squareOffPersonBalances(normalizedPersonName: String): Int =
        settlementManager.squareOffPersonBalances(normalizedPersonName)

    suspend fun linkTransactionToSettlement(
        transactionId: Long,
        personId: Long,
        excludeFromCalculations: Boolean = true,
    ): Long = settlementManager.linkTransactionToSettlement(transactionId, personId, excludeFromCalculations)

    suspend fun unlinkTransactionFromSettlement(transactionId: Long): Boolean =
        settlementManager.unlinkTransactionFromSettlement(transactionId)

    suspend fun unlinkSettlementFromTransaction(transactionId: Long): Boolean =
        settlementManager.unlinkTransactionFromSettlement(transactionId)

    suspend fun findEligibleTransactionsForSettlement(
        personId: Long,
        today: LocalDate = LocalDate.now(),
    ): List<EligibleSettlementTransaction> = settlementManager.findEligibleTransactionsForSettlement(personId, today)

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
        require(!account.isSliceAtom) { "Loan repayment cannot be paid from a Slice Atom pocket" }

        val newOutstanding = loan.currentOutstandingPaise - amountPaise
        val newPaidPrincipal = loan.principalPaidPaise + amountPaise
        database.updateSyncedLoan(
            loan.copy(
                currentOutstandingPaise = newOutstanding,
                principalPaidPaise = newPaidPrincipal
            )
        )

        // Deduct payment from selected account
        database.updateSyncedAccount(account.copy(balancePaise = account.balancePaise - amountPaise))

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
        notifySyncMutation(SyncTables.TRANSACTIONS)
        recalculateSliceAccountInterestIfNeeded(accountId, dateEpochDay)
        txId
    }

    suspend fun postSavingsInterest(
        accountId: Long,
        amountPaise: Long,
        postingDateEpochDay: Long = LocalDate.now().toEpochDay(),
        calculationPeriodStartEpochDay: Long = postingDateEpochDay,
        calculationPeriodEndEpochDay: Long = calculationPeriodStartEpochDay
    ): Long = interestEngine.postSavingsInterest(
        accountId = accountId,
        amountPaise = amountPaise,
        postingDateEpochDay = postingDateEpochDay,
        calculationPeriodStartEpochDay = calculationPeriodStartEpochDay,
        calculationPeriodEndEpochDay = calculationPeriodEndEpochDay,
    )

    suspend fun previewMissingDailyInterest(
        accountId: Long,
        fromEpochDay: Long? = null,
        today: LocalDate = LocalDate.now(),
    ): InterestBackfillPreview = interestEngine.previewMissingDailyInterest(accountId, fromEpochDay, today)

    suspend fun recalculateAndBackfillInterest(
        accountId: Long,
        fromEpochDay: Long? = null,
        fixShiftedDates: Boolean = true,
        today: LocalDate = LocalDate.now(),
    ): InterestBackfillResult = interestEngine.recalculateAndBackfillInterest(accountId, fromEpochDay, fixShiftedDates, today)

    suspend fun auditDataHealth(today: LocalDate = LocalDate.now()): DataHealthReport =
        dataHealthRepairManager.auditDataHealth(today)

    suspend fun repairDataHealth(today: LocalDate = LocalDate.now()): DataHealthRepairSummary =
        dataHealthRepairManager.repairDataHealth(today)

    suspend fun deleteUnpairedCardPayment(cardPaymentId: Long): Boolean =
        dataHealthRepairManager.deleteUnpairedCardPayment(cardPaymentId)

    suspend fun backfillUnpairedCardPayment(cardPaymentId: Long): Long? =
        dataHealthRepairManager.backfillUnpairedCardPayment(cardPaymentId)

    suspend fun processDueSavingsInterest(today: LocalDate = LocalDate.now()): Int =
        interestEngine.processDueSavingsInterest(today)

    suspend fun recalculateSliceInterestFrom(
        accountId: Long,
        fromEpochDay: Long,
        today: LocalDate = LocalDate.now()
    ): Int = interestEngine.recalculateSliceInterestFrom(accountId, fromEpochDay, today)

    internal suspend fun recalculateSliceAccountInterestIfNeeded(
        accountId: Long?,
        fromEpochDay: Long,
        today: LocalDate = LocalDate.now()
    ): Int = interestEngine.recalculateSliceAccountInterestIfNeeded(accountId, fromEpochDay, today)

    suspend fun payCard(cardId: Long, sourceId: Long, amountPaise: Long, dateEpochDay: Long) = database.withTransaction {
        val card = database.accounts().getById(cardId) ?: error("Card not found")
        val source = database.accounts().getById(sourceId) ?: error("Payment account not found")
        require(card.isCreditCard && !source.isCreditCard && !source.isSliceAtom && amountPaise > 0 && amountPaise <= card.balancePaise) { "Invalid payment" }
        database.updateSyncedAccount(card.copy(balancePaise = card.balancePaise - amountPaise))
        database.updateSyncedAccount(source.copy(balancePaise = source.balancePaise - amountPaise))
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
        notifySyncMutation(SyncTables.TRANSACTIONS)
        notifySyncMutation(SyncTables.CARD_PAYMENTS)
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
    ): Long = fdAndRecurringManager.addFixedDeposit(
        name = name,
        linkedAccountId = linkedAccountId,
        principalPaise = principalPaise,
        interestRateBps = interestRateBps,
        startDateEpochDay = startDateEpochDay,
        maturityDateEpochDay = maturityDateEpochDay,
        maturityAmountPaise = maturityAmountPaise,
        description = description,
        compoundingFrequency = compoundingFrequency,
        isExisting = isExisting,
    )

    suspend fun updateFixedDeposit(fd: FixedDepositEntity) = fdAndRecurringManager.updateFixedDeposit(fd)

    suspend fun deleteFixedDeposit(fd: FixedDepositEntity) = fdAndRecurringManager.deleteFixedDeposit(fd)

    suspend fun matureFixedDeposit(fdId: Long, maturityEpochDay: Long = LocalDate.now().toEpochDay()): Boolean =
        fdAndRecurringManager.matureFixedDeposit(fdId, maturityEpochDay)

    suspend fun matureDueDeposits(todayEpochDay: Long = LocalDate.now().toEpochDay()): Int =
        fdAndRecurringManager.matureDueDeposits(todayEpochDay)

    suspend fun matureDueDepositsWithDetails(todayEpochDay: Long = LocalDate.now().toEpochDay()): List<FixedDepositEntity> =
        fdAndRecurringManager.matureDueDepositsWithDetails(todayEpochDay)

    suspend fun addRecurringTransaction(
        schedule: RecurringTransactionEntity,
        todayEpochDay: Long = LocalDate.now().toEpochDay()
    ): Long = fdAndRecurringManager.addRecurringTransaction(schedule, todayEpochDay)

    suspend fun updateTransactionAndAddRecurring(
        transaction: TransactionEntity,
        schedule: RecurringTransactionEntity,
        todayEpochDay: Long = LocalDate.now().toEpochDay(),
    ): Long = database.withTransaction {
        updateTransactionInternal(transaction)
        val saved = database.transactions().getById(transaction.id) ?: error("Transaction not found")
        fdAndRecurringManager.addRecurringScheduleForExistingTransactionInternal(
            existingTransaction = saved,
            schedule = schedule,
            todayEpochDay = todayEpochDay,
        )
    }

    suspend fun updateRecurringTransaction(schedule: RecurringTransactionEntity) =
        fdAndRecurringManager.updateRecurringTransaction(schedule)

    suspend fun deleteRecurringTransaction(schedule: RecurringTransactionEntity) =
        fdAndRecurringManager.deleteRecurringTransaction(schedule)

    suspend fun toggleRecurringTransaction(id: Long, isEnabled: Boolean) =
        fdAndRecurringManager.toggleRecurringTransaction(id, isEnabled)

    suspend fun processDueRecurringTransactions(todayEpochDay: Long = LocalDate.now().toEpochDay()): Int =
        fdAndRecurringManager.processDueRecurringTransactions(todayEpochDay)

    internal suspend fun processDueRecurringTransactionsWithDetails(
        todayEpochDay: Long = LocalDate.now().toEpochDay(),
    ): RecurringProcessingResult = fdAndRecurringManager.processDueRecurringTransactionsWithDetails(todayEpochDay)

    companion object {
        internal fun resolveDefaultBackfillStartDate(
            account: AccountEntity,
            allTransactions: List<TransactionEntity>,
            frequency: InterestCreditFrequency,
            today: LocalDate,
        ): LocalDate? = SavingsInterestEngine.resolveDefaultBackfillStartDate(
            account = account,
            allTransactions = allTransactions,
            frequency = frequency,
            today = today,
        )

        internal fun buildDailyInterestBackfillPreview(
            account: AccountEntity,
            allTransactions: List<TransactionEntity>,
            settlementEffects: Map<Long, WalletEffect> = emptyMap(),
            explicitFromEpochDay: Long? = null,
            today: LocalDate = LocalDate.now(),
        ): InterestBackfillPreview = SavingsInterestEngine.buildDailyInterestBackfillPreview(
            account = account,
            allTransactions = allTransactions,
            settlementEffects = settlementEffects,
            explicitFromEpochDay = explicitFromEpochDay,
            today = today,
        )

        internal suspend fun recalculateSliceAccountInterest(
            database: SpendTrackDatabase,
            accountId: Long?,
            fromEpochDay: Long,
            today: LocalDate = LocalDate.now()
        ): Int = SavingsInterestEngine.recalculateSliceAccountInterest(
            database = database,
            accountId = accountId,
            fromEpochDay = fromEpochDay,
            today = today,
        )

        internal suspend fun processAccountDueInterest(
            database: SpendTrackDatabase,
            account: AccountEntity,
            allTransactions: MutableList<TransactionEntity>,
            initialCategoryId: Long?,
            today: LocalDate,
            explicitScanStartDate: LocalDate? = null,
            additionalSettlementEffects: Map<Long, WalletEffect>? = null,
        ): Pair<Int, Long?> = SavingsInterestEngine.processAccountDueInterest(
            database = database,
            account = account,
            allTransactions = allTransactions,
            initialCategoryId = initialCategoryId,
            today = today,
            explicitScanStartDate = explicitScanStartDate,
            additionalSettlementEffects = additionalSettlementEffects,
        )
    }
}
