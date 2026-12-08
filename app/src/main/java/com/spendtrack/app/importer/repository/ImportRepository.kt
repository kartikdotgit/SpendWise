package com.spendtrack.app.importer.repository

import androidx.room.withTransaction
import com.spendtrack.app.data.local.CardPaymentEntity
import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.ImportHistoryEntity
import com.spendtrack.app.data.local.InterestCreditFrequency
import com.spendtrack.app.data.local.SavingsInterestCalculator
import com.spendtrack.app.data.local.SliceAccountPolicy
import com.spendtrack.app.data.local.SpendTrackDatabase
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.TransactionType
import com.spendtrack.app.data.repository.DataHealthAuditor
import com.spendtrack.app.data.repository.FinanceRepository
import com.spendtrack.app.importer.model.Direction
import com.spendtrack.app.importer.model.ImportBatch
import com.spendtrack.app.importer.model.ImporterTransactionType
import com.spendtrack.app.importer.model.NormalizedTransaction
import com.spendtrack.app.sync.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.time.LocalDate

class ImportRepository(private val db: SpendTrackDatabase) {

    suspend fun checkIsAlreadyImported(fileHash: String): Boolean = withContext(Dispatchers.IO) {
        db.importHistory().getByFileHash(fileHash) != null
    }

    /**
     * Commits ONLY accepted transactions into SpendTrack Room database within a single transaction.
     * Updates account balances, writes card payments, transfers, expenses, incomes, and records import history.
     * This is the ONLY method that permanently writes imported data to Room.
     */
    suspend fun commitAcceptedBatch(
        batch: ImportBatch,
        acceptedTransactions: List<NormalizedTransaction>
    ): Result<Int> = withContext(Dispatchers.IO) {
        try {
            db.withTransaction {
                val minEpochByAccount = mutableMapOf<Long, Long>()
                fun trackAffected(accId: Long?, epochDay: Long) {
                    if (accId == null || accId <= 0L) return
                    val current = minEpochByAccount[accId]
                    if (current == null || epochDay < current) minEpochByAccount[accId] = epochDay
                }

                // Snapshot pre-existing rows before inserting so same-day identical
                // transactions inside the same batch do not collide with each other.
                val preExistingTxns = if (acceptedTransactions.isNotEmpty()) {
                    val minDate = acceptedTransactions.minOf { it.dateEpochDay } - 5L
                    val maxDate = acceptedTransactions.maxOf { it.dateEpochDay } + 5L
                    db.transactions().getDateRange(minDate, maxDate).toMutableList()
                } else {
                    mutableListOf()
                }
                val preExistingInterestAccruals = hashSetOf<Pair<Long, Long>>()
                for (existingTx in preExistingTxns) {
                    if (existingTx.type == TransactionType.INCOME &&
                        (SavingsInterestCalculator.isAutomatedInterestDescription(existingTx.description) ||
                            existingTx.description.contains("interest", ignoreCase = true))
                    ) {
                        SavingsInterestCalculator.extractAccrualDate(existingTx, InterestCreditFrequency.DAILY)
                            ?.toEpochDay()
                            ?.let { accEpoch -> preExistingInterestAccruals += (existingTx.accountId to accEpoch) }
                    }
                }
                val preExistingCardPayments = db.cardPayments().observeAll().first().toMutableList()
                val allCategories = db.categories().observeAll().first().toMutableList()
                val categoriesById = allCategories.associateByTo(HashMap()) { it.id }

                var insertedTotal = 0
                val insertedByFile = mutableMapOf<String, Int>()
                fun recordInserted(filename: String) {
                    insertedTotal++
                    insertedByFile[filename] = (insertedByFile[filename] ?: 0) + 1
                }

                for (tx in acceptedTransactions) {
                    val account = db.accounts().getById(tx.sourceAccountId)
                    val isCardPayment = tx.transactionType == ImporterTransactionType.CARD_PAYMENT ||
                            (!tx.isEdited && account?.isCreditCard == true && tx.direction == Direction.CREDIT &&
                             (tx.normalizedMerchant.contains("payment", ignoreCase = true) || 
                              tx.normalizedMerchant.contains("repayment", ignoreCase = true) ||
                              tx.rawNarration.contains("payment", ignoreCase = true) ||
                              tx.rawNarration.contains("repayment", ignoreCase = true) ||
                              tx.rawNarration.contains("auto debit", ignoreCase = true)))

                    when {
                        isCardPayment -> {
                            val cardAccountId = tx.destinationAccountId ?: if (account?.isCreditCard == true) tx.sourceAccountId else 0L
                            val sourceAccountId = when {
                                tx.destinationAccountId != null && tx.destinationAccountId != tx.sourceAccountId -> tx.sourceAccountId
                                account?.isCreditCard == true -> 0L
                                else -> tx.sourceAccountId
                            }
                            if (cardAccountId <= 0L) {
                                continue
                            }

                            val dupCardIdx = preExistingCardPayments.indexOfFirst {
                                it.cardAccountId == cardAccountId &&
                                    it.sourceAccountId == sourceAccountId &&
                                    it.amountPaise == tx.amountPaise &&
                                    it.dateEpochDay == tx.dateEpochDay
                            }
                            if (dupCardIdx >= 0) {
                                preExistingCardPayments.removeAt(dupCardIdx)
                                continue
                            }

                            val card = db.accounts().getById(cardAccountId)
                            val source = if (sourceAccountId > 0L && sourceAccountId != cardAccountId) {
                                db.accounts().getById(sourceAccountId)
                            } else null
                            val desc = if (tx.normalizedMerchant.isNotBlank()) tx.normalizedMerchant else "Bill Payment: ${card?.name ?: "Credit Card"}"
                            val cardTxHash = buildImportExternalHash(
                                accountSyncId = source?.syncId ?: card?.syncId ?: cardAccountId.toString(),
                                epochDay = tx.dateEpochDay,
                                amountPaise = tx.amountPaise,
                                type = TransactionType.TRANSFER,
                                refOrDesc = tx.referenceNumber ?: desc,
                            )
                            val existingCardTransfer = preExistingTxns.indexOfFirst {
                                (it.externalHash != null && it.externalHash == cardTxHash) ||
                                    (it.type == TransactionType.TRANSFER &&
                                        it.dateEpochDay == tx.dateEpochDay &&
                                        it.accountId == sourceAccountId &&
                                        it.destinationAccountId == cardAccountId &&
                                        it.amountPaise == tx.amountPaise)
                            }.let { idx -> if (idx >= 0) preExistingTxns.removeAt(idx) else null }

                            val cardTxId = existingCardTransfer?.id ?: db.transactions().insert(
                                TransactionEntity(
                                    dateEpochDay = tx.dateEpochDay,
                                    description = desc,
                                    amountPaise = tx.amountPaise,
                                    categoryId = 0L,
                                    accountId = sourceAccountId,
                                    destinationAccountId = cardAccountId,
                                    type = TransactionType.TRANSFER,
                                    isExcludedFromCalculations = tx.isExcludedFromCalculations,
                                    externalHash = cardTxHash,
                                )
                            ).also {
                                notifySyncMutation(SyncTables.TRANSACTIONS)
                            }

                            val cardPayment = CardPaymentEntity(
                                cardAccountId = cardAccountId,
                                sourceAccountId = sourceAccountId,
                                amountPaise = tx.amountPaise,
                                dateEpochDay = tx.dateEpochDay,
                                transactionId = cardTxId
                            )
                            db.cardPayments().insert(cardPayment)
                            notifySyncMutation(SyncTables.CARD_PAYMENTS)

                            // Update balances only when included in calculations and a new transfer was created
                            if (!tx.isExcludedFromCalculations && existingCardTransfer == null) {
                                if (card != null) {
                                    applyAccountBalanceDelta(db, card, -tx.amountPaise)
                                }
                                if (source != null && !source.isCreditCard) {
                                    applyAccountBalanceDelta(db, source, -tx.amountPaise)
                                }
                            }
                            trackAffected(cardAccountId.takeIf { it > 0L }, tx.dateEpochDay)
                            trackAffected(sourceAccountId.takeIf { it > 0L }, tx.dateEpochDay)
                            recordInserted(tx.sourceFilename)
                        }
                        tx.transactionType == ImporterTransactionType.TRANSFER -> {
                            val destAccountId = tx.destinationAccountId
                            require(destAccountId != tx.sourceAccountId) {
                                "Source and destination accounts must be different for a transfer"
                            }

                            val sourceAccount = db.accounts().getById(tx.sourceAccountId)
                            val transferHash = buildImportExternalHash(
                                accountSyncId = sourceAccount?.syncId ?: tx.sourceAccountId.toString(),
                                epochDay = tx.dateEpochDay,
                                amountPaise = tx.amountPaise,
                                type = TransactionType.TRANSFER,
                                refOrDesc = tx.referenceNumber ?: tx.normalizedMerchant,
                            )
                            val dupIdx = preExistingTxns.indexOfFirst {
                                (it.externalHash != null && it.externalHash == transferHash) ||
                                    (it.dateEpochDay == tx.dateEpochDay &&
                                        it.accountId == tx.sourceAccountId &&
                                        it.amountPaise == tx.amountPaise &&
                                        it.description == tx.normalizedMerchant &&
                                        it.type == TransactionType.TRANSFER)
                            }
                            if (dupIdx >= 0) {
                                preExistingTxns.removeAt(dupIdx)
                                continue
                            }

                            val transactionEntity = TransactionEntity(
                                dateEpochDay = tx.dateEpochDay,
                                description = tx.normalizedMerchant,
                                amountPaise = tx.amountPaise,
                                categoryId = tx.categoryId ?: 0L,
                                accountId = tx.sourceAccountId,
                                type = TransactionType.TRANSFER,
                                destinationAccountId = destAccountId,
                                isExcludedFromCalculations = tx.isExcludedFromCalculations,
                                externalHash = transferHash,
                            )
                            db.transactions().insert(transactionEntity)
                            notifySyncMutation(SyncTables.TRANSACTIONS)

                            if (!tx.isExcludedFromCalculations) {
                                val source = db.accounts().getById(tx.sourceAccountId)
                                val dest = if (destAccountId != null) db.accounts().getById(destAccountId) else null
                                val isSingleStatementCredit = destAccountId == null && tx.direction == Direction.CREDIT
                                if (source != null) {
                                    if (isSingleStatementCredit) {
                                        require(SliceAccountPolicy.canReceiveTransaction(source, TransactionType.TRANSFER)) {
                                            "Slice Atom pocket cannot receive direct transfers"
                                        }
                                    }
                                    val srcDelta = if (isSingleStatementCredit) {
                                        if (source.isCreditCard) -tx.amountPaise else tx.amountPaise
                                    } else {
                                        if (source.isCreditCard) tx.amountPaise else -tx.amountPaise
                                    }
                                    applyAccountBalanceDelta(db, source, srcDelta)
                                }
                                if (dest != null) {
                                    require(SliceAccountPolicy.canReceiveTransaction(dest, TransactionType.TRANSFER, source)) {
                                        "Slice Atom pocket cannot receive transfers from ${source?.name ?: "this account"}"
                                    }
                                    val dstDelta = if (dest.isCreditCard) -tx.amountPaise else tx.amountPaise
                                    applyAccountBalanceDelta(db, dest, dstDelta)
                                }
                            }
                            trackAffected(tx.sourceAccountId, tx.dateEpochDay)
                            trackAffected(tx.destinationAccountId, tx.dateEpochDay)
                            recordInserted(tx.sourceFilename)
                        }
                        else -> {
                            val isInterestRow = tx.transactionType == ImporterTransactionType.INTEREST ||
                                SavingsInterestCalculator.isAutomatedInterestDescription(tx.rawNarration) ||
                                SavingsInterestCalculator.isAutomatedInterestDescription(tx.normalizedMerchant)

                            val type = when {
                                isInterestRow -> TransactionType.INCOME
                                tx.isEdited -> when (tx.transactionType) {
                                    ImporterTransactionType.INCOME, ImporterTransactionType.REFUND, ImporterTransactionType.INTEREST -> TransactionType.INCOME
                                    ImporterTransactionType.TRANSFER -> TransactionType.TRANSFER
                                    else -> TransactionType.EXPENSE
                                }
                                account?.isCreditCard != true && tx.direction == Direction.CREDIT -> TransactionType.INCOME
                                tx.transactionType == ImporterTransactionType.INCOME ||
                                tx.transactionType == ImporterTransactionType.REFUND ||
                                tx.transactionType == ImporterTransactionType.INTEREST -> TransactionType.INCOME
                                else -> TransactionType.EXPENSE
                            }

                            val interestAccrualDate = if (isInterestRow) {
                                SavingsInterestCalculator.parseInterestDate(tx.rawNarration)
                                    ?: SavingsInterestCalculator.parseInterestDate(tx.normalizedMerchant)
                                    ?: LocalDate.ofEpochDay(tx.dateEpochDay).minusDays(1)
                            } else null

                            if (interestAccrualDate != null &&
                                !preExistingInterestAccruals.add(tx.sourceAccountId to interestAccrualDate.toEpochDay())
                            ) {
                                continue
                            }

                            val importHash = buildImportExternalHash(
                                accountSyncId = account?.syncId ?: tx.sourceAccountId.toString(),
                                epochDay = tx.dateEpochDay,
                                amountPaise = tx.amountPaise,
                                type = type,
                                refOrDesc = tx.referenceNumber ?: tx.normalizedMerchant,
                            )
                            val dupIdx = preExistingTxns.indexOfFirst {
                                (it.externalHash != null && it.externalHash == importHash) ||
                                    (it.dateEpochDay == tx.dateEpochDay &&
                                        it.accountId == tx.sourceAccountId &&
                                        it.amountPaise == tx.amountPaise &&
                                        it.description == tx.normalizedMerchant &&
                                        it.type == type)
                            }
                            if (dupIdx >= 0) {
                                preExistingTxns.removeAt(dupIdx)
                                continue
                            }

                            // Enforce strict category direction & resolve Interest category on statement interest credits
                            val isIncomeTx = type == TransactionType.INCOME
                            val rawSelectedCat = tx.categoryId?.let { categoriesById[it] }
                            val resolvedCat = when {
                                isInterestRow -> {
                                    db.ensureIncomeCategory(
                                        name = "Interest",
                                        existingCategories = allCategories,
                                    ).also { cat ->
                                        if (cat.id !in categoriesById) {
                                            allCategories += cat
                                            categoriesById[cat.id] = cat
                                        }
                                    }
                                }
                                rawSelectedCat != null && rawSelectedCat.isIncomeCategory == isIncomeTx -> rawSelectedCat
                                rawSelectedCat != null -> DataHealthAuditor.resolveSuggestedCategoryForDirection(
                                    currentCategory = rawSelectedCat,
                                    isIncome = isIncomeTx,
                                    allCategories = allCategories,
                                )
                                else -> null
                            }

                            val recordAsIncome = resolvedCat?.recordAsIncome ?: true
                            val postingEpochDay = if (interestAccrualDate != null) {
                                interestAccrualDate.plusDays(1).toEpochDay()
                            } else {
                                tx.dateEpochDay
                            }
                            val finalHash = if (interestAccrualDate != null && account != null) {
                                buildImportExternalHash(
                                    accountSyncId = account.syncId,
                                    epochDay = postingEpochDay,
                                    amountPaise = tx.amountPaise,
                                    type = type,
                                    refOrDesc = tx.referenceNumber ?: tx.normalizedMerchant,
                                )
                            } else {
                                importHash
                            }
                            val transactionEntity = TransactionEntity(
                                dateEpochDay = postingEpochDay,
                                description = tx.normalizedMerchant,
                                amountPaise = tx.amountPaise,
                                categoryId = resolvedCat?.id ?: 0L,
                                accountId = tx.sourceAccountId,
                                type = type,
                                destinationAccountId = tx.destinationAccountId,
                                isExcludedFromCalculations = tx.isExcludedFromCalculations,
                                recordAsIncome = recordAsIncome,
                                isStatementVerified = isInterestRow,
                                externalHash = finalHash,
                            )
                            db.transactions().insert(transactionEntity)
                            notifySyncMutation(SyncTables.TRANSACTIONS)

                            if (!tx.isExcludedFromCalculations && account != null) {
                                val delta = when {
                                    account.isCreditCard && type == TransactionType.EXPENSE -> tx.amountPaise
                                    account.isCreditCard -> -tx.amountPaise
                                    type == TransactionType.EXPENSE -> -tx.amountPaise
                                    else -> tx.amountPaise
                                }
                                val nextLastInterestDay = if (interestAccrualDate != null) {
                                    maxOf(
                                        account.lastInterestPostingEpochDay ?: Long.MIN_VALUE,
                                        interestAccrualDate.toEpochDay()
                                    )
                                } else {
                                    account.lastInterestPostingEpochDay
                                }
                                applyAccountBalanceDelta(db, account, delta, lastInterestPostingEpochDay = nextLastInterestDay)
                            }
                            trackAffected(tx.sourceAccountId, postingEpochDay)
                            trackAffected(tx.destinationAccountId, postingEpochDay)
                            recordInserted(tx.sourceFilename)
                        }
                    }
                }

                // Insert import history for each statement file in the batch
                for (file in batch.files) {
                    val fileInsertedCount = insertedByFile[file.filename] ?: 0
                    val fileTotalCount = batch.transactions.count { it.sourceFilename == file.filename }
                    val duplicatesSkipped = (fileTotalCount - fileInsertedCount).coerceAtLeast(0)
                    val accountId = batch.accountMappings[file.filename] ?: 0L

                    val history = ImportHistoryEntity(
                        filename = file.filename,
                        fileHash = file.fileHash,
                        format = file.format.name,
                        accountId = accountId,
                        importTimestampEpochMs = System.currentTimeMillis(),
                        transactionsImported = fileInsertedCount,
                        duplicatesSkipped = duplicatesSkipped
                    )
                    db.importHistory().insert(history)
                }

                if (minEpochByAccount.isNotEmpty()) {
                    for ((accId, minEpoch) in minEpochByAccount) {
                        FinanceRepository.recalculateSliceAccountInterest(db, accId, minEpoch)
                    }
                }
                insertedTotal
            }.let { Result.success(it) }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private suspend fun applyAccountBalanceDelta(
        db: SpendTrackDatabase,
        account: com.spendtrack.app.data.local.AccountEntity,
        deltaPaise: Long,
        lastInterestPostingEpochDay: Long? = account.lastInterestPostingEpochDay,
    ) {
        if (deltaPaise == 0L && lastInterestPostingEpochDay == account.lastInterestPostingEpochDay) return
        db.updateSyncedAccount(
            account.copy(
                balancePaise = account.balancePaise + deltaPaise,
                lastInterestPostingEpochDay = lastInterestPostingEpochDay,
            )
        )
    }

    internal companion object {
        fun buildImportExternalHash(
            accountSyncId: String,
            epochDay: Long,
            amountPaise: Long,
            type: TransactionType,
            refOrDesc: String,
        ): String {
            val normalizedRefOrDesc = refOrDesc
                .trim()
                .replace(Regex("""\s+"""), " ")
                .lowercase(java.util.Locale.ROOT)
            return "import:$accountSyncId:$epochDay:$amountPaise:${type.name}:$normalizedRefOrDesc"
        }
    }
}
