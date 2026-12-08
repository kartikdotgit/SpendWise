package com.spendtrack.app.data.repository

import androidx.room.withTransaction
import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.CompoundingFrequency
import com.spendtrack.app.data.local.FixedDepositEntity
import com.spendtrack.app.data.local.FixedDepositStatus
import com.spendtrack.app.data.local.RecurringOccurrenceEntity
import com.spendtrack.app.data.local.RecurringTransactionEntity
import com.spendtrack.app.data.local.RecurringTransactionScheduler
import com.spendtrack.app.data.local.SpendTrackDatabase
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.sync.*
import java.time.LocalDate

internal data class RecurringProcessingResult(
    val generatedCount: Int,
    val processedScheduleIds: List<Long>,
)

/**
 * Collaborator managing Fixed Deposit lifecycles (principal locking and maturity crediting)
 * and automated recurring transaction schedules.
 */
internal class FixedDepositAndRecurringManager(
    private val database: SpendTrackDatabase,
    private val addTransactionFn: suspend (TransactionEntity) -> Long,
    private val onBalanceHistoryChanged: suspend (Long?, Long) -> Unit,
) {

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
        isExisting: Boolean = false,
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
            database.updateSyncedAccount(account.copy(balancePaise = account.balancePaise - principalPaise))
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
        ).also { notifySyncMutation(SyncTables.FIXED_DEPOSITS) }
    }

    suspend fun updateFixedDeposit(fd: FixedDepositEntity) = database.withTransaction {
        val previous = database.fixedDeposits().getById(fd.id) ?: error("Deposit not found")
        if (previous.status == FixedDepositStatus.MATURED) {
            database.updateSyncedFixedDeposit(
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

        when {
            !previous.isExisting && !fd.isExisting -> {
                if (previous.linkedAccountId == fd.linkedAccountId) {
                    val account = database.accounts().getById(fd.linkedAccountId) ?: error("Account not found")
                    require(!account.isCreditCard) { "Fixed deposits cannot be linked to credit cards" }
                    val diff = fd.principalPaise - previous.principalPaise
                    if (diff > 0) {
                        require(account.balancePaise >= diff) { "Insufficient account balance" }
                    }
                    database.updateSyncedAccount(account.copy(balancePaise = account.balancePaise - diff))
                } else {
                    val oldAccount = database.accounts().getById(previous.linkedAccountId) ?: error("Previous account not found")
                    val newAccount = database.accounts().getById(fd.linkedAccountId) ?: error("New account not found")
                    require(!newAccount.isCreditCard) { "Fixed deposits cannot be linked to credit cards" }
                    require(newAccount.balancePaise >= fd.principalPaise) { "Insufficient account balance in new account" }
                    database.updateSyncedAccount(oldAccount.copy(balancePaise = oldAccount.balancePaise + previous.principalPaise))
                    database.updateSyncedAccount(newAccount.copy(balancePaise = newAccount.balancePaise - fd.principalPaise))
                }
            }
            !previous.isExisting && fd.isExisting -> {
                val oldAccount = database.accounts().getById(previous.linkedAccountId) ?: error("Previous account not found")
                database.updateSyncedAccount(oldAccount.copy(balancePaise = oldAccount.balancePaise + previous.principalPaise))
            }
            previous.isExisting && !fd.isExisting -> {
                val newAccount = database.accounts().getById(fd.linkedAccountId) ?: error("Account not found")
                require(!newAccount.isCreditCard) { "Fixed deposits cannot be linked to credit cards" }
                require(newAccount.balancePaise >= fd.principalPaise) { "Insufficient account balance" }
                database.updateSyncedAccount(newAccount.copy(balancePaise = newAccount.balancePaise - fd.principalPaise))
            }
        }
        database.updateSyncedFixedDeposit(
            fd.copy(
                name = fd.name.trim(),
                description = fd.description.trim(),
                syncId = previous.syncId,
                syncStatus = previous.syncStatus,
                updatedAt = previous.updatedAt,
                serverUpdatedAt = previous.serverUpdatedAt,
                deletedAt = previous.deletedAt,
            )
        )
    }

    suspend fun deleteFixedDeposit(fd: FixedDepositEntity) = database.withTransaction {
        val current = database.fixedDeposits().getById(fd.id) ?: return@withTransaction
        if (current.status == FixedDepositStatus.ACTIVE && !current.isExisting) {
            val account = database.accounts().getById(current.linkedAccountId)
            if (account != null) {
                database.updateSyncedAccount(account.copy(balancePaise = account.balancePaise + current.principalPaise))
            }
        }
        database.smartDeleteFixedDeposit(current)
    }

    suspend fun matureFixedDeposit(fdId: Long, maturityEpochDay: Long = LocalDate.now().toEpochDay()): Boolean = database.withTransaction {
        val fd = database.fixedDeposits().getById(fdId) ?: return@withTransaction false
        if (fd.status != FixedDepositStatus.ACTIVE) return@withTransaction false
        val account = database.accounts().getById(fd.linkedAccountId) ?: error("Linked account not found")

        val interestPaise = (fd.maturityAmountPaise - fd.principalPaise).coerceAtLeast(0L)
        if (interestPaise > 0L) {
            val expectedHash = "fd_maturity:${fd.syncId}"
            val alreadyPosted = runCatching { database.syncQueries().getTransactionByExternalHash(expectedHash) }
                .getOrNull()
                ?.takeIf { it.deletedAt == null } != null
            if (!alreadyPosted) {
                val category = database.ensureIncomeCategory(name = "Interest")
                database.transactions().insert(
                    TransactionEntity(
                        dateEpochDay = maturityEpochDay,
                        description = "FD Maturity Interest - ${fd.name}",
                        amountPaise = interestPaise,
                        categoryId = category.id,
                        accountId = account.id,
                        type = TransactionType.INCOME,
                        recordAsIncome = category.recordAsIncome,
                        externalHash = expectedHash,
                    )
                )
                notifySyncMutation(SyncTables.TRANSACTIONS)
            }
        }

        database.updateSyncedAccount(account.copy(balancePaise = account.balancePaise + fd.maturityAmountPaise))
        database.updateSyncedFixedDeposit(fd.copy(status = FixedDepositStatus.MATURED))
        onBalanceHistoryChanged(account.id, maturityEpochDay)
        true
    }

    suspend fun matureDueDeposits(todayEpochDay: Long = LocalDate.now().toEpochDay()): Int =
        matureDueDepositsWithDetails(todayEpochDay).size

    suspend fun matureDueDepositsWithDetails(
        todayEpochDay: Long = LocalDate.now().toEpochDay(),
    ): List<FixedDepositEntity> = database.withTransaction {
        val dueList = database.fixedDeposits().getDueActiveDeposits(todayEpochDay)
        val matured = mutableListOf<FixedDepositEntity>()
        for (due in dueList) {
            if (matureFixedDeposit(due.id, due.maturityDateEpochDay)) {
                matured.add(due.copy(status = FixedDepositStatus.MATURED))
            }
        }
        matured
    }

    suspend fun addRecurringTransaction(schedule: RecurringTransactionEntity, todayEpochDay: Long = LocalDate.now().toEpochDay()): Long = database.withTransaction {
        val id = database.recurringTransactions().insert(schedule)
        notifySyncMutation(SyncTables.RECURRING_TRANSACTIONS)
        val saved = schedule.copy(id = id)
        if (saved.isEnabled && saved.nextOccurrenceEpochDay <= todayEpochDay) {
            processDueRecurringSchedule(saved, todayEpochDay)
        }
        id
    }

    suspend fun updateRecurringTransaction(schedule: RecurringTransactionEntity) = database.withTransaction {
        val previous = database.recurringTransactions().getById(schedule.id)
        database.updateSyncedRecurringTransaction(
            schedule.copy(
                syncId = previous?.syncId ?: schedule.syncId,
                syncStatus = previous?.syncStatus ?: schedule.syncStatus,
                updatedAt = previous?.updatedAt ?: schedule.updatedAt,
                serverUpdatedAt = previous?.serverUpdatedAt ?: schedule.serverUpdatedAt,
                deletedAt = previous?.deletedAt ?: schedule.deletedAt,
            )
        )
    }

    suspend fun deleteRecurringTransaction(schedule: RecurringTransactionEntity) = database.withTransaction {
        // Deleting schedule does NOT delete historical transactions that were already generated
        database.smartDeleteRecurringOccurrencesForSchedule(schedule.id)
        database.smartDeleteRecurringTransaction(schedule)
    }

    suspend fun toggleRecurringTransaction(id: Long, isEnabled: Boolean) = database.withTransaction {
        val schedule = database.recurringTransactions().getById(id) ?: return@withTransaction
        database.updateSyncedRecurringTransaction(schedule.copy(isEnabled = isEnabled))
    }

    suspend fun processDueRecurringTransactions(todayEpochDay: Long = LocalDate.now().toEpochDay()): Int =
        processDueRecurringTransactionsWithDetails(todayEpochDay).generatedCount

    suspend fun processDueRecurringTransactionsWithDetails(
        todayEpochDay: Long = LocalDate.now().toEpochDay(),
    ): RecurringProcessingResult = database.withTransaction {
        val dueSchedules = database.recurringTransactions().getDueSchedules(todayEpochDay)
        var count = 0
        val processedIds = mutableListOf<Long>()
        for (schedule in dueSchedules) {
            val generated = processDueRecurringSchedule(schedule, todayEpochDay)
            count += generated
            processedIds.add(schedule.id)
        }
        RecurringProcessingResult(
            generatedCount = count,
            processedScheduleIds = processedIds,
        )
    }

    private suspend fun processDueRecurringSchedule(schedule: RecurringTransactionEntity, todayEpochDay: Long): Int {
        var generatedCount = 0
        var currentNext = schedule.nextOccurrenceEpochDay
        val startDate = LocalDate.ofEpochDay(schedule.startDateEpochDay)
        var updatedSchedule = schedule

        while (currentNext <= todayEpochDay && (schedule.endDateEpochDay == null || currentNext <= schedule.endDateEpochDay)) {
            val expectedHash = "recurring:${schedule.syncId}:$currentNext"
            val alreadyByHash = runCatching { database.syncQueries().getTransactionByExternalHash(expectedHash) }
                .getOrNull()
                ?.takeIf { it.deletedAt == null }
            val alreadyGenerated = database.recurringOccurrences().hasOccurrence(schedule.id, currentNext)
            if (!alreadyGenerated && alreadyByHash == null) {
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
                    externalHash = expectedHash,
                )
                val txId = addTransactionFn(transaction)
                database.recurringOccurrences().insert(
                    RecurringOccurrenceEntity(
                        scheduleId = schedule.id,
                        occurrenceEpochDay = currentNext,
                        transactionId = txId
                    )
                )
                notifySyncMutation(SyncTables.RECURRING_OCCURRENCES)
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

        database.updateSyncedRecurringTransaction(updatedSchedule)
        return generatedCount
    }
}
