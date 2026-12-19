package com.spendtrack.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import com.spendtrack.app.ui.charts.expressiveCategoryPalette
import com.spendtrack.app.ui.charts.resolveCategoryColor
import com.spendtrack.app.ui.components.spendTrackTonalBorder
import com.spendtrack.app.ui.components.tabular
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.spendtrack.app.data.local.AccountEntity
import com.spendtrack.app.data.local.CategoryEntity
import com.spendtrack.app.data.local.OwedEntity
import com.spendtrack.app.data.local.PersonEntity
import com.spendtrack.app.data.local.SettlementAllocationEntity
import com.spendtrack.app.data.local.TransactionEntity
import com.spendtrack.app.data.local.UserProfilePreferences
import com.spendtrack.app.data.repository.SettlementDeletePolicy
import com.spendtrack.app.data.repository.SettlementRoundOffPolicy
import com.spendtrack.app.ui.animation.SpendTrackMotion
import com.spendtrack.app.ui.animation.pressScale
import com.spendtrack.app.ui.animation.rememberReducedMotionEnabled
import com.spendtrack.app.ui.charts.CategorySplitSide
import com.spendtrack.app.ui.charts.ExternalCategoryDonutConfig
import com.spendtrack.app.ui.charts.SpendingAnalyticsCard
import com.spendtrack.app.ui.components.ExpressiveEmptyStateCard
import com.spendtrack.app.ui.haptics.rememberSpendTrackHaptics
import com.spendtrack.app.ui.notifications.PendingDraftsBanner
import com.spendtrack.app.ui.resolveLinkedSettlementPersonByTxId
import com.spendtrack.app.ui.spending.ConnectedTransactionCard
import com.spendtrack.app.ui.spending.CustomDateRangeDialog
import com.spendtrack.app.ui.spending.PeriodOptionSummary
import com.spendtrack.app.ui.spending.SpendingActiveChip
import com.spendtrack.app.ui.spending.SpendingActiveFilterChipsRow
import com.spendtrack.app.ui.spending.SpendingDateGroupHeader
import com.spendtrack.app.ui.spending.SpendingDerivedPresentation
import com.spendtrack.app.ui.spending.SpendingFilterState
import com.spendtrack.app.ui.spending.SpendingFiltersBottomSheet
import com.spendtrack.app.ui.spending.SpendingKindMode
import com.spendtrack.app.ui.spending.SpendingLoadingSkeleton
import com.spendtrack.app.ui.spending.SpendingPeriodBottomSheet
import com.spendtrack.app.ui.spending.SpendingPeriodFilter
import com.spendtrack.app.ui.spending.SpendingSummaryRow
import com.spendtrack.app.ui.spending.TransactionAmountRange
import com.spendtrack.app.ui.spending.TransactionDateFilter
import com.spendtrack.app.ui.spending.TransactionDeleteConfirmationDialog
import com.spendtrack.app.ui.spending.TransactionKindFilter
import com.spendtrack.app.ui.spending.TransactionViewerBottomSheet
import com.spendtrack.app.ui.spending.buildSpendingPeriodOptions
import com.spendtrack.app.ui.spending.buildSpendingPeriodOptionsCancellable
import com.spendtrack.app.ui.spending.computingSpendingPresentation
import com.spendtrack.app.ui.spending.connectedCardPosition
import com.spendtrack.app.ui.spending.deriveSpendingPresentation
import com.spendtrack.app.ui.spending.deriveSpendingPresentationCancellable
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import java.time.LocalDate

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun Spending(
    transactions: List<TransactionEntity>,
    categories: List<CategoryEntity>,
    accounts: List<AccountEntity>,
    owed: List<OwedEntity> = emptyList(),
    settlementAllocations: List<SettlementAllocationEntity> = emptyList(),
    people: List<PersonEntity> = emptyList(),
    remove: (Long, Boolean) -> Unit,
    bottomContentPadding: Dp,
    listState: LazyListState,
    query: String,
    onQueryChange: (String) -> Unit,
    categoryFilter: Long?,
    onCategoryFilterChange: (Long?) -> Unit,
    accountFilter: Long?,
    onAccountFilterChange: (Long?) -> Unit,
    kindFilter: TransactionKindFilter,
    onKindFilterChange: (TransactionKindFilter) -> Unit,
    amountRange: TransactionAmountRange,
    onAmountRangeChange: (TransactionAmountRange) -> Unit,
    dateFilter: TransactionDateFilter,
    onDateFilterChange: (TransactionDateFilter) -> Unit,
    onEdit: (TransactionEntity) -> Unit,
    onSettings: () -> Unit,
    focusedTransactionId: Long? = null,
    onFocusedTransactionConsumed: () -> Unit = {},
    pendingDraftCount: Int = 0,
    onOpenDrafts: () -> Unit = {},
    onModalVisibilityChange: (Boolean) -> Unit = {},
    accountFilters: Set<Long>? = null,
    onAccountFiltersChange: ((Set<Long>) -> Unit)? = null,
    kindModeOverride: SpendingKindMode? = null,
    onKindModeOverrideChange: ((SpendingKindMode) -> Unit)? = null,
    lastChartSideOverride: CategorySplitSide? = null,
    onLastChartSideChange: ((CategorySplitSide) -> Unit)? = null,
    periodFilterOverride: SpendingPeriodFilter? = null,
    onPeriodFilterOverrideChange: ((SpendingPeriodFilter) -> Unit)? = null,
    includeRoundOffsOverride: Boolean? = null,
    onIncludeRoundOffsChange: ((Boolean) -> Unit)? = null,
    isLoading: Boolean = false,
    dataReadErrorMessage: String? = null,
    onRetryRead: (() -> Unit)? = null,
    amountsHiddenOverride: Boolean? = null,
    todayOverride: LocalDate? = null,
    computationDispatcher: CoroutineDispatcher = Dispatchers.Default,
) {
    val context = LocalContext.current
    val observedHidden by UserProfilePreferences.observeAmountsHidden(context).collectAsStateWithLifecycle()
    val amountsHidden = amountsHiddenOverride ?: observedHidden

    val haptics = rememberSpendTrackHaptics()
    val coroutineScope = rememberCoroutineScope()
    val reducedMotion = rememberReducedMotionEnabled()
    var showPeriodSheet by rememberSaveable { mutableStateOf(false) }
    var showFiltersSheet by rememberSaveable { mutableStateOf(false) }
    var showCustomDateRangeDialog by rememberSaveable { mutableStateOf(false) }
    var viewingTxId by rememberSaveable { mutableStateOf<Long?>(null) }
    var confirmingDeleteTx by remember { mutableStateOf<Triple<TransactionEntity, String?, SettlementDeletePolicy>?>(null) }

    val viewingTx = remember(viewingTxId, transactions) {
        viewingTxId?.let { id -> transactions.firstOrNull { it.id == id } }
    }
    LaunchedEffect(viewingTxId, viewingTx, isLoading, dataReadErrorMessage) {
        if (!isLoading && dataReadErrorMessage == null && viewingTxId != null && viewingTx == null) {
            viewingTxId = null
        }
    }
    LaunchedEffect(transactions, isLoading, dataReadErrorMessage) {
        val pendingDel = confirmingDeleteTx?.first ?: return@LaunchedEffect
        val liveMatch = transactions.firstOrNull { it.id == pendingDel.id }
        if (!isLoading && dataReadErrorMessage == null && liveMatch != pendingDel) {
            confirmingDeleteTx = null
        }
    }

    val hasModalOpen = showPeriodSheet ||
        showFiltersSheet ||
        showCustomDateRangeDialog ||
        viewingTx != null ||
        confirmingDeleteTx != null
    LaunchedEffect(hasModalOpen) {
        onModalVisibilityChange(hasModalOpen)
    }
    DisposableEffect(Unit) {
        onDispose { onModalVisibilityChange(false) }
    }

    var localLastChartSide by rememberSaveable { mutableStateOf(CategorySplitSide.EXPENSES) }
    var localIncludeRoundOffs by rememberSaveable { mutableStateOf(true) }

    var liveToday by remember { mutableStateOf(todayOverride ?: LocalDate.now()) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, todayOverride) {
        if (todayOverride != null) {
            liveToday = todayOverride
            onDispose { }
        } else {
            liveToday = LocalDate.now()
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    val nowDate = LocalDate.now()
                    if (liveToday != nowDate) {
                        liveToday = nowDate
                    }
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }
    }
    val today = todayOverride ?: liveToday
    val activeAccountIds = remember(accountFilters, accountFilter) {
        accountFilters ?: accountFilter?.let(::setOf).orEmpty()
    }
    val activeKindMode = remember(kindModeOverride, kindFilter) {
        kindModeOverride ?: when (kindFilter) {
            TransactionKindFilter.EXPENSE -> SpendingKindMode.EXPENSE
            TransactionKindFilter.INCOME -> SpendingKindMode.INCOME
            TransactionKindFilter.ALL -> SpendingKindMode.ALL
        }
    }
    val activeLastChartSide = lastChartSideOverride ?: localLastChartSide
    val activePeriod = remember(periodFilterOverride, dateFilter, today) {
        periodFilterOverride ?: SpendingPeriodFilter.fromTransactionDateFilter(dateFilter, today)
    }
    val activeIncludeRoundOffs = includeRoundOffsOverride ?: localIncludeRoundOffs

    val unifiedState = remember(
        activeKindMode,
        activeLastChartSide,
        activePeriod,
        categoryFilter,
        activeAccountIds,
        amountRange,
        query,
        activeIncludeRoundOffs,
    ) {
        SpendingFilterState(
            kindMode = activeKindMode,
            lastChartSide = activeLastChartSide,
            period = activePeriod,
            selectedCategoryId = categoryFilter,
            selectedAccountIds = activeAccountIds,
            amountRange = amountRange,
            query = query,
            includeRoundOffs = activeIncludeRoundOffs,
        )
    }

    val applyKindMode: (SpendingKindMode) -> Unit = { newMode ->
        val nextChartSide = newMode.primaryChartSide ?: activeLastChartSide
        if (onLastChartSideChange != null) {
            onLastChartSideChange(nextChartSide)
        } else {
            localLastChartSide = nextChartSide
        }
        if (onKindModeOverrideChange != null) {
            onKindModeOverrideChange(newMode)
        } else {
            onKindFilterChange(newMode.toLegacyKindFilter())
        }
        if (newMode != activeKindMode && categoryFilter != null) {
            onCategoryFilterChange(null)
        }
    }
    val applyPeriodFilter: (SpendingPeriodFilter) -> Unit = { nextPeriod ->
        if (onPeriodFilterOverrideChange != null) {
            onPeriodFilterOverrideChange(nextPeriod)
        } else {
            onDateFilterChange(nextPeriod.toTransactionDateFilter(today))
        }
    }
    val applyAccountIds: (Set<Long>) -> Unit = { nextIds ->
        if (onAccountFiltersChange != null) {
            onAccountFiltersChange(nextIds)
        } else {
            onAccountFilterChange(nextIds.firstOrNull())
        }
    }
    val applyIncludeRoundOffs: (Boolean) -> Unit = { include ->
        if (onIncludeRoundOffsChange != null) {
            onIncludeRoundOffsChange(include)
        } else {
            localIncludeRoundOffs = include
        }
    }

    val accountMap = remember(accounts) { accounts.associateBy { it.id } }
    val categoryMap = remember(categories) { categories.associateBy { it.id } }
    val owedBySourceTxId = remember(owed) {
        owed.filter { it.deletedAt == null && it.sourceTransactionId != null }
            .groupBy { it.sourceTransactionId!! }
    }
    val linkedPersonToken = remember(owed, settlementAllocations, transactions, people) { Any() }
    val linkedSettlementResult by produceState(
        initialValue = Pair<Any?, Map<Long, String>>(null, emptyMap()),
        linkedPersonToken,
        computationDispatcher,
    ) {
        value = withContext(computationDispatcher) {
            linkedPersonToken to resolveLinkedSettlementPersonByTxId(owed, settlementAllocations, transactions, people)
        }
    }
    val isLinkedPeopleCurrent = linkedSettlementResult.first === linkedPersonToken
    val linkedSettlementByTxId = if (isLinkedPeopleCurrent) linkedSettlementResult.second else emptyMap()

    val derivationKey = remember(
        unifiedState,
        transactions,
        categories,
        accounts,
        settlementAllocations,
        owed,
        isLoading,
        today,
        amountsHidden,
    ) {
        SpendingDerivationKey(
            filterState = unifiedState,
            transactions = transactions,
            categories = categories,
            accounts = accounts,
            settlementAllocations = settlementAllocations,
            owed = owed,
            isLoading = isLoading,
            today = today,
            amountsHidden = amountsHidden,
        )
    }
    val generationToken = remember(derivationKey) { Any() }
    val isLargeDataset = transactions.size > 1_500
    val derivedResultState: Pair<Any?, SpendingDerivedPresentation> = if (!isLargeDataset) {
        remember(derivationKey) {
            generationToken to deriveSpendingPresentation(
                filterState = unifiedState,
                transactions = transactions,
                categories = categories,
                accounts = accounts,
                isLoading = isLoading,
                today = today,
                amountsHidden = amountsHidden,
                settlementAllocations = settlementAllocations,
                owed = owed,
            )
        }
    } else {
        // Seed off-main computation with a lightweight placeholder that retains no dataset reference.
        val seedPlaceholder = remember(unifiedState, today) {
            Pair<Any?, SpendingDerivedPresentation>(
                null,
                computingSpendingPresentation(unifiedState, today = today),
            )
        }
        val asyncDerived by produceState(
            initialValue = seedPlaceholder,
            generationToken,
            computationDispatcher,
        ) {
            if (value.first !== generationToken) {
                value = withContext(computationDispatcher) {
                    generationToken to deriveSpendingPresentationCancellable(
                        filterState = unifiedState,
                        transactions = transactions,
                        categories = categories,
                        accounts = accounts,
                        isLoading = isLoading,
                        today = today,
                        amountsHidden = amountsHidden,
                        settlementAllocations = settlementAllocations,
                        owed = owed,
                        isActive = { isActive },
                    )
                }
            }
        }
        asyncDerived
    }
    val isPresentationCurrent = derivedResultState.first === generationToken
    val isInitialLargeComputing = isLargeDataset && derivedResultState.first == null
    val isStaleAsyncUpdating = isLargeDataset && !isInitialLargeComputing && !isPresentationCurrent
    val presentation = derivedResultState.second

    LaunchedEffect(isPresentationCurrent, isInitialLargeComputing, generationToken, categoryFilter, isLoading, dataReadErrorMessage) {
        if (isPresentationCurrent &&
            !isInitialLargeComputing &&
            !isLoading &&
            dataReadErrorMessage == null &&
            categoryFilter != null &&
            presentation.resolvedCategoryId == null
        ) {
            onCategoryFilterChange(null)
        }
    }

    val periodOptionsResult: Pair<Any?, List<PeriodOptionSummary>> = if (!showPeriodSheet) {
        Pair(null, emptyList())
    } else if (!isLargeDataset) {
        remember(generationToken, presentation.walletEffects, amountsHidden) {
            generationToken to buildSpendingPeriodOptions(
                filterState = unifiedState,
                transactions = transactions,
                categories = categories,
                accounts = accounts,
                today = today,
                settlementAllocations = settlementAllocations,
                owed = owed,
                walletEffects = presentation.walletEffects,
                amountsHidden = amountsHidden,
            )
        }
    } else {
        val asyncPeriodOptions by produceState(
            initialValue = Pair<Any?, List<PeriodOptionSummary>>(null, emptyList()),
            showPeriodSheet,
            generationToken,
            isPresentationCurrent,
            amountsHidden,
            computationDispatcher,
        ) {
            if (!showPeriodSheet) {
                value = null to emptyList()
            } else {
                val readyEffects = if (isPresentationCurrent) presentation.walletEffects else null
                value = withContext(computationDispatcher) {
                    generationToken to buildSpendingPeriodOptionsCancellable(
                        filterState = unifiedState,
                        transactions = transactions,
                        categories = categories,
                        accounts = accounts,
                        today = today,
                        settlementAllocations = settlementAllocations,
                        owed = owed,
                        walletEffects = readyEffects,
                        amountsHidden = amountsHidden,
                        isActive = { isActive },
                    )
                }
            }
        }
        asyncPeriodOptions
    }
    val isPeriodOptionsCurrent = periodOptionsResult.first === generationToken
    val periodOptions = if (isPeriodOptionsCurrent) periodOptionsResult.second else emptyList()

    val visible = presentation.finalTransactions
    val hasActiveChipsStrip = presentation.activeChips.isNotEmpty()
    LaunchedEffect(
        focusedTransactionId,
        presentation.dateGroups,
        pendingDraftCount,
        hasActiveChipsStrip,
        isPresentationCurrent,
        isInitialLargeComputing,
        dataReadErrorMessage,
    ) {
        if (!isPresentationCurrent || isInitialLargeComputing || dataReadErrorMessage != null) {
            return@LaunchedEffect
        }
        val targetId = focusedTransactionId ?: return@LaunchedEffect
        val prefixCount = 3 +
            (if (pendingDraftCount > 0) 1 else 0) +
            (if (hasActiveChipsStrip) 1 else 0) +
            1 // summary_row
        var offset = prefixCount
        var foundIndex = -1
        for (group in presentation.dateGroups) {
            offset += 1 // group_header
            val matchInGroup = group.transactions.indexOfFirst { it.id == targetId }
            if (matchInGroup >= 0) {
                foundIndex = offset + matchInGroup
                break
            }
            offset += group.transactions.size
        }
        if (foundIndex >= 0) {
            if (reducedMotion) {
                listState.scrollToItem(foundIndex)
            } else {
                listState.animateScrollToItem(foundIndex)
            }
            delay(2600)
            onFocusedTransactionConsumed()
        }
    }

    if (showPeriodSheet) {
        SpendingPeriodBottomSheet(
            options = periodOptions,
            currentPeriod = activePeriod,
            kindMode = activeKindMode,
            hasActiveSecondaryOrSearchFilters = unifiedState.activeSecondaryFilterCount > 0 || query.isNotBlank(),
            amountsHidden = amountsHidden,
            today = today,
            isUpdating = !isPeriodOptionsCurrent,
            onSelectPeriod = { applyPeriodFilter(it) },
            onOpenCustomRange = { showCustomDateRangeDialog = true },
            onDismiss = { showPeriodSheet = false },
        )
    }

    val filterAmountDraft = rememberSaveable(
        saver = com.spendtrack.app.ui.spending.AmountRangeDraftState.Saver,
    ) {
        com.spendtrack.app.ui.spending.AmountRangeDraftState(unifiedState.amountRange)
    }
    if (showFiltersSheet) {
        SpendingFiltersBottomSheet(
            filterState = unifiedState,
            accounts = accounts,
            accountMatchCounts = if (isPresentationCurrent) presentation.accountMatchCounts else emptyMap(),
            matchingTransactionCount = if (isPresentationCurrent) presentation.summaryCount else 0,
            expenseScopeCount = if (isPresentationCurrent) presentation.expenseScopeCount else 0,
            hasRoundOffs = presentation.hasRoundOffs,
            amountsHidden = amountsHidden,
            amountDraft = filterAmountDraft,
            onSelectKindMode = { applyKindMode(it) },
            onToggleAccount = { accId ->
                val next = if (accId in activeAccountIds) activeAccountIds - accId else activeAccountIds + accId
                applyAccountIds(next)
            },
            onAmountRangeChange = { onAmountRangeChange(it) },
            onIncludeRoundOffsChange = { applyIncludeRoundOffs(it) },
            onResetSecondaryFilters = {
                applyAccountIds(emptySet())
                onAmountRangeChange(TransactionAmountRange())
            },
            onDismiss = { showFiltersSheet = false },
        )
    }

    if (showCustomDateRangeDialog) {
        val customInit = activePeriod as? SpendingPeriodFilter.CustomRange
        CustomDateRangeDialog(
            initialStartEpochDay = customInit?.startEpochDay ?: dateFilter.customStartDateEpochDay,
            initialEndEpochDay = customInit?.endEpochDay ?: dateFilter.customEndDateEpochDay,
            onDismiss = { showCustomDateRangeDialog = false },
            onApply = { startEpochDay, endEpochDay ->
                applyPeriodFilter(SpendingPeriodFilter.CustomRange(startEpochDay, endEpochDay))
                showCustomDateRangeDialog = false
            }
        )
    }
    viewingTx?.let { detailTx ->
        TransactionViewerBottomSheet(
            transaction = detailTx,
            accounts = accounts,
            categories = categories,
            linkedSettlementPersonName = linkedSettlementByTxId[detailTx.id],
            amountsHidden = amountsHidden,
            walletEffect = presentation.walletEffects[detailTx.id],
            onEdit = { txToEdit ->
                if (isPresentationCurrent &&
                    isLinkedPeopleCurrent &&
                    dataReadErrorMessage == null &&
                    transactions.firstOrNull { it.id == txToEdit.id } == txToEdit
                ) {
                    viewingTxId = null
                    onEdit(txToEdit)
                }
            },
            onRequestDelete = { txToDelete ->
                if (isPresentationCurrent &&
                    isLinkedPeopleCurrent &&
                    dataReadErrorMessage == null &&
                    transactions.firstOrNull { it.id == txToDelete.id } == txToDelete
                ) {
                    val linkedPersonName = linkedSettlementByTxId[txToDelete.id]
                    val policy = SettlementRoundOffPolicy.resolveDeletePolicy(
                        txToDelete,
                        transactions,
                        linkedPersonName,
                    )
                    confirmingDeleteTx = Triple(txToDelete, linkedPersonName, policy)
                }
            },
            onDismiss = { viewingTxId = null },
        )
    }
    confirmingDeleteTx?.let { (tx, linkedPersonName, deletePolicy) ->
        TransactionDeleteConfirmationDialog(
            transaction = tx,
            linkedPersonName = linkedPersonName,
            deletePolicy = deletePolicy,
            amountsHidden = amountsHidden,
            onConfirm = { txId, deleteGroup ->
                val liveMatch = transactions.firstOrNull { it.id == txId }
                if (isPresentationCurrent &&
                    isLinkedPeopleCurrent &&
                    dataReadErrorMessage == null &&
                    liveMatch == tx
                ) {
                    remove(txId, deleteGroup)
                }
                confirmingDeleteTx = null
                if (viewingTxId == txId) {
                    viewingTxId = null
                }
            },
            onDismiss = { confirmingDeleteTx = null },
        )
    }

    val isDarkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val categoryPalette = expressiveCategoryPalette(isDarkTheme)
    val categoryColorById = remember(presentation.donutSplits, categories, categoryPalette) {
        buildMap {
            presentation.donutSplits.forEach { split ->
                put(split.categoryId, resolveCategoryColor(split.colorIndex, split.colorHex, categoryPalette))
            }
            categories.forEachIndexed { idx, cat ->
                if (!containsKey(cat.id)) {
                    put(cat.id, resolveCategoryColor(idx, cat.colorHex, categoryPalette))
                }
            }
        }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .padding(horizontal = 16.dp)
            .testTag("SpendingLazyColumn"),
        contentPadding = PaddingValues(top = 8.dp, bottom = bottomContentPadding),
        verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        item(key = "spending_header", contentType = "spending_header") {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp)
                    .clip(MaterialTheme.shapes.large)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = LocalIndication.current
                    ) {
                        coroutineScope.launch {
                            if (reducedMotion) listState.scrollToItem(0) else listState.animateScrollToItem(0)
                        }
                    },
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Spending",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                val settingsInteraction = remember { MutableInteractionSource() }
                @OptIn(ExperimentalMaterial3ExpressiveApi::class)
                FilledTonalIconButton(
                    onClick = { haptics.selection(); onSettings() },
                    shapes = IconButtonDefaults.shapes(),
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    interactionSource = settingsInteraction,
                    modifier = Modifier
                        .size(48.dp)
                        .pressScale(settingsInteraction, targetScale = SpendTrackMotion.ScaleIcon)
                ) {
                    Icon(Icons.Outlined.Settings, contentDescription = "Settings")
                }
            }
        }
        if (pendingDraftCount > 0) {
            item(key = "spending_drafts_banner", contentType = "spending_drafts_banner") {
                Box(modifier = Modifier.padding(bottom = 12.dp)) {
                    PendingDraftsBanner(
                        pendingCount = pendingDraftCount,
                        onClick = onOpenDrafts
                    )
                }
            }
        }
        item(key = "spending_search_filters_row", contentType = "spending_search_filters") {
            SpendingSearchAndFiltersRow(
                query = query,
                onQueryChange = onQueryChange,
                activeSecondaryFilterCount = unifiedState.activeSecondaryFilterCount,
                onOpenFilters = {
                    haptics.selection()
                    showFiltersSheet = true
                },
                modifier = Modifier.padding(bottom = 12.dp),
            )
        }
        if (hasActiveChipsStrip) {
            item(key = "spending_active_chips", contentType = "spending_active_chips") {
                SpendingActiveFilterChipsRow(
                    chips = presentation.activeChips,
                    showClearAll = presentation.showClearAllChip,
                    amountsHidden = amountsHidden,
                    onRemoveChip = { chip ->
                        when (chip) {
                            is SpendingActiveChip.CategoryChip -> onCategoryFilterChange(null)
                            is SpendingActiveChip.AccountChip -> applyAccountIds(activeAccountIds - chip.accountId)
                            is SpendingActiveChip.AmountChip -> onAmountRangeChange(TransactionAmountRange())
                            is SpendingActiveChip.QueryChip -> onQueryChange("")
                            is SpendingActiveChip.ScopeChip -> {
                                val reverted = if (activeLastChartSide == CategorySplitSide.INCOME) {
                                    SpendingKindMode.INCOME
                                } else {
                                    SpendingKindMode.EXPENSE
                                }
                                applyKindMode(reverted)
                            }
                            SpendingActiveChip.RoundOffExcludedChip -> applyIncludeRoundOffs(true)
                        }
                    },
                    onClearAll = {
                        onQueryChange("")
                        onCategoryFilterChange(null)
                        applyAccountIds(emptySet())
                        onAmountRangeChange(TransactionAmountRange())
                        applyIncludeRoundOffs(true)
                        if (activeKindMode == SpendingKindMode.ALL || activeKindMode == SpendingKindMode.TRANSFER) {
                            val reverted = if (activeLastChartSide == CategorySplitSide.INCOME) {
                                SpendingKindMode.INCOME
                            } else {
                                SpendingKindMode.EXPENSE
                            }
                            applyKindMode(reverted)
                        }
                    },
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
        }
        if (!isLoading && !isInitialLargeComputing && !isStaleAsyncUpdating && dataReadErrorMessage == null) {
            item(key = "spending_category_breakdown", contentType = "spending_category_breakdown") {
                SpendingAnalyticsCard(
                    transactions = transactions,
                    categories = categories,
                    showModeSwitcher = false,
                    showPeriodSelector = false,
                    amountsHidden = amountsHidden,
                    modifier = Modifier.padding(bottom = 12.dp),
                    externalDonutConfig = ExternalCategoryDonutConfig(
                        headerTitle = presentation.donutHeaderTitle,
                        scopeLabel = presentation.donutHeaderTitle,
                        compactScopeLabel = presentation.donutCompactLabel,
                        splitSide = unifiedState.activeChartSide,
                        onSplitSideChange = { side ->
                            val nextMode = if (side == CategorySplitSide.INCOME) {
                                SpendingKindMode.INCOME
                            } else {
                                SpendingKindMode.EXPENSE
                            }
                            applyKindMode(nextMode)
                        },
                        splits = presentation.donutSplits,
                        totalAmountPaise = presentation.donutTotalPaise,
                        selectedCategoryId = presentation.resolvedCategoryId,
                        onToggleCategory = { catId ->
                            if (isPresentationCurrent) {
                                onCategoryFilterChange(if (presentation.resolvedCategoryId == catId) null else catId)
                            }
                        },
                        onSelectCategory = { catId ->
                            if (isPresentationCurrent) {
                                onCategoryFilterChange(catId)
                            }
                        },
                        onClearCategory = {
                            if (isPresentationCurrent && presentation.resolvedCategoryId != null) {
                                onCategoryFilterChange(null)
                            }
                        },
                        canStepBackward = activePeriod.canStepBackward,
                        canStepForward = activePeriod.canStepForward,
                        onStepBackward = { applyPeriodFilter(activePeriod.step(-1)) },
                        onStepForward = { applyPeriodFilter(activePeriod.step(+1)) },
                        onHeaderTitleClick = { showPeriodSheet = true },
                        selectedPeriodPreset = activePeriod.selectedPresetChip,
                        onSelectPeriodPreset = { preset ->
                            applyPeriodFilter(SpendingPeriodFilter.ChartBucket(preset, offset = 0))
                        },
                        hasRoundOffs = presentation.hasRoundOffs,
                        includeRoundOffs = activeIncludeRoundOffs,
                        onIncludeRoundOffsChange = { applyIncludeRoundOffs(it) },
                        showHeaderSubtitle = false,
                        totalUnavailable = presentation.donutUnavailable,
                    ),
                )
            }
        }
        if (isStaleAsyncUpdating) {
            item(key = "spending_updating_indicator", contentType = "spending_updating") {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp)
                        .testTag("SpendingAsyncUpdatingIndicator"),
                )
            }
        }
        if ((isLoading || isInitialLargeComputing) && dataReadErrorMessage == null) {
            item(key = "spending_loading_skeleton", contentType = "spending_loading") {
                SpendingLoadingSkeleton()
            }
        } else if (dataReadErrorMessage != null) {
            item(key = "spending_read_error_state", contentType = "spending_error") {
                Column(
                    modifier = Modifier.testTag("SpendingReadErrorState"),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ExpressiveEmptyStateCard(
                        title = "Unable to Load Transactions",
                        message = dataReadErrorMessage,
                        icon = Icons.Outlined.AccountBalanceWallet,
                        accentColor = MaterialTheme.colorScheme.error,
                    )
                    if (onRetryRead != null) {
                        FilledTonalButton(
                            onClick = {
                                haptics.click()
                                onRetryRead()
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 48.dp)
                                .testTag("SpendingReadRetryButton"),
                        ) {
                            Text("Retry")
                        }
                    }
                }
            }
        } else if (isStaleAsyncUpdating) {
            item(key = "spending_stale_summary_notice", contentType = "spending_updating_notice") {
                Text(
                    text = "Updating results…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .padding(bottom = 8.dp)
                        .testTag("SpendingUpdatingSummaryNotice"),
                )
            }
        } else if (visible.isEmpty()) {
            item(key = "spending_empty_state", contentType = "spending_empty") {
                val emptyTitle = if (transactions.isEmpty()) {
                    "No Transactions Yet"
                } else {
                    when (activeKindMode) {
                        SpendingKindMode.EXPENSE -> "No Matching Expenses"
                        SpendingKindMode.INCOME -> "No Matching Income"
                        SpendingKindMode.TRANSFER -> "No Matching Transfers"
                        SpendingKindMode.ALL -> "No Matching Transactions"
                    }
                }
                val emptyMessage = if (transactions.isEmpty()) {
                    "Tap + to record your first transaction"
                } else {
                    "Try adjusting your search, period, or active filters"
                }
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (transactions.isNotEmpty()) {
                        SpendingSummaryRow(
                            count = 0,
                            netPaise = 0L,
                            transferPaise = 0L,
                            isTransferOnly = false,
                            hasExcludedTransactions = false,
                            amountsHidden = amountsHidden,
                        )
                    }
                    ExpressiveEmptyStateCard(
                        title = emptyTitle,
                        message = emptyMessage,
                        icon = Icons.Outlined.AccountBalanceWallet,
                    )
                    if (transactions.isNotEmpty()) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (presentation.resolvedCategoryId != null) {
                                FilledTonalButton(
                                    onClick = { onCategoryFilterChange(null) },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                                ) {
                                    Text("Clear Category", maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            if (query.isNotBlank()) {
                                FilledTonalButton(
                                    onClick = { onQueryChange("") },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                                ) {
                                    Text("Clear Search", maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            if (unifiedState.activeSecondaryFilterCount > 0) {
                                FilledTonalButton(
                                    onClick = {
                                        applyAccountIds(emptySet())
                                        onAmountRangeChange(TransactionAmountRange())
                                        applyIncludeRoundOffs(true)
                                        if (activeKindMode == SpendingKindMode.ALL || activeKindMode == SpendingKindMode.TRANSFER) {
                                            applyKindMode(
                                                if (activeLastChartSide == CategorySplitSide.INCOME) SpendingKindMode.INCOME
                                                else SpendingKindMode.EXPENSE
                                            )
                                        }
                                    },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                                ) {
                                    Text("Reset Filters", maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            if (activePeriod != SpendingPeriodFilter.default()) {
                                FilledTonalButton(
                                    onClick = { applyPeriodFilter(SpendingPeriodFilter.default()) },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                                ) {
                                    Text("This Month", maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            if (activePeriod != SpendingPeriodFilter.AllDates) {
                                FilledTonalButton(
                                    onClick = { applyPeriodFilter(SpendingPeriodFilter.AllDates) },
                                    modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                                ) {
                                    Text("All Dates", maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        } else {
            item(key = "spending_summary_row", contentType = "spending_summary") {
                SpendingSummaryRow(
                    count = presentation.summaryCount,
                    netPaise = presentation.summaryNetPaise,
                    transferPaise = presentation.summaryTransferPaise,
                    isTransferOnly = presentation.summaryIsTransferOnly,
                    hasExcludedTransactions = presentation.summaryHasExcludedTransactions,
                    amountsHidden = amountsHidden,
                    totalsUnavailable = presentation.summaryTotalsUnavailable,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            presentation.dateGroups.forEachIndexed { groupIdx, group ->
                item(
                    key = "group_header_${group.epochDay}",
                    contentType = "spending_date_header",
                ) {
                    SpendingDateGroupHeader(
                        group = group,
                        today = today,
                        amountsHidden = amountsHidden,
                        modifier = Modifier.padding(
                            top = if (groupIdx == 0) 2.dp else 16.dp,
                            bottom = 6.dp,
                        ),
                    )
                }
                itemsIndexed(
                    items = group.transactions,
                    key = { _, tx -> "tx_${tx.id}" },
                    contentType = { _, _ -> "spending_tx_card" },
                ) { txIdx, t ->
                    val linkedPersonName = linkedSettlementByTxId[t.id]
                    val cardPos = connectedCardPosition(txIdx, group.transactions.size)
                    ConnectedTransactionCard(
                        transaction = t,
                        position = cardPos,
                        accounts = accounts,
                        categories = categories,
                        accountMap = accountMap,
                        categoryMap = categoryMap,
                        categoryColorOverride = categoryColorById[t.categoryId],
                        linkedSettlementPersonName = linkedPersonName,
                        amountsHidden = amountsHidden,
                        isHighlighted = t.id == focusedTransactionId,
                        enabled = isPresentationCurrent,
                        onClick = {
                            if (isPresentationCurrent) {
                                viewingTxId = t.id
                            }
                        },
                        modifier = Modifier.padding(
                            bottom = if (txIdx < group.transactions.lastIndex) 3.dp else 0.dp,
                        ),
                        linkedOwedEntries = owedBySourceTxId[t.id].orEmpty(),
                        walletEffect = presentation.walletEffects[t.id],
                    )
                }
            }
        }
        item(key = "spending_bottom_spacer", contentType = "spending_spacer") {
            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}

private data class SpendingDerivationKey(
    val filterState: SpendingFilterState,
    val transactions: List<TransactionEntity>,
    val categories: List<CategoryEntity>,
    val accounts: List<AccountEntity>,
    val settlementAllocations: List<SettlementAllocationEntity>,
    val owed: List<OwedEntity>,
    val isLoading: Boolean,
    val today: LocalDate,
    val amountsHidden: Boolean,
)

/**
 * Combined search bar and Filters trigger row following the approved Neon V5 layout,
 * adapting to font scale so labels never overflow or clip at 360dp–412dp viewports.
 */
@Composable
internal fun SpendingSearchAndFiltersRow(
    query: String,
    onQueryChange: (String) -> Unit,
    activeSecondaryFilterCount: Int,
    onOpenFilters: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val haptics = rememberSpendTrackHaptics()
    val reducedMotion = rememberReducedMotionEnabled()
    val focusManager = LocalFocusManager.current
    val hasActiveFilters = activeSecondaryFilterCount > 0
    val filtersInteraction = remember { MutableInteractionSource() }
    val showCompactBadgeOnly = LocalDensity.current.fontScale >= 1.85f

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            modifier = Modifier
                .weight(1f)
                .defaultMinSize(minHeight = 48.dp),
            shape = CircleShape,
            color = colors.surfaceContainer,
            border = spendTrackTonalBorder(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, top = 4.dp, end = if (query.isNotEmpty()) 4.dp else 14.dp, bottom = 4.dp)
                    .heightIn(min = 40.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (query.isEmpty()) {
                        Text(
                            text = "Search transactions",
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface),
                        cursorBrush = SolidColor(colors.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("SpendingSearchInput")
                            .semantics { contentDescription = "Search transactions" },
                    )
                }
                AnimatedVisibility(
                    visible = query.isNotEmpty(),
                    enter = if (reducedMotion) {
                        fadeIn(snap())
                    } else {
                        fadeIn(tween(120, easing = SpendTrackMotion.EaseOut))
                    },
                    exit = if (reducedMotion) {
                        fadeOut(snap())
                    } else {
                        fadeOut(tween(90, easing = SpendTrackMotion.EaseOut))
                    },
                ) {
                    IconButton(
                        onClick = { haptics.click(); onQueryChange("") },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("SpendingClearSearchButton"),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Clear search",
                            tint = colors.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }

        Surface(
            onClick = {
                haptics.selection()
                onOpenFilters()
            },
            interactionSource = filtersInteraction,
            shape = CircleShape,
            color = if (hasActiveFilters) colors.primaryContainer else colors.surfaceContainer,
            contentColor = if (hasActiveFilters) colors.onPrimaryContainer else colors.onSurface,
            border = spendTrackTonalBorder(
                accentBorderColor = if (hasActiveFilters) colors.primary.copy(alpha = 0.45f) else null,
            ),
            modifier = Modifier
                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                .pressScale(filtersInteraction, targetScale = SpendTrackMotion.ScaleButton)
                .testTag("SpendingFiltersButton")
                .semantics {
                    contentDescription = if (hasActiveFilters) {
                        "Filters, $activeSecondaryFilterCount active"
                    } else {
                        "Filters"
                    }
                },
        ) {
            Row(
                modifier = Modifier.padding(horizontal = if (showCompactBadgeOnly) 12.dp else 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                if (!showCompactBadgeOnly) {
                    Text(
                        text = "Filters",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                if (hasActiveFilters) {
                    Surface(
                        shape = CircleShape,
                        color = colors.primary,
                        contentColor = colors.onPrimary,
                    ) {
                        Text(
                            text = activeSecondaryFilterCount.toString(),
                            style = MaterialTheme.typography.labelSmall.tabular(),
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                        )
                    }
                }
            }
        }
    }
}
