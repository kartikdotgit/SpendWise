package com.spendtrack.app.ui

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.spendtrack.app.data.local.DatabaseProvider
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.BudgetEntity
import com.spendtrack.app.data.local.FixedDepositEntity
import com.spendtrack.app.data.local.CompoundingFrequency
import com.spendtrack.app.data.local.RecurringTransactionEntity
import com.spendtrack.app.data.local.LoanEntity
import com.spendtrack.app.data.local.ListenerEventLogEntity
import com.spendtrack.app.data.local.OwedEntity
import com.spendtrack.app.data.local.PendingTransactionEntity
import com.spendtrack.app.data.local.MerchantRuleEntity
import com.spendtrack.app.data.local.MutedSenderRuleEntity
import com.spendtrack.app.data.repository.DataHealthReport
import com.spendtrack.app.data.repository.DataHealthRepairSummary
import com.spendtrack.app.data.repository.FinanceRepository
import com.spendtrack.app.data.repository.InterestBackfillPreview
import com.spendtrack.app.data.repository.InterestBackfillResult
import com.spendtrack.app.data.repository.BackupRepository
import com.spendtrack.app.notifications.ApproveResult
import com.spendtrack.app.notifications.CapturedNotificationInput
import com.spendtrack.app.notifications.DraftNotificationHelper
import com.spendtrack.app.notifications.NotificationAutoDraftPreferences
import com.spendtrack.app.notifications.NotificationDraftRepository
import com.spendtrack.app.notifications.SandboxTestResult
import com.spendtrack.app.reminders.ReminderWorker
import com.spendtrack.app.sync.SyncCoordinatorProvider
import com.spendtrack.app.sync.SyncPreferences
import com.spendtrack.app.sync.engine.SyncExecutionLock
import com.spendtrack.app.sync.remote.CloudAuthManagerProvider
import com.spendtrack.app.sync.remote.CloudAuthState
import com.spendtrack.app.sync.remote.SupabaseClientProvider
import com.spendtrack.app.sync.worker.WorkManagerSyncCoordinator
import com.spendtrack.app.widget.SpendTrackWidgetUpdater
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class FinanceViewModel(application: Application) : AndroidViewModel(application) {
    private val database = DatabaseProvider.get(application)
    private val repository = FinanceRepository(database)
    private val backupRepository = BackupRepository(
        database = database,
        cancelSyncWorkBeforeRestore = { WorkManagerSyncCoordinator.cancelAndAwaitSync(application) },
    )
    private val draftRepository = NotificationDraftRepository(application, database)
    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage = _errorMessage.asStateFlow()

    fun clearError() {
        _errorMessage.value = null
    }

    fun reportError(message: String) {
        _errorMessage.value = message
    }

    private suspend inline fun <T> runSuspendingCatching(block: () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (t: Throwable) {
            Result.failure(t)
        }

    private fun launchAction(action: suspend () -> Unit) = viewModelScope.launch {
        runSuspendingCatching { action() }
            .onFailure {
                _errorMessage.value = it.localizedMessage ?: "An unexpected error occurred"
            }
    }

    private val _transactionsReadError = MutableStateFlow<String?>(null)
    val transactionsReadError = _transactionsReadError.asStateFlow()

    val accounts = repository.accounts.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val categories = repository.categories.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val transactions = repository.transactions
        .onEach { _transactionsReadError.value = null }
        .catch { err ->
            _transactionsReadError.value = err.localizedMessage ?: "Unable to read transactions"
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val loans = repository.loans.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val owed = repository.owed.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val settlementAllocations = repository.settlementAllocations.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val budgets = repository.budgets.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val fixedDeposits = repository.fixedDeposits.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val recurringTransactions = repository.recurringTransactions.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val people = repository.people.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val activePeople = repository.activePeople.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val pendingDraftsState = draftRepository.pendingDrafts
        .map<List<PendingTransactionEntity>, List<PendingTransactionEntity>?> { it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val pendingDrafts = draftRepository.pendingDrafts.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val pendingDraftCount = draftRepository.pendingCount.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)
    val mutedSenderRules = draftRepository.mutedRules.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val merchantRules = draftRepository.merchantRules.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val recentListenerEvents = draftRepository.recentListenerEvents.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        viewModelScope.launch {
            val app = getApplication<Application>()
            val wasPullCompletedAtBoot = SyncPreferences.isInitialPullCompleted(app)
            awaitInitialCloudPullIfNeeded(app)
            runStartupMaintenanceUnlocked(app)

            // If startup ran offline and user later signs into Cloud Sync in the same session,
            // run catch-up maintenance once initial cloud pull completes.
            if (!wasPullCompletedAtBoot && !SyncPreferences.isInitialPullCompleted(app)) {
                SyncPreferences.stateRevision.first { SyncPreferences.isInitialPullCompleted(app) }
                runCatchUpMaintenanceUnlocked(app)
            }
        }
    }

    private suspend fun isAuthenticatedAndAwaitingInitialPull(app: Application): Boolean {
        if (!SyncPreferences.isCloudSyncEnabled(app) || !SupabaseClientProvider.isConfigured()) {
            return false
        }
        if (SyncPreferences.isInitialPullCompleted(app)) {
            return false
        }
        val authManager = CloudAuthManagerProvider.get(app)
        runSuspendingCatching { authManager.refreshState() }
        return authManager.authState.value is CloudAuthState.SignedIn &&
            !SyncPreferences.isInitialPullCompleted(app)
    }

    private suspend fun awaitInitialCloudPullIfNeeded(app: Application) {
        if (!isAuthenticatedAndAwaitingInitialPull(app)) return
        val authManager = CloudAuthManagerProvider.get(app)
        SyncCoordinatorProvider.get().requestImmediateSync()
        combine(
            SyncPreferences.stateRevision,
            authManager.authState,
        ) { _, auth ->
            SyncPreferences.isInitialPullCompleted(app) ||
                !SyncPreferences.isCloudSyncEnabled(app) ||
                auth !is CloudAuthState.SignedIn
        }.first { it }
    }

    private suspend fun runStartupMaintenanceUnlocked(app: Application) {
        SyncExecutionLock.mutex.withLock {
            repository.ensureStarterData()
            val appPrefs = app.getSharedPreferences("spendtrack_app_meta", Context.MODE_PRIVATE)
            if (!appPrefs.getBoolean("people_history_synced_v1", false)) {
                repository.syncPeopleFromHistory()
                appPrefs.edit().putBoolean("people_history_synced_v1", true).apply()
            }
            val maturedFds = repository.matureDueDepositsWithDetails()
            if (maturedFds.isNotEmpty()) {
                ReminderWorker.notifyMaturedDeposits(app, maturedFds)
            }
            val recurringResult = repository.processDueRecurringTransactionsWithDetails()
            recurringResult.processedScheduleIds.forEach { scheduleId ->
                ReminderWorker.cancelRecurringReminder(app, scheduleId)
            }
            repository.processDueSavingsInterest()
        }
        com.spendtrack.app.data.backup.DailyBackupManager.performDailyBackup(
            app,
            DatabaseProvider.get(app),
            skipIfTodayExists = true,
        )
        notifyWidgets()
    }

    private suspend fun runCatchUpMaintenanceUnlocked(app: Application) {
        SyncExecutionLock.mutex.withLock {
            repository.ensureStarterData()
            val maturedFds = repository.matureDueDepositsWithDetails()
            if (maturedFds.isNotEmpty()) {
                ReminderWorker.notifyMaturedDeposits(app, maturedFds)
            }
            val recurringResult = repository.processDueRecurringTransactionsWithDetails()
            recurringResult.processedScheduleIds.forEach { scheduleId ->
                ReminderWorker.cancelRecurringReminder(app, scheduleId)
            }
            repository.processDueSavingsInterest()
        }
        notifyWidgets()
    }

    fun addFixedDeposit(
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
    ) = launchAction {
        repository.addFixedDeposit(name, linkedAccountId, principalPaise, interestRateBps, startDateEpochDay, maturityDateEpochDay, maturityAmountPaise, description, compoundingFrequency, isExisting)
        notifyWidgets()
    }
    fun updateFixedDeposit(fd: FixedDepositEntity) = launchAction {
        repository.updateFixedDeposit(fd)
        ReminderWorker.cancelFdReminder(getApplication(), fd.id)
        notifyWidgets()
    }
    fun deleteFixedDeposit(fd: FixedDepositEntity) = launchAction {
        repository.deleteFixedDeposit(fd)
        ReminderWorker.cancelFdReminder(getApplication(), fd.id)
        notifyWidgets()
    }
    fun matureFixedDeposit(fdId: Long) = launchAction {
        repository.matureFixedDeposit(fdId)
        ReminderWorker.cancelFdReminder(getApplication(), fdId)
        notifyWidgets()
    }
    fun matureDueDeposits() = launchAction {
        val maturedFds = repository.matureDueDepositsWithDetails()
        if (maturedFds.isNotEmpty()) {
            ReminderWorker.notifyMaturedDeposits(getApplication(), maturedFds)
        }
        notifyWidgets()
    }
    private fun notifyWidgets() {
        viewModelScope.launch {
            SpendTrackWidgetUpdater.updateAll(getApplication())
        }
    }

    fun addTransaction(value: TransactionEntity) = launchAction {
        repository.addTransaction(value)
        if (value.type == com.spendtrack.app.data.local.TransactionType.TRANSFER && value.destinationAccountId != null) {
            ReminderWorker.cancelCardReminderIfSettled(getApplication(), database, value.destinationAccountId)
        }
        notifyWidgets()
    }
    fun deleteTransaction(id: Long, deleteLinkedSettlementGroup: Boolean = false) = launchAction {
        repository.deleteTransaction(id, deleteLinkedSettlementGroup)
        notifyWidgets()
    }
    fun updateTransaction(value: TransactionEntity) = launchAction {
        repository.updateTransaction(value)
        notifyWidgets()
    }
    fun linkTransactionToSettlement(transactionId: Long, personId: Long, excludeFromCalculations: Boolean = true) = launchAction {
        repository.linkTransactionToSettlement(transactionId, personId, excludeFromCalculations)
        notifyWidgets()
    }
    fun updateTransactionAndLinkSettlement(value: TransactionEntity, personId: Long) = launchAction {
        repository.updateTransactionAndLinkSettlement(value, personId)
        notifyWidgets()
    }
    fun unlinkTransactionFromSettlement(transactionId: Long) = launchAction {
        repository.unlinkTransactionFromSettlement(transactionId)
        notifyWidgets()
    }
    fun addAccount(
        name: String,
        card: Boolean,
        opening: Long,
        maskedNumber: String = "",
        creditLimit: Long? = null,
        statementCycle: Int? = null,
        dueDay: Int? = null,
        minimumBalance: Long = 0,
        bank: String = "",
        isSliceAtom: Boolean = false,
        parentAccountId: Long? = null,
    ) = launchAction {
        repository.addAccount(
            name = name,
            isCreditCard = card,
            openingPaise = opening,
            maskedNumber = maskedNumber,
            creditLimitPaise = creditLimit,
            statementCycleDay = statementCycle,
            dueDay = dueDay,
            minimumBalancePaise = minimumBalance,
            bank = bank,
            isSliceAtom = isSliceAtom,
            parentAccountId = parentAccountId,
        )
        notifyWidgets()
    }
    fun addCategory(name: String, income: Boolean, colorHex: String? = null, recordAsIncome: Boolean = true) = launchAction {
        repository.addCategory(name, income, colorHex, recordAsIncome = recordAsIncome)
        notifyWidgets()
    }
    fun updateAccount(account: AccountEntity) = launchAction {
        repository.updateAccount(account)
        notifyWidgets()
    }
    fun deleteAccount(account: AccountEntity, onComplete: (Boolean) -> Unit = {}) = launchAction {
        val deleted = repository.deleteAccount(account)
        if (deleted) {
            notifyWidgets()
        } else {
            _errorMessage.value = "Accounts with transactions, active FDs, or recurring schedules cannot be deleted."
        }
        onComplete(deleted)
    }
    fun updateCategory(category: CategoryEntity) = launchAction {
        repository.updateCategory(category)
        notifyWidgets()
    }
    fun deleteCategory(category: CategoryEntity) = launchAction {
        repository.deleteCategory(category)
        notifyWidgets()
    }
    fun saveBudget(categoryId: Long, monthKey: String, limitPaise: Long) = launchAction {
        repository.saveBudget(categoryId, monthKey, limitPaise)
        notifyWidgets()
    }
    fun ensureBudgetMonth(monthKey: String) = launchAction {
        repository.ensureBudgetMonth(monthKey)
        notifyWidgets()
    }
    fun deleteBudget(budget: BudgetEntity) = launchAction {
        repository.deleteBudget(budget)
        notifyWidgets()
    }
    fun addLoan(loan: LoanEntity) = launchAction { repository.addLoan(loan); notifyWidgets() }
    fun addOwed(owed: OwedEntity) = launchAction { repository.addOwed(owed); notifyWidgets() }
    fun createPerson(name: String) = launchAction { repository.createPerson(name) }
    fun renamePerson(personId: Long, name: String) = launchAction { repository.renamePerson(personId, name) }
    fun setPersonActive(personId: Long, active: Boolean) = launchAction { repository.setPersonActive(personId, active) }
    fun deletePerson(personId: Long) = launchAction { repository.deletePerson(personId) }
    fun updateLoan(loan: LoanEntity) = launchAction { repository.updateLoanDetails(loan); notifyWidgets() }
    fun updateLoanDetails(loan: LoanEntity) = launchAction { repository.updateLoanDetails(loan); notifyWidgets() }
    fun deleteLoan(loan: LoanEntity) = launchAction { repository.deleteLoan(loan); notifyWidgets() }
    fun updateOwed(owed: OwedEntity) = launchAction { repository.updateOwed(owed); notifyWidgets() }
    fun deleteOwed(owed: OwedEntity) = launchAction { repository.deleteOwed(owed); notifyWidgets() }
    fun settleOwed(owed: OwedEntity, amountPaise: Long) = launchAction { repository.settleOwed(owed, amountPaise); notifyWidgets() }
    fun settleOwed(owedId: Long, amountPaise: Long, accountId: Long, dateEpochDay: Long = java.time.LocalDate.now().toEpochDay(), settlementNote: String = "") = launchAction {
        repository.settleOwed(owedId, amountPaise, accountId, dateEpochDay, settlementNote)
        notifyWidgets()
    }
    fun settleOwedWithRoundOff(
        owedId: Long,
        actualAmountPaise: Long,
        accountId: Long?,
        dateEpochDay: Long = java.time.LocalDate.now().toEpochDay(),
        settlementNote: String = "",
    ) = launchAction {
        repository.settleOwedWithRoundOff(owedId, actualAmountPaise, accountId, dateEpochDay, settlementNote)
        notifyWidgets()
    }
    fun settlePersonNet(normalizedPersonName: String, amountPaise: Long, accountId: Long, dateEpochDay: Long = java.time.LocalDate.now().toEpochDay(), settlementNote: String = "") = launchAction {
        repository.settlePersonNet(normalizedPersonName, amountPaise, accountId, dateEpochDay, settlementNote)
        notifyWidgets()
    }
    fun settlePersonWithRoundOff(
        normalizedPersonName: String,
        actualAmountPaise: Long,
        accountId: Long?,
        dateEpochDay: Long = java.time.LocalDate.now().toEpochDay(),
        settlementNote: String = "",
    ) = launchAction {
        repository.settlePersonWithRoundOff(normalizedPersonName, actualAmountPaise, accountId, dateEpochDay, settlementNote)
        notifyWidgets()
    }
    fun squareOffPerson(normalizedPersonName: String) = launchAction {
        repository.squareOffPersonBalances(normalizedPersonName)
        notifyWidgets()
    }
    fun repayLoan(loanId: Long, accountId: Long, amountPaise: Long, dateEpochDay: Long = java.time.LocalDate.now().toEpochDay(), note: String = "") = launchAction {
        repository.repayLoan(loanId, accountId, amountPaise, dateEpochDay, note)
        ReminderWorker.cancelLoanReminderIfSettled(getApplication(), database, loanId)
        notifyWidgets()
    }
    fun postSavingsInterest(accountId: Long, amountPaise: Long, dateEpochDay: Long = java.time.LocalDate.now().toEpochDay()) = launchAction {
        repository.postSavingsInterest(accountId, amountPaise, dateEpochDay)
        notifyWidgets()
    }
    suspend fun previewMissingDailyInterest(accountId: Long): Result<InterestBackfillPreview> = runSuspendingCatching {
        withContext(Dispatchers.IO) { repository.previewMissingDailyInterest(accountId) }
    }
    fun recalculateAndBackfillInterest(
        accountId: Long,
        onComplete: (Result<InterestBackfillResult>) -> Unit = {},
    ) = viewModelScope.launch {
        val result = runSuspendingCatching {
            withContext(Dispatchers.IO) { repository.recalculateAndBackfillInterest(accountId) }
        }
        onComplete(result)
        notifyWidgets()
    }
    suspend fun auditDataHealth(): Result<DataHealthReport> = runSuspendingCatching {
        withContext(Dispatchers.IO) { repository.auditDataHealth() }
    }
    fun repairDataHealth(
        onComplete: (Result<DataHealthRepairSummary>) -> Unit = {},
    ) = viewModelScope.launch {
        val result = runSuspendingCatching {
            withContext(Dispatchers.IO) { repository.repairDataHealth() }
        }
        onComplete(result)
        notifyWidgets()
    }
    fun deleteUnpairedCardPayment(
        cardPaymentId: Long,
        onComplete: (Result<Boolean>) -> Unit = {},
    ) = viewModelScope.launch {
        val result = runSuspendingCatching {
            withContext(Dispatchers.IO) { repository.deleteUnpairedCardPayment(cardPaymentId) }
        }
        onComplete(result)
        notifyWidgets()
    }
    fun backfillUnpairedCardPayment(
        cardPaymentId: Long,
        onComplete: (Result<Long?>) -> Unit = {},
    ) = viewModelScope.launch {
        val result = runSuspendingCatching {
            withContext(Dispatchers.IO) { repository.backfillUnpairedCardPayment(cardPaymentId) }
        }
        onComplete(result)
        notifyWidgets()
    }
    fun payCard(cardId: Long, sourceId: Long, amountPaise: Long, dateEpochDay: Long) = launchAction {
        repository.payCard(cardId, sourceId, amountPaise, dateEpochDay)
        ReminderWorker.cancelCardReminderIfSettled(getApplication(), database, cardId)
        notifyWidgets()
    }
    fun addRecurringTransaction(schedule: RecurringTransactionEntity) = launchAction { repository.addRecurringTransaction(schedule); notifyWidgets() }
    fun updateTransactionAndAddRecurring(value: TransactionEntity, schedule: RecurringTransactionEntity) = launchAction {
        repository.updateTransactionAndAddRecurring(value, schedule)
        if (value.type == com.spendtrack.app.data.local.TransactionType.TRANSFER && value.destinationAccountId != null) {
            ReminderWorker.cancelCardReminderIfSettled(getApplication(), database, value.destinationAccountId)
        }
        notifyWidgets()
    }
    fun updateRecurringTransaction(schedule: RecurringTransactionEntity) = launchAction {
        repository.updateRecurringTransaction(schedule)
        if (!schedule.isEnabled) {
            ReminderWorker.cancelRecurringReminder(getApplication(), schedule.id)
        } else {
            val urgentDays = com.spendtrack.app.notifications.island.IslandNotificationPreferences
                .getUrgentReminderDays(getApplication())
            val cutoffEpochDay = if (urgentDays < 0) {
                Long.MIN_VALUE
            } else {
                java.time.LocalDate.now().plusDays(urgentDays.toLong()).toEpochDay()
            }
            if (schedule.nextOccurrenceEpochDay > cutoffEpochDay) {
                ReminderWorker.cancelRecurringReminder(getApplication(), schedule.id)
            }
        }
        notifyWidgets()
    }
    fun deleteRecurringTransaction(schedule: RecurringTransactionEntity) = launchAction {
        repository.deleteRecurringTransaction(schedule)
        ReminderWorker.cancelRecurringReminder(getApplication(), schedule.id)
        notifyWidgets()
    }
    fun toggleRecurringTransaction(id: Long, isEnabled: Boolean) = launchAction {
        repository.toggleRecurringTransaction(id, isEnabled)
        if (!isEnabled) {
            ReminderWorker.cancelRecurringReminder(getApplication(), id)
        }
        notifyWidgets()
    }
    fun processDueRecurringTransactions() = launchAction {
        val result = repository.processDueRecurringTransactionsWithDetails()
        result.processedScheduleIds.forEach { scheduleId ->
            ReminderWorker.cancelRecurringReminder(getApplication(), scheduleId)
        }
        notifyWidgets()
    }
    fun exportBackup(onResult: (Result<String>) -> Unit) = viewModelScope.launch {
        runSuspendingCatching { withContext(Dispatchers.IO) { backupRepository.export() } }.also(onResult)
    }
    fun restoreBackup(
        text: String,
        sanitizeTrailingGarbage: Boolean = false,
        onResult: (Result<Unit>) -> Unit,
    ) = viewModelScope.launch {
        runSuspendingCatching {
            withContext(Dispatchers.IO) {
                backupRepository.restore(text, sanitizeTrailingGarbage = sanitizeTrailingGarbage)
            }
        }.also {
            onResult(it)
            notifyWidgets()
        }
    }

    fun approveDraft(draftId: Long, fallbackDefaultAccountId: Long?, linkSettlementPersonId: Long? = null) = launchAction {
        val result = draftRepository.approveDraft(draftId, fallbackDefaultAccountId, linkSettlementPersonId)
        if (result !is ApproveResult.NeedsAttention) {
            DraftNotificationHelper.syncAfterDraftMutation(getApplication(), draftId)
        }
        when (result) {
            is ApproveResult.Approved -> {
                if (result.draft.type == com.spendtrack.app.data.local.TransactionType.TRANSFER &&
                    result.draft.destinationAccountId != null
                ) {
                    ReminderWorker.cancelCardReminderIfSettled(
                        getApplication(),
                        database,
                        result.draft.destinationAccountId,
                    )
                }
                notifyWidgets()
            }
            is ApproveResult.NeedsAttention -> reportError(result.reason)
            ApproveResult.AlreadyHandled -> Unit
        }
    }

    fun approveDraftWithEditedTransaction(draftId: Long, transaction: TransactionEntity, linkSettlementPersonId: Long? = null) = launchAction {
        val result = draftRepository.approveDraftWithEditedTransaction(draftId, transaction, linkSettlementPersonId)
        if (result !is ApproveResult.NeedsAttention) {
            DraftNotificationHelper.syncAfterDraftMutation(getApplication(), draftId)
        }
        when (result) {
            is ApproveResult.Approved -> {
                if (transaction.type == com.spendtrack.app.data.local.TransactionType.TRANSFER &&
                    transaction.destinationAccountId != null
                ) {
                    ReminderWorker.cancelCardReminderIfSettled(
                        getApplication(),
                        database,
                        transaction.destinationAccountId,
                    )
                }
                notifyWidgets()
            }
            is ApproveResult.NeedsAttention -> reportError(result.reason)
            ApproveResult.AlreadyHandled -> Unit
        }
    }

    fun dismissDraft(draftId: Long) = launchAction {
        draftRepository.dismissDraft(draftId)
        DraftNotificationHelper.syncAfterDraftMutation(getApplication(), draftId)
    }

    fun ignoreSimilarAlerts(draftId: Long, keyword: String, sourcePackage: String? = null) = launchAction {
        draftRepository.ignoreSimilarAlerts(draftId, keyword, sourcePackage)
        DraftNotificationHelper.syncAfterDraftMutation(getApplication(), draftId)
    }

    fun deleteMutedRule(rule: MutedSenderRuleEntity) = launchAction {
        draftRepository.deleteMutedRule(rule)
    }

    fun deleteMerchantRule(rule: MerchantRuleEntity) = launchAction {
        draftRepository.deleteMerchantRule(rule)
    }

    suspend fun refreshRecentListenerEvents(): List<ListenerEventLogEntity> = withContext(Dispatchers.IO) {
        draftRepository.getRecentListenerEvents()
    }

    fun clearRecentListenerEvents() = launchAction {
        draftRepository.clearListenerEvents()
    }

    suspend fun evaluateSandbox(
        input: CapturedNotificationInput,
        checkPackageAllowlist: Boolean,
        isPackageEnabledInSettings: Boolean,
        customAllowlistedPackages: Set<String> = emptySet(),
        selfTransferNames: Set<String>? = null,
    ): SandboxTestResult = withContext(Dispatchers.IO) {
        draftRepository.evaluateSandbox(
            input = input,
            checkPackageAllowlist = checkPackageAllowlist,
            isPackageEnabledInSettings = isPackageEnabledInSettings,
            customAllowlistedPackages = customAllowlistedPackages,
            selfTransferNames = selfTransferNames ?: NotificationAutoDraftPreferences.getSelfTransferNames(getApplication()),
        )
    }
}
