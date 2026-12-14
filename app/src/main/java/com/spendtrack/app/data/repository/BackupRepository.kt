package com.spendtrack.app.data.repository

import android.content.ContentResolver
import android.net.Uri
import androidx.room.withTransaction
import com.spendtrack.app.data.local.*
import com.spendtrack.app.sync.DefaultCategoryKeys
import com.spendtrack.app.sync.SyncCoordinatorProvider
import com.spendtrack.app.sync.engine.SyncExecutionLock
import com.spendtrack.app.sync.engine.SyncRuntimeStatus
import com.spendtrack.app.sync.nullIfBlank
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

data class BackupInspectionResult(
    val sanitizedJsonText: String,
    val hadTrailingGarbage: Boolean,
    val trailingByteCount: Int,
    val validEndIndex: Int,
    val trailingPreview: String,
)

/** Portable, versioned JSON backup. IDs are preserved so every local relationship survives restore. */
class BackupRepository(
    private val database: SpendTrackDatabase,
    private val syncMutex: Mutex = SyncExecutionLock.mutex,
    private val cancelSyncWorkBeforeRestore: suspend () -> Unit = {
        SyncCoordinatorProvider.get().cancelAll()
    },
) {
    suspend fun export(): String = database.withTransaction {
        JSONObject().apply {
            put("format", "spendtrack-backup"); put("version", 1)
            put("accounts", JSONArray().also { array -> database.accounts().observeAll().first().forEach { e -> array.put(JSONObject().apply { put("id",e.id); put("name",e.name); put("bank",e.bank); put("masked",e.maskedNumber); put("balance",e.balancePaise); put("card",e.isCreditCard); put("limit",e.creditLimitPaise); put("cycle",e.statementCycleDay); put("due",e.dueDay); put("minimumBalancePaise",e.minimumBalancePaise); put("interestRateBps",e.interestRateBps); put("interestCalculationMethod",e.interestCalculationMethod); put("interestCreditFrequency",e.interestCreditFrequency); put("lastInterestPostingEpochDay",e.lastInterestPostingEpochDay); put("interestRateSchedule",e.interestRateSchedule); put("isSliceAtom",e.isSliceAtom); put("parentAccountId",e.parentAccountId); put("syncId",e.syncId) }) } })
            put("categories", JSONArray().also { array -> database.categories().observeAll().first().forEach { e -> array.put(JSONObject().apply { put("id",e.id); put("name",e.name); put("income",e.isIncomeCategory); put("fallback",e.isSystemFallback); put("isSystemCategory",e.isSystemCategory); put("colorHex",e.colorHex); put("iconName",e.iconName); put("isDisabled",e.isDisabled); put("recordAsIncome",e.recordAsIncome); put("externalKey",e.externalKey); put("syncId",e.syncId) }) } })
            put("transactions", JSONArray().also { array -> database.transactions().observeAll().first().forEach { e -> array.put(JSONObject().apply { put("id",e.id); put("date",e.dateEpochDay); put("description",e.description); put("amount",e.amountPaise); put("category",e.categoryId); put("account",e.accountId); put("type",e.type.name); put("shared",e.isShared); put("share",e.mySharePaise); put("sharedWith",e.sharedWith); put("destAccount",e.destinationAccountId); put("isExcludedFromCalculations",e.isExcludedFromCalculations); put("isExcludedFromReports",e.isExcludedFromCalculations); put("originalExpenseId",e.originalExpenseId); put("isLoanRepayment",e.isLoanRepayment); put("splitDetails",e.splitDetails); put("recordAsIncome",e.recordAsIncome); put("keepInAccountBalance",e.keepInAccountBalance); put("isStatementVerified",e.isStatementVerified); put("settlementGroupId",e.settlementGroupId); put("isSettlementRoundoff",e.isSettlementRoundoff); put("affectsWalletBalance",e.affectsWalletBalance); put("originalPendingPaise",e.originalPendingPaise); put("actualSettledPaise",e.actualSettledPaise); put("externalHash",e.externalHash); put("syncId",e.syncId) }) } })
            put("budgets", JSONArray().also { array -> database.budgets().observeAll().first().forEach { e -> array.put(JSONObject().apply { put("id",e.id); put("category",e.categoryId); put("month",e.monthKey); put("limit",e.limitPaise); put("syncId",e.syncId) }) } })
            put("loans", JSONArray().also { array -> database.loans().observeAll().first().forEach { e -> array.put(JSONObject().apply { put("id",e.id); put("name",e.name); put("principal",e.originalPrincipalPaise); put("outstanding",e.currentOutstandingPaise); put("rate",e.interestRateBps); put("emi",e.emiPaise); put("due",e.nextDueEpochDay); put("tenure",e.remainingTenureMonths); put("paidPrincipal",e.principalPaidPaise); put("paidInterest",e.interestPaidPaise); put("netWorth",e.includeInNetWorth); put("syncId",e.syncId) }) } })
            put("owed", JSONArray().also { array -> database.owed().observeAll().first().forEach { e -> array.put(JSONObject().apply { put("id",e.id); put("person",e.personName); put("amount",e.amountPaise); put("direction",e.direction.name); put("note",e.note); put("source",e.sourceTransactionId); put("originalAmountPaise",e.originalAmountPaise); put("repaidAmountPaise",e.repaidAmountPaise); put("linkedTransactionId",e.linkedTransactionId); put("isSettlement",e.isSettlement); put("dateEpochDay",e.dateEpochDay); put("syncId",e.syncId) }) } })
            put("settlementAllocations", JSONArray().also { array -> database.settlementAllocations().getAll().forEach { e -> array.put(JSONObject().apply { put("id", e.id); put("settlementTransactionId", e.settlementTransactionId); put("owedId", e.owedId); put("appliedPaise", e.appliedPaise); put("personName", e.personName); put("direction", e.direction.name); put("dateEpochDay", e.dateEpochDay); put("affectedAccountBalance", e.affectedAccountBalance); put("syncId", e.syncId) }) } })
            put("people", JSONArray().also { array -> database.people().observeAll().first().forEach { e -> array.put(JSONObject().apply { put("id", e.id); put("name", e.name); put("active", e.isActive); put("syncId", e.syncId) }) } })
            put("cardPayments", JSONArray().also { array -> database.cardPayments().observeAll().first().forEach { e -> array.put(JSONObject().apply { put("id",e.id); put("card",e.cardAccountId); put("source",e.sourceAccountId); put("amount",e.amountPaise); put("date",e.dateEpochDay); put("transactionId",e.transactionId); put("syncId",e.syncId) }) } })
            put("fixedDeposits", JSONArray().also { array -> database.fixedDeposits().observeAll().first().forEach { e -> array.put(JSONObject().apply { put("id",e.id); put("name",e.name); put("accountId",e.linkedAccountId); put("principal",e.principalPaise); put("rate",e.interestRateBps); put("startDate",e.startDateEpochDay); put("maturityDate",e.maturityDateEpochDay); put("maturityAmount",e.maturityAmountPaise); put("description",e.description); put("status",e.status.name); put("compoundingFrequency",e.compoundingFrequency.name); put("isExisting",e.isExisting); put("syncId",e.syncId) }) } })
            put("recurringTransactions", JSONArray().also { array -> database.recurringTransactions().observeAll().first().forEach { e -> array.put(JSONObject().apply { put("id",e.id); put("description",e.description); put("amount",e.amountPaise); put("category",e.categoryId); put("account",e.accountId); put("type",e.type.name); put("frequency",e.frequency.name); put("startDate",e.startDateEpochDay); put("endDate",e.endDateEpochDay); put("nextOccurrence",e.nextOccurrenceEpochDay); put("isEnabled",e.isEnabled); put("isShared",e.isShared); put("share",e.mySharePaise); put("sharedWith",e.sharedWith); put("destAccount",e.destinationAccountId); put("syncId",e.syncId) }) } })
            put("recurringOccurrences", JSONArray().also { array -> database.recurringOccurrences().getAll().forEach { e -> array.put(JSONObject().apply { put("id",e.id); put("scheduleId",e.scheduleId); put("occurrenceDate",e.occurrenceEpochDay); put("transactionId",e.transactionId); put("syncId",e.syncId) }) } })
            put("importHistory", JSONArray().also { array -> database.importHistory().getAll().forEach { e -> array.put(JSONObject().apply { put("id", e.id); put("filename", e.filename); put("fileHash", e.fileHash); put("format", e.format); put("accountId", e.accountId); put("timestamp", e.importTimestampEpochMs); put("imported", e.transactionsImported); put("skipped", e.duplicatesSkipped) }) } })
            put("pendingTransactions", JSONArray().also { array ->
                database.pendingTransactions().observeAll().first().forEach { e ->
                    val includeRaw = e.status == PendingTransactionStatus.PENDING
                    array.put(JSONObject().apply {
                        put("id", e.id)
                        put("rawTitle", if (includeRaw) e.rawTitle else "")
                        put("rawText", if (includeRaw) e.rawText else "")
                        put("sourcePackage", e.sourcePackage)
                        put("postedAt", e.postedAt)
                        put("amount", e.amountPaise)
                        put("type", e.type.name)
                        put("merchantName", e.merchantName)
                        put("matchedAccountId", e.matchedAccountId)
                        put("destinationAccountId", e.destinationAccountId)
                        put("suggestedCategoryId", e.suggestedCategoryId)
                        put("utrOrRef", e.utrOrRef)
                        put("status", e.status.name)
                        put("createdAt", e.createdAt)
                        put("secondarySourcePackage", e.secondarySourcePackage)
                        put("upiReference", e.upiReference)
                        put("sourceChannels", e.sourceChannels)
                        put("sourceCount", e.sourceCount)
                        put("lastMergedAtEpochMs", e.lastMergedAtEpochMs)
                        put("isUserEdited", e.isUserEdited)
                        put("notificationKey", e.notificationKey)
                        put("snapshotDigests", e.snapshotDigests)
                    })
                }
            })
            put("merchantRules", JSONArray().also { array -> database.merchantRules().observeAll().first().forEach { e -> array.put(JSONObject().apply { put("normalizedMerchant", e.normalizedMerchant); put("categoryId", e.categoryId); put("defaultType", e.defaultType.name); put("matchCount", e.matchCount); put("lastUpdatedAt", e.lastUpdatedAt); put("syncId", e.syncId) }) } })
            put("mutedSenderRules", JSONArray().also { array -> database.mutedSenderRules().getAll().forEach { e -> array.put(JSONObject().apply { put("id", e.id); put("sourcePackage", e.sourcePackage); put("keyword", e.keyword); put("displayLabel", e.displayLabel); put("createdAt", e.createdAt) }) } })
        }.toString(2)
    }

    suspend fun restore(text: String, sanitizeTrailingGarbage: Boolean = false) {
        val rawBytes = text.toByteArray(Charsets.UTF_8)
        require(rawBytes.size <= MAX_BACKUP_BYTES) {
            "Backup file exceeds maximum allowed size of ${MAX_BACKUP_BYTES / (1024 * 1024)} MB"
        }
        val inspection = inspectBackupText(text)
        if (inspection.hadTrailingGarbage && !sanitizeTrailingGarbage) {
            throw IllegalArgumentException(
                "Backup file has ${inspection.trailingByteCount} trailing garbage bytes after JSON root object"
            )
        }
        val effectiveText = if (sanitizeTrailingGarbage) inspection.sanitizedJsonText else text
        val root = JSONObject(effectiveText)
        require(root.optString("format") == "spendtrack-backup" && root.optInt("version") == 1) { "Unsupported backup file" }
        fun array(name: String) = root.optJSONArray(name) ?: JSONArray()
        // Validate enum fields before cancelling sync work or wiping local state.
        array("transactions").objects { o ->
            parseEnumStrict<TransactionType>(o.getString("type"), "transactions.type")
        }
        array("owed").objects { o ->
            parseEnumStrict<OwedDirection>(o.getString("direction"), "owed.direction")
        }
        array("settlementAllocations").objects { o ->
            // Every v1 writer with allocations included this flag. Never default lost evidence to cash.
            require(o.opt("affectedAccountBalance") is Boolean) {
                "Cannot verify the wallet effect of a settlement in this backup."
            }
            parseEnumStrict<OwedDirection>(o.getString("direction"), "settlementAllocations.direction")
        }
        array("fixedDeposits").objects { o ->
            parseEnumStrict<CompoundingFrequency>(
                o.enumStringOrDefault("compoundingFrequency", "QUARTERLY"),
                "fixedDeposits.compoundingFrequency",
            )
            parseEnumStrict<FixedDepositStatus>(
                o.enumStringOrDefault("status", "ACTIVE"),
                "fixedDeposits.status",
            )
        }
        array("recurringTransactions").objects { o ->
            parseEnumStrict<TransactionType>(o.getString("type"), "recurringTransactions.type")
            parseEnumStrict<RecurrenceFrequency>(
                o.enumStringOrDefault("frequency", "MONTHLY"),
                "recurringTransactions.frequency",
            )
        }
        array("pendingTransactions").objects { o ->
            parseEnumStrict<TransactionType>(
                o.enumStringOrDefault("type", "EXPENSE"),
                "pendingTransactions.type",
            )
            parseEnumStrict<PendingTransactionStatus>(
                o.enumStringOrDefault("status", "PENDING"),
                "pendingTransactions.status",
            )
        }
        array("merchantRules").objects { o ->
            parseEnumStrict<TransactionType>(
                o.enumStringOrDefault("defaultType", "EXPENSE"),
                "merchantRules.defaultType",
            )
        }
        val coordinator = SyncCoordinatorProvider.get()
        try {
            cancelSyncWorkBeforeRestore()
            syncMutex.withLock {
                restoreTransaction(root)
                SyncRuntimeStatus.reset()
            }
        } finally {
            if (coordinator.isEnabled()) coordinator.ensurePeriodicScheduled()
        }
    }

    private suspend fun restoreTransaction(root: JSONObject) {
        fun array(name: String) = root.optJSONArray(name) ?: JSONArray()
        database.withTransaction {
            database.syncMetadata().clear()
            database.listenerEventLogs().clear(); database.mutedSenderRules().clear(); database.merchantRules().clear(); database.pendingTransactions().clear()
            database.importHistory().clear(); database.recurringOccurrences().clear(); database.recurringTransactions().clear(); database.fixedDeposits().clear(); database.cardPayments().clear(); database.settlementAllocations().clear(); database.transactions().clear(); database.budgets().clear(); database.loans().clear(); database.owed().clear(); database.people().clear(); database.accounts().clear(); database.categories().clear()
            val seenAccountSyncIds = HashSet<String>()
            val rawAccounts = array("accounts").objects { o ->
                val id = o.getLong("id")
                val isCard = o.getBoolean("card")
                val minBalance = if (isCard) 0L else o.optLong("minimumBalancePaise", 0L).coerceAtLeast(0L)
                val isSliceAtom = !isCard && o.optBoolean("isSliceAtom", false)
                val parentAccountId = if (isSliceAtom) o.longOrNull("parentAccountId")?.takeIf { it > 0L && it != id } else null
                AccountEntity(
                    id = id,
                    name = o.getString("name"),
                    bank = o.optString("bank"),
                    maskedNumber = o.optString("masked"),
                    balancePaise = o.getLong("balance"),
                    isCreditCard = isCard,
                    creditLimitPaise = o.longOrNull("limit")?.coerceAtLeast(0L),
                    statementCycleDay = o.intOrNull("cycle"),
                    dueDay = o.intOrNull("due"),
                    minimumBalancePaise = minBalance,
                    interestRateBps = o.optInt("interestRateBps", 0).coerceAtLeast(0),
                    interestCalculationMethod = o.optString("interestCalculationMethod", "DAILY"),
                    interestCreditFrequency = o.optString("interestCreditFrequency", "QUARTERLY"),
                    lastInterestPostingEpochDay = o.longOrNull("lastInterestPostingEpochDay"),
                    interestRateSchedule = o.optString("interestRateSchedule", ""),
                    isSliceAtom = isSliceAtom,
                    parentAccountId = parentAccountId,
                    syncId = o.uniqueSyncId(seenAccountSyncIds),
                )
            }
            val restoredAccountIds = rawAccounts.mapTo(HashSet()) { it.id }
            database.accounts().insertAll(
                rawAccounts.map { acc ->
                    acc.copy(parentAccountId = acc.parentAccountId?.takeIf { it > 0L && it != acc.id && it in restoredAccountIds })
                }
            )
            val seenCategorySyncIds = HashSet<String>()
            val rawCategoryInputs = array("categories").objects { o ->
                val id = o.getLong("id")
                val catName = o.getString("name")
                val isIncome = o.getBoolean("income")
                val isFallback = o.getBoolean("fallback")
                val isSystemCategory = o.optBoolean("isSystemCategory", false)
                val explicitKey = DefaultCategoryKeys.normalizeExternalKey(o.optString("externalKey"))
                val candidateKey = explicitKey ?: DefaultCategoryKeys.canonicalKeyFor(
                    name = catName,
                    isIncomeCategory = isIncome,
                    isSystemFallback = isFallback,
                    isSystemCategory = isSystemCategory,
                )
                Triple(
                    o,
                    CategoryEntity(
                        id = id,
                        name = catName,
                        isIncomeCategory = isIncome,
                        isSystemFallback = isFallback,
                        isSystemCategory = isSystemCategory,
                        colorHex = o.optString("colorHex").nullIfBlank(),
                        iconName = o.optString("iconName").nullIfBlank(),
                        isDisabled = o.optBoolean("isDisabled", false),
                        recordAsIncome = o.optBoolean("recordAsIncome", true),
                        externalKey = null,
                        syncId = o.uniqueSyncId(seenCategorySyncIds),
                    ),
                    candidateKey,
                )
            }
            val claimedKeys = HashSet<String>()
            val winningIndexByKey = HashMap<String, Int>()
            rawCategoryInputs
                .withIndex()
                .sortedWith(
                    compareByDescending<IndexedValue<Triple<JSONObject, CategoryEntity, String?>>> {
                        val entity = it.value.second
                        entity.isSystemCategory || entity.isSystemFallback
                    }.thenBy { it.value.second.id }.thenBy { it.index }
                )
                .forEach { indexed ->
                    val candidateKey = indexed.value.third?.nullIfBlank()
                    if (candidateKey != null && claimedKeys.add(candidateKey)) {
                        winningIndexByKey[candidateKey] = indexed.index
                    }
                }
            val restoredCategories = rawCategoryInputs.mapIndexed { idx, (_, entity, candidateKey) ->
                val normalizedCandidate = candidateKey?.nullIfBlank()
                val resolvedKey = if (normalizedCandidate != null && winningIndexByKey[normalizedCandidate] == idx) {
                    normalizedCandidate
                } else {
                    null
                }
                entity.copy(externalKey = resolvedKey)
            }
            val restoredCategoryIds = restoredCategories.mapTo(HashSet()) { it.id }
            val fallbackExpenseCatId = DataHealthAuditor.resolveFallbackCategory(isIncome = false, allCategories = restoredCategories)?.id ?: 0L
            val fallbackIncomeCatId = DataHealthAuditor.resolveFallbackCategory(isIncome = true, allCategories = restoredCategories)?.id ?: 0L
            database.categories().insertAll(restoredCategories)

            val seenLoanSyncIds = HashSet<String>()
            val rawLoans = array("loans").objects { o ->
                val principal = o.getLong("principal")
                val outstanding = o.getLong("outstanding")
                val rate = o.getInt("rate")
                val emi = o.getLong("emi")
                val tenure = o.getInt("tenure")
                require(principal >= 0L && outstanding >= 0L && rate >= 0 && emi >= 0L && tenure >= 0) { "Invalid loan field" }
                LoanEntity(
                    o.getLong("id"),
                    o.getString("name"),
                    principal,
                    outstanding,
                    rate,
                    emi,
                    o.getLong("due"),
                    tenure,
                    o.getLong("paidPrincipal").coerceAtLeast(0L),
                    o.getLong("paidInterest").coerceAtLeast(0L),
                    o.getBoolean("netWorth"),
                    syncId = o.uniqueSyncId(seenLoanSyncIds),
                )
            }
            val restoredLoanIds = rawLoans.mapTo(HashSet()) { it.id }

            val seenTxSyncIds = HashSet<String>()
            val rawTransactions = array("transactions").objects { o ->
                val type = parseEnumStrict<TransactionType>(o.getString("type"), "transactions.type")
                val amountPaise = o.getLong("amount")
                require(amountPaise >= 0L) { "Invalid transaction amount" }
                val isSettlementRoundoff = o.optBoolean("isSettlementRoundoff", false)
                val affectsWalletBalance = o.optBoolean("affectsWalletBalance", !isSettlementRoundoff)
                val rawCatId = o.getLong("category")
                val resolvedCategoryId = when {
                    type == TransactionType.TRANSFER -> 0L
                    rawCatId > 0L && rawCatId in restoredCategoryIds -> rawCatId
                    rawCatId > 0L -> if (type == TransactionType.INCOME) fallbackIncomeCatId else fallbackExpenseCatId
                    else -> 0L
                }
                val rawAccId = o.getLong("account")
                TransactionEntity(
                    id = o.getLong("id"),
                    dateEpochDay = o.getLong("date"),
                    description = o.getString("description"),
                    amountPaise = amountPaise,
                    categoryId = resolvedCategoryId,
                    accountId = rawAccId.takeIf { it > 0L && it in restoredAccountIds } ?: 0L,
                    type = type,
                    isShared = o.getBoolean("shared"),
                    mySharePaise = o.longOrNull("share")?.coerceAtLeast(0L),
                    sharedWith = o.optString("sharedWith"),
                    destinationAccountId = o.longOrNull("destAccount")?.takeIf { it > 0L && it in restoredAccountIds },
                    isExcludedFromCalculations = o.optBoolean("isExcludedFromCalculations", o.optBoolean("isExcludedFromReports", false)),
                    originalExpenseId = o.longOrNull("originalExpenseId"),
                    isLoanRepayment = o.optBoolean("isLoanRepayment", o.optString("description").startsWith("Loan Repayment:")),
                    splitDetails = o.optString("splitDetails", ""),
                    recordAsIncome = o.optBoolean("recordAsIncome", true),
                    keepInAccountBalance = o.optBoolean("keepInAccountBalance", false),
                    isStatementVerified = o.optBoolean("isStatementVerified", false),
                    settlementGroupId = o.stringOrNull("settlementGroupId").nullIfBlank(),
                    isSettlementRoundoff = isSettlementRoundoff,
                    affectsWalletBalance = affectsWalletBalance,
                    originalPendingPaise = o.longOrNull("originalPendingPaise")?.coerceAtLeast(0L),
                    actualSettledPaise = o.longOrNull("actualSettledPaise")?.coerceAtLeast(0L),
                    externalHash = o.stringOrNull("externalHash").nullIfBlank(),
                    syncId = o.uniqueSyncId(seenTxSyncIds),
                )
            }
            val restoredTxIds = rawTransactions.mapTo(HashSet()) { it.id }
            val seenTxHashes = HashSet<String>()
            database.transactions().insertAll(
                rawTransactions.map { tx ->
                    val hash = tx.externalHash.nullIfBlank()
                    val dedupHash = if (hash != null && seenTxHashes.add(hash)) hash else null
                    val validOrigId = tx.originalExpenseId?.takeIf { origId ->
                        origId > 0L && if (tx.isLoanRepayment) {
                            origId in restoredLoanIds
                        } else {
                            origId != tx.id && origId in restoredTxIds
                        }
                    }
                    tx.copy(
                        externalHash = dedupHash,
                        originalExpenseId = validOrigId,
                    )
                }
            )
            val seenBudgetSyncIds = HashSet<String>()
            database.budgets().insertAll(
                array("budgets").objects { o ->
                    val limit = o.getLong("limit")
                    require(limit >= 0L) { "Invalid budget limit" }
                    val categoryId = o.getLong("category")
                    if (categoryId <= 0L || categoryId !in restoredCategoryIds) return@objects null
                    BudgetEntity(
                        id = o.getLong("id"),
                        categoryId = categoryId,
                        monthKey = o.getString("month"),
                        limitPaise = limit,
                        syncId = o.uniqueSyncId(seenBudgetSyncIds),
                    )
                }.filterNotNull()
            )
            database.loans().insertAll(rawLoans)
            val seenOwedSyncIds = HashSet<String>()
            val restoredOwed = array("owed").objects { o ->
                val direction = parseEnumStrict<OwedDirection>(o.getString("direction"), "owed.direction")
                val amount = o.getLong("amount")
                require(amount >= 0L) { "Invalid owed amount" }
                val originalAmount = o.optLong("originalAmountPaise", amount).let { if (it == 0L) amount else it }.coerceAtLeast(0L)
                val repaidAmount = o.optLong("repaidAmountPaise", 0L).coerceAtLeast(0L)
                OwedEntity(
                    id = o.getLong("id"),
                    personName = o.getString("person"),
                    amountPaise = amount,
                    direction = direction,
                    note = o.optString("note"),
                    sourceTransactionId = o.longOrNull("source")?.takeIf { it > 0L && it in restoredTxIds },
                    originalAmountPaise = originalAmount,
                    repaidAmountPaise = repaidAmount,
                    linkedTransactionId = o.longOrNull("linkedTransactionId")?.takeIf { it > 0L && it in restoredTxIds },
                    isSettlement = o.optBoolean("isSettlement", o.longOrNull("linkedTransactionId") != null),
                    dateEpochDay = o.longOrNull("dateEpochDay"),
                    syncId = o.uniqueSyncId(seenOwedSyncIds),
                )
            }
            val restoredOwedIds = restoredOwed.mapTo(HashSet()) { it.id }
            database.owed().insertAll(restoredOwed)
            val seenPersonSyncIds = HashSet<String>()
            val seenNormalizedPeople = HashSet<String>()
            database.people().let { dao ->
                array("people").objects { o ->
                    val name = o.getString("name").trim().replace(Regex("\\s+"), " ")
                    val normalizedName = name.lowercase(java.util.Locale.ROOT)
                    if (name.isBlank() || !seenNormalizedPeople.add(normalizedName)) return@objects null
                    PersonEntity(
                        id = o.getLong("id"), name = name,
                        normalizedName = normalizedName,
                        isActive = o.optBoolean("active", true),
                        syncId = o.uniqueSyncId(seenPersonSyncIds),
                    )
                }.filterNotNull().forEach { person -> dao.insert(person) }
            }
            val seenCardPaymentSyncIds = HashSet<String>()
            database.cardPayments().insertAll(
                array("cardPayments").objects { o ->
                    val amount = o.getLong("amount")
                    require(amount > 0L) { "Invalid card payment amount" }
                    val cardId = o.getLong("card")
                    val sourceId = o.getLong("source")
                    if (cardId !in restoredAccountIds || (sourceId != 0L && sourceId !in restoredAccountIds)) return@objects null
                    CardPaymentEntity(
                        o.getLong("id"),
                        cardId,
                        sourceId,
                        amount,
                        o.getLong("date"),
                        transactionId = o.longOrNull("transactionId")?.takeIf { it > 0L && it in restoredTxIds },
                        syncId = o.uniqueSyncId(seenCardPaymentSyncIds),
                    )
                }.filterNotNull()
            )
            val seenAllocationSyncIds = HashSet<String>()
            database.settlementAllocations().insertAll(
                array("settlementAllocations").objects { o ->
                    val settlementTxId = o.getLong("settlementTransactionId")
                    val owedId = o.getLong("owedId")
                    if (settlementTxId !in restoredTxIds || owedId !in restoredOwedIds) return@objects null
                    val direction = parseEnumStrict<OwedDirection>(o.getString("direction"), "settlementAllocations.direction")
                    SettlementAllocationEntity(
                        id = o.getLong("id"),
                        settlementTransactionId = settlementTxId,
                        owedId = owedId,
                        appliedPaise = o.getLong("appliedPaise").coerceAtLeast(0L),
                        personName = o.optString("personName", ""),
                        direction = direction,
                        dateEpochDay = o.getLong("dateEpochDay"),
                        affectedAccountBalance = o.getBoolean("affectedAccountBalance"),
                        syncId = o.uniqueSyncId(seenAllocationSyncIds),
                    )
                }.filterNotNull()
            )
            val seenFdSyncIds = HashSet<String>()
            database.fixedDeposits().insertAll(
                array("fixedDeposits").objects { o ->
                    val linkedAccountId = o.getLong("accountId")
                    if (linkedAccountId !in restoredAccountIds) return@objects null
                    val freq = parseEnumStrict<CompoundingFrequency>(
                        o.enumStringOrDefault("compoundingFrequency", "QUARTERLY"),
                        "fixedDeposits.compoundingFrequency",
                    )
                    val status = parseEnumStrict<FixedDepositStatus>(
                        o.enumStringOrDefault("status", "ACTIVE"),
                        "fixedDeposits.status",
                    )
                    val isExisting = o.optBoolean("isExisting", false)
                    val principal = o.getLong("principal")
                    val rate = o.getInt("rate")
                    val maturityAmount = o.getLong("maturityAmount")
                    require(principal >= 0L && rate >= 0 && maturityAmount >= 0L) { "Invalid fixed deposit field" }
                    FixedDepositEntity(
                        id = o.getLong("id"),
                        name = o.getString("name"),
                        linkedAccountId = linkedAccountId,
                        principalPaise = principal,
                        interestRateBps = rate,
                        startDateEpochDay = o.getLong("startDate"),
                        maturityDateEpochDay = o.getLong("maturityDate"),
                        maturityAmountPaise = maturityAmount,
                        description = o.optString("description", ""),
                        status = status,
                        compoundingFrequency = freq,
                        isExisting = isExisting,
                        syncId = o.uniqueSyncId(seenFdSyncIds),
                    )
                }.filterNotNull()
            )
            val seenRecurringSyncIds = HashSet<String>()
            val restoredRecurring = array("recurringTransactions").objects { o ->
                val categoryId = o.getLong("category")
                val accountId = o.getLong("account")
                if (categoryId !in restoredCategoryIds || accountId !in restoredAccountIds) return@objects null
                val type = parseEnumStrict<TransactionType>(o.getString("type"), "recurringTransactions.type")
                val frequency = parseEnumStrict<RecurrenceFrequency>(
                    o.enumStringOrDefault("frequency", "MONTHLY"),
                    "recurringTransactions.frequency",
                )
                val amount = o.getLong("amount")
                require(amount >= 0L) { "Invalid recurring transaction amount" }
                RecurringTransactionEntity(
                    id = o.getLong("id"),
                    description = o.getString("description"),
                    amountPaise = amount,
                    categoryId = categoryId,
                    accountId = accountId,
                    type = type,
                    frequency = frequency,
                    startDateEpochDay = o.getLong("startDate"),
                    endDateEpochDay = o.longOrNull("endDate"),
                    nextOccurrenceEpochDay = o.getLong("nextOccurrence"),
                    isEnabled = o.optBoolean("isEnabled", true),
                    isShared = o.optBoolean("isShared", false),
                    mySharePaise = o.longOrNull("share")?.coerceAtLeast(0L),
                    sharedWith = o.optString("sharedWith", ""),
                    destinationAccountId = o.longOrNull("destAccount")?.takeIf { it > 0L && it in restoredAccountIds },
                    syncId = o.uniqueSyncId(seenRecurringSyncIds),
                )
            }.filterNotNull()
            val restoredRecurringIds = restoredRecurring.mapTo(HashSet()) { it.id }
            database.recurringTransactions().insertAll(restoredRecurring)
            val seenOccSyncIds = HashSet<String>()
            database.recurringOccurrences().insertAll(
                array("recurringOccurrences").objects { o ->
                    val scheduleId = o.getLong("scheduleId")
                    val transactionId = o.getLong("transactionId")
                    if (scheduleId !in restoredRecurringIds || transactionId !in restoredTxIds) return@objects null
                    RecurringOccurrenceEntity(
                        id = o.getLong("id"),
                        scheduleId = scheduleId,
                        occurrenceEpochDay = o.getLong("occurrenceDate"),
                        transactionId = transactionId,
                        syncId = o.uniqueSyncId(seenOccSyncIds),
                    )
                }.filterNotNull()
            )
            val pendingTxIds = restoredTxIds
            database.importHistory().insertAll(array("importHistory").objects { o ->
                ImportHistoryEntity(
                    id = o.getLong("id"),
                    filename = o.getString("filename"),
                    fileHash = o.getString("fileHash"),
                    format = o.getString("format"),
                    accountId = o.getLong("accountId"),
                    importTimestampEpochMs = o.getLong("timestamp"),
                    transactionsImported = o.getInt("imported"),
                    duplicatesSkipped = o.getInt("skipped")
                )
            })
            database.pendingTransactions().insertAll(array("pendingTransactions").objects { o ->
                val type = parseEnumStrict<TransactionType>(
                    o.enumStringOrDefault("type", "EXPENSE"),
                    "pendingTransactions.type",
                )
                val status = parseEnumStrict<PendingTransactionStatus>(
                    o.enumStringOrDefault("status", "PENDING"),
                    "pendingTransactions.status",
                )
                val matchedAccountId = o.longOrNull("matchedAccountId")?.takeIf { it in restoredAccountIds }
                val destAccountId = o.longOrNull("destinationAccountId")?.takeIf { it in restoredAccountIds }
                val suggestedCategoryId = o.longOrNull("suggestedCategoryId")?.takeIf { it in restoredCategoryIds }
                val utrOrRef = if (o.isNull("utrOrRef")) null else o.optString("utrOrRef").takeIf { it.isNotBlank() }
                val secondarySourcePkg = if (o.isNull("secondarySourcePackage")) null else o.optString("secondarySourcePackage").takeIf { it.isNotBlank() }
                val upiReference = o.stringOrNull("upiReference")
                val sourceChannels = o.optString("sourceChannels", "")
                val sourceCount = o.optInt("sourceCount", 1).coerceAtLeast(1)
                val lastMergedAtEpochMs = o.longOrNull("lastMergedAtEpochMs")
                val isUserEdited = o.optBoolean("isUserEdited", false)
                val notificationKey = o.stringOrNull("notificationKey")
                val amountPaise = o.getLong("amount")
                require(amountPaise >= 0L) { "Invalid pending transaction amount" }
                PendingTransactionEntity(
                    id = o.getLong("id"),
                    rawTitle = o.optString("rawTitle", ""),
                    rawText = o.optString("rawText", ""),
                    sourcePackage = o.optString("sourcePackage", ""),
                    postedAt = o.getLong("postedAt"),
                    amountPaise = amountPaise,
                    type = type,
                    merchantName = o.optString("merchantName", ""),
                    matchedAccountId = matchedAccountId,
                    destinationAccountId = destAccountId,
                    suggestedCategoryId = suggestedCategoryId,
                    utrOrRef = utrOrRef,
                    status = status,
                    createdAt = o.optLong("createdAt", System.currentTimeMillis()),
                    secondarySourcePackage = secondarySourcePkg,
                    upiReference = upiReference,
                    sourceChannels = sourceChannels,
                    sourceCount = sourceCount,
                    lastMergedAtEpochMs = lastMergedAtEpochMs,
                    isUserEdited = isUserEdited,
                    notificationKey = notificationKey,
                    snapshotDigests = o.stringOrNull("snapshotDigests"),
                )
            })
            val seenMerchantSyncIds = HashSet<String>()
            database.merchantRules().insertAll(
                array("merchantRules").objects { o ->
                    val defaultType = parseEnumStrict<TransactionType>(
                        o.enumStringOrDefault("defaultType", "EXPENSE"),
                        "merchantRules.defaultType",
                    )
                    val rawCategoryId = o.getLong("categoryId")
                    val resolvedRuleCategoryId = when {
                        defaultType == TransactionType.TRANSFER -> 0L
                        rawCategoryId > 0L && rawCategoryId in restoredCategoryIds -> rawCategoryId
                        defaultType == TransactionType.INCOME && fallbackIncomeCatId > 0L -> fallbackIncomeCatId
                        defaultType == TransactionType.EXPENSE && fallbackExpenseCatId > 0L -> fallbackExpenseCatId
                        else -> return@objects null
                    }
                    MerchantRuleEntity(
                        normalizedMerchant = o.getString("normalizedMerchant"),
                        categoryId = resolvedRuleCategoryId,
                        defaultType = defaultType,
                        matchCount = o.optInt("matchCount", 1).coerceAtLeast(1),
                        lastUpdatedAt = o.optLong("lastUpdatedAt", System.currentTimeMillis()),
                        syncId = o.uniqueSyncId(seenMerchantSyncIds),
                    )
                }.filterNotNull()
            )
            database.mutedSenderRules().insertAll(array("mutedSenderRules").objects { o ->
                val sourcePkg = if (o.isNull("sourcePackage")) null else o.optString("sourcePackage").takeIf { it.isNotBlank() }
                MutedSenderRuleEntity(
                    id = o.getLong("id"),
                    sourcePackage = sourcePkg,
                    keyword = o.optString("keyword", ""),
                    displayLabel = o.optString("displayLabel", ""),
                    createdAt = o.optLong("createdAt", System.currentTimeMillis())
                )
            })
            val historicalNames = database.owed().observeAll().first().map { it.personName } +
                database.transactions().observeAll().first().flatMap { transaction ->
                    val split = SharedExpenseHelper.deserialize(transaction.splitDetails)
                    split?.participants.orEmpty() + split?.shares?.keys.orEmpty() + transaction.sharedWith.split(",")
                } +
                database.recurringTransactions().getSharedSchedules().flatMap { schedule ->
                    schedule.sharedWith.split(",")
                }
            historicalNames.forEach { rawName ->
                val name = rawName.trim().replace(Regex("\\s+"), " ")
                if (name.isBlank() || name.equals("you", true) || name.equals("me", true)) return@forEach
                val normalized = name.lowercase(java.util.Locale.ROOT)
                if (database.people().getByNormalizedName(normalized) == null) {
                    database.people().insert(PersonEntity(name = name, normalizedName = normalized))
                }
            }
        }
    }

    private fun JSONObject.enumStringOrDefault(key: String, defaultValue: String): String =
        if (has(key) && !isNull(key)) getString(key) else defaultValue

    private fun <T> JSONArray.objects(map: (JSONObject) -> T): List<T> = List(length()) { map(getJSONObject(it)) }
    private fun JSONObject.longOrNull(key: String): Long? = if (!has(key) || isNull(key)) null else getLong(key)
    private fun JSONObject.intOrNull(key: String): Int? = if (!has(key) || isNull(key)) null else getInt(key)
    private fun JSONObject.stringOrNull(key: String): String? =
        if (!has(key) || isNull(key)) null else optString(key).takeIf { it.isNotBlank() }

    private fun JSONObject.uniqueSyncId(seen: MutableSet<String>): String {
        val candidate = stringOrNull("syncId")
        val resolved = if (candidate != null && seen.add(candidate)) candidate else {
            var generated = com.spendtrack.app.sync.UuidV7.generate()
            while (!seen.add(generated)) {
                generated = com.spendtrack.app.sync.UuidV7.generate()
            }
            generated
        }
        return resolved
    }

    companion object {
        const val MAX_BACKUP_BYTES = 25L * 1024 * 1024

        /**
         * Validates and prepares a serialized JSON backup into UTF-8 bytes, verifying round-trip JSON syntax
         * and zero trailing data after the closing root brace.
         */
        fun prepareValidatedUtf8Bytes(text: String): ByteArray {
            val inspection = inspectBackupText(text)
            require(!inspection.hadTrailingGarbage) {
                "Refusing to write backup with ${inspection.trailingByteCount} trailing bytes"
            }
            val bytes = inspection.sanitizedJsonText.toByteArray(Charsets.UTF_8)
            val roundTrip = JSONObject(String(bytes, Charsets.UTF_8))
            require(roundTrip.optString("format") == "spendtrack-backup" && roundTrip.optInt("version") == 1) {
                "Backup serialization validation failed"
            }
            return bytes
        }

        /**
         * Writes validated UTF-8 bytes to a SAF [Uri] using truncating `"wt"` mode (plus explicit channel truncate
         * where supported) and verifies the resulting file size to prevent stale trailing bytes.
         */
        fun writeSafBackupTruncated(contentResolver: ContentResolver, uri: Uri, text: String): Int {
            val bytes = prepareValidatedUtf8Bytes(text)
            val pfd = contentResolver.openFileDescriptor(uri, "wt")
            if (pfd != null) {
                android.os.ParcelFileDescriptor.AutoCloseOutputStream(pfd).use { out ->
                    runCatching { out.channel.truncate(0L) }
                    out.write(bytes)
                    out.flush()
                    runCatching { out.fd.sync() }
                    val actualSize = pfd.statSize
                    if (actualSize >= 0L && actualSize != bytes.size.toLong()) {
                        error("SAF write size mismatch: expected ${bytes.size} bytes, got $actualSize bytes")
                    }
                }
                return bytes.size
            }
            val stream = contentResolver.openOutputStream(uri, "wt")
                ?: error("Unable to write backup file")
            stream.use { out ->
                out.write(bytes)
                out.flush()
            }
            return bytes.size
        }

        /**
         * Scans a raw JSON backup string for the root `{...}` object boundary, detects trailing non-whitespace bytes
         * caused by non-truncating SAF overwrites, and validates the recovered prefix.
         */
        fun inspectBackupText(text: String): BackupInspectionResult {
            val trimmedStart = text.indexOf('{')
            require(trimmedStart >= 0 && text.substring(0, trimmedStart).trimStart('\uFEFF').isBlank()) {
                "Invalid JSON backup: expected root '{' object"
            }
            var depth = 0
            var inString = false
            var escaped = false
            var rootEndIndex = -1
            for (i in trimmedStart until text.length) {
                val c = text[i]
                if (escaped) {
                    escaped = false
                    continue
                }
                if (inString) {
                    when (c) {
                        '\\' -> escaped = true
                        '"' -> inString = false
                    }
                    continue
                }
                when (c) {
                    '"' -> inString = true
                    '{' -> depth++
                    '}' -> {
                        depth--
                        if (depth == 0) {
                            rootEndIndex = i
                            break
                        }
                    }
                }
            }
            require(rootEndIndex >= trimmedStart) {
                "Invalid JSON backup: unterminated root object"
            }
            val prefix = text.substring(trimmedStart, rootEndIndex + 1)
            val root = JSONObject(prefix)
            require(root.optString("format") == "spendtrack-backup" && root.optInt("version") == 1) {
                "Unsupported backup file"
            }
            val tail = text.substring(rootEndIndex + 1)
            val nonWhitespaceTail = tail.trim()
            val trailingBytes = if (nonWhitespaceTail.isEmpty()) 0 else tail.toByteArray(Charsets.UTF_8).size
            return BackupInspectionResult(
                sanitizedJsonText = prefix,
                hadTrailingGarbage = nonWhitespaceTail.isNotEmpty(),
                trailingByteCount = trailingBytes,
                validEndIndex = rootEndIndex + 1,
                trailingPreview = nonWhitespaceTail.take(48),
            )
        }
    }
}
