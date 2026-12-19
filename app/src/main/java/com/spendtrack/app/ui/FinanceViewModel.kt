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
import com.spendtrack.app.data.repository.SettlementCommand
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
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

    private suspend fun executeMutationResult(action: suspend () -> Unit): Result<Unit> =
        runSuspendingCatching {
            action()
            notifyWidgets()
        }

    private val accountsStream = ResilientReadStream(
        label = "accounts",
        initialValue = null as List<AccountEntity>?,
        scope = viewModelScope,
    ) { repository.accounts }

    private val categoriesStream = ResilientReadStream(
        label = "categories",
        initialValue = null as List<CategoryEntity>?,
        scope = viewModelScope,
    ) { repository.categories }

    private val transactionsStream = ResilientReadStream(
        label = "transactions",
        initialValue = null as List<TransactionEntity>?,
        scope = viewModelScope,
    ) { repository.transactions }

    private val loansStream = ResilientReadStream(
        label = "loans",
        initialValue = null as List<LoanEntity>?,
        scope = viewModelScope,
    ) { repository.loans }

    private val owedStream = ResilientReadStream(
        label = "ledger obligations",
        initialValue = null as List<OwedEntity>?,
        scope = viewModelScope,
    ) { repository.owed }

    private val settlementAllocationsStream = ResilientReadStream(
        label = "settlement allocations",
        initialValue = null as List<com.spendtrack.app.data.local.SettlementAllocationEntity>?,
        scope = viewModelScope,
    ) { repository.settlementAllocations }

    private val budgetsStream = ResilientReadStream(
        label = "budgets",
        initialValue = emptyList<BudgetEntity>(),
        scope = viewModelScope,
    ) { repository.budgets }

    private val fixedDepositsStream = ResilientReadStream(
        label = "fixed deposits",
        initialValue = null as List<FixedDepositEntity>?,
        scope = viewModelScope,
    ) { repository.fixedDeposits }

    private val recurringStream = ResilientReadStream(
        label = "recurring schedules",
        initialValue = emptyList<RecurringTransactionEntity>(),
        scope = viewModelScope,
    ) { repository.recurringTransactions }

    private val peopleStream = ResilientReadStream(
        label = "people",
        initialValue = null as List<com.spendtrack.app.data.local.PersonEntity>?,
        scope = viewModelScope,
    ) { repository.people }

    private val activePeopleStream = ResilientReadStream(
        label = "active people",
        initialValue = emptyList<com.spendtrack.app.data.local.PersonEntity>(),
        scope = viewModelScope,
    ) { repository.activePeople }

    private val pendingDraftsStream = ResilientReadStream(
        label = "transaction drafts",
        initialValue = null as List<PendingTransactionEntity>?,
        scope = viewModelScope,
    ) { draftRepository.pendingDrafts }

    val accounts = accountsStream.state
    val accountsReadError = accountsStream.errorMessage
    val categoriesSnapshot = categoriesStream.state
    val categoriesReadError = categoriesStream.errorMessage
    val categories = categoriesSnapshot.map { it.orEmpty() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val transactions = transactionsStream.state
    val transactionsReadError = transactionsStream.errorMessage
    val loans = loansStream.state
    val loansReadError = loansStream.errorMessage
    val owed = owedStream.state
    val settlementAllocations = settlementAllocationsStream.state
    val budgets = budgetsStream.state
    val fixedDepositsSnapshot = fixedDepositsStream.state
    val fixedDepositsReadError = fixedDepositsStream.errorMessage
    val fixedDeposits = fixedDepositsSnapshot.map { it.orEmpty() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val recurringTransactions = recurringStream.state
    val peopleSnapshot = peopleStream.state
    val people = peopleSnapshot.map { it.orEmpty() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val activePeople = activePeopleStream.state
    val ledgerReadError: StateFlow<String?> = combine(
        owedStream.errorMessage,
        settlementAllocationsStream.errorMessage,
        peopleStream.errorMessage,
    ) { owedErr, allocErr, peopleErr -> owedErr ?: allocErr ?: peopleErr }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val pendingDraftsState = pendingDraftsStream.state
    val draftsReadError = pendingDraftsStream.errorMessage
    val pendingDrafts = pendingDraftsState.map { it.orEmpty() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val pendingDraftCount = draftRepository.pendingCount
        .catch { err ->
            if (err is CancellationException) throw err
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)
    val mutedSenderRules = draftRepository.mutedRules
        .catch { err ->
            if (err is CancellationException) throw err
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val merchantRules = draftRepository.merchantRules
        .catch { err ->
            if (err is CancellationException) throw err
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val recentListenerEvents = draftRepository.recentListenerEvents
        .catch { err ->
            if (err is CancellationException) throw err
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun retryTransactionsRead(): Boolean = transactionsStream.retry()

    fun retryAllReads(): Boolean {
        var retried = false
        listOf(
            accountsStream,
            categoriesStream,
            transactionsStream,
            loansStream,
            owedStream,
            settlementAllocationsStream,
            budgetsStream,
            fixedDepositsStream,
            recurringStream,
            peopleStream,
            activePeopleStream,
            pendingDraftsStream,
        ).forEach { stream ->
            if (stream.retry()) retried = true
        }
        return retried
    }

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
        performAddTransaction(value)
    }
    suspend fun addTransactionResult(value: TransactionEntity): Result<Unit> =
        executeMutationResult { performAddTransaction(value) }
    private suspend fun performAddTransaction(value: TransactionEntity) {
        repository.addTransaction(value)
        if (value.type == com.spendtrack.app.data.local.TransactionType.TRANSFER && value.destinationAccountId != null) {
            ReminderWorker.cancelCardReminderIfSettled(getApplication(), database, value.destinationAccountId)
        }
    }
    fun deleteTransaction(id: Long, deleteLinkedSettlementGroup: Boolean = false) = launchAction {
        repository.deleteTransaction(id, deleteLinkedSettlementGroup)
        notifyWidgets()
    }
    fun updateTransaction(value: TransactionEntity) = launchAction {
        repository.updateTransaction(value)
        notifyWidgets()
    }
    suspend fun updateTransactionResult(value: TransactionEntity): Result<Unit> =
        executeMutationResult { repository.updateTransaction(value) }
    fun linkTransactionToSettlement(transactionId: Long, personId: Long, excludeFromCalculations: Boolean = true) = launchAction {
        repository.linkTransactionToSettlement(transactionId, personId, excludeFromCalculations)
        notifyWidgets()
    }
    suspend fun linkTransactionToSettlementResult(
        transactionId: Long,
        personId: Long,
        excludeFromCalculations: Boolean = true,
    ): Result<Unit> = executeMutationResult {
        repository.linkTransactionToSettlement(transactionId, personId, excludeFromCalculations)
    }
    fun updateTransactionAndLinkSettlement(value: TransactionEntity, personId: Long) = launchAction {
        repository.updateTransactionAndLinkSettlement(value, personId)
        notifyWidgets()
    }
    suspend fun updateTransactionAndLinkSettlementResult(
        value: TransactionEntity,
        personId: Long,
    ): Result<Unit> = executeMutationResult {
        repository.updateTransactionAndLinkSettlement(value, personId)
    }
    fun unlinkTransactionFromSettlement(transactionId: Long) = launchAction {
        repository.unlinkTransactionFromSettlement(transactionId)
        notifyWidgets()
    }
    suspend fun unlinkTransactionFromSettlementResult(transactionId: Long): Result<Unit> =
        executeMutationResult { repository.unlinkTransactionFromSettlement(transactionId) }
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
    internal fun confirmSettlement(command: SettlementCommand) = launchAction {
        performConfirmSettlement(command)
        notifyWidgets()
    }
    internal suspend fun confirmSettlementResult(command: SettlementCommand): Result<Unit> =
        executeMutationResult { performConfirmSettlement(command) }
    private suspend fun performConfirmSettlement(command: SettlementCommand) {
        try {
            repository.confirmSettlement(command)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (invalid: IllegalArgumentException) {
            throw invalid
        } catch (failure: Exception) {
            // A failure after commit does not mean the payment failed. Never issue a new key here.
            throw IllegalStateException("Check the ledger before recording another settlement.", failure)
        }
    }
    fun squareOffPerson(normalizedPersonName: String) = launchAction {
        repository.squareOffPersonBalances(normalizedPersonName)
        notifyWidgets()
    }
    suspend fun squareOffPersonResult(normalizedPersonName: String): Result<Unit> =
        executeMutationResult { repository.squareOffPersonBalances(normalizedPersonName) }
    fun repayLoan(loanId: Long, accountId: Long, amountPaise: Long, dateEpochDay: Long = java.time.LocalDate.now().toEpochDay(), note: String = "") = launchAction {
        performRepayLoan(loanId, accountId, amountPaise, dateEpochDay, note)
        notifyWidgets()
    }
    suspend fun repayLoanResult(
        loanId: Long,
        accountId: Long,
        amountPaise: Long,
        dateEpochDay: Long = java.time.LocalDate.now().toEpochDay(),
        note: String = "",
    ): Result<Unit> = executeMutationResult { performRepayLoan(loanId, accountId, amountPaise, dateEpochDay, note) }
    private suspend fun performRepayLoan(
        loanId: Long,
        accountId: Long,
        amountPaise: Long,
        dateEpochDay: Long,
        note: String,
    ) {
        repository.repayLoan(loanId, accountId, amountPaise, dateEpochDay, note)
        ReminderWorker.cancelLoanReminderIfSettled(getApplication(), database, loanId)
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
        performPayCard(cardId, sourceId, amountPaise, dateEpochDay)
        notifyWidgets()
    }
    suspend fun payCardResult(cardId: Long, sourceId: Long, amountPaise: Long, dateEpochDay: Long): Result<Unit> =
        executeMutationResult { performPayCard(cardId, sourceId, amountPaise, dateEpochDay) }
    private suspend fun performPayCard(cardId: Long, sourceId: Long, amountPaise: Long, dateEpochDay: Long) {
        repository.payCard(cardId, sourceId, amountPaise, dateEpochDay)
        ReminderWorker.cancelCardReminderIfSettled(getApplication(), database, cardId)
    }
    fun addRecurringTransaction(schedule: RecurringTransactionEntity) = launchAction { repository.addRecurringTransaction(schedule); notifyWidgets() }
    suspend fun addRecurringTransactionResult(schedule: RecurringTransactionEntity): Result<Unit> =
        executeMutationResult { repository.addRecurringTransaction(schedule) }
    fun updateTransactionAndAddRecurring(value: TransactionEntity, schedule: RecurringTransactionEntity) = launchAction {
        performUpdateTransactionAndAddRecurring(value, schedule)
        notifyWidgets()
    }
    suspend fun updateTransactionAndAddRecurringResult(
        value: TransactionEntity,
        schedule: RecurringTransactionEntity,
    ): Result<Unit> = executeMutationResult { performUpdateTransactionAndAddRecurring(value, schedule) }
    private suspend fun performUpdateTransactionAndAddRecurring(value: TransactionEntity, schedule: RecurringTransactionEntity) {
        repository.updateTransactionAndAddRecurring(value, schedule)
        if (value.type == com.spendtrack.app.data.local.TransactionType.TRANSFER && value.destinationAccountId != null) {
            ReminderWorker.cancelCardReminderIfSettled(getApplication(), database, value.destinationAccountId)
        }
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
