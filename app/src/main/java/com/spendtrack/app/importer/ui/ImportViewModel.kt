package com.spendtrack.app.importer.ui

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.SavingsInterestCalculator
import com.spendtrack.app.data.local.SliceAccountPolicy
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.importer.classification.Categorizer
import com.spendtrack.app.importer.detector.PdfTextExtractor
import com.spendtrack.app.importer.detector.StatementDetector
import com.spendtrack.app.importer.detector.StatementFormat
import com.spendtrack.app.importer.duplicate.DuplicateDetector
import com.spendtrack.app.importer.matching.TransferMatcher
import com.spendtrack.app.importer.model.Direction
import com.spendtrack.app.importer.model.ImportBatch
import com.spendtrack.app.importer.model.ImportStatus
import com.spendtrack.app.importer.model.ImporterTransactionType
import com.spendtrack.app.importer.model.NormalizedTransaction
import com.spendtrack.app.importer.model.ReviewStatus
import com.spendtrack.app.importer.model.StatementFileEntry
import com.spendtrack.app.importer.normalization.MerchantNormalizer
import com.spendtrack.app.importer.parser.StatementParser
import com.spendtrack.app.importer.reconciliation.Reconciler
import com.spendtrack.app.importer.repository.ImportRepository
import com.spendtrack.app.notifications.island.IslandNotificationIds
import com.spendtrack.app.notifications.island.LiveUpdateNotificationHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.security.MessageDigest
import java.time.LocalDate

sealed class ImportState {
    object Idle : ImportState()
    data class Analyzing(val message: String) : ImportState()
    data class AccountMapping(
        val files: List<StatementFileEntry>,
        val mappings: Map<String, Long> // fileKey -> accountId
    ) : ImportState()
    data class Review(
        val batch: ImportBatch,
        val currentFilter: ReviewFilter = ReviewFilter.ALL
    ) : ImportState()
    object Importing : ImportState()
    data class Success(
        val importedCount: Int,
        val excludedCount: Int,
        val duplicatesSkippedCount: Int,
        val transfersCount: Int,
        val cardPaymentsCount: Int
    ) : ImportState()
    data class Error(val message: String) : ImportState()
}

enum class ReviewFilter {
    ALL,
    PENDING,
    ACCEPTED,
    REMOVED
}

class ImportViewModel(
    private val importRepository: ImportRepository,
    private val parsers: Map<StatementFormat, StatementParser>,
    private val customScope: kotlinx.coroutines.CoroutineScope? = null
) : ViewModel() {

    private val scope: kotlinx.coroutines.CoroutineScope
        get() = customScope ?: viewModelScope

    private val _state = MutableStateFlow<ImportState>(ImportState.Idle)
    val state: StateFlow<ImportState> = _state

    @Volatile
    private var appContext: Context? = null

    private fun updateState(newState: ImportState) {
        _state.value = newState
    }

    private fun postImportProgressSafe(
        context: Context?,
        current: Int,
        total: Int,
        title: String,
        detail: String,
    ) {
        val ctx = context?.applicationContext ?: appContext ?: return
        runCatching {
            LiveUpdateNotificationHelper.postImportProgress(
                context = ctx,
                currentStep = current,
                totalSteps = total,
                stageTitle = title,
                stageDetail = detail,
            )
        }
    }

    private fun cancelImportProgressSafe(context: Context? = null) {
        val ctx = context?.applicationContext ?: appContext ?: return
        runCatching {
            LiveUpdateNotificationHelper.cancel(ctx, IslandNotificationIds.ID_PDF_IMPORT_PROGRESS)
        }
    }

    override fun onCleared() {
        cancelImportProgressSafe()
        super.onCleared()
    }

    /**
     * Step 1 & 2: Select PDF(s) and detect format locally.
     * Absolutely ZERO database writes occur here.
     * Transitions directly to AccountMapping (or Error if unsupported/already imported).
     */
    fun selectFiles(
        context: Context,
        uris: List<Uri>,
        accounts: List<AccountEntity>
    ) {
        if (uris.isEmpty()) return
        appContext = context.applicationContext
        updateState(ImportState.Analyzing("Analyzing statement files..."))

        scope.launch(Dispatchers.IO) {
            try {
                val fileEntries = mutableListOf<StatementFileEntry>()
                var passwordProtectedCount = 0
                var tooLargeCount = 0
                var unreadableCount = 0
                val prefs = context.getSharedPreferences("statement_account_mappings", Context.MODE_PRIVATE)
                val totalFiles = uris.size

                uris.forEachIndexed { index, uri ->
                    val fileKey = uri.toString()
                    val filename = uri.lastPathSegment ?: "statement.pdf"
                    postImportProgressSafe(
                        context = context,
                        current = index + 1,
                        total = totalFiles,
                        title = "Analyzing PDF statements",
                        detail = "Reading ${index + 1}/$totalFiles: $filename",
                    )
                    val text = when (val extraction = PdfTextExtractor.extractTextResult(context, uri)) {
                        is com.spendtrack.app.importer.detector.PdfExtractionResult.Success -> extraction.text
                        com.spendtrack.app.importer.detector.PdfExtractionResult.PasswordProtected -> {
                            passwordProtectedCount++
                            null
                        }
                        com.spendtrack.app.importer.detector.PdfExtractionResult.TooLarge -> {
                            tooLargeCount++
                            null
                        }
                        com.spendtrack.app.importer.detector.PdfExtractionResult.InvalidOrUnreadable -> {
                            unreadableCount++
                            null
                        }
                    }
                    if (text == null) {
                        fileEntries.add(
                            StatementFileEntry(
                                uri = uri,
                                filename = filename,
                                format = StatementFormat.UNSUPPORTED,
                                fileHash = "",
                                isAlreadyImported = false,
                                rawText = "",
                                fileKey = fileKey,
                            )
                        )
                        return@forEachIndexed
                    }

                    val hash = computeSha256(text)
                    val isAlreadyImported = importRepository.checkIsAlreadyImported(hash)
                    val format = StatementDetector.detectFormat(text)

                    fileEntries.add(
                        StatementFileEntry(
                            uri = uri,
                            filename = filename,
                            format = format,
                            fileHash = hash,
                            isAlreadyImported = isAlreadyImported,
                            rawText = text,
                            fileKey = fileKey,
                        )
                    )
                }

                val validFiles = fileEntries.filter { it.format != StatementFormat.UNSUPPORTED && !it.isAlreadyImported }
                if (validFiles.isEmpty()) {
                    val alreadyImportedCount = fileEntries.count { it.isAlreadyImported }
                    val extractionFailedCount = passwordProtectedCount + tooLargeCount + unreadableCount
                    val unsupportedCount = (fileEntries.count { it.format == StatementFormat.UNSUPPORTED } - extractionFailedCount)
                        .coerceAtLeast(0)
                    val msg = buildImportFailureMessage(
                        passwordProtectedCount = passwordProtectedCount,
                        tooLargeCount = tooLargeCount,
                        unreadableCount = unreadableCount,
                        alreadyImportedCount = alreadyImportedCount,
                        unsupportedCount = unsupportedCount,
                    )
                    updateState(ImportState.Error(msg))
                    return@launch
                }

                // Heuristic / saved account mapping
                val initialMappings = mutableMapOf<String, Long>()
                for (file in validFiles) {
                    val savedAccountId = prefs.getLong("mapping_${file.format.name}", -1L)
                    val matchedAccount = if (savedAccountId > 0 && accounts.any { it.id == savedAccountId }) {
                        accounts.first { it.id == savedAccountId }
                    } else {
                        when (file.format) {
                            StatementFormat.HDFC_SAVINGS -> accounts.firstOrNull { it.name.contains("hdfc", ignoreCase = true) && !it.isCreditCard }
                            StatementFormat.ICICI_SAVINGS -> accounts.firstOrNull { it.name.contains("icici", ignoreCase = true) && !it.isCreditCard }
                            StatementFormat.ICICI_CREDIT_CARD -> accounts.firstOrNull { it.name.contains("icici", ignoreCase = true) && it.isCreditCard }
                                ?: accounts.firstOrNull { it.name.contains("coral", ignoreCase = true) || it.name.contains("amazon", ignoreCase = true) }
                            StatementFormat.SLICE_SAVINGS -> accounts.firstOrNull { SliceAccountPolicy.isMainSliceSavingsAccount(it) }
                                ?: accounts.firstOrNull { it.name.contains("slice", ignoreCase = true) && !it.isCreditCard && !it.isSliceAtom }
                            StatementFormat.SLICE_CREDIT_CARD -> accounts.firstOrNull { it.name.contains("slice", ignoreCase = true) && it.isCreditCard }
                            StatementFormat.SLICE_ATOM -> accounts.firstOrNull { it.isSliceAtom }
                                ?: accounts.firstOrNull { it.name.contains("atom", ignoreCase = true) || it.name.contains("emergency", ignoreCase = true) }
                            StatementFormat.SBI_SAVINGS -> accounts.firstOrNull { (it.name.contains("sbi", ignoreCase = true) || it.name.contains("state bank", ignoreCase = true)) && !it.isCreditCard }
                            StatementFormat.KOTAK_SAVINGS -> accounts.firstOrNull { (it.name.contains("kotak", ignoreCase = true) || it.name.contains("811", ignoreCase = true)) && !it.isCreditCard }
                            else -> null
                        } ?: accounts.firstOrNull()
                    }

                    if (matchedAccount != null) {
                        initialMappings[file.fileKey] = matchedAccount.id
                    }
                }

                updateState(ImportState.AccountMapping(
                    files = validFiles,
                    mappings = initialMappings
                ))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                updateState(ImportState.Error("Error inspecting statement: ${e.message}"))
            } finally {
                cancelImportProgressSafe(context)
            }
        }
    }

    /**
     * Updates mapped SpendTrack account for a specific file key (`uri.toString()` or filename).
     */
    fun updateAccountMapping(fileKey: String, accountId: Long) {
        val currentState = _state.value
        if (currentState is ImportState.AccountMapping) {
            val newMappings = currentState.mappings.toMutableMap()
            newMappings[fileKey] = accountId
            updateState(currentState.copy(mappings = newMappings))
        }
    }

    internal fun seedAccountMappingForTest(
        files: List<StatementFileEntry>,
        mappings: Map<String, Long>,
    ) {
        updateState(ImportState.AccountMapping(files = files, mappings = mappings))
    }

    /**
     * Step 3 -> 4: Confirms account mappings, parses files locally, and generates temporary review batch.
     * Transitions directly to the MANDATORY Review Screen.
     * Absolutely ZERO database writes occur here.
     */
    fun confirmAccountMapping(
        context: Context? = null,
        categories: List<CategoryEntity>,
        existingTransactions: List<TransactionEntity>,
        accounts: List<AccountEntity> = emptyList(),
    ) {
        val currentState = _state.value as? ImportState.AccountMapping ?: return
        val validFiles = currentState.files
        val mappings = currentState.mappings

        for (f in validFiles) {
            if ((mappings[f.fileKey] ?: 0L) <= 0L) {
                updateState(ImportState.Error("Please select a SpendWise account for ${f.filename}"))
                return
            }
        }

        if (context != null) {
            appContext = context.applicationContext
        }
        updateState(ImportState.Analyzing("Parsing statement transactions..."))

        scope.launch(Dispatchers.IO) {
            try {
                runCatching {
                    context?.getSharedPreferences("statement_account_mappings", Context.MODE_PRIVATE)?.let { prefs ->
                        val editor = prefs.edit()
                        for (file in validFiles) {
                            mappings[file.fileKey]?.let { acctId ->
                                editor.putLong("mapping_${file.format.name}", acctId)
                            }
                        }
                        editor.apply()
                    }
                }

                val allTransactions = mutableListOf<NormalizedTransaction>()
                val parsedFiles = mutableListOf<StatementFileEntry>()
                val totalSteps = validFiles.size + 1

                validFiles.forEachIndexed { index, file ->
                    postImportProgressSafe(
                        context = context,
                        current = index + 1,
                        total = totalSteps,
                        title = "Parsing statements (${index + 1}/${validFiles.size})",
                        detail = file.filename,
                    )
                    val parser = parsers[file.format] ?: return@forEachIndexed
                    val accountId = mappings[file.fileKey] ?: 0L
                    val parsed = parser.parse(file.rawText, file.filename)

                    val normalizedBase = parsed.map { tx ->
                        val normMerchant = MerchantNormalizer.normalize(tx.rawNarration)
                        val enrichedTx = tx.copy(normalizedMerchant = normMerchant)
                        val cat = Categorizer.categorize(enrichedTx, categories)
                        enrichedTx.copy(
                            sourceAccountId = accountId,
                            categoryId = cat?.id,
                            sourceFilename = file.filename,
                            sourceFileKey = file.fileKey,
                            duplicateFingerprint = "${file.fileHash}_${tx.dateEpochDay}_${tx.amountPaise}_${tx.direction.name}",
                            reviewStatus = ReviewStatus.PENDING
                        )
                    }
                    val mappedAccount = accounts.firstOrNull { it.id == accountId }
                    val normalized = if (file.format == StatementFormat.SLICE_SAVINGS) {
                        annotateSliceInterestMismatches(normalizedBase, mappedAccount)
                    } else {
                        normalizedBase
                    }

                    val isReconciled = Reconciler.reconcile(normalized).isSuccessful
                    parsedFiles.add(
                        file.copy(
                            transactionCount = normalized.size,
                            isReconciled = isReconciled
                        )
                    )
                    allTransactions.addAll(normalized)
                }

                postImportProgressSafe(
                    context = context,
                    current = totalSteps,
                    total = totalSteps,
                    title = "Preparing review batch",
                    detail = "Checking duplicates & matching transfers (${allTransactions.size} txns)",
                )
                // In-memory duplicate & transfer detection
                val afterDuplicates = DuplicateDetector.flagDuplicates(allTransactions, existingTransactions)
                val afterTransfers = TransferMatcher.matchTransfers(afterDuplicates, accounts.associateBy { it.id })

                val batch = ImportBatch(
                    files = parsedFiles,
                    accountMappings = mappings,
                    transactions = afterTransfers
                )

                // MANDATORY transition to REVIEW SCREEN
                updateState(ImportState.Review(
                    batch = batch,
                    currentFilter = ReviewFilter.ALL
                ))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                updateState(ImportState.Error("Parsing failed: ${e.message}"))
            } finally {
                cancelImportProgressSafe(context)
            }
        }
    }

    /**
     * Parse text directly for a single format and go directly to Review state (used in headless testing and single-statement flows).
     */
    fun parseStatementText(
        format: StatementFormat,
        text: String,
        filename: String,
        accountId: Long,
        categories: List<CategoryEntity> = emptyList(),
        existingTransactions: List<TransactionEntity> = emptyList(),
        account: AccountEntity? = null,
    ) {
        val parser = parsers[format] ?: run {
            updateState(ImportState.Error("Unsupported format"))
            return
        }
        val fileHash = computeSha256(text)
        val parsed = parser.parse(text, filename)
        val normalizedBase = parsed.map { tx ->
            val normMerchant = MerchantNormalizer.normalize(tx.rawNarration)
            val enrichedTx = tx.copy(normalizedMerchant = normMerchant)
            val cat = Categorizer.categorize(enrichedTx, categories)
            enrichedTx.copy(
                sourceAccountId = accountId,
                categoryId = cat?.id,
                sourceFilename = filename,
                duplicateFingerprint = "${fileHash}_${tx.dateEpochDay}_${tx.amountPaise}_${tx.direction.name}",
                reviewStatus = ReviewStatus.PENDING
            )
        }
        val normalized = if (format == StatementFormat.SLICE_SAVINGS) {
            annotateSliceInterestMismatches(normalizedBase, account)
        } else {
            normalizedBase
        }
        val afterDuplicates = DuplicateDetector.flagDuplicates(normalized, existingTransactions)
        val afterTransfers = TransferMatcher.matchTransfers(afterDuplicates, account?.let { mapOf(it.id to it) }.orEmpty())
        val fileEntry = StatementFileEntry(
            filename = filename,
            format = format,
            fileHash = fileHash,
            transactionCount = normalized.size,
            isReconciled = Reconciler.reconcile(normalized).isSuccessful,
            rawText = text,
            fileKey = filename,
        )
        val batch = ImportBatch(
            files = listOf(fileEntry),
            accountMappings = mapOf(filename to accountId),
            transactions = afterTransfers
        )
        updateState(ImportState.Review(batch = batch, currentFilter = ReviewFilter.ALL))
    }

    internal fun annotateSliceInterestMismatches(
        transactions: List<NormalizedTransaction>,
        mappedAccount: AccountEntity?,
    ): List<NormalizedTransaction> {
        if (transactions.isEmpty()) return transactions
        val datedWithBalance = transactions.filter { it.balanceAfterPaise != null }
        val isReverseChronological = if (datedWithBalance.size >= 2) {
            val firstDay = datedWithBalance.first().dateEpochDay
            val lastDay = datedWithBalance.last().dateEpochDay
            when {
                firstDay > lastDay -> true
                firstDay < lastDay -> false
                else -> Reconciler.reconcile(datedWithBalance).failureCount >
                    Reconciler.reconcile(datedWithBalance.asReversed()).failureCount
            }
        } else {
            false
        }
        val baseOrdered = if (isReverseChronological) transactions.asReversed() else transactions
        val chronologicalTransactions = baseOrdered.sortedBy { it.dateEpochDay }

        val statementEodByDay = linkedMapOf<Long, Long>()
        for (tx in chronologicalTransactions) {
            val bal = tx.balanceAfterPaise ?: continue
            statementEodByDay[tx.dateEpochDay] = bal
        }
        val sortedStatementDays = statementEodByDay.keys.sorted()
        fun eodBalanceForAccrualDay(accrualEpochDay: Long): Long? {
            if (sortedStatementDays.isEmpty()) return null
            val key = sortedStatementDays.lastOrNull { it <= accrualEpochDay } ?: return null
            return statementEodByDay[key]
        }

        return transactions.map { tx ->
            val isInterest = tx.transactionType == ImporterTransactionType.INTEREST ||
                SavingsInterestCalculator.isAutomatedInterestDescription(tx.rawNarration) ||
                SavingsInterestCalculator.isAutomatedInterestDescription(tx.normalizedMerchant)
            if (!isInterest) return@map tx

            val accrualDate = SavingsInterestCalculator.parseInterestDate(tx.rawNarration)
                ?: SavingsInterestCalculator.parseInterestDate(tx.normalizedMerchant)
                ?: LocalDate.ofEpochDay(tx.dateEpochDay).minusDays(1)
            val eodPaise = eodBalanceForAccrualDay(accrualDate.toEpochDay()) ?: return@map tx
            val rateBps = mappedAccount?.let { SavingsInterestCalculator.effectiveRateBpsForDate(it, accrualDate) }
                ?: if (accrualDate.isBefore(SavingsInterestCalculator.SLICE_OCT_2026_EFFECTIVE_DATE)) {
                    SavingsInterestCalculator.SLICE_PRE_OCT_2026_RATE_BPS
                } else {
                    SavingsInterestCalculator.SLICE_OCT_2026_RATE_BPS
                }
            val expectedPaise = SavingsInterestCalculator.calculateNominalDailyInterestPaise(
                eodBalancePaise = eodPaise,
                annualRateBps = rateBps,
                date = accrualDate,
            )
            val mismatch = (tx.amountPaise - expectedPaise).takeIf { it != 0L }
            tx.copy(
                transactionType = ImporterTransactionType.INTEREST,
                calculatedInterestPaise = expectedPaise,
                interestMismatchPaise = mismatch,
            )
        }
    }

    fun setReviewFilter(filter: ReviewFilter) {
        val currentState = _state.value
        if (currentState is ImportState.Review) {
            updateState(currentState.copy(currentFilter = filter))
        }
    }

    fun acceptTransaction(txId: String) {
        updateTransactionInReview(txId) { it.copy(reviewStatus = ReviewStatus.ACCEPTED) }
    }

    fun removeTransaction(txId: String) {
        updateTransactionInReview(txId) { it.copy(reviewStatus = ReviewStatus.REMOVED) }
    }

    fun undoStatus(txId: String) {
        updateTransactionInReview(txId) { it.copy(reviewStatus = ReviewStatus.PENDING) }
    }

    fun editTransaction(
        txId: String,
        merchant: String,
        amountPaise: Long,
        dateEpochDay: Long,
        type: ImporterTransactionType,
        categoryId: Long?,
        sourceAccountId: Long,
        destinationAccountId: Long?,
        isExcludedFromCalculations: Boolean = false
    ) {
        updateTransactionInReview(txId) { tx ->
            val resolvedDirection = when (type) {
                ImporterTransactionType.INCOME,
                ImporterTransactionType.REFUND,
                ImporterTransactionType.INTEREST -> Direction.CREDIT
                ImporterTransactionType.EXPENSE,
                ImporterTransactionType.INVESTMENT,
                ImporterTransactionType.FEE,
                ImporterTransactionType.CASH_WITHDRAWAL -> Direction.DEBIT
                ImporterTransactionType.TRANSFER -> if (destinationAccountId != null) Direction.DEBIT else tx.direction
                ImporterTransactionType.CARD_PAYMENT -> if (destinationAccountId != null) Direction.DEBIT else Direction.CREDIT
                ImporterTransactionType.UNKNOWN -> tx.direction
            }
            val resolvedDest = when (type) {
                ImporterTransactionType.TRANSFER,
                ImporterTransactionType.CARD_PAYMENT -> destinationAccountId
                else -> null
            }
            tx.copy(
                normalizedMerchant = merchant,
                amountPaise = amountPaise,
                dateEpochDay = dateEpochDay,
                direction = resolvedDirection,
                transactionType = type,
                categoryId = categoryId,
                sourceAccountId = sourceAccountId,
                destinationAccountId = resolvedDest,
                isExcludedFromCalculations = isExcludedFromCalculations,
                reviewStatus = ReviewStatus.EDITED,
                isEdited = true
            )
        }
    }

    private fun updateTransactionInReview(txId: String, transform: (NormalizedTransaction) -> NormalizedTransaction) {
        val currentState = _state.value
        if (currentState is ImportState.Review) {
            val updatedTransactions = currentState.batch.transactions.map { tx ->
                if (tx.id == txId) transform(tx) else tx
            }
            updateState(currentState.copy(
                batch = currentState.batch.copy(transactions = updatedTransactions)
            ))
        }
    }

    fun acceptAllHighConfidence() {
        val currentState = _state.value as? ImportState.Review ?: return
        val updated = currentState.batch.transactions.map { tx ->
            if (tx.status == ImportStatus.NEW && tx.reviewStatus == ReviewStatus.PENDING) {
                tx.copy(reviewStatus = ReviewStatus.ACCEPTED)
            } else tx
        }
        updateState(currentState.copy(batch = currentState.batch.copy(transactions = updated)))
    }

    fun removeAllDuplicates() {
        val currentState = _state.value as? ImportState.Review ?: return
        val updated = currentState.batch.transactions.map { tx ->
            if ((tx.status == ImportStatus.DUPLICATE || tx.status == ImportStatus.POSSIBLE_DUPLICATE) &&
                tx.reviewStatus == ReviewStatus.PENDING) {
                tx.copy(reviewStatus = ReviewStatus.REMOVED)
            } else tx
        }
        updateState(currentState.copy(batch = currentState.batch.copy(transactions = updated)))
    }

    fun acceptAllFromAccount(accountId: Long) {
        val currentState = _state.value as? ImportState.Review ?: return
        val updated = currentState.batch.transactions.map { tx ->
            if (tx.sourceAccountId == accountId && tx.reviewStatus == ReviewStatus.PENDING) {
                tx.copy(reviewStatus = ReviewStatus.ACCEPTED)
            } else tx
        }
        updateState(currentState.copy(batch = currentState.batch.copy(transactions = updated)))
    }

    fun acceptAllOfType(type: ImporterTransactionType) {
        val currentState = _state.value as? ImportState.Review ?: return
        val updated = currentState.batch.transactions.map { tx ->
            if (tx.transactionType == type && tx.reviewStatus == ReviewStatus.PENDING) {
                tx.copy(reviewStatus = ReviewStatus.ACCEPTED)
            } else tx
        }
        updateState(currentState.copy(batch = currentState.batch.copy(transactions = updated)))
    }

    fun cancelImport() {
        cancelImportProgressSafe()
        updateState(ImportState.Idle)
    }

    /**
     * Final user confirmation.
     * ONLY HERE are accepted transactions committed to SpendTrack Room database.
     */
    fun confirmImport(context: Context? = null) {
        val currentState = _state.value as? ImportState.Review ?: return
        val batch = currentState.batch
        val acceptedTransactions = batch.transactions.filter { it.isAccepted }

        if (acceptedTransactions.isEmpty()) {
            updateState(ImportState.Error("No transactions have been accepted for import."))
            return
        }

        if (context != null) {
            appContext = context.applicationContext
        }
        updateState(ImportState.Importing)

        scope.launch(Dispatchers.IO) {
            try {
                postImportProgressSafe(
                    context = context,
                    current = 1,
                    total = 2,
                    title = "Importing statement batch",
                    detail = "Saving ${acceptedTransactions.size} accepted transactions...",
                )
                val result = importRepository.commitAcceptedBatch(batch, acceptedTransactions)
                if (result.isSuccess) {
                    val insertedCount = result.getOrNull() ?: 0
                    if (context != null) {
                        com.spendtrack.app.widget.SpendTrackWidgetUpdater.updateAll(context)
                    }
                    val excludedCount = batch.transactions.count { it.reviewStatus == ReviewStatus.REMOVED }
                    val reviewDuplicatesSkipped = batch.transactions.count {
                        (it.status == ImportStatus.DUPLICATE || it.status == ImportStatus.POSSIBLE_DUPLICATE) && !it.isAccepted
                    }
                    val commitDuplicatesSkipped = (acceptedTransactions.size - insertedCount).coerceAtLeast(0)
                    val transfersCount = acceptedTransactions.count { it.transactionType == ImporterTransactionType.TRANSFER }
                    val cardPaymentsCount = acceptedTransactions.count { it.transactionType == ImporterTransactionType.CARD_PAYMENT }

                    updateState(ImportState.Success(
                        importedCount = insertedCount,
                        excludedCount = excludedCount,
                        duplicatesSkippedCount = reviewDuplicatesSkipped + commitDuplicatesSkipped,
                        transfersCount = transfersCount,
                        cardPaymentsCount = cardPaymentsCount
                    ))
                } else {
                    val msg = result.exceptionOrNull()?.message ?: "Unknown database error"
                    updateState(ImportState.Error("Failed to import transactions: $msg"))
                }
            } finally {
                cancelImportProgressSafe(context)
            }
        }
    }

    fun reset() {
        updateState(ImportState.Idle)
    }

    private fun computeSha256(text: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest(text.toByteArray(Charsets.UTF_8)).toHexString()
    }

    companion object {
        internal fun buildImportFailureMessage(
            passwordProtectedCount: Int,
            tooLargeCount: Int,
            unreadableCount: Int,
            alreadyImportedCount: Int,
            unsupportedCount: Int,
        ): String {
            val reasons = buildList {
                if (passwordProtectedCount > 0) {
                    add("$passwordProtectedCount password-protected PDF(s) — please unlock and retry")
                }
                if (tooLargeCount > 0) {
                    add("$tooLargeCount file(s) exceed the 50 MB size limit")
                }
                if (unreadableCount > 0) {
                    add("$unreadableCount file(s) could not be read as valid PDFs")
                }
                if (alreadyImportedCount > 0) {
                    add("$alreadyImportedCount file(s) already imported")
                }
                if (unsupportedCount > 0) {
                    add("$unsupportedCount file(s) unsupported format")
                }
            }
            return if (reasons.isEmpty()) {
                "Cannot import selected files."
            } else {
                "Cannot import selected files: ${reasons.joinToString("; ")}."
            }
        }
    }
}
