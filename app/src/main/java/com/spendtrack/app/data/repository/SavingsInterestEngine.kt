package com.spendtrack.app.data.repository

import androidx.room.withTransaction
import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.InterestCalculationMethod
import com.spendtrack.app.data.local.InterestCreditFrequency
import com.spendtrack.app.data.local.SavingsInterestCalculator
import com.spendtrack.app.data.local.SavingsInterestPeriod
import com.spendtrack.app.data.local.SavingsInterestPeriods
import com.spendtrack.app.data.local.SliceAccountPolicy
import com.spendtrack.app.data.local.SpendTrackDatabase
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.sync.*
import kotlinx.coroutines.flow.first
import java.time.LocalDate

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

/**
 * Collaborator handling daily/periodic savings interest posting, Slice SFB recalculation,
 * date-alignment healing, and missing-day backfill previews.
 */
internal class SavingsInterestEngine(private val database: SpendTrackDatabase) {

    suspend fun postSavingsInterest(
        accountId: Long,
        amountPaise: Long,
        postingDateEpochDay: Long = LocalDate.now().toEpochDay(),
        calculationPeriodStartEpochDay: Long = postingDateEpochDay,
        calculationPeriodEndEpochDay: Long = calculationPeriodStartEpochDay,
    ): Long = database.withTransaction {
        val account = database.accounts().getById(accountId) ?: error("Account not found")
        require(!account.isCreditCard) { "Interest cannot be posted to a credit card" }
        require(
            SliceAccountPolicy.canReceiveTransaction(
                target = account,
                type = TransactionType.INCOME,
                isSystemInterest = true,
            )
        ) { "Account cannot receive system interest" }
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
            ?: database.categories().insert(
                CategoryEntity(
                    name = "Interest",
                    isIncomeCategory = true,
                    externalKey = DefaultCategoryKeys.externalKeyFor("Interest", isIncomeCategory = true),
                )
            ).also { notifySyncMutation(SyncTables.CATEGORIES) }
        val recordAsIncome = existingInterestCategory?.recordAsIncome ?: true

        val updatedCursor = maxOf(account.lastInterestPostingEpochDay ?: Long.MIN_VALUE, calculationPeriodEndEpochDay)
        database.updateSyncedAccount(
            account.copy(
                balancePaise = account.balancePaise + amountPaise,
                lastInterestPostingEpochDay = updatedCursor
            )
        )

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
        database.transactions().insert(tx).also { notifySyncMutation(SyncTables.TRANSACTIONS) }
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

    internal suspend fun recalculateAndBackfillInterestInternal(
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
                    database.updateSyncedTransaction(repaired)
                    allTransactions[index] = repaired
                    fixedDatesCount++
                }
            }
        }

        val normalizedAccount = if (isSliceAccount && account.interestCreditFrequency != InterestCreditFrequency.DAILY.name) {
            account.copy(interestCreditFrequency = InterestCreditFrequency.DAILY.name).also {
                database.updateSyncedAccount(it)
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
        today: LocalDate = LocalDate.now(),
    ): Int = database.withTransaction {
        recalculateSliceAccountInterestIfNeeded(accountId, fromEpochDay, today)
    }

    suspend fun recalculateSliceAccountInterestIfNeeded(
        accountId: Long?,
        fromEpochDay: Long,
        today: LocalDate = LocalDate.now(),
    ): Int = recalculateSliceAccountInterest(database, accountId, fromEpochDay, today)

    companion object {
        private fun buildDailyInterestAccountTransactions(
            account: AccountEntity,
            allTransactions: List<TransactionEntity>,
            isSliceAccount: Boolean,
            settlementTxIds: Set<Long>,
        ): List<TransactionEntity> = allTransactions.asSequence()
            .filter { tx ->
                if (!tx.affectsWalletBalance || tx.isSettlementRoundoff) return@filter false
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
                .filter {
                    it.affectsWalletBalance && !it.isSettlementRoundoff &&
                        (it.accountId == account.id || it.destinationAccountId == account.id)
                }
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
                    val (interestPaise, nextRem) = SavingsInterestCalculator.calculateDailyAccrualPaiseForAccount(
                        account = account,
                        balancePaise = dayBal,
                        accrualDate = cursor,
                        isSliceAccount = isSliceAccount,
                        subPaisaRemainder = subPaisaRemainder,
                    )
                    subPaisaRemainder = nextRem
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
                        SavingsInterestCalculator.propagateCreditedInterest(
                            dailyBalances = dailyBalances,
                            postDateEpochDay = postDate.toEpochDay(),
                            throughEpochDay = through.toEpochDay(),
                            interestPaise = interestPaise,
                        )
                    }
                } else if (!isSliceAccount && dayBal > 0L) {
                    subPaisaRemainder = SavingsInterestCalculator.calculateSubPaisaRemainderAfterExistingCredit(
                        balancePaise = dayBal,
                        account = account,
                        accrualDate = cursor,
                        existingAmountPaise = existingTx.amountPaise,
                    )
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
            today: LocalDate = LocalDate.now(),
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
                database.smartDeleteTransaction(interestTx)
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
            database.updateSyncedAccount(refreshedAccount)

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
            if (!SliceAccountPolicy.canReceiveTransaction(account, TransactionType.INCOME, isSystemInterest = true)) {
                return 0 to initialCategoryId
            }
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
                val preScanDate = nextDay.minusDays(1)
                val prevBal = dailyBalances[preScanDate.toEpochDay()] ?: account.balancePaise
                val prevTx = existingInterestByAccrualEpochDay[preScanDate.toEpochDay()]
                if (prevTx != null && prevBal > 0L) {
                    subPaisaRemainder = SavingsInterestCalculator.calculateSubPaisaRemainderAfterExistingCredit(
                        balancePaise = prevBal,
                        account = account,
                        accrualDate = preScanDate,
                        existingAmountPaise = prevTx.amountPaise,
                    )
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
                    val interest = if (isSliceAccount || frequency == InterestCreditFrequency.DAILY) {
                        val dayBalance = dailyBalances[period.end.toEpochDay()] ?: currentBalance
                        val (payout, nextRem) = SavingsInterestCalculator.calculateDailyAccrualPaiseForAccount(
                            account = account,
                            balancePaise = dayBalance,
                            accrualDate = period.end,
                            isSliceAccount = isSliceAccount,
                            subPaisaRemainder = subPaisaRemainder,
                        )
                        subPaisaRemainder = nextRem
                        payout
                    } else {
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

                    if (interest >= 1L) {
                        if (categoryId == null) {
                            val existingIncomeInterest = database.categories().observeAll().first()
                                .firstOrNull { it.isIncomeCategory && it.name.equals("Interest", ignoreCase = true) }
                            if (existingIncomeInterest != null) {
                                categoryId = existingIncomeInterest.id
                                interestRecordAsIncome = existingIncomeInterest.recordAsIncome
                            } else {
                                val newCategory = CategoryEntity(
                                    name = "Interest",
                                    isIncomeCategory = true,
                                    externalKey = DefaultCategoryKeys.externalKeyFor("Interest", isIncomeCategory = true),
                                )
                                categoryId = database.categories().insert(newCategory)
                                notifySyncMutation(SyncTables.CATEGORIES)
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
                            recordAsIncome = interestRecordAsIncome
                        )
                        val txId = database.transactions().insert(transaction)
                        notifySyncMutation(SyncTables.TRANSACTIONS)
                        val insertedTx = transaction.copy(id = txId)
                        allTransactions += insertedTx
                        if (frequency == InterestCreditFrequency.DAILY) {
                            existingInterestByAccrualEpochDay[period.end.toEpochDay()] = insertedTx
                        }
                        postedCount++

                        SavingsInterestCalculator.propagateCreditedInterest(
                            dailyBalances = dailyBalances,
                            postDateEpochDay = period.end.plusDays(1).toEpochDay(),
                            throughEpochDay = through.toEpochDay(),
                            interestPaise = interest,
                        )
                    }
                } else if (!isSliceAccount && frequency == InterestCreditFrequency.DAILY && existingForDay != null) {
                    val dayBalance = dailyBalances[period.end.toEpochDay()] ?: currentBalance
                    if (dayBalance > 0L) {
                        subPaisaRemainder = SavingsInterestCalculator.calculateSubPaisaRemainderAfterExistingCredit(
                            balancePaise = dayBalance,
                            account = account,
                            accrualDate = period.end,
                            existingAmountPaise = existingForDay.amountPaise,
                        )
                    }
                }
                cursor = maxOf(cursor ?: Long.MIN_VALUE, period.end.toEpochDay())
                nextDay = period.end.plusDays(1)
            }
            if (cursor != account.lastInterestPostingEpochDay || currentBalance != account.balancePaise) {
                database.updateSyncedAccount(account.copy(balancePaise = currentBalance, lastInterestPostingEpochDay = cursor))
            }
            return postedCount to categoryId
        }
    }
}
